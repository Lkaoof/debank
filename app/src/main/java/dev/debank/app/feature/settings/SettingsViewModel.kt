package dev.debank.app.feature.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.debank.app.AppContainer
import dev.debank.app.R
import dev.debank.app.data.AccountOrderKey
import dev.debank.app.data.AccountWithCards
import dev.debank.app.data.AnimationsMode
import dev.debank.app.data.HomeAccountStyle
import dev.debank.app.data.HomeSectionId
import dev.debank.app.data.QuickActionId
import dev.debank.app.data.SettingsSanitizer
import dev.debank.app.data.TabId
import dev.debank.app.data.ThemeMode
import dev.debank.app.feature.home.accountTypeLabel
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class AccountOrderItem(
    val key: String,
    val title: String,
    val subtitle: String,
    val accountType: String = "",
)

@Immutable
data class SettingsUiState(
    val appLockEnabled: Boolean = true,
    val autoLockDelaySec: Int = 60,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val hideBalances: Boolean = false,
    val animationsMode: AnimationsMode = AnimationsMode.SYSTEM,
    val defaultPeriodDays: Int = 30,
    val homeRecentLimit: Int = 3,
    val homeSectionsOrder: List<HomeSectionId> = HomeSectionId.defaultOrder,
    val homeSectionsHidden: Set<HomeSectionId> = emptySet(),
    val tabsOrder: List<TabId> = TabId.defaultOrder,
    val tabsHidden: Set<TabId> = emptySet(),
    val quickActionsOrder: List<QuickActionId> = QuickActionId.defaultOrder,
    val quickActionsHidden: Set<QuickActionId> = emptySet(),
    val accountOrder: List<String> = emptyList(),
    val accountsHidden: Set<String> = emptySet(),
    val homeFocusAccountKey: String = AccountOrderKey.FOCUS_TOTAL,
    val homeAccountStyle: HomeAccountStyle = HomeAccountStyle.DETAILED,
    val showCardArt: Boolean = true,
    val showCardsOnHome: Boolean = true,
    val showOperationCategory: Boolean = true,
    val accounts: List<AccountOrderItem> = emptyList(),
    val sessionActive: Boolean = false,
    val deviceId: String = "",
    val tokenMintedAt: Long? = null,
    val versionName: String = "0.1.0",
    val busy: Boolean = false,
    val clearingCache: Boolean = false,
    val message: String? = null,
)

