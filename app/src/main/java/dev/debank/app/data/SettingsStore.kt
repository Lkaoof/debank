package dev.debank.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsStore(
    context: Context,
    private val dataStore: DataStore<Preferences> = context.applicationContext.settingsDataStore,
) {
    val preferences: Flow<AppPreferences> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs ->
            SettingsSanitizer.decode(
                appLockEnabled = prefs.safeGet(Keys.APP_LOCK_ENABLED),
                autoLockDelaySec = prefs.safeGet(Keys.AUTO_LOCK_DELAY_SEC),
                themeMode = prefs.safeGet(Keys.THEME_MODE),
                hideBalances = prefs.safeGet(Keys.HIDE_BALANCES),
                animationsMode = prefs.safeGet(Keys.ANIMATIONS_MODE),
                defaultPeriodDays = prefs.safeGet(Keys.DEFAULT_PERIOD_DAYS),
                homeRecentLimit = prefs.safeGet(Keys.HOME_RECENT_LIMIT),
                homeSectionsOrder = prefs.safeGet(Keys.HOME_SECTIONS_ORDER),
                homeSectionsHidden = prefs.safeGet(Keys.HOME_SECTIONS_HIDDEN),
                tabsOrder = prefs.safeGet(Keys.TABS_ORDER),
                tabsHidden = prefs.safeGet(Keys.TABS_HIDDEN),
                quickActionsOrder = prefs.safeGet(Keys.QUICK_ACTIONS_ORDER),
                quickActionsHidden = prefs.safeGet(Keys.QUICK_ACTIONS_HIDDEN),
                accountOrder = prefs.safeGet(Keys.ACCOUNT_ORDER),
                accountsHidden = prefs.safeGet(Keys.ACCOUNTS_HIDDEN),
                accountsCollapsed = prefs.safeGet(Keys.ACCOUNTS_COLLAPSED),
                balancesHidden = prefs.safeGet(Keys.BALANCES_HIDDEN),
                homeFocusAccountKey = prefs.safeGet(Keys.HOME_FOCUS_ACCOUNT_KEY),
                homeAccountStyle = prefs.safeGet(Keys.HOME_ACCOUNT_STYLE),
                showCardArt = prefs.safeGet(Keys.SHOW_CARD_ART),
                showCardsOnHome = prefs.safeGet(Keys.SHOW_CARDS_ON_HOME),
                showOperationCategory = prefs.safeGet(Keys.SHOW_OPERATION_CATEGORY),
            )
        }

    val appLockEnabled: Flow<Boolean> = preferences.map { it.appLockEnabled }
    val autoLockDelaySec: Flow<Int> = preferences.map { it.autoLockDelaySec }
    val themeMode: Flow<ThemeMode> = preferences.map { it.themeMode }
    val hideBalances: Flow<Boolean> = preferences.map { it.hideBalances }
    val animationsMode: Flow<AnimationsMode> = preferences.map { it.animationsMode }
    val defaultPeriodDays: Flow<Int> = preferences.map { it.defaultPeriodDays }
    val homeRecentLimit: Flow<Int> = preferences.map { it.homeRecentLimit }
    val homeSectionsOrder: Flow<List<HomeSectionId>> = preferences.map { it.homeSectionsOrder }
    val homeSectionsHidden: Flow<Set<HomeSectionId>> = preferences.map { it.homeSectionsHidden }
    val tabsOrder: Flow<List<TabId>> = preferences.map { it.tabsOrder }
    val tabsHidden: Flow<Set<TabId>> = preferences.map { it.tabsHidden }
    val quickActionsOrder: Flow<List<QuickActionId>> = preferences.map { it.quickActionsOrder }
    val quickActionsHidden: Flow<Set<QuickActionId>> = preferences.map { it.quickActionsHidden }
    val accountOrder: Flow<List<String>> = preferences.map { it.accountOrder }
    val accountsHidden: Flow<Set<String>> = preferences.map { it.accountsHidden }
    val accountsCollapsed: Flow<Set<String>> = preferences.map { it.accountsCollapsed }
    val balancesHidden: Flow<Set<String>> = preferences.map { it.balancesHidden }
    val homeFocusAccountKey: Flow<String> = preferences.map { it.homeFocusAccountKey }
    val homeAccountStyle: Flow<HomeAccountStyle> = preferences.map { it.homeAccountStyle }
    val showCardArt: Flow<Boolean> = preferences.map { it.showCardArt }
    val showCardsOnHome: Flow<Boolean> = preferences.map { it.showCardsOnHome }
    val showOperationCategory: Flow<Boolean> = preferences.map { it.showOperationCategory }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.APP_LOCK_ENABLED] = enabled
        }
    }

    suspend fun setAutoLockDelaySec(sec: Int) {
        if (sec !in SettingsSanitizer.ALLOWED_AUTO_LOCK_DELAY_SEC) return
        dataStore.edit { prefs ->
            prefs[Keys.AUTO_LOCK_DELAY_SEC] = sec
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.wire
        }
    }

    suspend fun setHideBalances(hide: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.HIDE_BALANCES] = hide
        }
    }

    suspend fun setAnimationsMode(mode: AnimationsMode) {
        dataStore.edit { prefs ->
            prefs[Keys.ANIMATIONS_MODE] = mode.wire
        }
    }

    suspend fun setDefaultPeriodDays(days: Int) {
        if (days !in SettingsSanitizer.ALLOWED_DEFAULT_PERIOD_DAYS) return
        dataStore.edit { prefs ->
            prefs[Keys.DEFAULT_PERIOD_DAYS] = days
        }
    }

    suspend fun setHomeRecentLimit(limit: Int) {
        if (limit !in SettingsSanitizer.ALLOWED_HOME_RECENT_LIMITS) return
        dataStore.edit { prefs ->
            prefs[Keys.HOME_RECENT_LIMIT] = limit
        }
    }

    suspend fun setHomeSectionsOrder(order: List<HomeSectionId>) {
        val sanitized = SettingsSanitizer.sanitizeHomeSectionsOrder(order)
        dataStore.edit { prefs ->
            prefs[Keys.HOME_SECTIONS_ORDER] =
                SettingsSanitizer.encodeStringList(sanitized.map { it.wire })
        }
    }

    suspend fun setHomeSectionsHidden(hidden: Set<HomeSectionId>) {
        val sanitized = SettingsSanitizer.sanitizeHomeSectionsHidden(hidden)
        dataStore.edit { prefs ->
            prefs[Keys.HOME_SECTIONS_HIDDEN] =
                SettingsSanitizer.encodeStringList(sanitized.map { it.wire })
        }
    }

    suspend fun setTabsOrder(order: List<TabId>) {
        val sanitized = SettingsSanitizer.sanitizeTabsOrder(order)
        dataStore.edit { prefs ->
            prefs[Keys.TABS_ORDER] =
                SettingsSanitizer.encodeStringList(sanitized.map { it.wire })
        }
    }

    suspend fun setTabsHidden(hidden: Set<TabId>) {
        val sanitized = SettingsSanitizer.sanitizeTabsHidden(hidden)
        dataStore.edit { prefs ->
            prefs[Keys.TABS_HIDDEN] =
                SettingsSanitizer.encodeStringList(sanitized.map { it.wire })
            val quickHidden = SettingsSanitizer.sanitizeQuickActionsHidden(
                raw = prefs.safeGet(Keys.QUICK_ACTIONS_HIDDEN),
                tabsHidden = sanitized,
            )
            prefs[Keys.QUICK_ACTIONS_HIDDEN] =
                SettingsSanitizer.encodeStringList(quickHidden.map { it.wire })
        }
    }

    suspend fun setQuickActionsOrder(order: List<QuickActionId>) {
        val sanitized = SettingsSanitizer.sanitizeQuickActionsOrder(order)
        dataStore.edit { prefs ->
            prefs[Keys.QUICK_ACTIONS_ORDER] =
                SettingsSanitizer.encodeStringList(sanitized.map { it.wire })
        }
    }

    suspend fun setQuickActionsHidden(hidden: Set<QuickActionId>) {
        dataStore.edit { prefs ->
            val tabsHidden = SettingsSanitizer.sanitizeTabsHidden(
                prefs.safeGet(Keys.TABS_HIDDEN),
            )
            val sanitized = SettingsSanitizer.sanitizeQuickActionsHidden(hidden, tabsHidden)
            prefs[Keys.QUICK_ACTIONS_HIDDEN] =
                SettingsSanitizer.encodeStringList(sanitized.map { it.wire })
        }
    }

    suspend fun setAccountOrder(keys: List<String>) {
        val sanitized = SettingsSanitizer.sanitizeAccountOrder(keys)
        dataStore.edit { prefs ->
            prefs[Keys.ACCOUNT_ORDER] = SettingsSanitizer.encodeStringList(sanitized)
        }
    }

    suspend fun setAccountsHidden(keys: Set<String>) {
        val sanitized = SettingsSanitizer.sanitizeAccountsHidden(keys)
        dataStore.edit { prefs ->
            prefs[Keys.ACCOUNTS_HIDDEN] =
                SettingsSanitizer.encodeStringList(sanitized.sorted())
        }
    }

    suspend fun setAccountsCollapsed(keys: Set<String>) {
        val sanitized = SettingsSanitizer.sanitizeAccountsCollapsed(keys)
        dataStore.edit { prefs ->
            prefs[Keys.ACCOUNTS_COLLAPSED] =
                SettingsSanitizer.encodeStringList(sanitized.sorted())
        }
    }

    suspend fun setBalancesHidden(keys: Set<String>) {
        val sanitized = SettingsSanitizer.sanitizeBalancesHidden(keys)
        dataStore.edit { prefs ->
            prefs[Keys.BALANCES_HIDDEN] =
                SettingsSanitizer.encodeStringList(sanitized.sorted())
        }
    }

    suspend fun setHomeFocusAccountKey(key: String) {
        val sanitized = SettingsSanitizer.sanitizeHomeFocusAccountKey(key)
        dataStore.edit { prefs ->
            prefs[Keys.HOME_FOCUS_ACCOUNT_KEY] = sanitized
        }
    }

    suspend fun setHomeAccountStyle(style: HomeAccountStyle) {
        dataStore.edit { prefs ->
            prefs[Keys.HOME_ACCOUNT_STYLE] = style.wire
        }
    }

    suspend fun setShowCardArt(show: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.SHOW_CARD_ART] = show
        }
    }

    suspend fun setShowCardsOnHome(show: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.SHOW_CARDS_ON_HOME] = show
        }
    }

    suspend fun setShowOperationCategory(show: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.SHOW_OPERATION_CATEGORY] = show
        }
    }

    /**
     * Resets interface customization only to schema defaults. Security, theme,
     * privacy and motion preferences are intentionally preserved.
     */
    suspend fun resetInterfacePreferences() {
        val defaultHomeOrder = SettingsSanitizer.encodeStringList(
            SettingsSanitizer.DEFAULT_HOME_SECTIONS_ORDER.map { it.wire },
        )
        val defaultTabsOrder = SettingsSanitizer.encodeStringList(
            SettingsSanitizer.DEFAULT_TABS_ORDER.map { it.wire },
        )
        val defaultQuickOrder = SettingsSanitizer.encodeStringList(
            SettingsSanitizer.DEFAULT_QUICK_ACTIONS_ORDER.map { it.wire },
        )
        dataStore.edit { prefs ->
            prefs[Keys.DEFAULT_PERIOD_DAYS] = SettingsSanitizer.DEFAULT_DEFAULT_PERIOD_DAYS
            prefs[Keys.HOME_RECENT_LIMIT] = SettingsSanitizer.DEFAULT_HOME_RECENT_LIMIT
            prefs[Keys.HOME_SECTIONS_ORDER] = defaultHomeOrder
            prefs[Keys.HOME_SECTIONS_HIDDEN] = SettingsSanitizer.encodeStringList(emptyList())
            prefs[Keys.TABS_ORDER] = defaultTabsOrder
            prefs[Keys.TABS_HIDDEN] = SettingsSanitizer.encodeStringList(emptyList())
            prefs[Keys.QUICK_ACTIONS_ORDER] = defaultQuickOrder
            prefs[Keys.QUICK_ACTIONS_HIDDEN] = SettingsSanitizer.encodeStringList(emptyList())
            prefs[Keys.ACCOUNT_ORDER] = SettingsSanitizer.encodeStringList(emptyList())
            prefs[Keys.ACCOUNTS_HIDDEN] = SettingsSanitizer.encodeStringList(emptyList())
            prefs[Keys.ACCOUNTS_COLLAPSED] = SettingsSanitizer.encodeStringList(emptyList())
            prefs[Keys.BALANCES_HIDDEN] = SettingsSanitizer.encodeStringList(emptyList())
            prefs[Keys.HOME_FOCUS_ACCOUNT_KEY] = AccountOrderKey.FOCUS_TOTAL
            prefs[Keys.HOME_ACCOUNT_STYLE] = HomeAccountStyle.DETAILED.wire
            prefs[Keys.SHOW_CARD_ART] = true
            prefs[Keys.SHOW_CARDS_ON_HOME] = true
            prefs[Keys.SHOW_OPERATION_CATEGORY] = true
        }
    }

}

