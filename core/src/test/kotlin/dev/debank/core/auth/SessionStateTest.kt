package dev.debank.core.auth

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class SessionStateTest {
    @Test
    fun `new device is unauthenticated with random id and fingerprint`() {
        val first = SessionState.newDevice()
        val second = SessionState.newDevice()
        assertThat(first.deviceId).matches("[0-9A-F-]{36}")
        assertThat(first.fingerprint).contains(first.deviceId)
        assertThat(first.authenticated).isFalse()
        assertThat(first.canRelogin).isFalse()
        assertThat(first.needsMint(1_700_000_000.0)).isTrue()
        assertThat(second.deviceId).isNotEqualTo(first.deviceId)
    }

    @Test
    fun `authenticated and canRelogin reflect state contents`() {
        assertThat(testState().authenticated).isTrue()
        assertThat(testState().canRelogin).isTrue()
        assertThat(testState().copy(sessionId = "").authenticated).isFalse()
        assertThat(testState().copy(accessToken = "").authenticated).isFalse()
        assertThat(testState().copy(ssoCookies = emptyMap()).canRelogin).isFalse()
    }

    @Test
    fun `needsMint uses capped lifetime with a margin`() {
        val now = 1_700_000_000.0
        assertThat(testState(now).copy(mintedAt = null).needsMint(now)).isTrue()
        // expires_in 7199 -> min(6000, max(60, 6599)) = 6000
        assertThat(testState(now).copy(mintedAt = 0.0).needsMint(6000.0)).isFalse()
        assertThat(testState(now).copy(mintedAt = 0.0).needsMint(6000.001)).isTrue()
        // expires_in 1000 -> max(60, 400) = 400
        assertThat(testState(now).copy(mintedAt = 0.0, expiresIn = 1000).needsMint(400.0)).isFalse()
        assertThat(testState(now).copy(mintedAt = 0.0, expiresIn = 1000).needsMint(400.1)).isTrue()
        // expires_in 100 -> max(60, -500) = 60
        assertThat(testState(now).copy(mintedAt = 0.0, expiresIn = 100).needsMint(60.0)).isFalse()
        assertThat(testState(now).copy(mintedAt = 0.0, expiresIn = 100).needsMint(61.0)).isTrue()
        // expires_in 10000 -> min(6000, 9400) = 6000
        assertThat(testState(now).copy(mintedAt = 0.0, expiresIn = 10000).needsMint(6000.0)).isFalse()
    }

    @Test
    fun `credentials include wide cookies only`() {
        val state = testState().copy(
            ssoCookies = mapOf(
                "SSO_SESSION" to "secret",
                "api_sso_id" to "id",
                "__P__wuid" to "wuid",
                "sso_used" to "1",
            ),
        )
        val creds = state.credentials()
        assertThat(creds.sessionId).isEqualTo("session-1")
        assertThat(creds.accessToken).isEqualTo("access-1")
        assertThat(creds.deviceId).isEqualTo("DEVICE-ID")
        assertThat(creds.cookie).isEqualTo("__P__wuid=wuid; api_sso_id=id; sso_used=1")
    }

    @Test
    fun `withGrant replaces tokens and keeps missing fields`() {
        val state = testState(now = 100.0)
        val updated = state.withGrant(
            TokenGrant(accessToken = "access-2", expiresIn = 1000, sessionId = "session-2"),
            nowSeconds = 200.0,
        )
        assertThat(updated.accessToken).isEqualTo("access-2")
        assertThat(updated.refreshToken).isEqualTo("refresh-1")
        assertThat(updated.expiresIn).isEqualTo(1000)
        assertThat(updated.sessionId).isEqualTo("session-2")
        assertThat(updated.mintedAt).isEqualTo(200.0)
        assertThat(updated.ssoCookies).isEqualTo(state.ssoCookies)

        val rotated = state.withGrant(
            TokenGrant(
                accessToken = "a3",
                refreshToken = "refresh-3",
                expiresIn = 0,
                sessionId = "",
            ),
            nowSeconds = 300.0,
            ssoCookies = mapOf("SSO_SESSION" to "new"),
        )
        assertThat(rotated.refreshToken).isEqualTo("refresh-3")
        assertThat(rotated.expiresIn).isEqualTo(7199)
        assertThat(rotated.sessionId).isEqualTo("session-1")
        assertThat(rotated.ssoCookies).containsExactly("SSO_SESSION", "new")
    }

    @Test
    fun `storage JSON is snake_case and round-trips`() {
        val state = testState(now = 123.5)
        val raw = state.toStorageJson()
        val obj = Json.parseToJsonElement(raw).jsonObject
        assertThat(obj.keys).containsExactly(
            "device_id",
            "fingerprint",
            "session_id",
            "access_token",
            "refresh_token",
            "expires_in",
            "minted_at",
            "sso_cookies",
        ).inOrder()
        assertThat(obj["device_id"]!!.jsonPrimitive.content).isEqualTo("DEVICE-ID")
        assertThat(obj["access_token"]!!.jsonPrimitive.content).isEqualTo("access-1")
        assertThat(obj["refresh_token"]!!.jsonPrimitive.content).isEqualTo("refresh-1")
        assertThat(obj["expires_in"]!!.jsonPrimitive.content).isEqualTo("7199")
        assertThat(obj["minted_at"]!!.jsonPrimitive.content).isEqualTo("123.5")
        assertThat(obj["sso_cookies"]!!.jsonObject["SSO_SESSION"]!!.jsonPrimitive.content).isEqualTo("sso")
        assertThat(SessionState.fromStorageJson(raw)).isEqualTo(state)

        val unauthenticated = SessionState.newDevice()
        assertThat(unauthenticated.toStorageJson()).contains("\"minted_at\":null")
        assertThat(SessionState.fromStorageJson(unauthenticated.toStorageJson())).isEqualTo(unauthenticated)

        val withNull = SessionState.fromStorageJson(
            """{"device_id":"D","fingerprint":"F","minted_at":null,"extra":"ignored"}""",
        )
        assertThat(withNull.deviceId).isEqualTo("D")
        assertThat(withNull.expiresIn).isEqualTo(7199)
        assertThat(withNull.mintedAt).isNull()
        assertThat(
            Json.parseToJsonElement(
                SessionState(deviceId = "D", fingerprint = "F", mintedAt = null).toStorageJson(),
            ).jsonObject["minted_at"],
        ).isEqualTo(JsonNull)
    }
}
