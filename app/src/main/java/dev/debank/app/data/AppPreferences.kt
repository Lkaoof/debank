package dev.debank.app.data

import java.security.MessageDigest

enum class ThemeMode(val wire: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark"),
    ;

    companion object {
        fun fromWire(value: String?): ThemeMode? = entries.firstOrNull { it.wire == value }
    }
}

enum class AnimationsMode(val wire: String) {
    SYSTEM("system"),
    REDUCED("reduced"),
    ;

    companion object {
        fun fromWire(value: String?): AnimationsMode? = entries.firstOrNull { it.wire == value }
    }
}

enum class TabId(val wire: String) {
    HOME("home"),
    HISTORY("history"),
    PAYMENTS("payments"),
    SETTINGS("settings"),
    ;

    companion object {
        val defaultOrder: List<TabId> = entries.toList()

        fun fromWire(value: String?): TabId? = entries.firstOrNull { it.wire == value }
    }
}

enum class HomeSectionId(val wire: String) {
    BALANCE("balance"),
    ACTIONS("actions"),
    ACCOUNTS("accounts"),
    RECENT("recent"),
    UPDATED("updated"),
    ;

    companion object {
        val defaultOrder: List<HomeSectionId> = entries.toList()

        fun fromWire(value: String?): HomeSectionId? = entries.firstOrNull { it.wire == value }
    }
}

enum class QuickActionId(val wire: String) {
    TRANSFER("transfer"),
    QR("qr"),
    ;

    companion object {
        val defaultOrder: List<QuickActionId> = entries.toList()

        fun fromWire(value: String?): QuickActionId? = entries.firstOrNull { it.wire == value }
    }
}

enum class HomeAccountStyle(val wire: String) {
    DETAILED("detailed"),
    COMPACT("compact"),
    ;

    companion object {
        fun fromWire(value: String?): HomeAccountStyle? = entries.firstOrNull { it.wire == value }
    }
}

data class AppPreferences(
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
    val accountsCollapsed: Set<String> = emptySet(),
    val balancesHidden: Set<String> = emptySet(),
    val homeFocusAccountKey: String = AccountOrderKey.FOCUS_TOTAL,
    val homeAccountStyle: HomeAccountStyle = HomeAccountStyle.DETAILED,
    val showCardArt: Boolean = true,
    val showCardsOnHome: Boolean = true,
    val showOperationCategory: Boolean = true,
)

/**
 * Opaque preference key for manual account ordering.
 *
 * Only derived keys are persisted in DataStore, never raw account IDs or other
 * account data. [of] returns the first 16 lowercase hex characters of the
 * SHA-256 digest of the account ID (UTF-8). Stored values are validated by
 * [SettingsSanitizer] against `Regex("^[0-9a-f]{16}$")`, dropping invalid or
 * duplicate keys.
 */
object AccountOrderKey {
    /** Special focus selector value meaning "all accounts / total balance". */
    const val FOCUS_TOTAL: String = "total"

    fun of(accountId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(accountId.toByteArray(Charsets.UTF_8))
        val hex = buildString(digest.size * 2) {
            for (byte in digest) {
                val value = byte.toInt() and 0xFF
                append(HEX[value ushr 4])
                append(HEX[value and 0x0F])
            }
        }
        return hex.take(16)
    }

    private const val HEX = "0123456789abcdef"
}
