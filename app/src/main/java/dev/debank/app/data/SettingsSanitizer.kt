package dev.debank.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * Pure defensive validation for preferences: malformed values never throw and
 * always fall back to safe defaults or sanitized lists. Unknown IDs and
 * duplicates are dropped, missing order entries are appended in default order,
 * mandatory tabs can never be hidden and the quick-action invariant is enforced.
 */
object SettingsSanitizer {
    const val DEFAULT_AUTO_LOCK_DELAY_SEC = 60
    const val DEFAULT_DEFAULT_PERIOD_DAYS = 30
    const val DEFAULT_HOME_RECENT_LIMIT = 3

    val ALLOWED_AUTO_LOCK_DELAY_SEC = setOf(0, 30, 60, 300)
    val ALLOWED_DEFAULT_PERIOD_DAYS = setOf(7, 30, 90)
    val ALLOWED_HOME_RECENT_LIMITS = setOf(3, 5, 10, 20)

    val HIDEABLE_TABS = setOf(TabId.HISTORY, TabId.PAYMENTS)
    val MANDATORY_TABS = setOf(TabId.HOME, TabId.SETTINGS)

    val DEFAULT_HOME_SECTIONS_ORDER: List<HomeSectionId> = HomeSectionId.defaultOrder
    val DEFAULT_TABS_ORDER: List<TabId> = TabId.defaultOrder
    val DEFAULT_QUICK_ACTIONS_ORDER: List<QuickActionId> = QuickActionId.defaultOrder

    private val ACCOUNT_ORDER_KEY = Regex("^[0-9a-f]{16}$")

