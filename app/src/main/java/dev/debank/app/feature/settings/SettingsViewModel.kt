package dev.debank.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.debank.app.AppContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val appLockEnabled: Boolean = true,
    val sessionActive: Boolean = false,
    val deviceId: String = "",
    val tokenMintedAt: Long? = null,
    val busy: Boolean = false,
    val message: String? = null,
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                container.settingsStore.appLockEnabled.collect { enabled ->
                    _state.update { it.copy(appLockEnabled = enabled) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(message = "Не удалось загрузить настройки.") }
            }
        }
        refreshSessionInfo()
    }

    fun refreshSessionInfo() {
        val session = container.client.sessions.state
        _state.update {
            it.copy(
                sessionActive = session?.authenticated == true,
                deviceId = maskDeviceId(session?.deviceId.orEmpty()),
                tokenMintedAt = mintedAtSecondsToMillis(session?.mintedAt),
            )
        }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null) }
            var ok = false
            try {
                container.settingsStore.setAppLockEnabled(enabled)
                ok = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ok = false
            }
            _state.update {
                it.copy(
                    busy = false,
                    appLockEnabled = if (ok) enabled else it.appLockEnabled,
                    message = if (ok) null else "Не удалось сохранить настройку.",
                )
            }
        }
    }

    fun clearCache() {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null) }
            var ok = false
            try {
                container.accountsRepository.clearCache()
                container.operationsRepository.clearCache()
                ok = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ok = false
            }
            _state.update {
                it.copy(
                    busy = false,
                    message = if (ok) "Кэш очищен" else "Не удалось очистить кэш",
                )
            }
        }
    }

    fun consumeMessage() {
        _state.update { if (it.message == null) it else it.copy(message = null) }
    }
}
