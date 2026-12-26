package dev.debank.app.feature.lock

import android.app.KeyguardManager
import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import dev.debank.app.R
import dev.debank.app.ui.components.ErrorBanner
import dev.debank.app.ui.components.PrimaryButton
import dev.debank.app.ui.theme.Dimens

private val SUPPORTED_AUTHENTICATORS: Int =
    BiometricManager.Authenticators.BIOMETRIC_WEAK or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL

/**
 * App lock is usable when the device has a secure lock screen (PIN, pattern, password
 * or biometrics). Some OEM builds misreport the combined biometric check, so the
 * platform check is treated as advisory and a secure keyguard is sufficient.
 */
fun isAppLockAvailable(context: Context): Boolean {
    val keyguard = ContextCompat.getSystemService(context, KeyguardManager::class.java)
    val deviceSecure = keyguard?.isDeviceSecure == true
    if (!deviceSecure) return false
    val status = try {
        BiometricManager.from(context).canAuthenticate(SUPPORTED_AUTHENTICATORS)
    } catch (_: Exception) {
        BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED
    }
    return status == BiometricManager.BIOMETRIC_SUCCESS || deviceSecure
}

@Composable
fun LockScreen(
    activity: FragmentActivity,
    onUnlocked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var error by remember { mutableStateOf<String?>(null) }
    var authenticating by remember { mutableStateOf(false) }
    val currentOnUnlocked by rememberUpdatedState(onUnlocked)

    val promptTitle = stringResource(R.string.auth_prompt_title)
    val promptSubtitle = stringResource(R.string.auth_prompt_subtitle)
    val failedMessage = stringResource(R.string.auth_lock_failed)
    val lockoutMessage = stringResource(R.string.auth_lock_lockout)
    val unavailableMessage = stringResource(R.string.auth_lock_unavailable)

    val promptInfo = remember(promptTitle, promptSubtitle) {
        BiometricPrompt.PromptInfo.Builder()
            .setTitle(promptTitle)
            .setSubtitle(promptSubtitle)
            .setAllowedAuthenticators(SUPPORTED_AUTHENTICATORS)
            .build()
    }

    val prompt = remember(activity, failedMessage, lockoutMessage) {
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (activity.isFinishing || activity.isDestroyed) return
                authenticating = false
                error = null
                currentOnUnlocked()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (activity.isFinishing || activity.isDestroyed) return
                authenticating = false
                error = when (errorCode) {
                    BiometricPrompt.ERROR_LOCKOUT,
                    BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> lockoutMessage

                    else -> failedMessage
                }
            }

            override fun onAuthenticationFailed() {
                // A single non-matching attempt; the system prompt stays open.
            }
        }
        BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback)
    }

    fun startAuth() {
        if (activity.isFinishing || activity.isDestroyed) return
        if (authenticating) return
        authenticating = true
        error = null
        try {
            prompt.authenticate(promptInfo)
        } catch (_: Exception) {
            authenticating = false
            error = unavailableMessage
        }
    }

    LaunchedEffect(Unit) {
        startAuth()
    }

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
                    Box(
                        modifier = Modifier.size(96.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            modifier = Modifier.size(88.dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lock),
                                    contentDescription = null,
                                    modifier = Modifier.size(40.dp),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(32.dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_shield),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(Dimens.spaceLg))
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(Dimens.space2xl))
                    Text(
                        text = stringResource(R.string.auth_lock_title),
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(Dimens.spaceSm))
                    Text(
                        text = stringResource(R.string.auth_lock_explanation),
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    val message = error
                    if (message != null) {
                        Spacer(Modifier.height(Dimens.spaceLg))
                        ErrorBanner(
                            message = message,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(Dimens.space2xl))
                    PrimaryButton(
                        text = stringResource(R.string.auth_lock_action),
                        onClick = { startAuth() },
                        enabled = !authenticating,
                        loading = authenticating,
                    )
                }
            }
        }
    }
}
