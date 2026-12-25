package dev.debank.core.auth

import dev.debank.core.protocol.Credentials
import dev.debank.core.protocol.DeviceProfile
import dev.debank.core.protocol.wideCookie
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val MAX_TOKEN_AGE_SECONDS = 6000
private const val EXPIRY_MARGIN_SECONDS = 600

data class TokenGrant(
    val accessToken: String,
    val refreshToken: String? = null,
    val expiresIn: Int? = null,
    val sessionId: String? = null,
)

data class SessionState(
    val deviceId: String,
    val fingerprint: String,
    val sessionId: String = "",
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresIn: Int = 7199,
    val mintedAt: Double? = null,
    val ssoCookies: Map<String, String> = emptyMap(),
) {
    val authenticated: Boolean
        get() = sessionId.isNotEmpty() && accessToken.isNotEmpty()

    val canRelogin: Boolean
        get() = ssoCookies.isNotEmpty()

    fun needsMint(nowSeconds: Double): Boolean {
        val minted = mintedAt ?: return true
        val maxAge = minOf(
            MAX_TOKEN_AGE_SECONDS.toDouble(),
            maxOf(60.0, (expiresIn - EXPIRY_MARGIN_SECONDS).toDouble()),
        )
        return nowSeconds - minted > maxAge
    }

    fun credentials(): Credentials = Credentials(
        sessionId = sessionId,
        accessToken = accessToken,
        deviceId = deviceId,
        cookie = wideCookie(ssoCookies),
    )

    fun withGrant(
        grant: TokenGrant,
        nowSeconds: Double,
        ssoCookies: Map<String, String>? = null,
    ): SessionState {
        var next = copy(accessToken = grant.accessToken, mintedAt = nowSeconds)
        if (!grant.refreshToken.isNullOrEmpty()) {
            next = next.copy(refreshToken = grant.refreshToken)
        }
        if (grant.expiresIn != null && grant.expiresIn != 0) {
            next = next.copy(expiresIn = grant.expiresIn)
        }
        if (!grant.sessionId.isNullOrEmpty()) {
            next = next.copy(sessionId = grant.sessionId)
        }
        if (ssoCookies != null) {
            next = next.copy(ssoCookies = ssoCookies.toMap())
        }
        return next
    }

    /** Serialize to the snake_case storage shape used by the Python reference. */
    fun toStorageJson(): String {
        val obj = buildJsonObject {
            put("device_id", deviceId)
            put("fingerprint", fingerprint)
            put("session_id", sessionId)
            put("access_token", accessToken)
            put("refresh_token", refreshToken)
            put("expires_in", expiresIn)
            put("minted_at", mintedAt?.let { JsonPrimitive(it) } ?: JsonNull)
            put(
                "sso_cookies",
                buildJsonObject {
                    for ((name, value) in ssoCookies) {
                        put(name, JsonPrimitive(value))
                    }
                },
            )
        }
        return obj.toString()
    }

    companion object {
        fun newDevice(): SessionState {
            val deviceId = DeviceProfile.newDeviceId()
            return SessionState(
                deviceId = deviceId,
                fingerprint = DeviceProfile.authFingerprint(deviceId),
            )
        }

        fun fromStorageJson(json: String): SessionState {
            val root = Json.parseToJsonElement(json) as? JsonObject
                ?: throw IllegalArgumentException("session storage is not a JSON object")
            val deviceId = root["device_id"].storageString()
                ?: throw IllegalArgumentException("session storage is missing device_id")
            val fingerprint = root["fingerprint"].storageString()
                ?: throw IllegalArgumentException("session storage is missing fingerprint")
            val sso = (root["sso_cookies"] as? JsonObject)?.entries?.associate { (name, value) ->
                name to (value.storageString() ?: "")
            } ?: emptyMap()
            return SessionState(
                deviceId = deviceId,
                fingerprint = fingerprint,
                sessionId = root["session_id"].storageString() ?: "",
                accessToken = root["access_token"].storageString() ?: "",
                refreshToken = root["refresh_token"].storageString() ?: "",
                expiresIn = root["expires_in"].storageString()?.toIntOrNull() ?: 7199,
                mintedAt = root["minted_at"].storageString()?.toDoubleOrNull(),
                ssoCookies = sso,
            )
        }
    }
}

private fun Any?.storageString(): String? {
    val primitive = this as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null
    return primitive.content
}
