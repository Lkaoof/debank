package dev.debank.cli

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.UUID

/** Human-readable summary persisted with a payment attempt. */
data class AttemptSummary(
    val kind: String,
    val recipient: String,
    val sourceAccount: String,
    val amount: String,
    val commission: String,
    val total: String,
    val provider: String = "",
)

/** Confirmation state persisted when the bank asks for a one-time code. */
data class PendingInfo(
    val ticket: String,
    val initialOperation: String,
    val confirmationType: String,
    val codeLength: Int,
    val paymentId: String,
)

/**
 * A payment attempt stored before `/v1/pay` is called so an outcome-unknown
 * payment can be resent with the exact same payParameters and idempotency key.
 */
data class Attempt(
    val key: String,
    val createdAt: String,
    val status: String,
    val summary: AttemptSummary,
    val payParameters: JsonObject,
    val paymentId: String = "",
    val pending: PendingInfo? = null,
)

object AttemptJson {
    fun encode(attempt: Attempt): JsonObject = buildJsonObject {
        put("key", attempt.key)
        put("createdAt", attempt.createdAt)
        put("status", attempt.status)
        put(
            "summary",
            buildJsonObject {
                put("kind", attempt.summary.kind)
                put("recipient", attempt.summary.recipient)
                put("sourceAccount", attempt.summary.sourceAccount)
                put("amount", attempt.summary.amount)
                put("commission", attempt.summary.commission)
                put("total", attempt.summary.total)
                put("provider", attempt.summary.provider)
            },
        )
        put("payParameters", attempt.payParameters)
        if (attempt.paymentId.isNotEmpty()) put("paymentId", attempt.paymentId)
        attempt.pending?.let { pending ->
            put(
                "pending",
                buildJsonObject {
                    put("ticket", pending.ticket)
                    put("initialOperation", pending.initialOperation)
                    put("confirmationType", pending.confirmationType)
                    put("codeLength", pending.codeLength)
                    put("paymentId", pending.paymentId)
                },
            )
        }
    }

    fun decode(obj: JsonObject): Attempt {
        val key = obj.text("key") ?: throw IllegalArgumentException("missing key")
        val createdAt = obj.text("createdAt") ?: ""
        val status = obj.text("status") ?: "pending"
        val summaryObj = obj["summary"] as? JsonObject
            ?: throw IllegalArgumentException("missing summary")
        val summary = AttemptSummary(
            kind = summaryObj.text("kind") ?: "",
            recipient = summaryObj.text("recipient") ?: "",
            sourceAccount = summaryObj.text("sourceAccount") ?: "",
            amount = summaryObj.text("amount") ?: "",
            commission = summaryObj.text("commission") ?: "",
            total = summaryObj.text("total") ?: "",
            provider = summaryObj.text("provider") ?: "",
        )
        val payParameters = obj["payParameters"] as? JsonObject
            ?: throw IllegalArgumentException("missing payParameters")
        val pending = (obj["pending"] as? JsonObject)?.let { p ->
            PendingInfo(
                ticket = p.text("ticket") ?: "",
                initialOperation = p.text("initialOperation") ?: "pay",
                confirmationType = p.text("confirmationType") ?: "",
                codeLength = p.text("codeLength")?.toIntOrNull() ?: 0,
                paymentId = p.text("paymentId") ?: "",
            )
        }
        return Attempt(
            key = key,
            createdAt = createdAt,
            status = status,
            summary = summary,
            payParameters = payParameters,
            paymentId = obj.text("paymentId") ?: "",
            pending = pending,
        )
    }
}

