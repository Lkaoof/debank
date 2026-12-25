package dev.debank.core.protocol

import java.util.Locale
import java.util.UUID

/** The phone presented to the bank's anti-fraud checks, mirrored from `device.py`. */
data class DeviceProfile(
    val screenWidth: Int = 1260,
    val screenHeight: Int = 2736,
    val language: String = "ru-CY",
    val timezoneOffsetMinutes: Int = 180,
    val model: String = "iPhone18,4",
    val latitude: String = "55.751244",
    val longitude: String = "37.618423",
) {
    fun payBlock(): Map<String, String> = linkedMapOf(
        "colorDepth" to "24",
        "debug" to "0",
        "emulator" to "0",
        "jailbreak" to "false",
        "javaEnabled" to "false",
        "javaScriptEnabled" to "true",
        "notificationUrl" to "https://api.t-bank-app.ru/v1/3ds",
        "device_screen_height" to screenHeight.toString(),
        "device_screen_width" to screenWidth.toString(),
        "language" to language,
        "timezone" to timezoneOffsetMinutes.toString(),
    )

    fun credentialsFingerprint(): String {
        val tz = timezoneOffsetMinutes.toString().trimStart('+', '-')
        return "${mobileUserAgent()}###${screenWidth}x${screenHeight}x32###-${tz}###false###false###"
    }

    companion object {
        fun mobileUserAgent(): String {
            val parts = Constants.APP_VERSION.split('.')
            val major = parts.getOrNull(0)?.toIntOrNull() ?: 0
            val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
            val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
            val build = major * 1_000_000 + minor * 10_000 + patch * 1_000
            return "iPhone/iOS(${Constants.IOS_VERSION})/TCSMB/${Constants.APP_VERSION}($build)"
        }

        fun newDeviceId(): String = UUID.randomUUID().toString().uppercase(Locale.ROOT)

        fun authFingerprint(deviceId: String): String {
            val blob = linkedMapOf<String, Any?>(
                "identifierForVendor" to deviceId,
                "tDeviceId" to deviceId,
                "mobileDeviceOs" to "iOS",
                "systemVersion" to "17.5.1",
                "appVersion" to Constants.APP_VERSION,
                "bundleId" to "com.idamob.tinkoff.android",
                "timeZoneName" to "Europe/Moscow",
                "language" to "ru",
                "root_flag" to "false",
                "jailbreak" to "false",
                "emulator" to 0,
                "debug" to 0,
                "lockedDevice" to 1,
                "autologinUsed" to false,
                "screenWidth" to 390,
                "screenHeight" to 844,
                "screenResolution" to "1170*2532",
                "screenDpi" to 3,
                "systemFontSize" to 17,
                "labelFontSize" to 17,
                "frontCameraAvailable" to true,
                "backCameraAvailable" to true,
                "userAgent" to "iPhone/iOS(17.5.1)/TCSMB",
                "deviceModel" to "iPhone",
                "vendor" to "t_ios",
                "platform" to "ios",
                "randomId" to UUID.randomUUID().toString().replace("-", ""),
            )
            return PyJson.dumpsCompact(blob)
        }
    }
}
