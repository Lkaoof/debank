package dev.debank.core.auth

import dev.debank.core.errors.ApiException
import dev.debank.core.errors.LoginException
import dev.debank.core.errors.NotAuthenticatedException
import dev.debank.core.errors.SessionExpiredException
import dev.debank.core.errors.TBankException
import dev.debank.core.protocol.Credentials
import dev.debank.core.protocol.Endpoints
import dev.debank.core.protocol.Envelope
import dev.debank.core.protocol.buildRequest
import dev.debank.core.transport.HttpEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

private const val CLIENT_LEVEL = "CLIENT"
private const val LEVEL_MARGIN_SECONDS = 30.0
private const val PROPAGATION_TIMEOUT_MS = 8_000L
private const val PROPAGATION_INTERVAL_MS = 300L

class SessionManager(
    val transport: HttpEngine,
    private val store: SessionStore,
    private val clock: () -> Double = { System.currentTimeMillis() / 1000.0 },
) {
    val idApi: IdApi = IdApi(transport)

    private val lock = Mutex()

    @Volatile
    private var _state: SessionState? = null

    @Volatile
    private var clientLevelUntil: Double = 0.0

    val state: SessionState?
        get() = _state

    val authenticated: Boolean
        get() = _state?.authenticated == true

    fun device(): SessionState = _state ?: SessionState.newDevice()

    suspend fun load() {
        _state = store.load()
    }

    /** Local-only logout: forget the live session and remove persisted credentials. */
    suspend fun logout() {
        lock.withLock {
            _state = null
            clientLevelUntil = 0.0
            store.clear()
        }
    }

    suspend fun ensureFresh(): Credentials {
        val initial = requireState()
        if (initial.needsMint(clock())) {
            lock.withLock {
                val current = requireState()
                if (current.needsMint(clock())) {
                    remint(current)
                }
            }
        }
        return requireState().credentials()
    }

    suspend fun ensureClientLevel(): Credentials {
        val credentials = ensureFresh()
        if (levelConfirmed()) {
            return credentials
        }
        return raiseLevel(trustCached = true)
    }

    suspend fun raiseLevel(trustCached: Boolean = false): Credentials {
        lock.withLock {
            if (trustCached && levelConfirmed()) {
                return@withLock
            }
            if (accessLevel() != CLIENT_LEVEL) {
                remint(requireState())
                accessLevel()
            }
        }
        return requireState().credentials()
    }

    suspend fun adopt(
        grant: TokenGrant,
        ssoCookies: Map<String, String>,
        device: SessionState,
    ): SessionState {
        lock.withLock {
            install(device.withGrant(grant, clock(), ssoCookies))
        }
        return requireState()
    }

    private suspend fun remint(state: SessionState) {
        val grant = try {
            idApi.refresh(state)
        } catch (e: ApiException) {
            if (!state.canRelogin) {
                throw SessionExpiredException(e.code, e.bankMessage, e.status)
            }
            silentRelogin(state)
            return
        }
        install(state.withGrant(grant, clock()))
    }

    private suspend fun silentRelogin(state: SessionState) {
        val (grant, cookies) = try {
            val (cid, authorizeCookies) = idApi.authorize(state.deviceId, state.ssoCookies)
            val form = mapOf("step" to "fingerprint", "fingerprint" to state.fingerprint)
            val (data, stepCookies) = idApi.step(cid, form, authorizeCookies)
            val code = data.nonEmpty("code")
                ?: throw LoginException("NO_CODE", "silent re-login did not yield an authorization code")
            idApi.exchangeCode(code, state.deviceId, stepCookies)
        } catch (e: LoginException) {
            throw SessionExpiredException(e.code, e.bankMessage, e.status)
        }
        install(state.withGrant(grant, clock(), cookies))
    }

    private suspend fun install(state: SessionState) {
        _state = state
        clientLevelUntil = 0.0
        waitForPropagation()
        try {
            store.save(state)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The live session is still usable; persistence failure must not break the request.
        }
    }

    private suspend fun waitForPropagation() {
        withTimeoutOrNull(PROPAGATION_TIMEOUT_MS) {
            while (true) {
                try {
                    accessLevel()
                    return@withTimeoutOrNull
                } catch (_: TBankException) {
                    delay(PROPAGATION_INTERVAL_MS)
                }
            }
        }
    }

    private suspend fun accessLevel(): String? {
        val response = transport.send(buildRequest(Endpoints.PING, requireState().credentials()))
        val payload = Envelope.unwrap(response.status, response.body)
        val obj = payload as? JsonObject
        val level = (obj?.get("accessLevel") as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.content
        if (level == CLIENT_LEVEL) {
            val ttl = (obj["portalSessionExpiresInSeconds"] as? JsonPrimitive)
                ?.takeIf { !it.isString }
                ?.doubleOrNull ?: 0.0
            clientLevelUntil = clock() + maxOf(0.0, ttl - LEVEL_MARGIN_SECONDS)
        } else {
            clientLevelUntil = 0.0
        }
        return level
    }

    private fun levelConfirmed(): Boolean = clock() < clientLevelUntil

    private fun requireState(): SessionState {
        val current = _state
        if (current == null || !current.authenticated) {
            throw NotAuthenticatedException()
        }
        return current
    }
}