/** Attempts file stored next to the session file with 0600 permissions. */
class AttemptsStore(val path: Path) {
    fun load(): LinkedHashMap<String, Attempt> {
        if (!Files.exists(path)) return LinkedHashMap()
        val text = try {
            String(Files.readAllBytes(path), Charsets.UTF_8)
        } catch (e: Exception) {
            throw CliException("cannot read attempts file $path: ${e.message}")
        }
        if (text.isBlank()) return LinkedHashMap()
        val parsed = try {
            Json.parseToJsonElement(text)
        } catch (e: Exception) {
            throw CliException("attempts file $path is not valid JSON")
        }
        val root = parsed as? JsonObject
            ?: throw CliException("attempts file $path is not a JSON object")
        val attemptsObj = root["attempts"] as? JsonObject ?: return LinkedHashMap()
        val result = LinkedHashMap<String, Attempt>()
        for ((key, element) in attemptsObj) {
            val obj = element as? JsonObject
                ?: throw CliException("attempts file $path has an invalid entry '$key'")
            val attempt = try {
                AttemptJson.decode(obj)
            } catch (e: Exception) {
                throw CliException("attempts file $path has an invalid entry '$key': ${e.message}")
            }
            result[key] = attempt
        }
        return result
    }

    fun save(attempts: Map<String, Attempt>) {
        val root = buildJsonObject {
            put("version", 1)
            put(
                "attempts",
                buildJsonObject {
                    for ((key, attempt) in attempts) {
                        put(key, AttemptJson.encode(attempt))
                    }
                },
            )
        }
        writePrivate(path, root.toString())
    }

    fun get(key: String): Attempt? = load()[key]

    fun put(attempt: Attempt) {
        val all = load()
        all[attempt.key] = attempt
        save(all)
    }
}

private fun JsonObject.text(key: String): String? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    return (element as? JsonPrimitive)?.content
}

private fun writePrivate(path: Path, text: String) {
    val absolute = path.toAbsolutePath()
    absolute.parent?.let { Files.createDirectories(it) }
    val tmp = path.resolveSibling("${path.fileName}.${UUID.randomUUID()}.tmp")
    try {
        Files.deleteIfExists(tmp)
        try {
            Files.createFile(
                tmp,
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")),
            )
        } catch (_: UnsupportedOperationException) {
            Files.createFile(tmp)
        }
        val bytes = text.toByteArray(Charsets.UTF_8)
        FileChannel.open(tmp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use { channel ->
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) {
                channel.write(buffer)
            }
            channel.force(true)
        }
        try {
            Files.move(
                tmp,
                path,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING)
        }
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
        } catch (_: UnsupportedOperationException) {
        }
    } catch (e: Throwable) {
        try {
            Files.deleteIfExists(tmp)
        } catch (_: Exception) {
        }
        throw e
    }
}

/** Convert payParameters (Map/List/String/Number/Boolean/null) to JSON preserving order. */
fun anyToJson(value: Any?): JsonElement = when (value) {
    null -> JsonNull
    is JsonElement -> value
    is String -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is Map<*, *> -> buildJsonObject {
        for ((key, item) in value) {
            put(key.toString(), anyToJson(item))
        }
    }
    is Iterable<*> -> JsonArray(value.map(::anyToJson))
    is Array<*> -> JsonArray(value.map(::anyToJson))
    else -> JsonPrimitive(value.toString())
}

fun mapToJsonObject(map: Map<String, Any?>): JsonObject =
    anyToJson(map) as? JsonObject ?: JsonObject(emptyMap())

/** Inverse of [anyToJson]: JSON numbers become Long/Double so PyJson emits the same text. */
fun jsonToAny(element: JsonElement): Any? = when (element) {
    is JsonNull -> null
    is JsonPrimitive -> when {
        element.isString -> element.content
        element.content == "true" -> true
        element.content == "false" -> false
        element.content.contains('.') || element.content.contains('e') || element.content.contains('E') ->
            element.content.toDoubleOrNull() ?: element.content
        else -> element.content.toLongOrNull() ?: element.content
    }
    is JsonObject -> {
        val out = LinkedHashMap<String, Any?>()
        for ((key, value) in element) {
            out[key] = jsonToAny(value)
        }
        out
    }
    is JsonArray -> element.map(::jsonToAny)
}
