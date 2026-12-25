package dev.debank.app.feature.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun LoginScreen(
    viewModel: LoginViewModel,
    modifier: Modifier = Modifier,
    notice: String? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LoginContent(
        state = state,
        notice = notice,
        onPhoneChange = viewModel::onPhoneChange,
        onStartLogin = viewModel::startLogin,
        onInputChange = viewModel::onInputChange,
        onSubmit = viewModel::submitInput,
        onBackToPhone = viewModel::backToPhone,
        onRestart = viewModel::restart,
        modifier = modifier,
    )
}

@Composable
private fun LoginContent(
    state: LoginUiState,
    notice: String?,
    onPhoneChange: (String) -> Unit,
    onStartLogin: () -> Unit,
    onInputChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onBackToPhone: () -> Unit,
    onRestart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 440.dp)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "debank",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Неофициальный клиент. Не связан с Т-Банком.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (notice != null) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = notice,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(32.dp))

                when (state.step) {
                    LoginStep.PHONE -> PhoneStep(
                        state = state,
                        onPhoneChange = onPhoneChange,
                        onStartLogin = onStartLogin,
                    )

                    LoginStep.OTP -> InputStep(
                        state = state,
                        label = "Код из СМС",
                        keyboardType = KeyboardType.NumberPassword,
                        buttonText = "Подтвердить",
                        onInputChange = onInputChange,
                        onSubmit = onSubmit,
                        onBackToPhone = onBackToPhone,
                    )

                    LoginStep.TOTP -> InputStep(
                        state = state,
                        label = "Код из приложения-аутентификатора",
                        keyboardType = KeyboardType.NumberPassword,
                        buttonText = "Подтвердить",
                        onInputChange = onInputChange,
                        onSubmit = onSubmit,
                        onBackToPhone = onBackToPhone,
                    )

                    LoginStep.PASSWORD -> InputStep(
                        state = state,
                        label = "Пароль",
                        keyboardType = KeyboardType.Password,
                        buttonText = "Войти",
                        onInputChange = onInputChange,
                        onSubmit = onSubmit,
                        onBackToPhone = onBackToPhone,
                    )

                    LoginStep.PIN -> InputStep(
                        state = state,
                        label = "PIN-код",
                        keyboardType = KeyboardType.NumberPassword,
                        buttonText = "Подтвердить",
                        onInputChange = onInputChange,
                        onSubmit = onSubmit,
                        onBackToPhone = onBackToPhone,
                    )

                    LoginStep.PROGRESS -> ProgressStep()

                    LoginStep.UNSUPPORTED -> UnsupportedStep(
                        state = state,
                        onRestart = onRestart,
                    )
                }
            }
        }
    }
}

@Composable
private fun PhoneStep(
    state: LoginUiState,
    onPhoneChange: (String) -> Unit,
    onStartLogin: () -> Unit,
) {
    OutlinedTextField(
        value = state.phone,
        onValueChange = onPhoneChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = !state.loading,
        label = { Text("Телефон") },
        placeholder = { Text("+7 900 000-00-00") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Phone,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(
            onDone = { if (!state.loading && state.phone.isNotBlank()) onStartLogin() },
        ),
    )
    ErrorText(state.error)
    Spacer(Modifier.height(16.dp))
    PrimaryButton(
        text = "Продолжить",
        loading = state.loading,
        enabled = !state.loading && state.phone.isNotBlank(),
        onClick = onStartLogin,
    )
}

@Suppress("DEPRECATION")
@Composable
private fun InputStep(
    state: LoginUiState,
    label: String,
    keyboardType: KeyboardType,
    buttonText: String,
    onInputChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onBackToPhone: () -> Unit,
) {
    OutlinedTextField(
        value = state.input,
        onValueChange = onInputChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = !state.loading,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(
            onDone = { if (!state.loading && state.input.isNotBlank()) onSubmit() },
        ),
    )
    ErrorText(state.error)
    Spacer(Modifier.height(16.dp))
    PrimaryButton(
        text = buttonText,
        loading = state.loading,
        enabled = !state.loading && state.input.isNotBlank(),
        onClick = onSubmit,
    )
    Spacer(Modifier.height(8.dp))
    TextButton(
        onClick = onBackToPhone,
        enabled = !state.loading,
    ) {
        Text("Изменить номер")
    }
}

@Composable
private fun ProgressStep() {
    CircularProgressIndicator(modifier = Modifier.size(40.dp))
    Spacer(Modifier.height(16.dp))
    Text(
        text = "Выполняется вход…",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun UnsupportedStep(
    state: LoginUiState,
    onRestart: () -> Unit,
) {
    Text(
        text = state.error ?: "Этот шаг входа не поддерживается.",
        modifier = Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        textAlign = TextAlign.Center,
    )
    if (state.unsupportedStep != null) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Шаг: ${state.unsupportedStep}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
    Spacer(Modifier.height(24.dp))
    PrimaryButton(
        text = "Начать заново",
        loading = false,
        enabled = true,
        onClick = onRestart,
    )
}

@Composable
private fun ErrorText(error: String?) {
    if (error == null) return
    Spacer(Modifier.height(8.dp))
    Text(
        text = error,
        modifier = Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun PrimaryButton(
    text: String,
    loading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        enabled = enabled,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = LocalContentColor.current,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.size(8.dp))
            }
            Text(text)
        }
    }
}
