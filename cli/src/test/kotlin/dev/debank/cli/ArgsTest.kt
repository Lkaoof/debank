package dev.debank.cli

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.file.Paths

class ArgsTest {
    @Test
    fun `parses pay-phone options and flags`() {
        val parsed = CliArgs.parse(
            arrayOf(
                "pay-phone",
                "--phone", "+79990001122",
                "--amount", "100.50",
                "--account", "acc-1",
                "--bank", "0",
                "--message", "hello world",
                "--key", "42",
                "--yes",
            ),
        )!!
        assertThat(parsed.name).isEqualTo("pay-phone")
        assertThat(parsed.value("phone")).isEqualTo("+79990001122")
        assertThat(parsed.value("amount")).isEqualTo("100.50")
        assertThat(parsed.value("account")).isEqualTo("acc-1")
        assertThat(parsed.value("bank")).isEqualTo("0")
        assertThat(parsed.value("message")).isEqualTo("hello world")
        assertThat(parsed.value("key")).isEqualTo("42")
        assertThat(parsed.flag("yes")).isTrue()
    }

    @Test
    fun `supports inline equals values`() {
        val parsed = CliArgs.parse(arrayOf("receipt", "--payment-id=pay-1", "--out=/tmp/r.pdf"))!!
        assertThat(parsed.require("payment-id")).isEqualTo("pay-1")
        assertThat(parsed.value("out")).isEqualTo("/tmp/r.pdf")
    }

    @Test
    fun `reconcile alias maps to pay-retry`() {
        val parsed = CliArgs.parse(arrayOf("reconcile", "--key", "7", "--yes"))!!
        assertThat(parsed.name).isEqualTo("pay-retry")
        assertThat(parsed.require("key")).isEqualTo("7")
        assertThat(parsed.flag("yes")).isTrue()
    }

    @Test
    fun `pay-qr field option is repeatable`() {
        val parsed = CliArgs.parse(
            arrayOf(
                "pay-qr",
                "--qr", "ST0001|Name=Test|Sum=1000",
                "--field", "account=40702810123456789012",
                "--field", "comment=rent",
                "--nds", "322",
                "--group", "ЖКХ",
            ),
        )!!
        assertThat(parsed.all("field")).containsExactly("account=40702810123456789012", "comment=rent").inOrder()
        assertThat(parsed.value("nds")).isEqualTo("322")
        assertThat(parsed.value("group")).isEqualTo("ЖКХ")
        assertThat(parsed.flag("yes")).isFalse()
    }

    @Test
    fun `global session works before and after command`() {
        val before = CliArgs.parse(arrayOf("--session", "/tmp/a.json", "status"))!!
        assertThat(before.value("session")).isEqualTo("/tmp/a.json")
        assertThat(CliArgs.resolveSessionPath(before)).isEqualTo(Paths.get("/tmp/a.json").toAbsolutePath().normalize())

        val after = CliArgs.parse(arrayOf("status", "--session=/tmp/b.json"))!!
        assertThat(after.value("session")).isEqualTo("/tmp/b.json")

        val inlineBefore = CliArgs.parse(arrayOf("--session=/tmp/c.json", "accounts"))!!
        assertThat(inlineBefore.value("session")).isEqualTo("/tmp/c.json")
    }

    @Test
    fun `default session expands tilde under home`() {
        val parsed = CliArgs.parse(arrayOf("status"))!!
        val expected = Paths.get(System.getProperty("user.home"), ".config/debank/session.json")
            .toAbsolutePath().normalize()
        assertThat(CliArgs.resolveSessionPath(parsed)).isEqualTo(expected)
    }

    @Test
    fun `attempts file lives next to session`() {
        val session = Paths.get("/tmp/debank-test/session.json")
        assertThat(CliArgs.attemptsPath(session))
            .isEqualTo(Paths.get("/tmp/debank-test/session.json.attempts.json"))
    }

    @Test
    fun `help returns null`() {
        assertThat(CliArgs.parse(arrayOf("--help"))).isNull()
        assertThat(CliArgs.parse(arrayOf("pay-phone", "--help"))).isNull()
        assertThat(CliArgs.parse(arrayOf("help"))).isNull()
        assertThat(CliArgs.usage()).contains("pay-retry")
    }

    @Test
    fun `unknown command and option are usage errors`() {
        assertThrows(UsageException::class.java) { CliArgs.parse(arrayOf("bogus")) }
        assertThrows(UsageException::class.java) { CliArgs.parse(arrayOf("status", "--bogus")) }
        assertThrows(UsageException::class.java) { CliArgs.parse(arrayOf("status", "extra")) }
        assertThrows(UsageException::class.java) { CliArgs.parse(arrayOf("pay-phone", "--phone", "+79990001122", "--amount", "1", "--yes=1")) }
    }

    @Test
    fun `missing required option and value are usage errors`() {
        assertThrows(UsageException::class.java) { CliArgs.parse(arrayOf("pay-phone", "--phone", "+79990001122")) }
        assertThrows(UsageException::class.java) { CliArgs.parse(arrayOf("status", "--session")) }
        assertThrows(UsageException::class.java) { CliArgs.parse(arrayOf("pay-retry")) }
        assertThrows(UsageException::class.java) { CliArgs.parse(emptyArray()) }
    }
}
