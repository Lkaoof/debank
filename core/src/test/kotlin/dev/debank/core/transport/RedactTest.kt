package dev.debank.core.transport

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RedactTest {
    @Test
    fun `masks query and form credentials`() {
        val text = "GET https://api.t-bank-app.ru/x?sessionid=secret-1&access_token=tok-2&refresh_token=ref-3&code=abc-4&token=tok-5&x=1"
        val redacted = Redact.redact(text)
        assertThat(redacted).contains("sessionid=***")
        assertThat(redacted).contains("access_token=***")
        assertThat(redacted).contains("refresh_token=***")
        assertThat(redacted).contains("code=***")
        assertThat(redacted).contains("token=***")
        assertThat(redacted).contains("x=1")
        for (secret in listOf("secret-1", "tok-2", "ref-3", "abc-4", "tok-5")) {
            assertThat(redacted).doesNotContain(secret)
        }
    }

    @Test
    fun `masks phone password pin and secretValue fields`() {
        val text = "phone=79991234567&password=hunter2&pin=1234&secretValue=s3cr3t"
        val redacted = Redact.redact(text)
        for (secret in listOf("79991234567", "hunter2", "1234", "s3cr3t")) {
            assertThat(redacted).doesNotContain(secret)
        }
        assertThat(redacted).contains("phone=***")
        assertThat(redacted).contains("password=***")
        assertThat(redacted).contains("pin=***")
        assertThat(redacted).contains("secretValue=***")
    }

    @Test
    fun `masks quoted JSON values and bearer tokens`() {
        val text = """{"access_token":"tok-value","refresh_token":"ref-value","code":"code-value","token":"token-value","phone":"79990001122","password":"pw-value","pin":"987654","secretValue":"sv-value","Authorization":"Bearer abc.def"}"""
        val redacted = Redact.redact(text)
        for (secret in listOf("tok-value", "ref-value", "code-value", "token-value", "79990001122", "pw-value", "987654", "sv-value", "abc.def")) {
            assertThat(redacted).doesNotContain(secret)
        }
        assertThat(redacted).contains("\"access_token\":\"***\"")
    }

    @Test
    fun `masks quoted key value pairs`() {
        val redacted = Redact.redact("token=\"secret\"&sessionid='hidden'")
        assertThat(redacted).doesNotContain("secret")
        assertThat(redacted).doesNotContain("hidden")
        assertThat(redacted).contains("token=***")
        assertThat(redacted).contains("sessionid=***")
    }

    @Test
    fun `leaves unrelated parameters untouched`() {
        val text = "resultCode=OK&appVersion=7.31.6&origin=mobile&session_state=keep"
        assertThat(Redact.redact(text)).isEqualTo(text)
    }
}
