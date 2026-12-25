package dev.debank.app.feature.settings

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SettingsFormatTest {
    @Test
    fun maskDeviceId_shortensLongIdentifiers() {
        assertThat(maskDeviceId("1234567890abcdef")).isEqualTo("12345678…")
    }

    @Test
    fun maskDeviceId_keepsShortIdentifiers() {
        assertThat(maskDeviceId("12345678")).isEqualTo("12345678")
        assertThat(maskDeviceId("")).isEqualTo("")
    }

    @Test
    fun mintedAtSecondsToMillis_convertsValidTimestamp() {
        assertThat(mintedAtSecondsToMillis(1_735_000_000.5)).isEqualTo(1_735_000_000_500L)
        assertThat(mintedAtSecondsToMillis(1_735_000_000.0)).isEqualTo(1_735_000_000_000L)
    }

    @Test
    fun mintedAtSecondsToMillis_returnsNullForMissingOrInvalidValues() {
        assertThat(mintedAtSecondsToMillis(null)).isNull()
        assertThat(mintedAtSecondsToMillis(0.0)).isNull()
        assertThat(mintedAtSecondsToMillis(-1.0)).isNull()
        assertThat(mintedAtSecondsToMillis(Double.NaN)).isNull()
        assertThat(mintedAtSecondsToMillis(Double.POSITIVE_INFINITY)).isNull()
    }
}
