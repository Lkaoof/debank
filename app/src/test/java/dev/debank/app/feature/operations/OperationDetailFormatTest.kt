package dev.debank.app.feature.operations

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class OperationDetailFormatTest {
    @Test
    fun `keeps short account ids and truncates long ones to last four`() {
        assertThat(operationAccountLabel("")).isEqualTo("—")
        assertThat(operationAccountLabel("   ")).isEqualTo("—")
        assertThat(operationAccountLabel("acc-1")).isEqualTo("acc-1")
        assertThat(operationAccountLabel(" 12345678 ")).isEqualTo("12345678")
        assertThat(operationAccountLabel("40817810099910004321")).isEqualTo("…4321")
    }

    @Test
    fun `masks card labels defensively`() {
        assertThat(operationCardLabel("**** 1234")).isEqualTo("**** 1234")
        assertThat(operationCardLabel("4276 1234 5678 9012")).isEqualTo("**** 9012")
        assertThat(operationCardLabel("  1234  ")).isEqualTo("**** 1234")
        assertThat(operationCardLabel("")).isEqualTo("—")
    }
}
