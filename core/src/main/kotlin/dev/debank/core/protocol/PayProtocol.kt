package dev.debank.core.protocol

import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Signed `/v1/pay` and confirmation request construction from `pay.py`. */
object PayProtocol {
    const val FORM_CONTENT_TYPE = "application/x-www-form-urlencoded; charset=utf-8;"

    private val VERSIONED_PATH = Regex("(/v\\d+.*)$")

    fun sign(key: String, method: String, path: String, query: String, body: String): String {
        val match = VERSIONED_PATH.find(path)
        val signedPath = match?.groupValues?.get(1) ?: path
        val message = listOf(method, signedPath, query, body)
            .filter { it.isNotEmpty() }
            .joinToString("\n")
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val digest = mac.doFinal(message.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(digest)
    }

    fun encodePayParameters(device: DeviceProfile, payParameters: Map<String, Any?>): String {
        val payload = PyUrl.quote(PyJson.dumps(payParameters))
        return "${PyUrl.encodeQuery(device.payBlock())}&payParameters=$payload"
    }

    fun buildPayRequest(
        creds: Credentials,
        device: DeviceProfile,
        payParameters: Map<String, Any?>,
    ): HttpRequest {
        val queryParams = linkedMapOf<String, String>()
        queryParams.putAll(nativeQuery(creds))
        queryParams.putAll(device.payBlock())
        val query = PyUrl.encodeQuery(queryParams, safe = "%/,:")
        val body = encodePayParameters(device, payParameters)
        val headers = linkedMapOf<String, String>()
        headers.putAll(nativeHeaders(Endpoints.PAY.host))
        headers["Accept"] = Constants.NATIVE_ACCEPT
        headers["Authorization"] = "Bearer ${creds.accessToken}"
        headers["x-api-signature"] =
            sign(creds.sessionId, "POST", Endpoints.PAY.path, query, body)
        headers["Content-Type"] = FORM_CONTENT_TYPE
        if (creds.cookie.isNotEmpty()) {
            headers["Cookie"] = creds.cookie
        }
        return HttpRequest(
            method = "POST",
            url = "${Endpoints.PAY.host}${Endpoints.PAY.path}?$query",
            headers = headers,
            body = body.toByteArray(Charsets.UTF_8),
        )
    }

    fun buildConfirmRequest(
        creds: Credentials,
        device: DeviceProfile,
        ticket: String,
        code: String,
        initialOperation: String,
        confirmationType: String,
    ): HttpRequest {
        val fields = linkedMapOf(
            "deviceId" to creds.deviceId,
            "initialOperation" to initialOperation,
            "confirmationType" to confirmationType,
            "appVersion" to Constants.APP_VERSION,
            "mobile_device_model" to device.model,
            "mobile_device_os_version" to Constants.IOS_VERSION,
            "secretValue" to code,
            "root_flag" to "false",
            "screen_height" to device.screenHeight.toString(),
            "appName" to Constants.APP_NAME,
            "fingerprint" to device.credentialsFingerprint(),
            "connectionType" to Constants.CONNECTION_TYPE,
            "device_type" to "phone",
            "origin" to Constants.ORIGIN,
            "screen_dpi" to "3",
            "device_location_availability" to "when_user",
            "mobile_device_os" to "iOS",
            "longitude" to device.longitude,
            "latitude" to device.latitude,
            "platform" to Constants.PLATFORM,
            "initialOperationTicket" to ticket,
            "screen_width" to device.screenWidth.toString(),
        )
        val query = PyUrl.encodeQuery(
            linkedMapOf(
                "sessionid" to creds.sessionId,
                "ccc" to "true",
                "cpswc" to "true",
            )
        )
        val headers = linkedMapOf(
            "Content-Type" to FORM_CONTENT_TYPE,
            "Accept" to Constants.NATIVE_ACCEPT,
            "X-Lang" to "ru",
            "Accept-Language" to "ru",
            "User-Agent" to DeviceProfile.mobileUserAgent(),
        )
        if (creds.cookie.isNotEmpty()) {
            headers["Cookie"] = creds.cookie
        }
        return HttpRequest(
            method = "POST",
            url = "${Endpoints.CONFIRM.host}${Endpoints.CONFIRM.path}?$query",
            headers = headers,
            body = PyUrl.encodeQuery(fields).toByteArray(Charsets.UTF_8),
        )
    }
}
