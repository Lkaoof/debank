package dev.debank.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.debank.app.R
import dev.debank.app.data.AnimationsMode
import dev.debank.app.data.ThemeMode
import dev.debank.app.ui.components.DangerButton
import dev.debank.app.ui.components.DangerConfirmDialog
import dev.debank.app.ui.components.DebankScreenFrame
import dev.debank.app.ui.components.DebankTopBar
import dev.debank.app.ui.components.DetailRow
import dev.debank.app.ui.components.OptionRow
import dev.debank.app.ui.components.RadioOptionRow
import dev.debank.app.ui.components.SecondaryButton
import dev.debank.app.ui.components.SwitchRow
import dev.debank.app.ui.theme.Dimens
import dev.debank.app.util.formatOperationTime
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    lockAvailable: Boolean,
    onLogout: () -> Unit,
    onOpenInterface: () -> Unit = {},
    onOpenLicenses: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showLogoutDialog by rememberSaveable { mutableStateOf(false) }
    var loggingOut by rememberSaveable { mutableStateOf(false) }
    var showClearCacheDialog by rememberSaveable { mutableStateOf(false) }
    var clearCacheRequested by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeMessage()
    }
    LaunchedEffect(state.clearingCache) {
        if (!state.clearingCache && clearCacheRequested) {
            clearCacheRequested = false
            showClearCacheDialog = false
        }
    }

    val mutating = state.busy || state.clearingCache || loggingOut

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
        topBar = {
            DebankTopBar(title = stringResource(R.string.settings_title))
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        DebankScreenFrame(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            maxContentWidth = Dimens.maxWidthTab,
            scrollable = true,
            verticalPadding = Dimens.spaceMd,
            verticalArrangement = Arrangement.spacedBy(Dimens.sectionSpacing),
        ) {
            SettingsSection(title = stringResource(R.string.settings_section_appearance)) {
                SettingsGroupLabel(text = stringResource(R.string.settings_theme))
                ThemeMode.entries.forEach { mode ->
                    RadioOptionRow(
                        selected = state.themeMode == mode,
                        onClick = { viewModel.setThemeMode(mode) },
                        enabled = !mutating,
                        title = themeLabel(mode),
                    )
                }
                SwitchRow(
                    title = stringResource(R.string.settings_hide_balances),
                    checked = state.hideBalances,
                    onCheckedChange = viewModel::setHideBalances,
                    supporting = stringResource(R.string.settings_hide_balances_supporting),
                    enabled = !mutating,
                )
                SettingsGroupLabel(
                    text = stringResource(R.string.settings_animations),
                    modifier = Modifier.padding(top = Dimens.spaceXs),
                )
                AnimationsMode.entries.forEach { mode ->
                    RadioOptionRow(
                        selected = state.animationsMode == mode,
                        onClick = { viewModel.setAnimationsMode(mode) },
                        enabled = !mutating,
                        title = animationsLabel(mode),
                    )
                }
            }

            SettingsSection(title = stringResource(R.string.settings_section_interface)) {
                OptionRow(
                    title = stringResource(R.string.settings_interface_row),
                    supporting = stringResource(R.string.settings_interface_summary),
                    onClick = onOpenInterface,
                    enabled = !mutating,
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_security)) {
                SwitchRow(
                    title = stringResource(R.string.settings_app_lock),
                    checked = state.appLockEnabled && lockAvailable,
                    onCheckedChange = viewModel::setAppLockEnabled,
                    supporting = if (lockAvailable) {
                        stringResource(R.string.settings_app_lock_supporting)
                    } else {
                        stringResource(R.string.settings_app_lock_unavailable)
                    },
                    supportingError = !lockAvailable,
                    enabled = lockAvailable && !mutating,
                )
                if (lockAvailable) {
                    Text(
                        text = stringResource(R.string.settings_app_lock_delay_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (lockAvailable && state.appLockEnabled) {
                    SettingsGroupLabel(
                        text = stringResource(R.string.settings_app_lock_delay_title),
                        modifier = Modifier.padding(top = Dimens.spaceXs),
                    )
                    AUTO_LOCK_DELAY_OPTIONS.forEach { (value, labelRes) ->
                        RadioOptionRow(
                            selected = state.autoLockDelaySec == value,
                            onClick = { viewModel.setAutoLockDelaySec(value) },
                            enabled = !mutating,
                            title = stringResource(labelRes),
                        )
                    }
                }
            }

            SettingsSection(title = stringResource(R.string.settings_section_data)) {
                Text(
                    text = stringResource(R.string.settings_data_explanation),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SecondaryButton(
                    text = stringResource(R.string.settings_clear_cache),
                    onClick = { showClearCacheDialog = true },
                    enabled = !mutating,
                    loading = state.clearingCache,
                    modifier = Modifier.padding(top = Dimens.spaceXs),
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_session)) {
                DetailRow(
                    label = stringResource(R.string.settings_session_status),
                    value = if (state.sessionActive) {
                        stringResource(R.string.settings_session_active)
                    } else {
                        stringResource(R.string.settings_session_inactive)
                    },
                )
                if (state.deviceId.isNotBlank()) {
                    DetailRow(
                        label = stringResource(R.string.settings_session_device),
                        value = state.deviceId,
                    )
                }
                state.tokenMintedAt?.let { mintedAt ->
                    DetailRow(
                        label = stringResource(R.string.settings_session_token),
                        value = formatOperationTime(mintedAt),
                    )
                }
                DangerButton(
                    text = stringResource(R.string.settings_logout),
                    onClick = { showLogoutDialog = true },
                    enabled = !mutating,
                    modifier = Modifier.padding(top = Dimens.spaceXs),
                )
                Text(
                    text = stringResource(R.string.settings_logout_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SettingsSection(title = stringResource(R.string.settings_section_about)) {
                DetailRow(
                    label = stringResource(R.string.settings_about_app),
                    value = stringResource(R.string.settings_about_app_name),
                )
                DetailRow(
                    label = stringResource(R.string.settings_about_version),
                    value = state.versionName,
                )
                Text(
                    text = stringResource(R.string.settings_about_disclaimer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.settings_about_certificates),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OptionRow(
                    title = stringResource(R.string.settings_about_licenses),
                    supporting = stringResource(R.string.settings_about_licenses_supporting),
                    onClick = onOpenLicenses,
                    enabled = !mutating,
                )
            }
        }
    }

    if (showClearCacheDialog) {
        val clearBusy = state.clearingCache || clearCacheRequested
        DangerConfirmDialog(
            title = stringResource(R.string.settings_clear_cache_dialog_title),
            text = stringResource(R.string.settings_clear_cache_dialog_text),
            confirmLabel = stringResource(R.string.settings_clear_cache_confirm),
            onConfirm = {
                if (!clearCacheRequested && !state.clearingCache) {
                    clearCacheRequested = true
                    viewModel.clearCache()
                }
            },
            onDismiss = {
                if (!clearBusy) showClearCacheDialog = false
            },
            busy = clearBusy,
        )
    }

    if (showLogoutDialog) {
        DangerConfirmDialog(
            title = stringResource(R.string.settings_logout_dialog_title),
            text = stringResource(R.string.settings_logout_dialog_text),
            confirmLabel = stringResource(R.string.settings_logout),
            onConfirm = {
                if (!loggingOut) {
                    loggingOut = true
                    onLogout()
                }
            },
            onDismiss = {
                if (!loggingOut) showLogoutDialog = false
            },
            busy = loggingOut,
        )
    }
}

private val AUTO_LOCK_DELAY_OPTIONS: List<Pair<Int, Int>> = listOf(
    0 to R.string.settings_delay_immediate,
    30 to R.string.settings_delay_30s,
    60 to R.string.settings_delay_60s,
    300 to R.string.settings_delay_300s,
)

@Composable
private fun themeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system)
    ThemeMode.LIGHT -> stringResource(R.string.settings_theme_light)
    ThemeMode.DARK -> stringResource(R.string.settings_theme_dark)
}

@Composable
private fun animationsLabel(mode: AnimationsMode): String = when (mode) {
    AnimationsMode.SYSTEM -> stringResource(R.string.settings_animations_system)
    AnimationsMode.REDUCED -> stringResource(R.string.settings_animations_reduced)
}
