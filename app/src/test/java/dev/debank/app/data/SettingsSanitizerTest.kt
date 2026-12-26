package dev.debank.app.data

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SettingsSanitizerTest {
    @Test
    fun `decode with no values returns defaults`() {
        assertThat(SettingsSanitizer.decode()).isEqualTo(AppPreferences())
    }

    @Test
    fun `decode falls back on malformed strings and unknown ints`() {
        val prefs = SettingsSanitizer.decode(
            appLockEnabled = null,
            autoLockDelaySec = 45,
            themeMode = "neon",
            hideBalances = null,
            animationsMode = "fast",
            defaultPeriodDays = 15,
            homeRecentLimit = 4,
            homeSectionsOrder = "{not json",
            homeSectionsHidden = "42",
            tabsOrder = "[\"broken\"",
            tabsHidden = "{\"home\":true}",
            quickActionsOrder = "null",
            quickActionsHidden = "[1, 2, 3]",
            accountOrder = "not-an-array",
            accountsHidden = "not-json",
            accountsCollapsed = "not-json",
            balancesHidden = "not-json",
            homeFocusAccountKey = "not-a-key",
            homeAccountStyle = "neon",
        )

        assertThat(prefs).isEqualTo(AppPreferences())
    }

    @Test
    fun `decode string array drops malformed entries and non strings`() {
        assertThat(SettingsSanitizer.decodeStringList(null)).isEmpty()
        assertThat(SettingsSanitizer.decodeStringList("")).isEmpty()
        assertThat(SettingsSanitizer.decodeStringList("not json")).isEmpty()
        assertThat(SettingsSanitizer.decodeStringList("""{"a":1}""")).isEmpty()
        assertThat(SettingsSanitizer.decodeStringList("""["home",1,null,true,"history"]"""))
            .containsExactly("home", "history")
            .inOrder()
    }

    @Test
    fun `encode and decode roundtrip preserves order`() {
        val values = listOf("settings", "home", "payments", "quoted \"value\"")
        assertThat(SettingsSanitizer.decodeStringList(SettingsSanitizer.encodeStringList(values)))
            .containsExactlyElementsIn(values)
            .inOrder()
    }

    @Test
    fun `order sanitizer keeps known ids dedupes and appends missing defaults`() {
        assertThat(
            SettingsSanitizer.sanitizeTabsOrder("""["settings","home","bogus","settings","history"]"""),
        ).containsExactly(TabId.SETTINGS, TabId.HOME, TabId.HISTORY, TabId.PAYMENTS).inOrder()

        assertThat(SettingsSanitizer.sanitizeTabsOrder("""["payments"]"""))
            .containsExactly(TabId.PAYMENTS, TabId.HOME, TabId.HISTORY, TabId.SETTINGS).inOrder()

        assertThat(
            SettingsSanitizer.sanitizeHomeSectionsOrder("""["recent","unknown","recent","balance"]"""),
        ).containsExactly(
            HomeSectionId.RECENT,
            HomeSectionId.BALANCE,
            HomeSectionId.ACTIONS,
            HomeSectionId.ACCOUNTS,
            HomeSectionId.UPDATED,
        ).inOrder()

        assertThat(SettingsSanitizer.sanitizeQuickActionsOrder("""["qr","bad","qr"]"""))
            .containsExactly(QuickActionId.QR, QuickActionId.TRANSFER).inOrder()

        assertThat(SettingsSanitizer.sanitizeTabsOrder(listOf(TabId.SETTINGS, TabId.SETTINGS)))
            .containsExactly(TabId.SETTINGS, TabId.HOME, TabId.HISTORY, TabId.PAYMENTS).inOrder()
    }

    @Test
    fun `hidden sanitizers drop unknown and mandatory ids`() {
        assertThat(
            SettingsSanitizer.sanitizeTabsHidden("""["home","settings","history","payments","bogus"]"""),
        ).containsExactly(TabId.HISTORY, TabId.PAYMENTS)

        assertThat(sanitizeTabsHiddenSet())
            .containsExactly(TabId.HISTORY, TabId.PAYMENTS)

        assertThat(
            SettingsSanitizer.sanitizeHomeSectionsHidden("""["balance","bogus","balance"]"""),
        ).containsExactly(HomeSectionId.BALANCE)

        assertThat(
            SettingsSanitizer.sanitizeQuickActionsHidden("""["transfer","qr","bogus"]""", emptySet()),
        ).containsExactly(QuickActionId.TRANSFER, QuickActionId.QR)
    }

    private fun sanitizeTabsHiddenSet(): Set<TabId> =
        SettingsSanitizer.sanitizeTabsHidden(
            setOf(TabId.HOME, TabId.SETTINGS, TabId.HISTORY, TabId.PAYMENTS),
        )

    @Test
    fun `quick actions invariant forces transfer visible when payments hidden`() {
        assertThat(
            SettingsSanitizer.sanitizeQuickActionsHidden(
                setOf(QuickActionId.TRANSFER, QuickActionId.QR),
                setOf(TabId.PAYMENTS),
            ),
        ).containsExactly(QuickActionId.QR)

        assertThat(
            SettingsSanitizer.sanitizeQuickActionsHidden(
                setOf(QuickActionId.TRANSFER, QuickActionId.QR),
                setOf(TabId.HISTORY),
            ),
        ).containsExactly(QuickActionId.TRANSFER, QuickActionId.QR)

        val prefs = SettingsSanitizer.decode(
            tabsHidden = """["payments"]""",
            quickActionsHidden = """["transfer","qr"]""",
        )
        assertThat(prefs.quickActionsHidden).containsExactly(QuickActionId.QR)
        assertThat(prefs.tabsHidden).containsExactly(TabId.PAYMENTS)
    }

    @Test
    fun `account order keeps only 16 lowercase hex keys and dedupes`() {
        val raw = """[
            "07e998012c1137de",
            "07E998012C1137DE",
            "zzzzzzzzzzzzzzzz",
            "07e998012c1137d",
            "07e998012c1137dee",
            "07e998012c1137de",
            "x07e998012c1137d",
            "25dde0833e2ec3e6"
        ]"""
        assertThat(SettingsSanitizer.sanitizeAccountOrder(raw))
            .containsExactly("07e998012c1137de", "25dde0833e2ec3e6")
            .inOrder()
    }

    @Test
    fun `account order key hashes account id to first 16 lowercase hex chars`() {
        val key = AccountOrderKey.of("account-1")
        assertThat(key).isEqualTo("07e998012c1137de")
        assertThat(key).matches("^[0-9a-f]{16}$")
        assertThat(AccountOrderKey.of("account-1")).isEqualTo(key)
        assertThat(AccountOrderKey.of("account-2")).isNotEqualTo(key)
        assertThat(AccountOrderKey.of("account-2")).matches("^[0-9a-f]{16}$")
    }

    @Test
    fun `hidden accounts keep only valid hashed keys and dedupe`() {
        val raw = """[
            "07e998012c1137de",
            "07E998012C1137DE",
            "total",
            "zzzzzzzzzzzzzzzz",
            "07e998012c1137de",
            "25dde0833e2ec3e6"
        ]"""
        assertThat(SettingsSanitizer.sanitizeAccountsHidden(raw))
            .containsExactly("07e998012c1137de", "25dde0833e2ec3e6")
    }

    @Test
    fun `collapsed accounts keep only valid hashed keys and dedupe`() {
        val raw = """[
            "07e998012c1137de",
            "07E998012C1137DE",
            "total",
            "zzzzzzzzzzzzzzzz",
            "07e998012c1137de",
            "25dde0833e2ec3e6"
        ]"""
        assertThat(SettingsSanitizer.sanitizeAccountsCollapsed(raw))
            .containsExactly("07e998012c1137de", "25dde0833e2ec3e6")
    }

    @Test
    fun `hidden balances accept total and hashed account keys and dedupe`() {
        val raw = """[
            "total",
            "07e998012c1137de",
            "total",
            "07E998012C1137DE",
            "zzzzzzzzzzzzzzzz",
            "07e998012c1137de",
            "25dde0833e2ec3e6"
        ]"""
        assertThat(SettingsSanitizer.sanitizeBalancesHidden(raw))
            .containsExactly("total", "07e998012c1137de", "25dde0833e2ec3e6")
    }

    @Test
    fun `focus account accepts total or hashed key and falls back to total`() {
        assertThat(SettingsSanitizer.sanitizeHomeFocusAccountKey(null))
            .isEqualTo(AccountOrderKey.FOCUS_TOTAL)
        assertThat(SettingsSanitizer.sanitizeHomeFocusAccountKey("bad"))
            .isEqualTo(AccountOrderKey.FOCUS_TOTAL)
        assertThat(SettingsSanitizer.sanitizeHomeFocusAccountKey("total")).isEqualTo("total")
        assertThat(SettingsSanitizer.sanitizeHomeFocusAccountKey("07e998012c1137de"))
            .isEqualTo("07e998012c1137de")
    }

    @Test
    fun `home account style and boolean defaults`() {
        assertThat(SettingsSanitizer.sanitizeHomeAccountStyle(null))
            .isEqualTo(HomeAccountStyle.DETAILED)
        assertThat(SettingsSanitizer.sanitizeHomeAccountStyle("compact"))
            .isEqualTo(HomeAccountStyle.COMPACT)
        assertThat(SettingsSanitizer.sanitizeHomeAccountStyle("tiny"))
            .isEqualTo(HomeAccountStyle.DETAILED)
        val defaults = SettingsSanitizer.decode()
        assertThat(defaults.showCardArt).isTrue()
        assertThat(defaults.showCardsOnHome).isTrue()
        assertThat(defaults.showOperationCategory).isTrue()
        val off = SettingsSanitizer.decode(
            showCardArt = false,
            showCardsOnHome = false,
            showOperationCategory = false,
        )
        assertThat(off.showCardArt).isFalse()
        assertThat(off.showCardsOnHome).isFalse()
        assertThat(off.showOperationCategory).isFalse()
    }

    @Test
    fun `int sanitizers enforce allowed values`() {
        assertThat(SettingsSanitizer.sanitizeAutoLockDelaySec(null)).isEqualTo(60)
        assertThat(SettingsSanitizer.sanitizeAutoLockDelaySec(45)).isEqualTo(60)
        assertThat(SettingsSanitizer.sanitizeAutoLockDelaySec(0)).isEqualTo(0)
        assertThat(SettingsSanitizer.sanitizeAutoLockDelaySec(30)).isEqualTo(30)
        assertThat(SettingsSanitizer.sanitizeAutoLockDelaySec(300)).isEqualTo(300)

        assertThat(SettingsSanitizer.sanitizeDefaultPeriodDays(null)).isEqualTo(30)
        assertThat(SettingsSanitizer.sanitizeDefaultPeriodDays(60)).isEqualTo(30)
        assertThat(SettingsSanitizer.sanitizeDefaultPeriodDays(7)).isEqualTo(7)
        assertThat(SettingsSanitizer.sanitizeDefaultPeriodDays(90)).isEqualTo(90)

        assertThat(SettingsSanitizer.sanitizeHomeRecentLimit(null)).isEqualTo(3)
        assertThat(SettingsSanitizer.sanitizeHomeRecentLimit(4)).isEqualTo(3)
        assertThat(SettingsSanitizer.sanitizeHomeRecentLimit(5)).isEqualTo(5)
        assertThat(SettingsSanitizer.sanitizeHomeRecentLimit(10)).isEqualTo(10)
        assertThat(SettingsSanitizer.sanitizeHomeRecentLimit(20)).isEqualTo(20)
        assertThat(SettingsSanitizer.sanitizeHomeRecentLimit(25)).isEqualTo(3)
    }

    @Test
    fun `enum wire parsing falls back to system and returns null for unknown`() {
        assertThat(ThemeMode.fromWire("light")).isEqualTo(ThemeMode.LIGHT)
        assertThat(ThemeMode.fromWire("LIGHT")).isNull()
        assertThat(SettingsSanitizer.sanitizeThemeMode("dark")).isEqualTo(ThemeMode.DARK)
        assertThat(SettingsSanitizer.sanitizeThemeMode("unknown")).isEqualTo(ThemeMode.SYSTEM)

        assertThat(AnimationsMode.fromWire("reduced")).isEqualTo(AnimationsMode.REDUCED)
        assertThat(SettingsSanitizer.sanitizeAnimationsMode("system")).isEqualTo(AnimationsMode.SYSTEM)
        assertThat(SettingsSanitizer.sanitizeAnimationsMode(null)).isEqualTo(AnimationsMode.SYSTEM)

        assertThat(TabId.fromWire("home")).isEqualTo(TabId.HOME)
        assertThat(TabId.fromWire("other")).isNull()
        assertThat(HomeSectionId.fromWire("updated")).isEqualTo(HomeSectionId.UPDATED)
        assertThat(HomeSectionId.fromWire("other")).isNull()
        assertThat(QuickActionId.fromWire("transfer")).isEqualTo(QuickActionId.TRANSFER)
        assertThat(QuickActionId.fromWire("other")).isNull()
        assertThat(HomeAccountStyle.fromWire("compact")).isEqualTo(HomeAccountStyle.COMPACT)
        assertThat(HomeAccountStyle.fromWire("other")).isNull()
    }
}
