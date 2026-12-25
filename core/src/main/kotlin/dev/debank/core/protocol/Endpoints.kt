package dev.debank.core.protocol

enum class Context { NATIVE, BARE }

enum class BodyKind { NONE, JSON, FORM }

enum class ResponseKind { JSON, BYTES }

data class Endpoint(
    val method: String,
    val host: String,
    val path: String,
    val params: Map<String, String> = emptyMap(),
    val headers: Map<String, String> = emptyMap(),
    val context: Context = Context.NATIVE,
    val body: BodyKind = BodyKind.NONE,
    val response: ResponseKind = ResponseKind.JSON,
    val clientLevel: Boolean = false,
)

/** Endpoint catalogue mirrored from `tbank_api.protocol.endpoints`. */
object Endpoints {
    private fun get(
        path: String,
        host: String = Constants.MOBILE_API,
        params: Map<String, String> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
        context: Context = Context.NATIVE,
        body: BodyKind = BodyKind.NONE,
        response: ResponseKind = ResponseKind.JSON,
        clientLevel: Boolean = false,
    ): Endpoint = Endpoint(
        method = "GET",
        host = host,
        path = path,
        params = params,
        headers = headers,
        context = context,
        body = body,
        response = response,
        clientLevel = clientLevel,
    )

    private fun post(
        path: String,
        host: String = Constants.MOBILE_API,
        params: Map<String, String> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
        context: Context = Context.NATIVE,
        body: BodyKind = BodyKind.NONE,
        response: ResponseKind = ResponseKind.JSON,
        clientLevel: Boolean = false,
    ): Endpoint = Endpoint(
        method = "POST",
        host = host,
        path = path,
        params = params,
        headers = headers,
        context = context,
        body = body,
        response = response,
        clientLevel = clientLevel,
    )

    val PING: Endpoint = post("/v1/ping")
    val USER_INFO: Endpoint = get(
        "/userinfo/userinfo",
        Constants.ID_API,
        params = linkedMapOf(
            "ccc" to "true",
            "cpswc" to "true",
            "client_id" to Constants.CLIENT_ID,
        ),
        headers = linkedMapOf("Accept" to "*/*"),
        context = Context.BARE,
    )

    val ACCOUNTS: Endpoint = get("/v1/accounts_light")
    val ACCOUNT_REQUISITES: Endpoint = get("/v1/account_group_requisites")
    val ACCOUNT_DETAILS: Endpoint = get("/v1/account_details")
    val OPERATIONS: Endpoint = get("/v1/operations")
    val OPERATIONS_HISTOGRAM: Endpoint = get(
        "/v1/operations_histogram",
        params = linkedMapOf(
            "period" to "day",
            "config" to "allNotInner",
            "groupBy" to "category",
            "timeZone" to "+03:00",
        ),
    )
    val STATEMENTS: Endpoint = get("/v1/statements")
    val STATEMENT_EXIST: Endpoint = get("/v1/statement_exist")
    val STATEMENT_FILE: Endpoint = get(
        "/v1/statement_file",
        headers = linkedMapOf("Accept" to Constants.NATIVE_ACCEPT),
        response = ResponseKind.BYTES,
    )
    val DOWNLOAD_RECEIPT: Endpoint = get(
        "/v1/download_receipt",
        headers = linkedMapOf("Accept" to Constants.NATIVE_ACCEPT),
        response = ResponseKind.BYTES,
    )
    val FULL_DEBT_AMOUNT: Endpoint = get("/v1/full_debt_amount")

    val CARD_LIMITS: Endpoint = get("/v1/limits")
    val CARD_CREDENTIALS: Endpoint = get("/v1/card_credentials", clientLevel = true)
    val AVAILABLE_CARDS: Endpoint = get("/v1/available_cards")

