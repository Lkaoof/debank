package dev.debank.core.protocol

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class OidcTest {
    private val cookies = linkedMapOf(
        "SSO_CONVERSATION_CSRF" to "csrf",
        "SSO_SESSION" to "sso",
        "api_sso_id" to "sso-id",
    )

    @Test
    fun codeGrantContinuesLoginConversation() {
        val request = Oidc.codeGrantRequest("code-1", "DEVICE-ID", cookies)
        assertThat(request.url)
            .isEqualTo("https://id.t-bank-app.ru/auth/token/mobile?ccc=true&cpswc=true")
        assertThat(request.headers["Authorization"]).startsWith("Basic ")
        assertThat(request.headers["Cookie"])
            .isEqualTo("SSO_CONVERSATION_CSRF=csrf; SSO_SESSION=sso; api_sso_id=sso-id")
        assertThat(request.headers).doesNotContainKey("x-lang")
        val form = parseEncodedForm(request.body.toString(Charsets.UTF_8))
        assertThat(form["grant_type"]).isEqualTo("authorization_code")
        assertThat(form["code"]).isEqualTo("code-1")
        assertThat(form["redirect_uri"]).isEqualTo("mobile://")
    }

    @Test
    fun refreshGrantSendsOnlyWideCookiesAndFingerprint() {
        val request = Oidc.refreshGrantRequest(
            "refresh-1",
            "DEVICE-ID",
            "{\"f\":1}",
            cookies,
        )
        assertThat(request.url).isEqualTo("https://id.t-bank-app.ru/auth/token/mobile")
        assertThat(request.headers["Authorization"]).startsWith("Basic ")
        assertThat(request.headers["Cookie"]).isEqualTo("api_sso_id=sso-id")
        assertThat(request.headers["x-lang"]).isEqualTo("ru")
        val form = parseEncodedForm(request.body.toString(Charsets.UTF_8))
        assertThat(form["grant_type"]).isEqualTo("refresh_token")
        assertThat(form["refresh_token"]).isEqualTo("refresh-1")
        assertThat(form["fingerprint"]).isEqualTo("{\"f\":1}")
    }

    @Test
    fun bothGrantsIdentifyTheAppAlike() {
        val code = parseEncodedForm(
            Oidc.codeGrantRequest("c", "DEVICE-ID", emptyMap()).body.toString(Charsets.UTF_8)
        )
        val refresh = parseEncodedForm(
            Oidc.refreshGrantRequest("r", "DEVICE-ID", "f", emptyMap()).body.toString(Charsets.UTF_8)
        )
        val commonCode = code.filterKeys { it !in setOf("grant_type", "code", "redirect_uri") }
        val commonRefresh = refresh.filterKeys {
            it !in setOf("grant_type", "refresh_token", "fingerprint")
        }
        assertThat(commonCode).isEqualTo(commonRefresh)
    }

    @Test
    fun authorizeRequestCarriesCompactClaims() {
        val request = Oidc.authorizeRequest("DEVICE-ID", "state-1", cookies)
        assertThat(request.method).isEqualTo("GET")
        assertThat(request.body.size).isEqualTo(0)
        val query = queryParams(request.url)
        assertThat(query["claims"]).isEqualTo(
            "{\"id_token\":{\"given_name\":{\"essential\":true}," +
                "\"phone_number\":{\"essential\":true},\"picture\":{\"essential\":true}," +
                "\"api_sso_id\":{\"essential\":true}}}"
        )
        assertThat(query["client_version"]).isEqualTo(Constants.CLIENT_VERSION)
        assertThat(query["device_id"]).isEqualTo("DEVICE-ID")
        assertThat(query["vendor"]).isEqualTo(Constants.VENDOR)
        assertThat(request.headers["Cookie"])
            .isEqualTo("SSO_CONVERSATION_CSRF=csrf; SSO_SESSION=sso; api_sso_id=sso-id")
        assertThat(request.headers).doesNotContainKey("Content-Type")
    }

    @Test
    fun cookieHeaderJoinsAllCookiesInMapOrder() {
        assertThat(Oidc.cookieHeader(cookies))
            .isEqualTo("SSO_CONVERSATION_CSRF=csrf; SSO_SESSION=sso; api_sso_id=sso-id")
        assertThat(Oidc.cookieHeader(emptyMap())).isEqualTo("")
    }
}
