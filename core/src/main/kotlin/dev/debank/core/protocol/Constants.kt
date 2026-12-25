package dev.debank.core.protocol

/** Protocol constants mirrored from `tbank_api.protocol.constants`. */
object Constants {
    const val APP_VERSION = "7.31.6"
    const val IOS_VERSION = "26.5.2"

    const val MOBILE_API = "https://api.t-bank-app.ru"
    const val ID_API = "https://id.t-bank-app.ru"
    const val INVEST_API = "https://api-invest.t-bank-app.ru"
    const val INVEST_GW = "https://api-invest-gw.t-bank-app.ru"
    const val COMMON_GW = "https://api-common-gw.t-bank-app.ru"
    const val DOCUMENTS_API = "https://cx-evolution-api.t-bank-app.ru"
    const val SHORTCUTS_API = "https://shortcuts.t-bank-app.ru"

    const val CLIENT_ID = "gorod-app"
    const val CLIENT_VERSION = "112.0.0"
    const val APP_NAME = "mobile"
    const val PLATFORM = "ios"
    const val VENDOR = "t_ios"
    const val ORIGIN = "mobile,ib5,loyalty,platform"
    const val CONNECTION_TYPE = "WiFi"
    const val OAUTH_USER_AGENT = "okhttp/4.12.0"

    val BASE_QUERY: Map<String, String> = linkedMapOf(
        "appName" to APP_NAME,
        "appVersion" to APP_VERSION,
        "origin" to ORIGIN,
        "platform" to PLATFORM,
        "ccc" to "true",
        "cpswc" to "true",
        "connectionType" to CONNECTION_TYPE,
        "inache" to "drivetransitt",
    )

    const val JSON_ACCEPT = "application/json"
    const val NATIVE_ACCEPT = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"

    val STRICT_XAPP_HOSTS: Set<String> = linkedSetOf(
        "social-api.t-bank-app.ru",
        "api-invest-gw.t-bank-app.ru",
        "myauto.t-bank-app.ru",
        "polls.tbank.ru",
        "cx-evolution-api.t-bank-app.ru",
    )

    val WIDE_COOKIES: List<String> = listOf("__P__wuid", "api_sso_id", "sso_used")

    const val SBP_PHONE_POINTER_TYPE = "8276"
    const val TBANK_INNER_WORKFLOW = "TinkoffInner"
}
