package dev.debank.cli

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.util.Comparator

class AttemptsTest {
    private fun withTempDir(block: (Path) -> Unit) {
        val dir = Files.createTempDirectory("debank-cli-attempts")
        try {
            block(dir)
        } finally {
            val stream = Files.walk(dir)
            try {
                stream.sorted(Comparator.reverseOrder<Path>()).forEach { Files.deleteIfExists(it) }
            } finally {
                stream.close()
            }
        }
    }

    private fun sampleAttempt(key: String, status: String = "unknown"): Attempt = Attempt(
        key = key,
        createdAt = "2026-01-01T10:00:00Z",
        status = status,
        summary = AttemptSummary(
            kind = "phone",
            recipient = "Иван И. — T-Bank (+79990001122)",
            sourceAccount = "acc-1",
            amount = "10.00 RUB",
            commission = "0.50 RUB",
            total = "10.50 RUB",
            provider = "p2p-anybank",
        ),
        payParameters = buildJsonObject {
            put("provider", "p2p-anybank")
            put("currency", "RUB")
            put("account", "acc-1")
            put("moneyAmount", 10.5)
            put("providerFields", buildJsonObject {
                put("pointer", "+79990001122")
                put("message", "Привет")
            })
            put("isTransferStatus", "false")
        },
        pending = PendingInfo("ticket-1", "pay", "SMSBYID", 4, "pay-1"),
    )

    @Test
    fun `round trips attempt and preserves pay parameter order`() {
        withTempDir { dir ->
            val store = AttemptsStore(CliArgs.attemptsPath(dir.resolve("session.json")))
            assertThat(store.path.fileName.toString()).isEqualTo("session.json.attempts.json")
            assertThat(store.load()).isEmpty()

            val attempt = sampleAttempt("1001")
            store.put(attempt)

            val loaded = store.get("1001")
            assertThat(loaded).isEqualTo(attempt)
            assertThat(loaded!!.payParameters.keys.toList())
                .isEqualTo(attempt.payParameters.keys.toList())
            assertThat(loaded.pending?.codeLength).isEqualTo(4)
            assertThat(loaded.pending?.ticket).isEqualTo("ticket-1")
        }
    }

    @Test
    fun `putting a second attempt keeps earlier attempts`() {
        withTempDir { dir ->
            val store = AttemptsStore(dir.resolve("session.json.attempts.json"))
            store.put(sampleAttempt("1"))
            store.put(sampleAttempt("2", status = "pending"))
            store.put(sampleAttempt("1").copy(status = "completed", paymentId = "p-1", pending = null))

            val all = store.load()
            assertThat(all.keys).containsExactly("1", "2").inOrder()
            assertThat(all["1"]!!.status).isEqualTo("completed")
            assertThat(all["1"]!!.paymentId).isEqualTo("p-1")
            assertThat(all["1"]!!.pending).isNull()
            assertThat(all["2"]!!.status).isEqualTo("pending")
        }
    }

    @Test
    fun `attempts file is owner-only`() {
        withTempDir { dir ->
            val path = dir.resolve("session.json.attempts.json")
            if (!Files.getFileStore(dir).supportsFileAttributeView("posix")) return@withTempDir
            val store = AttemptsStore(path)
            store.put(sampleAttempt("1"))
            val permissions = Files.getPosixFilePermissions(path)
            assertThat(permissions).containsExactly(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE,
            )
            assertThat(PosixFilePermissions.toString(permissions)).isEqualTo("rw-------")
        }
    }

    @Test
    fun `map to json and back preserves wire types`() {
        val params = linkedMapOf<String, Any?>(
            "provider" to "p2p-anybank",
            "moneyAmount" to 1000L,
            "fraction" to 10.5,
            "nested" to linkedMapOf<String, Any?>("a" to "b", "count" to 2L),
        )
        val json = mapToJsonObject(params)
        assertThat(json.keys.toList()).isEqualTo(listOf("provider", "moneyAmount", "fraction", "nested"))
        assertThat((json["moneyAmount"] as JsonPrimitive).content).isEqualTo("1000")

        val back = jsonToAny(json) as Map<*, *>
        assertThat(back.keys.toList()).isEqualTo(listOf("provider", "moneyAmount", "fraction", "nested"))
        assertThat(back["provider"]).isEqualTo("p2p-anybank")
        assertThat(back["moneyAmount"]).isEqualTo(1000L)
        assertThat(back["fraction"]).isEqualTo(10.5)
        val nested = back["nested"] as Map<*, *>
        assertThat(nested.keys.toList()).isEqualTo(listOf("a", "count"))
        assertThat(nested["a"]).isEqualTo("b")
        assertThat(nested["count"]).isEqualTo(2L)
    }
}
