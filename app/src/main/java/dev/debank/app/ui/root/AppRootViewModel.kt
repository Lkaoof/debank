package dev.debank.app.ui.root

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.debank.app.AppContainer
import dev.debank.app.feature.lock.isAppLockAvailable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AppRootState(
    val loading: Boolean = true,
    val authenticated: Boolean = false,
    val locked: Boolean = false,
    val loginGeneration: Int = 0,
    val notice: String? = null,
    val appLockEnabled: Boolean = true,
    val lockAvailable: Boolean = false,
)

class AppRootViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(AppRootState())
    val state: StateFlow<AppRootState> = _state.asStateFlow()

    private val logoutInFlight = AtomicBoolean(false)
    private var backgroundedAt: Long? = null

    init {
        viewModelScope.launch {
            try {
                container.loadSession()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A broken session file must not trap the user on a loading screen.
            }
            val enabled = try {
                container.settingsStore.appLockEnabled.first()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                true
            }
            val available = try {
                isAppLockAvailable(container.appContext)
            } catch (_: Exception) {
                false
            }
            val auth = container.client.authenticated
            _state.update { current ->
                current.copy(
                    loading = false,
                    authenticated = auth,
                    locked = auth && enabled && available,
                    appLockEnabled = enabled,
                    lockAvailable = available,
                )
            }
        }
        viewModelScope.launch {
            try {
                container.settingsStore.appLockEnabled.collect { enabled ->
                    _state.update { current ->
                        current.copy(
                            appLockEnabled = enabled,
                            locked = if (!enabled) false else current.locked,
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
            if (current.authenticated &&
                current.appLockEnabled &&
                current.lockAvailable &&
                !current.locked &&
                now - since >= BACKGROUND_LOCK_DELAY_MS
            ) {
                current.copy(locked = true)
            } else {
                current
            }
        }
    }

    companion object {
        private const val BACKGROUND_LOCK_DELAY_MS = 60_000L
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
