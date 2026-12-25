package dev.debank.core.auth

import dev.debank.core.errors.LoginException
import dev.debank.core.protocol.Formats

sealed class LoginOutcome {
    data class Challenge(val step: String) : LoginOutcome()
    data class Completed(val state: SessionState) : LoginOutcome()
}

class LoginFlow(private val sessions: SessionManager) {
    private val idApi: IdApi = sessions.idApi
    private val device: SessionState = sessions.device()
    private var cid: String = ""
    private var token: String = ""
    private var cookies: Map<String, String> = emptyMap()
    private var challenge: String? = null

    suspend fun start(phone: String): LoginOutcome {
        val (newCid, newCookies) = idApi.authorize(device.deviceId, emptyMap())
        cid = newCid
        cookies = newCookies
        val form = linkedMapOf(
            "step" to "phone",
            "phone" to Formats.normalizePhone(phone),
            "fingerprint" to device.fingerprint,
        )
        return stepOutcome(form)
    }

    suspend fun submit(value: String): LoginOutcome {
        val kind = challenge ?: throw LoginException("NO_CHALLENGE", "call start() first")
        val field = if (kind == "totp") "totpCode" else kind
        val form = linkedMapOf("step" to kind, field to value)
        if (token.isNotEmpty()) {
            form["token"] = token
        }
        return stepOutcome(form)
    }

    private suspend fun stepOutcome(
        form: Map<String, String>,
        completing: Boolean = false,
    ): LoginOutcome {
        val (data, mergedCookies) = idApi.step(cid, form, cookies)
        cookies = mergedCookies
        data.nonEmpty("token")?.let { token = it }
        data.nonEmpty("code")?.let { return finish(it) }
        val step = data.nonEmpty("step") ?: ""
        if (step == "complete" && !completing) {
            return stepOutcome(mapOf("step" to "complete"), completing = true)
        }
        if (step.isEmpty() || step == "complete") {
            throw LoginException("UNEXPECTED_STEP", payloadShape(data))
        }
        challenge = step
        return LoginOutcome.Challenge(step)
    }

    private suspend fun finish(code: String): LoginOutcome {
        val (grant, mergedCookies) = idApi.exchangeCode(code, device.deviceId, cookies)
        cookies = mergedCookies
        challenge = null
        val state = sessions.adopt(grant, cookies, device)
        return LoginOutcome.Completed(state)
    }
}
