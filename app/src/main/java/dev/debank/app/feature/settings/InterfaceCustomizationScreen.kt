package dev.debank.app.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.debank.app.R
import dev.debank.app.data.AccountOrderKey
import dev.debank.app.data.HomeAccountStyle
import dev.debank.app.data.HomeSectionId
import dev.debank.app.data.QuickActionId
import dev.debank.app.data.SettingsSanitizer
import dev.debank.app.data.TabId
import dev.debank.app.feature.home.accountIconRes
import dev.debank.app.ui.components.DebankScreenFrame
import dev.debank.app.ui.components.DebankTopBar
import dev.debank.app.ui.components.RadioOptionRow
import dev.debank.app.ui.components.SwitchRow
import dev.debank.app.ui.components.TextAction
import dev.debank.app.ui.theme.Dimens
import dev.debank.app.ui.theme.Motion
import dev.debank.app.ui.theme.motionTween

@Composable
fun InterfaceCustomizationScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showResetDialog by rememberSaveable { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeMessage()
    }

    val mutating = state.busy || state.clearingCache
    val paymentsHidden = TabId.PAYMENTS in state.tabsHidden
    val visibleQuickCount = QuickActionId.entries.count { it !in state.quickActionsHidden }
    val hiddenAccountCount = state.accounts.count { it.key in state.accountsHidden }
    val effectiveFocusKey = state.homeFocusAccountKey.takeIf { key ->
        key == AccountOrderKey.FOCUS_TOTAL ||
            state.accounts.any { it.key == key && key !in state.accountsHidden }
    } ?: AccountOrderKey.FOCUS_TOTAL

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
        ),
        topBar = {
            DebankTopBar(
                title = stringResource(R.string.settings_interface_title),
                onBack = onBack,
            )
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
            SettingsSection(title = stringResource(R.string.settings_custom_tabs_section)) {
                state.tabsOrder.forEachIndexed { index, tab ->
                    key(tab) {
                        val label = tabLabel(tab)
                        val mandatory = tab in SettingsSanitizer.MANDATORY_TABS
                        val hideable = tab in SettingsSanitizer.HIDEABLE_TABS
                        val visible = tab !in state.tabsHidden
                        ReorderableRow(
                            title = label,
                            supporting = if (mandatory) {
                                stringResource(R.string.settings_custom_mandatory)
                            } else {
                                null
                            },
                            showSwitch = hideable,
                            switchChecked = visible,
                            switchEnabled = !mutating && hideable,
                            switchContentDescription = stringResource(
                                R.string.settings_custom_visibility_cd,
                                label,
                            ),
                            onSwitchChange = { checked ->
                                if (hideable) {
                                    viewModel.setTabsHidden(
                                        if (checked) state.tabsHidden - tab
                                        else state.tabsHidden + tab,
                                    )
                                }
                            },
                            upEnabled = !mutating && index > 0,
                            downEnabled = !mutating && index < state.tabsOrder.lastIndex,
                            onMoveUp = { viewModel.moveTab(tab, -1) },
                            onMoveDown = { viewModel.moveTab(tab, 1) },
                        )
                    }
                }
            }

            SettingsSection(title = stringResource(R.string.settings_custom_home_section)) {
                Text(
                    text = stringResource(R.string.settings_custom_home_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.homeSectionsOrder.forEachIndexed { index, section ->
                    key(section) {
                        val label = homeSectionLabel(section)
                        val visible = section !in state.homeSectionsHidden
                        ReorderableRow(
                            title = label,
                            showSwitch = true,
                            switchChecked = visible,
                            switchEnabled = !mutating,
                            switchContentDescription = stringResource(
                                R.string.settings_custom_visibility_cd,
                                label,
                            ),
                            onSwitchChange = { checked ->
                                viewModel.setHomeSectionsHidden(
                                    if (checked) state.homeSectionsHidden - section
                                    else state.homeSectionsHidden + section,
                                )
                            },
                            upEnabled = !mutating && index > 0,
                            downEnabled = !mutating && index < state.homeSectionsOrder.lastIndex,
                            onMoveUp = { viewModel.moveHomeSection(section, -1) },
                            onMoveDown = { viewModel.moveHomeSection(section, 1) },
                        )
                    }
                }
            }

            SettingsSection(title = stringResource(R.string.settings_custom_focus_section)) {
                Text(
                    text = stringResource(R.string.settings_custom_focus_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SettingsGroupLabel(text = stringResource(R.string.settings_custom_focus_title))
                RadioOptionRow(
                    selected = effectiveFocusKey == AccountOrderKey.FOCUS_TOTAL,
                    onClick = { viewModel.setHomeFocusAccountKey(AccountOrderKey.FOCUS_TOTAL) },
                    enabled = !mutating,
                    title = stringResource(R.string.settings_custom_focus_total),
                    supporting = stringResource(R.string.settings_custom_focus_total_supporting),
                )
                state.accounts.forEach { account ->
                    key(account.key) {
                        val hidden = account.key in state.accountsHidden
                        RadioOptionRow(
                            selected = effectiveFocusKey == account.key,
                            onClick = { viewModel.setHomeFocusAccountKey(account.key) },
                            enabled = !mutating && !hidden,
                            title = account.title,
                            supporting = if (hidden) {
                                stringResource(R.string.settings_custom_focus_account_hidden)
                            } else {
                                account.subtitle
                            },
                        )
                    }
                }
            }

            SettingsSection(title = stringResource(R.string.settings_custom_display_section)) {
                SettingsGroupLabel(text = stringResource(R.string.settings_custom_account_style))
                HomeAccountStyle.entries.forEach { style ->
                    RadioOptionRow(
                        selected = state.homeAccountStyle == style,
                        onClick = { viewModel.setHomeAccountStyle(style) },
                        enabled = !mutating,
                        title = accountStyleLabel(style),
                        supporting = accountStyleSupporting(style),
                    )
                }
                SwitchRow(
                    title = stringResource(R.string.settings_custom_show_cards),
                    checked = state.showCardsOnHome,
                    onCheckedChange = viewModel::setShowCardsOnHome,
                    supporting = stringResource(R.string.settings_custom_show_cards_supporting),
                    enabled = !mutating,
                )
                SwitchRow(
                    title = stringResource(R.string.settings_custom_card_art),
                    checked = state.showCardArt,
                    onCheckedChange = viewModel::setShowCardArt,
                    supporting = stringResource(R.string.settings_custom_card_art_supporting),
                    enabled = !mutating && state.showCardsOnHome,
                )
                SwitchRow(
                    title = stringResource(R.string.settings_custom_operation_category),
                    checked = state.showOperationCategory,
                    onCheckedChange = viewModel::setShowOperationCategory,
                    supporting = stringResource(R.string.settings_custom_operation_category_supporting),
                    enabled = !mutating,
                )
            }

            SettingsSection(title = stringResource(R.string.settings_custom_quick_actions)) {
                state.quickActionsOrder.forEachIndexed { index, action ->
                    key(action) {
                        val label = quickActionLabel(action)
                        val visible = action !in state.quickActionsHidden
                        val lastVisibleLocked = paymentsHidden && visible && visibleQuickCount <= 1
                        val supporting = if (action == QuickActionId.TRANSFER) {
                            stringResource(R.string.settings_quick_transfer_supporting)
                        } else {
                            stringResource(R.string.settings_quick_qr_supporting)
                        }
                        ReorderableRow(
                            title = label,
                            supporting = supporting,
                            showSwitch = true,
                            switchChecked = visible,
                            switchEnabled = !mutating && !lastVisibleLocked,
                            switchContentDescription = stringResource(
                                R.string.settings_custom_visibility_cd,
                                label,
                            ),
                            onSwitchChange = { checked ->
                                viewModel.setQuickActionsHidden(
                                    if (checked) state.quickActionsHidden - action
                                    else state.quickActionsHidden + action,
                                )
                            },
                            upEnabled = !mutating && index > 0,
                            downEnabled = !mutating && index < state.quickActionsOrder.lastIndex,
                            onMoveUp = { viewModel.moveQuickAction(action, -1) },
                            onMoveDown = { viewModel.moveQuickAction(action, 1) },
                        )
                    }
                }
                AnimatedVisibility(
                    visible = paymentsHidden && visibleQuickCount <= 1,
                    enter = fadeIn(animationSpec = motionTween<Float>(Motion.Short)),
                    exit = fadeOut(animationSpec = motionTween<Float>(Motion.Fast)),
                ) {
                    Text(
                        text = stringResource(R.string.settings_quick_actions_invariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            SettingsSection(title = stringResource(R.string.settings_custom_parameters)) {
                SettingsGroupLabel(text = stringResource(R.string.settings_custom_recent_limit))
                listOf(3, 5, 10, 20).forEach { value ->
                    RadioOptionRow(
                        selected = state.homeRecentLimit == value,
                        onClick = { viewModel.setHomeRecentLimit(value) },
                        enabled = !mutating,
                        title = recentLimitLabel(value),
                    )
                }
                SettingsGroupLabel(
                    text = stringResource(R.string.settings_custom_default_period),
                    modifier = Modifier.padding(top = Dimens.spaceXs),
                )
                listOf(7, 30, 90).forEach { value ->
                    RadioOptionRow(
                        selected = state.defaultPeriodDays == value,
                        onClick = { viewModel.setDefaultPeriodDays(value) },
                        enabled = !mutating,
                        title = periodLabel(value),
                    )
                }
            }

            SettingsSection(title = stringResource(R.string.settings_custom_accounts)) {
                if (state.accounts.isEmpty()) {
                    Text(
                        text = stringResource(R.string.settings_custom_accounts_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    if (hiddenAccountCount > 0) {
                        Text(
                            text = stringResource(
                                R.string.settings_custom_accounts_hidden_count,
                                hiddenAccountCount,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    state.accounts.forEachIndexed { index, account ->
                        key(account.key) {
                            val visible = account.key !in state.accountsHidden
                            ReorderableRow(
                                title = account.title,
                                supporting = account.subtitle,
                                leadingIconRes = accountIconRes(account.accountType),
                                showSwitch = true,
                                switchChecked = visible,
                                switchEnabled = !mutating,
                                switchContentDescription = stringResource(
                                    R.string.settings_custom_visibility_cd,
                                    account.title,
                                ),
                                onSwitchChange = { checked ->
                                    viewModel.setAccountsHidden(
                                        if (checked) {
                                            state.accountsHidden - account.key
                                        } else {
                                            state.accountsHidden + account.key
                                        },
                                    )
                                },
                                upEnabled = !mutating && index > 0,
                                downEnabled = !mutating && index < state.accounts.lastIndex,
                                onMoveUp = { viewModel.moveAccount(account.key, -1) },
                                onMoveDown = { viewModel.moveAccount(account.key, 1) },
                            )
                        }
                    }
                }
                Text(
                    text = stringResource(R.string.settings_custom_accounts_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            TextAction(
                text = stringResource(R.string.settings_custom_reset),
                onClick = { showResetDialog = true },
                enabled = !mutating,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { if (!state.busy) showResetDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.settings_custom_reset_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.settings_custom_reset_dialog_text),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetDialog = false
                        viewModel.resetInterface()
                    },
                    enabled = !state.busy,
                    modifier = Modifier.heightIn(min = Dimens.buttonMinHeight),
                ) {
                    Text(
                        text = stringResource(R.string.settings_custom_reset_confirm),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showResetDialog = false },
                    enabled = !state.busy,
                    modifier = Modifier.heightIn(min = Dimens.buttonMinHeight),
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        )
    }
}

@Composable
private fun tabLabel(id: TabId): String = when (id) {
    TabId.HOME -> stringResource(R.string.settings_tab_home)
    TabId.HISTORY -> stringResource(R.string.settings_tab_history)
    TabId.PAYMENTS -> stringResource(R.string.settings_tab_payments)
    TabId.SETTINGS -> stringResource(R.string.settings_tab_settings)
}

@Composable
private fun homeSectionLabel(id: HomeSectionId): String = when (id) {
    HomeSectionId.BALANCE -> stringResource(R.string.settings_home_section_balance)
    HomeSectionId.ACTIONS -> stringResource(R.string.settings_home_section_actions)
    HomeSectionId.ACCOUNTS -> stringResource(R.string.settings_home_section_accounts)
    HomeSectionId.RECENT -> stringResource(R.string.settings_home_section_recent)
    HomeSectionId.UPDATED -> stringResource(R.string.settings_home_section_updated)
}

@Composable
private fun quickActionLabel(id: QuickActionId): String = when (id) {
    QuickActionId.TRANSFER -> stringResource(R.string.settings_quick_transfer)
    QuickActionId.QR -> stringResource(R.string.settings_quick_qr)
}

@Composable
private fun recentLimitLabel(value: Int): String = when (value) {
    3 -> stringResource(R.string.settings_custom_recent_3)
    5 -> stringResource(R.string.settings_custom_recent_5)
    20 -> stringResource(R.string.settings_custom_recent_20)
    else -> stringResource(R.string.settings_custom_recent_10)
}

@Composable
private fun accountStyleLabel(style: HomeAccountStyle): String = when (style) {
    HomeAccountStyle.DETAILED -> stringResource(R.string.settings_custom_account_style_detailed)
    HomeAccountStyle.COMPACT -> stringResource(R.string.settings_custom_account_style_compact)
}

@Composable
private fun accountStyleSupporting(style: HomeAccountStyle): String = when (style) {
    HomeAccountStyle.DETAILED ->
        stringResource(R.string.settings_custom_account_style_detailed_supporting)
    HomeAccountStyle.COMPACT ->
        stringResource(R.string.settings_custom_account_style_compact_supporting)
}

@Composable
private fun periodLabel(value: Int): String = when (value) {
    7 -> stringResource(R.string.settings_custom_period_7)
    30 -> stringResource(R.string.settings_custom_period_30)
    else -> stringResource(R.string.settings_custom_period_90)
}
