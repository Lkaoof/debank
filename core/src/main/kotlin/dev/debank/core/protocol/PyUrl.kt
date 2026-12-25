package dev.debank.core.protocol

/**
 * Python-compatible percent encoding (`urllib.parse.quote` / `quote_plus` /
 * `urlencode`). The pay HMAC covers these exact bytes, so the safe set and
 * uppercase hex escapes must match CPython.
 */
object PyUrl {
    private const val ALWAYS_SAFE =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_.-~"
    private const val HEX = "0123456789ABCDEF"

    fun quote(s: String, safe: String = "/"): String = encode(s, safe, plusForSpace = false)

    fun quotePlus(s: String, safe: String = ""): String = encode(s, safe, plusForSpace = true)

    fun encodeQuery(params: Map<String, String>, safe: String = ""): String =
        params.entries.joinToString("&") { (key, value) ->
            "${quotePlus(key, safe)}=${quotePlus(value, safe)}"
        }

    private fun encode(s: String, safe: String, plusForSpace: Boolean): String {
        val bytes = s.toByteArray(Charsets.UTF_8)
        val out = StringBuilder(bytes.size)
        for (byte in bytes) {
            val b = byte.toInt() and 0xFF
            val c = b.toChar()
            if (b < 0x80 && (ALWAYS_SAFE.indexOf(c) >= 0 || safe.indexOf(c) >= 0)) {
                out.append(c)
            } else if (plusForSpace && b == 0x20) {
                out.append('+')
            } else {
                out.append('%')
                out.append(HEX[b shr 4])
                out.append(HEX[b and 0x0F])
            }
        }
        return out.toString()
    }
}
