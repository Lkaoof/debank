package dev.debank.core.protocol

/** Minimal, secret-free checks for downloaded PDF payloads. */
object Pdf {
    private val HEADER = "%PDF-".toByteArray(Charsets.US_ASCII)
    private const val HEADER_WINDOW = 1024

    /** PDF readers accept the `%PDF-` marker anywhere in the first 1024 bytes. */
    fun isPdf(bytes: ByteArray): Boolean {
        if (bytes.size < HEADER.size) return false
        val lastStart = minOf(bytes.size - HEADER.size, HEADER_WINDOW - HEADER.size)
        for (start in 0..lastStart) {
            var matches = true
            for (i in HEADER.indices) {
                if (bytes[start + i] != HEADER[i]) {
                    matches = false
                    break
                }
            }
            if (matches) return true
        }
        return false
    }

    /**
     * Short, safe classification of a non-PDF body. Never includes response
     * text, headers or any content that could carry secrets.
     */
    fun describe(bytes: ByteArray): String {
        if (bytes.isEmpty()) return "empty"
        if (isPdf(bytes)) return "pdf"
        var index = 0
        if (
            bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            index = 3
        }
        while (index < bytes.size && bytes[index].isAsciiWhitespace()) index++
        if (index >= bytes.size) return "blank"
        return when (bytes[index].toInt().toChar()) {
            '{', '[' -> "json"
            '<' -> "html"
            else -> if (isMostlyPrintable(bytes)) "text" else "binary"
        }
    }

    private fun Byte.isAsciiWhitespace(): Boolean {
        val value = toInt() and 0xFF
        return value == 0x20 || value in 0x09..0x0D
    }

    private fun isMostlyPrintable(bytes: ByteArray): Boolean {
        val limit = minOf(bytes.size, 256)
        var printable = 0
        for (i in 0 until limit) {
            val value = bytes[i].toInt() and 0xFF
            if (value == 0x09 || value == 0x0A || value == 0x0D || value in 0x20..0x7E) {
                printable++
            }
        }
        return printable * 10 >= limit * 9
    }
}