    fun decodeStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { Json.parseToJsonElement(raw) }.getOrNull() as? JsonArray
            ?: return emptyList()
        return array.mapNotNull { element ->
            val primitive = element as? JsonPrimitive ?: return@mapNotNull null
            if (primitive.isString) primitive.content else null
        }
    }

    fun encodeStringList(values: List<String>): String =
        JsonArray(values.map { JsonPrimitive(it) }).toString()

    fun decode(
        appLockEnabled: Boolean? = null,
        autoLockDelaySec: Int? = null,
        themeMode: String? = null,
        hideBalances: Boolean? = null,
        animationsMode: String? = null,
        defaultPeriodDays: Int? = null,
        homeRecentLimit: Int? = null,
        homeSectionsOrder: String? = null,
        homeSectionsHidden: String? = null,
        tabsOrder: String? = null,
        tabsHidden: String? = null,
        quickActionsOrder: String? = null,
        quickActionsHidden: String? = null,
        accountOrder: String? = null,
        accountsHidden: String? = null,
        accountsCollapsed: String? = null,
        balancesHidden: String? = null,
        homeFocusAccountKey: String? = null,
        homeAccountStyle: String? = null,
        showCardArt: Boolean? = null,
        showCardsOnHome: Boolean? = null,
        showOperationCategory: Boolean? = null,
    ): AppPreferences {
        val sanitizedTabsHidden = sanitizeTabsHidden(tabsHidden)
        return AppPreferences(
            appLockEnabled = appLockEnabled ?: true,
            autoLockDelaySec = sanitizeAutoLockDelaySec(autoLockDelaySec),
            themeMode = sanitizeThemeMode(themeMode),
            hideBalances = hideBalances ?: false,
            animationsMode = sanitizeAnimationsMode(animationsMode),
            defaultPeriodDays = sanitizeDefaultPeriodDays(defaultPeriodDays),
            homeRecentLimit = sanitizeHomeRecentLimit(homeRecentLimit),
            homeSectionsOrder = sanitizeHomeSectionsOrder(homeSectionsOrder),
            homeSectionsHidden = sanitizeHomeSectionsHidden(homeSectionsHidden),
            tabsOrder = sanitizeTabsOrder(tabsOrder),
            tabsHidden = sanitizedTabsHidden,
            quickActionsOrder = sanitizeQuickActionsOrder(quickActionsOrder),
            quickActionsHidden = sanitizeQuickActionsHidden(
                raw = quickActionsHidden,
                tabsHidden = sanitizedTabsHidden,
            ),
            accountOrder = sanitizeAccountOrder(accountOrder),
            accountsHidden = sanitizeAccountsHidden(accountsHidden),
            accountsCollapsed = sanitizeAccountsCollapsed(accountsCollapsed),
            balancesHidden = sanitizeBalancesHidden(balancesHidden),
            homeFocusAccountKey = sanitizeHomeFocusAccountKey(homeFocusAccountKey),
            homeAccountStyle = sanitizeHomeAccountStyle(homeAccountStyle),
            showCardArt = showCardArt ?: true,
            showCardsOnHome = showCardsOnHome ?: true,
            showOperationCategory = showOperationCategory ?: true,
        )
    }

    fun sanitizeAutoLockDelaySec(value: Int?): Int =
        value?.takeIf { it in ALLOWED_AUTO_LOCK_DELAY_SEC } ?: DEFAULT_AUTO_LOCK_DELAY_SEC

    fun sanitizeDefaultPeriodDays(value: Int?): Int =
        value?.takeIf { it in ALLOWED_DEFAULT_PERIOD_DAYS } ?: DEFAULT_DEFAULT_PERIOD_DAYS

    fun sanitizeHomeRecentLimit(value: Int?): Int =
        value?.takeIf { it in ALLOWED_HOME_RECENT_LIMITS } ?: DEFAULT_HOME_RECENT_LIMIT

    fun sanitizeThemeMode(value: String?): ThemeMode =
        ThemeMode.fromWire(value) ?: ThemeMode.SYSTEM

    fun sanitizeAnimationsMode(value: String?): AnimationsMode =
        AnimationsMode.fromWire(value) ?: AnimationsMode.SYSTEM

    fun sanitizeHomeSectionsOrder(raw: String?): List<HomeSectionId> =
        sanitizeOrder(decodeStringList(raw), HomeSectionId.entries) { HomeSectionId.fromWire(it) }

    fun sanitizeHomeSectionsOrder(values: List<HomeSectionId>): List<HomeSectionId> =
        sanitizeOrder(values.map { it.wire }, HomeSectionId.entries) { HomeSectionId.fromWire(it) }

    fun sanitizeHomeSectionsHidden(raw: String?): Set<HomeSectionId> =
        sanitizeHomeSectionsHidden(decodeStringList(raw).mapNotNull { HomeSectionId.fromWire(it) }.toSet())

    fun sanitizeHomeSectionsHidden(values: Set<HomeSectionId>): Set<HomeSectionId> =
        HomeSectionId.entries.filter { it in values }.toSet()

    fun sanitizeTabsOrder(raw: String?): List<TabId> =
        sanitizeOrder(decodeStringList(raw), TabId.entries) { TabId.fromWire(it) }

    fun sanitizeTabsOrder(values: List<TabId>): List<TabId> =
        sanitizeOrder(values.map { it.wire }, TabId.entries) { TabId.fromWire(it) }

    fun sanitizeTabsHidden(raw: String?): Set<TabId> =
        sanitizeTabsHidden(decodeStringList(raw).mapNotNull { TabId.fromWire(it) }.toSet())

    fun sanitizeTabsHidden(values: Set<TabId>): Set<TabId> =
        TabId.entries.filter { it in values && it in HIDEABLE_TABS }.toSet()

    fun sanitizeQuickActionsOrder(raw: String?): List<QuickActionId> =
        sanitizeOrder(decodeStringList(raw), QuickActionId.entries) { QuickActionId.fromWire(it) }

    fun sanitizeQuickActionsOrder(values: List<QuickActionId>): List<QuickActionId> =
        sanitizeOrder(values.map { it.wire }, QuickActionId.entries) { QuickActionId.fromWire(it) }

    fun sanitizeQuickActionsHidden(
        raw: String?,
        tabsHidden: Set<TabId> = emptySet(),
    ): Set<QuickActionId> =
        sanitizeQuickActionsHidden(
            decodeStringList(raw).mapNotNull { QuickActionId.fromWire(it) }.toSet(),
            tabsHidden,
        )

    fun sanitizeQuickActionsHidden(
        values: Set<QuickActionId>,
        tabsHidden: Set<TabId>,
    ): Set<QuickActionId> {
        val hidden = QuickActionId.entries.filter { it in values }.toSet()
        return enforceQuickActionsInvariant(hidden, tabsHidden)
    }

    fun enforceQuickActionsInvariant(
        hidden: Set<QuickActionId>,
        tabsHidden: Set<TabId>,
    ): Set<QuickActionId> {
        if (TabId.PAYMENTS in tabsHidden &&
            QuickActionId.TRANSFER in hidden &&
            QuickActionId.QR in hidden
        ) {
            return hidden - QuickActionId.TRANSFER
        }
        return hidden
    }

    /**
     * Account order stores only opaque [AccountOrderKey] values matching
     * `^[0-9a-f]{16}$`; raw account IDs and invalid keys are never persisted.
     * Duplicates are removed preserving first occurrence.
     */
    fun sanitizeAccountOrder(raw: String?): List<String> =
        sanitizeAccountOrder(decodeStringList(raw))

    fun sanitizeAccountOrder(values: List<String>): List<String> {
        val result = LinkedHashSet<String>()
        for (value in values) {
            if (ACCOUNT_ORDER_KEY.matches(value)) result.add(value)
        }
        return result.toList()
    }

    fun sanitizeAccountsHidden(raw: String?): Set<String> =
        sanitizeAccountsHidden(decodeStringList(raw))

    fun sanitizeAccountsHidden(values: Collection<String>): Set<String> =
        values.filterTo(LinkedHashSet()) { ACCOUNT_ORDER_KEY.matches(it) }

    fun sanitizeAccountsCollapsed(raw: String?): Set<String> =
        sanitizeAccountsCollapsed(decodeStringList(raw))

    fun sanitizeAccountsCollapsed(values: Collection<String>): Set<String> =
        values.filterTo(LinkedHashSet()) { ACCOUNT_ORDER_KEY.matches(it) }

    /**
     * Hidden balances store [AccountOrderKey.FOCUS_TOTAL] (hero balance) or
     * opaque 16-hex account keys; invalid values are dropped and duplicates
     * removed.
     */
    fun sanitizeBalancesHidden(raw: String?): Set<String> =
        sanitizeBalancesHidden(decodeStringList(raw))

    fun sanitizeBalancesHidden(values: Collection<String>): Set<String> =
        values.filterTo(LinkedHashSet()) {
            it == AccountOrderKey.FOCUS_TOTAL || ACCOUNT_ORDER_KEY.matches(it)
        }

    fun sanitizeHomeFocusAccountKey(value: String?): String =
        if (value == AccountOrderKey.FOCUS_TOTAL ||
            (value != null && ACCOUNT_ORDER_KEY.matches(value))
        ) {
            value
        } else {
            AccountOrderKey.FOCUS_TOTAL
        }

    fun sanitizeHomeAccountStyle(value: String?): HomeAccountStyle =
        HomeAccountStyle.fromWire(value) ?: HomeAccountStyle.DETAILED

    private fun <T> sanitizeOrder(
        rawValues: List<String>,
        defaultOrder: List<T>,
        fromWire: (String?) -> T?,
    ): List<T> {
        val result = LinkedHashSet<T>()
        for (raw in rawValues) {
            val parsed = fromWire(raw) ?: continue
            if (parsed in defaultOrder) result.add(parsed)
        }
        result.addAll(defaultOrder)
        return result.toList()
    }
}
