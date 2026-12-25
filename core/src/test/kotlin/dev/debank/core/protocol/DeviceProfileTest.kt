package dev.debank.core.protocol

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class DeviceProfileTest {
    @Test
    fun mobileUserAgentMatchesPython() {
        assertThat(DeviceProfile.mobileUserAgent())
            .isEqualTo("iPhone/iOS(26.5.2)/TCSMB/7.31.6(7316000)")
    }

    @Test
    fun payBlockOrderAndValues() {
        val block = DeviceProfile().payBlock()
        assertThat(block.keys.toList()).containsExactly(
            "colorDepth",
            "debug",
            "emulator",
            "jailbreak",
            "javaEnabled",
            "javaScriptEnabled",
            "notificationUrl",
            "device_screen_height",
            "device_screen_width",
            "language",
            "timezone",
        ).inOrder()
        assertThat(block["notificationUrl"]).isEqualTo("https://api.t-bank-app.ru/v1/3ds")
        assertThat(block["device_screen_height"]).isEqualTo("2736")
        assertThat(block["device_screen_width"]).isEqualTo("1260")
        assertThat(block["timezone"]).isEqualTo("180")
    }

    @Test
    fun credentialsFingerprintMatchesPython() {
        assertThat(DeviceProfile().credentialsFingerprint()).isEqualTo(
            "iPhone/iOS(26.5.2)/TCSMB/7.31.6(7316000)###1260x2736x32###-180###false###false###"
        )
        assertThat(DeviceProfile(timezoneOffsetMinutes = -180).credentialsFingerprint())
            .contains("###1260x2736x32###-180###")
    }

    @Test
    fun authFingerprintShape() {
        val raw = DeviceProfile.authFingerprint("DEVICE-ID")
        val obj = Fixtures.parse(raw).jsonObject
        assertThat(obj.getValue("identifierForVendor").jsonPrimitive.content)
            .isEqualTo("DEVICE-ID")
        assertThat(obj.getValue("tDeviceId").jsonPrimitive.content).isEqualTo("DEVICE-ID")
        assertThat(obj.getValue("emulator").jsonPrimitive.content).isEqualTo("0")
        assertThat(obj.getValue("autologinUsed").jsonPrimitive.content).isEqualTo("false")
        assertThat(obj.getValue("frontCameraAvailable").jsonPrimitive.content).isEqualTo("true")
        val randomId = obj.getValue("randomId").jsonPrimitive.content
        assertThat(randomId).matches("[0-9a-f]{32}")
        assertThat(raw).startsWith("{\"identifierForVendor\":\"DEVICE-ID\",\"tDeviceId\":")
    }

    @Test
    fun newDeviceIdIsUppercaseUuid() {
        assertThat(DeviceProfile.newDeviceId())
            .matches("[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}")
    }
}
