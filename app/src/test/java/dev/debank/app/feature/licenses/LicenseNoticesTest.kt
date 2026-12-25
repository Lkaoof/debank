package dev.debank.app.feature.licenses

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LicenseNoticesTest {
    @Test
    fun thirdPartyLicenses_areNonEmptyWithFieldsFilled() {
        assertThat(thirdPartyLicenses).isNotEmpty()
        for (entry in thirdPartyLicenses) {
            assertThat(entry.name).isNotEmpty()
            assertThat(entry.version).isNotEmpty()
            assertThat(entry.license).isEqualTo("Apache-2.0")
            assertThat(entry.copyright).isNotEmpty()
        }
    }

    @Test
    fun thirdPartyLicenses_includeCoreRuntimeDependencies() {
        val names = thirdPartyLicenses.map { it.name }.toSet()
        assertThat(names).containsAtLeast(
            "Kotlin Standard Library",
            "Jetpack Compose (UI, Foundation, Runtime, Material3)",
            "AndroidX Room",
            "AndroidX CameraX",
            "OkHttp",
            "ZXing Core",
        )
        assertThat(names.none { it.contains("JUnit") || it.contains("Truth") }).isTrue()
    }

    @Test
    fun apacheLicenseText_isComplete() {
        assertThat(APACHE_2_0_LICENSE).contains("Apache License")
        assertThat(APACHE_2_0_LICENSE).contains("Version 2.0, January 2004")
        assertThat(APACHE_2_0_LICENSE).contains("END OF TERMS AND CONDITIONS")
        assertThat(APACHE_2_0_LICENSE).contains("limitations under the License.")
    }
}
