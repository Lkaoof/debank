package dev.debank.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class SettingsStoreTest {
    private lateinit var tempDir: File
    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var store: SettingsStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        tempDir = File(context.cacheDir, "settings-test-${UUID.randomUUID()}").apply { mkdirs() }
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            File(tempDir, "settings.preferences_pb")
        }
        store = SettingsStore(context, dataStore)
    }

    @After
    fun tearDown() {
        scope.cancel()
        tempDir.deleteRecursively()
    }

    @Test
    fun `defaults are exposed through combined and individual flows`() = runTest {
        assertThat(store.preferences.first()).isEqualTo(AppPreferences())
        assertThat(store.appLockEnabled.first()).isTrue()
        assertThat(store.autoLockDelaySec.first()).isEqualTo(60)
        assertThat(store.themeMode.first()).isEqualTo(ThemeMode.SYSTEM)
        assertThat(store.hideBalances.first()).isFalse()
        assertThat(store.animationsMode.first()).isEqualTo(AnimationsMode.SYSTEM)
        assertThat(store.defaultPeriodDays.first()).isEqualTo(30)
        assertThat(store.homeRecentLimit.first()).isEqualTo(3)
        assertThat(store.homeSectionsOrder.first()).containsExactlyElementsIn(HomeSectionId.entries).inOrder()
        assertThat(store.homeSectionsHidden.first()).isEmpty()
        assertThat(store.tabsOrder.first()).containsExactlyElementsIn(TabId.entries).inOrder()
        assertThat(store.tabsHidden.first()).isEmpty()
        assertThat(store.quickActionsOrder.first()).containsExactlyElementsIn(QuickActionId.entries).inOrder()
        assertThat(store.quickActionsHidden.first()).isEmpty()
        assertThat(store.accountOrder.first()).isEmpty()
        assertThat(store.accountsHidden.first()).isEmpty()
        assertThat(store.accountsCollapsed.first()).isEmpty()
        assertThat(store.balancesHidden.first()).isEmpty()
        assertThat(store.homeFocusAccountKey.first()).isEqualTo(AccountOrderKey.FOCUS_TOTAL)
        assertThat(store.homeAccountStyle.first()).isEqualTo(HomeAccountStyle.DETAILED)
        assertThat(store.showCardArt.first()).isTrue()
        assertThat(store.showCardsOnHome.first()).isTrue()
        assertThat(store.showOperationCategory.first()).isTrue()
    }

    @Test
    fun `legacy app lock key defaults true and roundtrips`() = runTest {
        assertThat(store.appLockEnabled.first()).isTrue()

        store.setAppLockEnabled(false)
        assertThat(store.appLockEnabled.first()).isFalse()
        assertThat(store.preferences.first().appLockEnabled).isFalse()

        dataStore.edit { prefs ->
            prefs[booleanPreferencesKey("app_lock_enabled")] = true
        }
        assertThat(store.appLockEnabled.first()).isTrue()
    }

    @Test
    fun `setters roundtrip all preferences`() = runTest {
        store.setAppLockEnabled(false)
        store.setAutoLockDelaySec(300)
        store.setThemeMode(ThemeMode.DARK)
        store.setHideBalances(true)
        store.setAnimationsMode(AnimationsMode.REDUCED)
        store.setDefaultPeriodDays(90)
        store.setHomeRecentLimit(10)
        store.setHomeSectionsOrder(
            listOf(HomeSectionId.RECENT, HomeSectionId.BALANCE),
        )
        store.setHomeSectionsHidden(
            setOf(HomeSectionId.BALANCE, HomeSectionId.UPDATED),
        )
        store.setTabsOrder(listOf(TabId.SETTINGS, TabId.HISTORY))
        store.setTabsHidden(setOf(TabId.HISTORY))
        store.setQuickActionsOrder(listOf(QuickActionId.QR, QuickActionId.TRANSFER))
        store.setQuickActionsHidden(setOf(QuickActionId.QR))
        store.setAccountOrder(listOf("07e998012c1137de"))
        store.setAccountsHidden(setOf("25dde0833e2ec3e6", "bad"))
        store.setAccountsCollapsed(setOf("07e998012c1137de", "bad"))
        store.setBalancesHidden(setOf("total", "25dde0833e2ec3e6", "bad"))
        store.setHomeFocusAccountKey("07e998012c1137de")
        store.setHomeAccountStyle(HomeAccountStyle.COMPACT)
        store.setShowCardArt(false)
        store.setShowCardsOnHome(false)
        store.setShowOperationCategory(false)

        val prefs = store.preferences.first()
        assertThat(prefs.appLockEnabled).isFalse()
        assertThat(prefs.autoLockDelaySec).isEqualTo(300)
        assertThat(prefs.themeMode).isEqualTo(ThemeMode.DARK)
        assertThat(prefs.hideBalances).isTrue()
        assertThat(prefs.animationsMode).isEqualTo(AnimationsMode.REDUCED)
        assertThat(prefs.defaultPeriodDays).isEqualTo(90)
        assertThat(prefs.homeRecentLimit).isEqualTo(10)
        assertThat(prefs.homeSectionsOrder).containsExactly(
            HomeSectionId.RECENT,
            HomeSectionId.BALANCE,
            HomeSectionId.ACTIONS,
            HomeSectionId.ACCOUNTS,
            HomeSectionId.UPDATED,
        ).inOrder()
        assertThat(prefs.homeSectionsHidden)
            .containsExactly(HomeSectionId.BALANCE, HomeSectionId.UPDATED)
        assertThat(prefs.tabsOrder)
            .containsExactly(TabId.SETTINGS, TabId.HISTORY, TabId.HOME, TabId.PAYMENTS)
            .inOrder()
        assertThat(prefs.tabsHidden).containsExactly(TabId.HISTORY)
        assertThat(prefs.quickActionsOrder)
            .containsExactly(QuickActionId.QR, QuickActionId.TRANSFER)
            .inOrder()
        assertThat(prefs.quickActionsHidden).containsExactly(QuickActionId.QR)
        assertThat(prefs.accountOrder).containsExactly("07e998012c1137de").inOrder()
        assertThat(prefs.accountsHidden).containsExactly("25dde0833e2ec3e6")
        assertThat(prefs.accountsCollapsed).containsExactly("07e998012c1137de")
        assertThat(prefs.balancesHidden).containsExactly("total", "25dde0833e2ec3e6")
        assertThat(prefs.homeFocusAccountKey).isEqualTo("07e998012c1137de")
        assertThat(prefs.homeAccountStyle).isEqualTo(HomeAccountStyle.COMPACT)
        assertThat(prefs.showCardArt).isFalse()
        assertThat(prefs.showCardsOnHome).isFalse()
        assertThat(prefs.showOperationCategory).isFalse()

        assertThat(store.themeMode.first()).isEqualTo(ThemeMode.DARK)
        assertThat(store.hideBalances.first()).isTrue()
        assertThat(store.accountOrder.first()).containsExactly("07e998012c1137de")
        assertThat(store.accountsHidden.first()).containsExactly("25dde0833e2ec3e6")
        assertThat(store.accountsCollapsed.first()).containsExactly("07e998012c1137de")
        assertThat(store.balancesHidden.first()).containsExactly("total", "25dde0833e2ec3e6")
        assertThat(store.homeFocusAccountKey.first()).isEqualTo("07e998012c1137de")
    }

    @Test
    fun `invalid int setters are ignored and preserve current value`() = runTest {
        store.setAutoLockDelaySec(45)
        store.setDefaultPeriodDays(15)
        store.setHomeRecentLimit(4)
        assertThat(store.autoLockDelaySec.first()).isEqualTo(60)
        assertThat(store.defaultPeriodDays.first()).isEqualTo(30)
        assertThat(store.homeRecentLimit.first()).isEqualTo(3)

        store.setAutoLockDelaySec(300)
        store.setDefaultPeriodDays(90)
        store.setHomeRecentLimit(10)

        store.setAutoLockDelaySec(45)
        store.setDefaultPeriodDays(15)
        store.setHomeRecentLimit(4)

        assertThat(store.autoLockDelaySec.first()).isEqualTo(300)
        assertThat(store.defaultPeriodDays.first()).isEqualTo(90)
        assertThat(store.homeRecentLimit.first()).isEqualTo(10)
    }

    @Test
    fun `malformed stored values fall back to defaults without crashing`() = runTest {
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("theme_mode")] = "neon"
            prefs[stringPreferencesKey("animations_mode")] = "fast"
            prefs[intPreferencesKey("auto_lock_delay_sec")] = 45
            prefs[intPreferencesKey("default_period_days")] = 1
            prefs[intPreferencesKey("home_recent_limit")] = 2
            prefs[stringPreferencesKey("home_sections_order")] = "{broken"
            prefs[stringPreferencesKey("home_sections_hidden")] = "\"balance\""
            prefs[stringPreferencesKey("tabs_order")] = "[] trailing"
            prefs[stringPreferencesKey("tabs_hidden")] = """{"home":true}"""
            prefs[stringPreferencesKey("quick_actions_order")] = "null"
            prefs[stringPreferencesKey("quick_actions_hidden")] = """[true]"""
            prefs[stringPreferencesKey("account_order")] = "{"
            prefs[stringPreferencesKey("balances_hidden")] = "not-json"
        }

        assertThat(store.preferences.first()).isEqualTo(AppPreferences())
    }

    @Test
    fun `setters sanitize order hidden and account order inputs`() = runTest {
        store.setTabsOrder(listOf(TabId.HISTORY, TabId.HISTORY))
        assertThat(store.tabsOrder.first())
            .containsExactly(TabId.HISTORY, TabId.HOME, TabId.PAYMENTS, TabId.SETTINGS)
            .inOrder()

        store.setTabsHidden(setOf(TabId.HOME, TabId.SETTINGS, TabId.HISTORY))
        assertThat(store.tabsHidden.first()).containsExactly(TabId.HISTORY)

        store.setHomeSectionsOrder(listOf(HomeSectionId.UPDATED))
        assertThat(store.homeSectionsOrder.first()).containsExactly(
            HomeSectionId.UPDATED,
            HomeSectionId.BALANCE,
            HomeSectionId.ACTIONS,
            HomeSectionId.ACCOUNTS,
            HomeSectionId.RECENT,
        ).inOrder()

        store.setHomeSectionsHidden(
            setOf(HomeSectionId.RECENT, HomeSectionId.RECENT, HomeSectionId.RECENT),
        )
        assertThat(store.homeSectionsHidden.first()).containsExactly(HomeSectionId.RECENT)

        store.setAccountOrder(
            listOf(
                "07e998012c1137de",
                "07e998012c1137de",
                "07E998012C1137DE",
                "zzzzzzzzzzzzzzzz",
                "07e998012c1137d",
                "07e998012c1137dee",
                "25dde0833e2ec3e6",
            ),
        )
        assertThat(store.accountOrder.first())
            .containsExactly("07e998012c1137de", "25dde0833e2ec3e6")
            .inOrder()
    }

    @Test
    fun `read enforces quick action invariant from raw stored values`() = runTest {
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("tabs_hidden")] =
                """["home","settings","payments","bogus"]"""
            prefs[stringPreferencesKey("quick_actions_hidden")] =
                """["transfer","qr","bogus"]"""
        }

        val prefs = store.preferences.first()
        assertThat(prefs.tabsHidden).containsExactly(TabId.PAYMENTS)
        assertThat(prefs.quickActionsHidden).containsExactly(QuickActionId.QR)
        assertThat(store.quickActionsHidden.first()).containsExactly(QuickActionId.QR)
    }

    @Test
    fun `hiding payments while both quick actions hidden unhides transfer`() = runTest {
        store.setQuickActionsHidden(setOf(QuickActionId.TRANSFER, QuickActionId.QR))
        assertThat(store.quickActionsHidden.first())
            .containsExactly(QuickActionId.TRANSFER, QuickActionId.QR)

        store.setTabsHidden(setOf(TabId.PAYMENTS))
        assertThat(store.tabsHidden.first()).containsExactly(TabId.PAYMENTS)
        assertThat(store.quickActionsHidden.first()).containsExactly(QuickActionId.QR)

        store.setTabsHidden(emptySet())
        store.setTabsHidden(setOf(TabId.PAYMENTS))
        store.setQuickActionsHidden(setOf(QuickActionId.TRANSFER, QuickActionId.QR))
        assertThat(store.quickActionsHidden.first()).containsExactly(QuickActionId.QR)
    }

    @Test
    fun `reset interface preferences keeps security theme privacy and motion`() = runTest {
        store.setAppLockEnabled(false)
        store.setAutoLockDelaySec(300)
        store.setThemeMode(ThemeMode.DARK)
        store.setHideBalances(true)
        store.setAnimationsMode(AnimationsMode.REDUCED)
        store.setDefaultPeriodDays(7)
        store.setHomeRecentLimit(5)
        store.setHomeSectionsOrder(listOf(HomeSectionId.RECENT))
        store.setHomeSectionsHidden(setOf(HomeSectionId.ACTIONS))
        store.setTabsOrder(listOf(TabId.SETTINGS))
        store.setTabsHidden(setOf(TabId.HISTORY))
        store.setQuickActionsOrder(listOf(QuickActionId.QR))
        store.setQuickActionsHidden(setOf(QuickActionId.QR))
        store.setAccountOrder(listOf("07e998012c1137de"))
        store.setAccountsHidden(setOf("25dde0833e2ec3e6"))
        store.setAccountsCollapsed(setOf("25dde0833e2ec3e6"))
        store.setBalancesHidden(setOf("total", "25dde0833e2ec3e6"))
        store.setHomeFocusAccountKey("07e998012c1137de")
        store.setHomeAccountStyle(HomeAccountStyle.COMPACT)
        store.setShowCardArt(false)
        store.setShowCardsOnHome(false)
        store.setShowOperationCategory(false)

        store.resetInterfacePreferences()

        val prefs = store.preferences.first()
        assertThat(prefs.appLockEnabled).isFalse()
        assertThat(prefs.autoLockDelaySec).isEqualTo(300)
        assertThat(prefs.themeMode).isEqualTo(ThemeMode.DARK)
        assertThat(prefs.hideBalances).isTrue()
        assertThat(prefs.animationsMode).isEqualTo(AnimationsMode.REDUCED)

        assertThat(prefs.defaultPeriodDays).isEqualTo(30)
        assertThat(prefs.homeRecentLimit).isEqualTo(3)
        assertThat(prefs.homeSectionsOrder).containsExactlyElementsIn(HomeSectionId.entries).inOrder()
        assertThat(prefs.homeSectionsHidden).isEmpty()
        assertThat(prefs.tabsOrder).containsExactlyElementsIn(TabId.entries).inOrder()
        assertThat(prefs.tabsHidden).isEmpty()
        assertThat(prefs.quickActionsOrder).containsExactlyElementsIn(QuickActionId.entries).inOrder()
        assertThat(prefs.quickActionsHidden).isEmpty()
        assertThat(prefs.accountOrder).isEmpty()
        assertThat(prefs.accountsHidden).isEmpty()
        assertThat(prefs.accountsCollapsed).isEmpty()
        assertThat(prefs.balancesHidden).isEmpty()
        assertThat(prefs.homeFocusAccountKey).isEqualTo(AccountOrderKey.FOCUS_TOTAL)
        assertThat(prefs.homeAccountStyle).isEqualTo(HomeAccountStyle.DETAILED)
        assertThat(prefs.showCardArt).isTrue()
        assertThat(prefs.showCardsOnHome).isTrue()
        assertThat(prefs.showOperationCategory).isTrue()
    }
}
