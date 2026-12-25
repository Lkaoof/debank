package dev.debank.core.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.net.URLDecoder
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal object Fixtures {
    private val json = Json { ignoreUnknownKeys = true }

    fun text(name: String): String {
        val loader = Fixtures::class.java.classLoader
        val stream = loader.getResourceAsStream("fixtures/$name.json")
            ?: error("missing test fixture fixtures/$name.json")
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    fun obj(name: String): JsonObject = parse(text(name)).jsonObject

    fun parse(raw: String): JsonElement = json.parseToJsonElement(raw)
}

@Suppress("UNCHECKED_CAST")
internal inline fun <reified T : Throwable> expectThrows(block: () -> Unit): T {
    try {
        block()
    } catch (e: Throwable) {
        if (T::class.java.isInstance(e)) return e as T
        throw AssertionError(
            "expected ${T::class.java.name} but got ${e::class.java.name}: ${e.message}",
            e,
        )
    }
    throw AssertionError("expected ${T::class.java.name} but nothing was thrown")
}

internal fun rawQuery(url: String): String = url.substringAfter('?', "")

internal fun parseEncodedForm(encoded: String): Map<String, String> {
    val result = linkedMapOf<String, String>()
    if (encoded.isEmpty()) return result
    for (part in encoded.split('&')) {
        if (part.isEmpty()) continue
        val eq = part.indexOf('=')
        val rawKey = if (eq < 0) part else part.substring(0, eq)
        val rawValue = if (eq < 0) "" else part.substring(eq + 1)
        val key = URLDecoder.decode(rawKey, Charsets.UTF_8)
        val value = URLDecoder.decode(rawValue, Charsets.UTF_8)
        // Python's parse_qsl drops blank values unless keep_blank_values=True.
        if (value.isEmpty()) continue
        result[key] = value
    }
    return result
}

internal fun queryParams(url: String): Map<String, String> = parseEncodedForm(rawQuery(url))

internal fun JsonElement.stringList(): List<String> =
    this.let { element ->
        (element as kotlinx.serialization.json.JsonArray).map {
            (it as kotlinx.serialization.json.JsonPrimitive).content
        }
    }

internal fun JsonObject.asAnyMap(): Map<String, Any?> {
    val result = linkedMapOf<String, Any?>()
    for ((key, value) in this) {
        result[key] = value
    }
    return result
}

internal fun hmacSha256Base64(key: String, message: String): String {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
    return Base64.getEncoder().encodeToString(mac.doFinal(message.toByteArray(Charsets.UTF_8)))
}
