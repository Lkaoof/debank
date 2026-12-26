package dev.debank.app.feature.login

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.debank.app.R
import dev.debank.app.ui.components.ErrorBanner
import dev.debank.app.ui.components.NoticeBanner
import dev.debank.app.ui.components.PrimaryButton
import dev.debank.app.ui.components.TextAction
import dev.debank.app.ui.theme.Dimens
import dev.debank.app.ui.theme.LocalReduceMotion
import dev.debank.app.ui.theme.Motion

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
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding(),
        ) {
            val minHeight = maxHeight
            val reduceMotion = LocalReduceMotion.current
            val slideOffsetPx = with(LocalDensity.current) { Dimens.spaceXl.roundToPx() }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = minHeight)
                    .padding(
                        horizontal = Dimens.screenPaddingMedium,
                        vertical = Dimens.space2xl,
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = Dimens.maxWidthAuth)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(Dimens.spaceSm))
                    Text(
                        text = stringResource(R.string.auth_disclaimer),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    if (notice != null) {
                        Spacer(Modifier.height(Dimens.spaceLg))
                        NoticeBanner(
                            message = notice,
                            isWarning = true,
                        )
                    }
                    Spacer(Modifier.height(Dimens.space3xl))

                    if (reduceMotion) {
                        LoginStepContent(
                            step = state.step,
                            state = state,
                            onPhoneChange = onPhoneChange,
                            onStartLogin = onStartLogin,
                            onInputChange = onInputChange,
                            onSubmit = onSubmit,
                            onBackToPhone = onBackToPhone,
                            onRestart = onRestart,
                        )
                    } else {
                        AnimatedContent(
                            targetState = state.step,
                            transitionSpec = {
                                val enter = slideInHorizontally(
                                    animationSpec = tween(
                                        durationMillis = Motion.MediumMs,
                                        easing = Motion.enterEasing,
                                    ),
                                ) { width ->
                                    minOf(slideOffsetPx, width)
                                } + fadeIn(
                                    animationSpec = tween(
                                        durationMillis = Motion.MediumMs,
                                        easing = Motion.enterEasing,
                                    ),
                                )
                                val exit = slideOutHorizontally(
                                    animationSpec = tween(
                                        durationMillis = Motion.MediumMs,
                                        easing = Motion.exitEasing,
                                    ),
                                ) { width ->
                                    -minOf(slideOffsetPx, width)
                                } + fadeOut(
                                    animationSpec = tween(
                                        durationMillis = Motion.ShortMs,
                                        easing = Motion.exitEasing,
                                    ),
                                )
                                enter togetherWith exit
                            },
                            label = "login-step",
                        ) { step ->
                            LoginStepContent(
                                step = step,
                                state = state,
                                onPhoneChange = onPhoneChange,
                                onStartLogin = onStartLogin,
                                onInputChange = onInputChange,
                                onSubmit = onSubmit,
                                onBackToPhone = onBackToPhone,
                                onRestart = onRestart,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoginStepContent(
    step: LoginStep,
    state: LoginUiState,
    onPhoneChange: (String) -> Unit,
    onStartLogin: () -> Unit,
    onInputChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onBackToPhone: () -> Unit,
    onRestart: () -> Unit,
) {
    // Must emit a single layout node: AnimatedContent lays out its content in a Box,
    // so multiple top-level siblings (field, spacer, button) would overlap.
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (step) {
            LoginStep.PHONE -> PhoneStep(
                state = state,
                onPhoneChange = onPhoneChange,
                onStartLogin = onStartLogin,
            )

            LoginStep.OTP -> InputStep(
                state = state,
                label = stringResource(R.string.auth_otp_label),
                keyboardType = KeyboardType.NumberPassword,
                buttonText = stringResource(R.string.auth_confirm),
                onInputChange = onInputChange,
                onSubmit = onSubmit,
                onBackToPhone = onBackToPhone,
            )

            LoginStep.TOTP -> InputStep(
                state = state,
                label = stringResource(R.string.auth_totp_label),
                keyboardType = KeyboardType.NumberPassword,
                buttonText = stringResource(R.string.auth_confirm),
                onInputChange = onInputChange,
                onSubmit = onSubmit,
                onBackToPhone = onBackToPhone,
            )

            LoginStep.PASSWORD -> InputStep(
                state = state,
                label = stringResource(R.string.auth_password_label),
                keyboardType = KeyboardType.Password,
                buttonText = stringResource(R.string.auth_sign_in),
                onInputChange = onInputChange,
                onSubmit = onSubmit,
                onBackToPhone = onBackToPhone,
            )

            LoginStep.PIN -> InputStep(
                state = state,
                label = stringResource(R.string.auth_pin_label),
                keyboardType = KeyboardType.NumberPassword,
                buttonText = stringResource(R.string.auth_confirm),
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
        label = { Text(stringResource(R.string.auth_phone_label)) },
        placeholder = { Text(stringResource(R.string.auth_phone_placeholder)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Phone,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(
            onDone = { if (!state.loading && state.phone.isNotBlank()) onStartLogin() },
        ),
    )
    StepError(state.error)
    Spacer(Modifier.height(Dimens.spaceLg))
    PrimaryButton(
        text = stringResource(R.string.auth_continue),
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
    StepError(state.error)
    Spacer(Modifier.height(Dimens.spaceLg))
    PrimaryButton(
        text = buttonText,
        loading = state.loading,
        enabled = !state.loading && state.input.isNotBlank(),
        onClick = onSubmit,
    )
    Spacer(Modifier.height(Dimens.spaceSm))
    TextAction(
        text = stringResource(R.string.auth_change_phone),
        onClick = onBackToPhone,
        enabled = !state.loading,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun StepError(error: String?) {
    if (error == null) return
    Spacer(Modifier.height(Dimens.spaceSm))
    ErrorBanner(
        message = error,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ProgressStep() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(Dimens.iconSizeLarge))
        Spacer(Modifier.height(Dimens.spaceLg))
        Text(
            text = stringResource(R.string.auth_progress),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun UnsupportedStep(
    state: LoginUiState,
    onRestart: () -> Unit,
) {
    var showDetails by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.auth_unsupported_title),
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Dimens.spaceSm))
        Text(
            text = stringResource(R.string.auth_unsupported_text),
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (state.error != null) {
            Spacer(Modifier.height(Dimens.spaceMd))
            ErrorBanner(
                message = state.error,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val unsupportedStep = state.unsupportedStep
        if (unsupportedStep != null) {
            Spacer(Modifier.height(Dimens.spaceSm))
            TextAction(
                text = stringResource(
                    if (showDetails) {
                        R.string.auth_unsupported_hide_details
                    } else {
                        R.string.auth_unsupported_details
                    },
                ),
                onClick = { showDetails = !showDetails },
                modifier = Modifier.fillMaxWidth(),
            )
            if (showDetails) {
                Spacer(Modifier.height(Dimens.spaceXs))
                Text(
                    text = stringResource(R.string.auth_unsupported_step, unsupportedStep),
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.height(Dimens.spaceXl))
        PrimaryButton(
            text = stringResource(R.string.auth_unsupported_restart),
            onClick = onRestart,
        )
    }
}