/** Moves [item] by [delta] positions, returning the original list when the move is not possible. */
internal fun <T> moveItem(list: List<T>, item: T, delta: Int): List<T> {
    val from = list.indexOf(item)
    if (from < 0) return list
    val to = from + delta
    if (to !in list.indices) return list
    return list.toMutableList().also {
        val moved = it.removeAt(from)
        it.add(to, moved)
    }
}

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    /** Account entries in server order; keys are opaque hashes, never raw account IDs. */
    private var accountEntries: List<AccountOrderItem> = emptyList()

    init {
        viewModelScope.launch {
            try {
                container.settingsStore.preferences.collect { prefs ->
                    _state.update { current ->
                        current.copy(
                            appLockEnabled = prefs.appLockEnabled,
                            autoLockDelaySec = prefs.autoLockDelaySec,
                            themeMode = prefs.themeMode,
                            hideBalances = prefs.hideBalances,
                            animationsMode = prefs.animationsMode,
                            defaultPeriodDays = prefs.defaultPeriodDays,
                            homeRecentLimit = prefs.homeRecentLimit,
                            homeSectionsOrder = prefs.homeSectionsOrder,
                            homeSectionsHidden = prefs.homeSectionsHidden,
                            tabsOrder = prefs.tabsOrder,
                            tabsHidden = prefs.tabsHidden,
                            quickActionsOrder = prefs.quickActionsOrder,
                            quickActionsHidden = prefs.quickActionsHidden,
                            accountOrder = prefs.accountOrder,
                            accountsHidden = prefs.accountsHidden,
                            homeFocusAccountKey = prefs.homeFocusAccountKey,
                            homeAccountStyle = prefs.homeAccountStyle,
                            showCardArt = prefs.showCardArt,
                            showCardsOnHome = prefs.showCardsOnHome,
                            showOperationCategory = prefs.showOperationCategory,
                            accounts = orderAccountEntries(accountEntries, prefs.accountOrder),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(message = stringRes(R.string.settings_error_load)) }
            }
        }
        viewModelScope.launch {
            try {
                container.accountsRepository.observeAccountsWithCards().collect { accounts ->
                    val fallbackTitle = stringRes(R.string.settings_account_fallback)
                    val entries = mapAccountEntries(accounts, fallbackTitle)
                    accountEntries = entries
                    _state.update { current ->
                        current.copy(
                            accounts = orderAccountEntries(entries, current.accountOrder),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Cached accounts are optional on the settings screen; keep anything shown.
            }
        }
        refreshSessionInfo()
        viewModelScope.launch {
            val resolved = try {
                withContext(Dispatchers.IO) {
                    packageVersionName(container.appContext)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "0.1.0"
            }
            _state.update { it.copy(versionName = resolved) }
        }
    }

    @Suppress("DEPRECATION")
    private fun packageVersionName(context: android.content.Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.1.0"
    } catch (_: Exception) {
        "0.1.0"
    }

    private fun stringRes(id: Int): String = container.appContext.getString(id)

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

    fun setAppLockEnabled(enabled: Boolean) = writeSetting(
        optimistic = { it.copy(appLockEnabled = enabled) },
        block = { container.settingsStore.setAppLockEnabled(enabled) },
    )

    fun setAutoLockDelaySec(sec: Int) {
        if (sec !in SettingsSanitizer.ALLOWED_AUTO_LOCK_DELAY_SEC) return
        writeSetting(
            optimistic = { it.copy(autoLockDelaySec = sec) },
            block = { container.settingsStore.setAutoLockDelaySec(sec) },
        )
    }

    fun setThemeMode(mode: ThemeMode) = writeSetting(
        optimistic = { it.copy(themeMode = mode) },
        block = { container.settingsStore.setThemeMode(mode) },
    )

    fun setHideBalances(hide: Boolean) = writeSetting(
        optimistic = { it.copy(hideBalances = hide) },
        block = { container.settingsStore.setHideBalances(hide) },
    )

    fun setAnimationsMode(mode: AnimationsMode) = writeSetting(
        optimistic = { it.copy(animationsMode = mode) },
        block = { container.settingsStore.setAnimationsMode(mode) },
    )

    fun setDefaultPeriodDays(days: Int) {
        if (days !in SettingsSanitizer.ALLOWED_DEFAULT_PERIOD_DAYS) return
        writeSetting(
            optimistic = { it.copy(defaultPeriodDays = days) },
            block = { container.settingsStore.setDefaultPeriodDays(days) },
        )
    }

    fun setHomeRecentLimit(limit: Int) {
        if (limit !in SettingsSanitizer.ALLOWED_HOME_RECENT_LIMITS) return
        writeSetting(
            optimistic = { it.copy(homeRecentLimit = limit) },
            block = { container.settingsStore.setHomeRecentLimit(limit) },
        )
    }

    fun setHomeSectionsOrder(order: List<HomeSectionId>) {
        val sanitized = SettingsSanitizer.sanitizeHomeSectionsOrder(order)
        writeSetting(
            optimistic = { it.copy(homeSectionsOrder = sanitized) },
            block = { container.settingsStore.setHomeSectionsOrder(order) },
        )
    }

    fun setHomeSectionsHidden(hidden: Set<HomeSectionId>) {
        val sanitized = SettingsSanitizer.sanitizeHomeSectionsHidden(hidden)
        writeSetting(
            optimistic = { it.copy(homeSectionsHidden = sanitized) },
            block = { container.settingsStore.setHomeSectionsHidden(hidden) },
        )
    }

    fun setTabsOrder(order: List<TabId>) {
        val sanitized = SettingsSanitizer.sanitizeTabsOrder(order)
        writeSetting(
            optimistic = { it.copy(tabsOrder = sanitized) },
            block = { container.settingsStore.setTabsOrder(order) },
        )
    }

    fun setTabsHidden(hidden: Set<TabId>) {
        val sanitized = SettingsSanitizer.sanitizeTabsHidden(hidden)
        writeSetting(
            optimistic = { current ->
                current.copy(
                    tabsHidden = sanitized,
                    quickActionsHidden = SettingsSanitizer.enforceQuickActionsInvariant(
                        current.quickActionsHidden,
                        sanitized,
                    ),
                )
            },
            block = { container.settingsStore.setTabsHidden(hidden) },
        )
    }

    fun setQuickActionsOrder(order: List<QuickActionId>) {
        val sanitized = SettingsSanitizer.sanitizeQuickActionsOrder(order)
        writeSetting(
            optimistic = { it.copy(quickActionsOrder = sanitized) },
            block = { container.settingsStore.setQuickActionsOrder(order) },
        )
    }

    fun setQuickActionsHidden(hidden: Set<QuickActionId>) {
        val currentTabsHidden = _state.value.tabsHidden
        if (TabId.PAYMENTS in currentTabsHidden &&
            QuickActionId.TRANSFER in hidden &&
            QuickActionId.QR in hidden
        ) {
            _state.update { it.copy(message = stringRes(R.string.settings_quick_actions_invariant)) }
            return
        }
        val sanitized = SettingsSanitizer.sanitizeQuickActionsHidden(hidden, currentTabsHidden)
        writeSetting(
            optimistic = { it.copy(quickActionsHidden = sanitized) },
            block = { container.settingsStore.setQuickActionsHidden(hidden) },
        )
    }

    fun setAccountOrder(keys: List<String>) {
        val sanitized = SettingsSanitizer.sanitizeAccountOrder(keys)
        writeSetting(
            optimistic = { current ->
                current.copy(
                    accountOrder = sanitized,
                    accounts = orderAccountEntries(accountEntries, sanitized),
                )
            },
            block = { container.settingsStore.setAccountOrder(sanitized) },
        )
    }

    fun setAccountsHidden(keys: Set<String>) {
        val sanitized = SettingsSanitizer.sanitizeAccountsHidden(keys)
        val currentFocus = _state.value.homeFocusAccountKey
        val nextFocus = if (currentFocus in sanitized) {
            AccountOrderKey.FOCUS_TOTAL
        } else {
            currentFocus
        }
        writeSetting(
            optimistic = { current ->
                current.copy(
                    accountsHidden = sanitized,
                    homeFocusAccountKey = nextFocus,
                )
            },
            block = {
                container.settingsStore.setAccountsHidden(sanitized)
                if (nextFocus != currentFocus) {
                    container.settingsStore.setHomeFocusAccountKey(nextFocus)
                }
            },
        )
    }

    fun setHomeFocusAccountKey(key: String) {
        val sanitized = SettingsSanitizer.sanitizeHomeFocusAccountKey(key)
        if (sanitized != AccountOrderKey.FOCUS_TOTAL &&
            sanitized in _state.value.accountsHidden
        ) {
            return
        }
        writeSetting(
            optimistic = { it.copy(homeFocusAccountKey = sanitized) },
            block = { container.settingsStore.setHomeFocusAccountKey(sanitized) },
        )
    }

    fun setHomeAccountStyle(style: HomeAccountStyle) = writeSetting(
        optimistic = { it.copy(homeAccountStyle = style) },
        block = { container.settingsStore.setHomeAccountStyle(style) },
    )

    fun setShowCardArt(show: Boolean) = writeSetting(
        optimistic = { it.copy(showCardArt = show) },
        block = { container.settingsStore.setShowCardArt(show) },
    )

    fun setShowCardsOnHome(show: Boolean) = writeSetting(
        optimistic = { it.copy(showCardsOnHome = show) },
        block = { container.settingsStore.setShowCardsOnHome(show) },
    )

    fun setShowOperationCategory(show: Boolean) = writeSetting(
        optimistic = { it.copy(showOperationCategory = show) },
        block = { container.settingsStore.setShowOperationCategory(show) },
    )

    fun resetInterface() {
        val defaults = SettingsSanitizer.decode()
        writeSetting(
            successMessage = stringRes(R.string.settings_reset_interface_done),
            optimistic = { current ->
                current.copy(
                    defaultPeriodDays = defaults.defaultPeriodDays,
                    homeRecentLimit = defaults.homeRecentLimit,
                    homeSectionsOrder = defaults.homeSectionsOrder,
                    homeSectionsHidden = defaults.homeSectionsHidden,
                    tabsOrder = defaults.tabsOrder,
                    tabsHidden = defaults.tabsHidden,
                    quickActionsOrder = defaults.quickActionsOrder,
                    quickActionsHidden = defaults.quickActionsHidden,
                    accountOrder = defaults.accountOrder,
                    accountsHidden = defaults.accountsHidden,
                    homeFocusAccountKey = defaults.homeFocusAccountKey,
                    homeAccountStyle = defaults.homeAccountStyle,
                    showCardArt = defaults.showCardArt,
                    showCardsOnHome = defaults.showCardsOnHome,
                    showOperationCategory = defaults.showOperationCategory,
                    accounts = orderAccountEntries(accountEntries, defaults.accountOrder),
                )
            },
            block = { container.settingsStore.resetInterfacePreferences() },
        )
    }

    fun moveTab(id: TabId, delta: Int) {
        val current = _state.value.tabsOrder
        val moved = moveItem(current, id, delta)
        if (moved != current) setTabsOrder(moved)
    }

    fun moveHomeSection(id: HomeSectionId, delta: Int) {
        val current = _state.value.homeSectionsOrder
        val moved = moveItem(current, id, delta)
        if (moved != current) setHomeSectionsOrder(moved)
    }

    fun moveQuickAction(id: QuickActionId, delta: Int) {
        val current = _state.value.quickActionsOrder
        val moved = moveItem(current, id, delta)
        if (moved != current) setQuickActionsOrder(moved)
    }

    fun moveAccount(key: String, delta: Int) {
        val visibleKeys = _state.value.accounts.map { it.key }
        val movedVisible = moveItem(visibleKeys, key, delta)
        if (movedVisible == visibleKeys) return
        // Keep stored keys for accounts that are not in the current list so their
        // order survives; they stay appended until the account is loaded again.
        val extras = _state.value.accountOrder.filter { it !in movedVisible }
        setAccountOrder(movedVisible + extras)
    }

    fun clearCache() {
        if (_state.value.clearingCache) return
        _state.update { it.copy(clearingCache = true, message = null) }
        viewModelScope.launch {
            var ok = false
            try {
                container.accountsRepository.clearCache()
                container.operationsRepository.clearCache()
                container.pdfFileCache.clear()
                container.receiptStore.clear()
                ok = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ok = false
            }
            _state.update {
                it.copy(
                    clearingCache = false,
                    message = stringRes(
                        if (ok) R.string.settings_clear_cache_done
                        else R.string.settings_clear_cache_failed,
                    ),
                )
            }
        }
    }

    fun consumeMessage() {
        _state.update { if (it.message == null) it else it.copy(message = null) }
    }

    fun clearError() {
        consumeMessage()
    }

    private fun writeSetting(
        successMessage: String? = null,
        optimistic: (SettingsUiState) -> SettingsUiState = { it },
        block: suspend () -> Unit,
    ) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            var ok = false
            try {
                block()
                ok = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ok = false
            }
            _state.update { current ->
                if (ok) {
                    optimistic(current).copy(busy = false, message = successMessage)
                } else {
                    current.copy(busy = false, message = stringRes(R.string.settings_error_save))
                }
            }
        }
    }

    private companion object {
        fun mapAccountEntries(
            accounts: List<AccountWithCards>,
            fallbackTitle: String,
        ): List<AccountOrderItem> {
            val seen = HashSet<String>()
            return accounts.mapNotNull { item ->
                val account = item.account
                val key = AccountOrderKey.of(account.id)
                if (!seen.add(key)) return@mapNotNull null
                val currency = account.currency.trim().uppercase(Locale.ROOT)
                val maskedCard = item.cards.firstOrNull()
                    ?.maskedNumber
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                val subtitle = buildList {
                    add(accountTypeLabel(account.accountType))
                    if (currency.isNotEmpty()) add(currency)
                    if (maskedCard != null) add(maskedCard)
                }.joinToString(" · ")
                AccountOrderItem(
                    key = key,
                    title = account.name.ifBlank { fallbackTitle },
                    subtitle = subtitle,
                    accountType = account.accountType,
                )
            }
        }

        fun orderAccountEntries(
            entries: List<AccountOrderItem>,
            order: List<String>,
        ): List<AccountOrderItem> {
            if (entries.isEmpty()) return emptyList()
            val byKey = entries.associateBy { it.key }
            val result = ArrayList<AccountOrderItem>(entries.size)
            val used = HashSet<String>()
            for (key in order) {
                val entry = byKey[key] ?: continue
                if (used.add(key)) result.add(entry)
            }
            for (entry in entries) {
                if (used.add(entry.key)) result.add(entry)
            }
            return result
        }
    }
}
