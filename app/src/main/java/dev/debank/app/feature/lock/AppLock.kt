package dev.debank.app.feature.lock

import android.app.KeyguardManager
import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

private const val AUTH_FAILED_MESSAGE = "Не удалось подтвердить личность. Попробуйте ещё раз."
private const val AUTH_LOCKOUT_MESSAGE = "Слишком много попыток. Попробуйте позже."
private const val AUTH_UNAVAILABLE_MESSAGE = "Не удалось запустить подтверждение личности. Попробуйте ещё раз."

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

    val promptInfo = remember {
        BiometricPrompt.PromptInfo.Builder()
            .setTitle("Вход в debank")
            .setSubtitle("Подтвердите личность")
            .setAllowedAuthenticators(SUPPORTED_AUTHENTICATORS)
            .build()
    }

    val prompt = remember(activity) {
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
                    BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> AUTH_LOCKOUT_MESSAGE

                    else -> AUTH_FAILED_MESSAGE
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
            error = AUTH_UNAVAILABLE_MESSAGE
        }
    }

    LaunchedEffect(Unit) {
        startAuth()
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "debank",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(24.dp))
            Text(
                text = "Приложение заблокировано",
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Подтвердите личность, чтобы продолжить.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            val message = error
            if (message != null) {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = message,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = { startAuth() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Text("Разблокировать")
            }
        }
    }
}