private fun <T> Preferences.safeGet(key: Preferences.Key<T>): T? =
    try {
        this[key]
    } catch (_: Exception) {
        null
    }

private object Keys {
    val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
    val AUTO_LOCK_DELAY_SEC = intPreferencesKey("auto_lock_delay_sec")
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val HIDE_BALANCES = booleanPreferencesKey("hide_balances")
    val ANIMATIONS_MODE = stringPreferencesKey("animations_mode")
    val DEFAULT_PERIOD_DAYS = intPreferencesKey("default_period_days")
    val HOME_RECENT_LIMIT = intPreferencesKey("home_recent_limit")
    val HOME_SECTIONS_ORDER = stringPreferencesKey("home_sections_order")
    val HOME_SECTIONS_HIDDEN = stringPreferencesKey("home_sections_hidden")
    val TABS_ORDER = stringPreferencesKey("tabs_order")
    val TABS_HIDDEN = stringPreferencesKey("tabs_hidden")
    val QUICK_ACTIONS_ORDER = stringPreferencesKey("quick_actions_order")
    val QUICK_ACTIONS_HIDDEN = stringPreferencesKey("quick_actions_hidden")
    val ACCOUNT_ORDER = stringPreferencesKey("account_order")
    val ACCOUNTS_HIDDEN = stringPreferencesKey("accounts_hidden")
    val ACCOUNTS_COLLAPSED = stringPreferencesKey("accounts_collapsed")
    val BALANCES_HIDDEN = stringPreferencesKey("balances_hidden")
    val HOME_FOCUS_ACCOUNT_KEY = stringPreferencesKey("home_focus_account_key")
    val HOME_ACCOUNT_STYLE = stringPreferencesKey("home_account_style")
    val SHOW_CARD_ART = booleanPreferencesKey("show_card_art")
    val SHOW_CARDS_ON_HOME = booleanPreferencesKey("show_cards_on_home")
    val SHOW_OPERATION_CATEGORY = booleanPreferencesKey("show_operation_category")
}
