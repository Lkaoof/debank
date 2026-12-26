package dev.debank.app.ui.root

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.debank.app.AppContainer
import dev.debank.app.data.AppPreferences
import dev.debank.app.feature.lock.isAppLockAvailable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppRootState(
    val loading: Boolean = true,
    val authenticated: Boolean = false,
    val locked: Boolean = false,
    val loginGeneration: Int = 0,
    val notice: String? = null,
    val appLockEnabled: Boolean = true,
    val lockAvailable: Boolean = false,
    val preferences: AppPreferences = AppPreferences(),
)

class AppRootViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(AppRootState())
    val state: StateFlow<AppRootState> = _state.asStateFlow()

    private val logoutInFlight = AtomicBoolean(false)
    private val lockCheckInFlight = AtomicBoolean(false)
    private var backgroundedAt: Long? = null
    private var lockAvailabilityChecked = false

    init {
        viewModelScope.launch {
            val preferencesDeferred = async {
                try {
                    container.settingsStore.preferences.first()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    AppPreferences()
                }
            }
            val enabledDeferred = async {
                preferencesDeferred.await().appLockEnabled
            }
            val availabilityDeferred = async {
                if (enabledDeferred.await()) {
                    checkLockAvailable().also { lockAvailabilityChecked = true }
                } else {
                    false
                }
            }
            // Open Room while the session/Keystore read is in flight so Home can
            // render cached rows without waiting for a cold database open.
            launch(Dispatchers.IO) {
                try {
                    container.warmUpCache()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            try {
                container.loadSession()
            } catch (e: CancellationException) {
                preferencesDeferred.cancel()
                enabledDeferred.cancel()
                availabilityDeferred.cancel()
                throw e
            } catch (_: Exception) {
                // A broken session file must not trap the user on a loading screen.
            }
            val prefs = preferencesDeferred.await()
            val enabled = enabledDeferred.await()
            val available = availabilityDeferred.await()
            val auth = container.client.authenticated
            _state.update { current ->
                current.copy(
                    loading = false,
                    authenticated = auth,
                    locked = auth && enabled && available,
                    appLockEnabled = enabled,
                    lockAvailable = available,
                    preferences = prefs,
                )
            }
            try {
                container.settingsStore.preferences.collect { preferencesNow ->
                    _state.update { current ->
                        current.copy(
                            preferences = preferencesNow,
                            appLockEnabled = preferencesNow.appLockEnabled,
                            locked = if (!preferencesNow.appLockEnabled) {
                                false
                            } else {
                                current.locked
                            },
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep the in-memory default if settings cannot be observed.
            }
        }
    }

    private suspend fun checkLockAvailable(): Boolean = try {
        withContext(Dispatchers.Default) {
            isAppLockAvailable(container.appContext)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /** Called when Settings is opened; startup skips the binder check while app lock is disabled. */
    fun refreshLockAvailability() {
        if (lockAvailabilityChecked) return
        if (!lockCheckInFlight.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val available = checkLockAvailable()
                lockAvailabilityChecked = true
                _state.update { current ->
                    current.copy(lockAvailable = available)
                }
            } finally {
                lockCheckInFlight.set(false)
            }
        }
    }

    fun onLoggedIn() {
        backgroundedAt = null
        _state.update {
            it.copy(
                authenticated = true,
                locked = false,
                notice = null,
            )
        }
    }

    fun onSessionExpired(generation: Int) {
        val current = _state.value
        if (!current.authenticated || current.loginGeneration != generation) return
        if (!logoutInFlight.compareAndSet(false, true)) return
        viewModelScope.launch {
            // Re-check after acquiring the flag; a previous logout may have advanced state.
            if (_state.value.loginGeneration != generation) {
                logoutInFlight.set(false)
                return@launch
            }
            try {
                try {
                    container.logout()
                    container.reloadSession()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                backgroundedAt = null
                _state.update {
                    it.copy(
                        authenticated = false,
                        locked = false,
                        notice = SESSION_EXPIRED_NOTICE,
                        loginGeneration = it.loginGeneration + 1,
                    )
                }
            } finally {
                logoutInFlight.set(false)
            }
        }
    }

    fun logout() {
        if (!logoutInFlight.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                try {
                    container.logout()
                    container.reloadSession()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                backgroundedAt = null
                _state.update {
                    it.copy(
                        authenticated = false,
                        locked = false,
                        notice = null,
                        loginGeneration = it.loginGeneration + 1,
                    )
                }
            } finally {
                logoutInFlight.set(false)
            }
        }
    }

    fun unlock() {
        _state.update { it.copy(locked = false) }
    }

    fun onBackground(now: Long) {
        val current = _state.value
        if (current.authenticated && !current.locked) {
            backgroundedAt = now
        }
    }

    fun onForeground(now: Long) {
        val since = backgroundedAt ?: return
        backgroundedAt = null
        _state.update { current ->
            val delayMs = current.preferences.autoLockDelaySec * 1000L
            if (current.authenticated &&
                current.appLockEnabled &&
                current.lockAvailable &&
                !current.locked &&
                now - since >= delayMs
            ) {
                current.copy(locked = true)
            } else {
                current
            }
        }
    }

    companion object {
        private const val SESSION_EXPIRED_NOTICE = "Сессия истекла. Войдите снова."

        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(AppRootViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return AppRootViewModel(container) as T
                }
            }
    }
}
