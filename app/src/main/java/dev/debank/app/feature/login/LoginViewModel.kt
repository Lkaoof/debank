package dev.debank.app.feature.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.debank.app.util.ErrorMessages
import dev.debank.core.auth.LoginFlow
import dev.debank.core.auth.LoginOutcome
import dev.debank.core.client.TBankClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LoginStep { PHONE, OTP, TOTP, PASSWORD, PIN, PROGRESS, UNSUPPORTED }

data class LoginUiState(
    val step: LoginStep = LoginStep.PHONE,
    val phone: String = "",
    val input: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    val unsupportedStep: String? = null,
    val challengeStep: String? = null,
)

/**
 * Owns the multi-step login flow. Phone codes, passwords and PINs are kept only in
 * this ViewModel's memory for the duration of a request and are never logged or saved.
 */
class LoginViewModel(
    private val client: TBankClient,
    private val onLoggedIn: () -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    private var flow: LoginFlow? = null
    private var job: Job? = null

    fun onPhoneChange(value: String) {
        val filtered = value.filter { it.isDigit() || it == '+' || it == ' ' || it == '-' || it == '(' || it == ')' }
            .take(MAX_PHONE_LENGTH)
        _state.update { if (it.loading) it else it.copy(phone = filtered, error = null) }
    }

    fun startLogin() {
        val current = _state.value
        if (current.loading) return
        val phone = current.phone.trim()
        if (phone.isEmpty()) {
            _state.update { it.copy(error = "Введите номер телефона") }
            return
        }
        _state.update { it.copy(loading = true, error = null, input = "") }
        job?.cancel()
        job = viewModelScope.launch {
            try {
                val activeFlow = client.login()
                flow = activeFlow
                val outcome = activeFlow.start(phone)
                handleOutcome(outcome)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(loading = false, input = "", error = ErrorMessages.userMessage(e))
                }
            }
        }
    }

    fun onInputChange(value: String) {
        val step = _state.value.step
        val filtered = when (step) {
            LoginStep.OTP, LoginStep.TOTP, LoginStep.PIN -> value.filter { it.isDigit() }.take(maxDigitsFor(step))
            LoginStep.PASSWORD -> value.take(MAX_PASSWORD_LENGTH)
            else -> return
        }
        _state.update { if (it.loading) it else it.copy(input = filtered, error = null) }
    }

    fun submitInput() {
        val current = _state.value
        if (current.loading || !current.isInputStep()) return
        val activeFlow = flow ?: return
        val value = current.input.trim()
        if (value.isEmpty()) return
        _state.update { it.copy(loading = true, error = null, input = "") }
        job?.cancel()
        job = viewModelScope.launch {
            try {
                val outcome = activeFlow.submit(value)
                handleOutcome(outcome)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(loading = false, input = "", error = ErrorMessages.userMessage(e))
                }
            }
        }
    }

    fun backToPhone() {
        job?.cancel()
        flow = null
        _state.update {
            LoginUiState(phone = it.phone)
        }
    }

    fun restart() {
        backToPhone()
    }

    override fun onCleared() {
        job?.cancel()
        flow = null
        super.onCleared()
    }

    private fun handleOutcome(outcome: LoginOutcome) {
        when (outcome) {
            is LoginOutcome.Challenge -> {
                val rawStep = outcome.step.lowercase()
                val mapped = when (rawStep) {
                    "otp" -> LoginStep.OTP
                    "totp" -> LoginStep.TOTP
                    "password" -> LoginStep.PASSWORD
                    "pin" -> LoginStep.PIN
                    else -> LoginStep.UNSUPPORTED
                }
                _state.update {
                    if (mapped == LoginStep.UNSUPPORTED) {
                        it.copy(
                            step = LoginStep.UNSUPPORTED,
                            input = "",
                            loading = false,
                            challengeStep = outcome.step,
                            unsupportedStep = outcome.step,
                            error = "Банк требует шаг «${outcome.step}». " +
                                "Завершите вход в официальном приложении T-Bank и попробуйте снова.",
                        )
                    } else {
                        it.copy(
                            step = mapped,
                            input = "",
                            loading = false,
                            error = null,
                            challengeStep = outcome.step,
                            unsupportedStep = null,
                        )
                    }
                }
            }

            is LoginOutcome.Completed -> {
                flow = null
                _state.update {
                    it.copy(
                        step = LoginStep.PROGRESS,
                        input = "",
                        loading = false,
                        error = null,
                        challengeStep = null,
                        unsupportedStep = null,
                    )
                }
                onLoggedIn()
            }
        }
    }

    private fun LoginUiState.isInputStep(): Boolean =
        step == LoginStep.OTP ||
            step == LoginStep.TOTP ||
            step == LoginStep.PASSWORD ||
            step == LoginStep.PIN

    private fun maxDigitsFor(step: LoginStep): Int = if (step == LoginStep.PIN) MAX_PIN_LENGTH else MAX_CODE_LENGTH

    private companion object {
        const val MAX_PHONE_LENGTH = 20
        const val MAX_CODE_LENGTH = 8
        const val MAX_PIN_LENGTH = 12
        const val MAX_PASSWORD_LENGTH = 128
    }
}