    val ACTIVE_LOANS: Endpoint = get("/v1/active_loans")
    val CREDIT_PAYMENT_SCHEDULE: Endpoint = get("/v1/credit/payment_schedule")
    val CREDIT_RATING: Endpoint = get("/v1/credit_rating")
    val SUBSCRIPTIONS: Endpoint = get("/v1/subscription/all", clientLevel = true)
    val SUBSCRIPTION_BILLS: Endpoint = get("/v1/subscription/all_bills", clientLevel = true)
    val MERCHANT_SUBSCRIPTIONS: Endpoint = get("/subscriptions/merchant/v2/subscriptions")
    val INVOICES_TO_PAY: Endpoint = get("/v1/cm/invoices_to_pay", clientLevel = true)
    val PAYMENT_TEMPLATES: Endpoint = get("/v1/templates", clientLevel = true)
    val AUTOPAYMENTS: Endpoint = get("/v1/autopayments", clientLevel = true)
    val PAYMENT_SHORTCUTS: Endpoint = get("/v2/shortcuts", Constants.SHORTCUTS_API)
    val SBP_SUBSCRIPTIONS: Endpoint = get("/v1/sbp/subscription/list", clientLevel = true)
    val SBP_ME2ME: Endpoint = get("/v1/get_sbp_cache", params = linkedMapOf("me2meOnly" to "true"))
    val CONTACTS: Endpoint = post("/v1/contact/list")
    val CLIENT_OFFERS: Endpoint = get("/v1/client_offer_essences", clientLevel = true)
    val SERVICES: Endpoint = get("/v1/services")
    val BUNDLES: Endpoint = get("/bundles/api/v1/allBundles", Constants.COMMON_GW)
    val MANAGER_INFO: Endpoint = get("/v1/manager_info", clientLevel = true)
    val SHARED_RESOURCES: Endpoint = get("/v1/list_shared_resources")
    val SHARED_RESOURCES_OWNED: Endpoint = get("/v1/list_owner_shared_resources")
    val BUSINESS_ACCOUNT_INFO: Endpoint = get("/v1/get_business_account_info")
    val GIFTS: Endpoint = get("/v1/gift/for_recipient")
    val APPOINTMENTS: Endpoint = get("/appointment/v1/deliveries/active")

    val FINHEALTH_PRESETS: Endpoint = get("/finhealth/v2/settings/accounts/presets/default")
    val FINHEALTH_BALANCE_TOTAL: Endpoint = get("/finhealth/v2/metric/balance/total")
    val FINHEALTH_BALANCE_TURNOVER: Endpoint = get("/finhealth/v2/metric/balance/turnover")
    val FINHEALTH_INVEST_TURNOVER: Endpoint = get("/finhealth/v2/metric/invest/turnover")

    val INVESTBOX_ACCOUNTS: Endpoint = get("/investbox/api/account/all", Constants.INVEST_API)
    val INVESTBOX_YIELD: Endpoint = get("/investbox/api/product/yield", Constants.INVEST_API)
    val INVESTBOX_OFFERS: Endpoint =
        get("/investbox/deposit/api/investdeposit/offers/info", Constants.INVEST_GW)
    val BROKER_MARGIN: Endpoint = get("/broker-api/portfolio/margin-attributes", Constants.INVEST_API)
    val PENSION_PROFILE: Endpoint = get("/pension/person/api/v2/client/profile", Constants.INVEST_GW)
    val PORTFOLIO_STATISTICS: Endpoint =
        get("/ca-portfolio/api/v1/user/portfolio/statistics", Constants.INVEST_GW)
    val INVEST_OPERATIONS: Endpoint = get("/ca-operations/api/v1/user/operations", Constants.INVEST_GW)
    val PURCHASED_SECURITIES: Endpoint =
        get("/invest-portfolio/portfolios/purchased-securities", Constants.INVEST_GW)

    val BANK_DOCUMENTS: Endpoint = get(
        "/v3/cx-evolution-api/documents/get-document-list",
        Constants.DOCUMENTS_API,
        headers = linkedMapOf("X-Api-Version" to "v2"),
    )
    val BANK_DOCUMENT: Endpoint = get(
        "/v1/cx-evolution-api/documents/get-document",
        Constants.DOCUMENTS_API,
        response = ResponseKind.BYTES,
    )
    val PAYMENT_RECEIPT_PDF: Endpoint = get(
        "/v1/payment_receipt_pdf",
        headers = linkedMapOf("Accept" to Constants.NATIVE_ACCEPT),
        response = ResponseKind.BYTES,
    )

    val RECIPIENT_REQUISITES: Endpoint = get("/v1/get_requisites", clientLevel = true)
    val BANK_INFO: Endpoint = get("/v1/bank_info")
    val PROVIDER_GROUPS: Endpoint = get("/providers/providers/groups/filter")
    val PROVIDERS_BY_IDS: Endpoint = get("/providers/compatible/filter")
    val PROVIDERS_PAGE: Endpoint = get(
        "/providers/compatible/page",
        params = linkedMapOf("frontendFeatureFlag" to "SHAWithSubs"),
    )
    val PAYMENT_QR_RESOLVE: Endpoint = post(
        "/providers/providers/qr/resolve",
        params = linkedMapOf(
            "fullInfo" to "true",
            "frontendFeatureFlag" to "SHAWithSubs",
        ),
        body = BodyKind.JSON,
    )
    val PAYMENT_COMMISSION: Endpoint = post("/v1/payment_commission", body = BodyKind.FORM)
    val PAY: Endpoint = post("/v1/pay", body = BodyKind.FORM)
    val CONFIRM: Endpoint = post("/v1/confirm", body = BodyKind.FORM)
}
