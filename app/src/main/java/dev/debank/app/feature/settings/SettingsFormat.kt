package dev.debank.app.feature.settings

private const val DEVICE_ID_VISIBLE_CHARS = 8

/** Shows only a short prefix of the device identifier; the full value is not a UI secret but not needed either. */
internal fun maskDeviceId(deviceId: String): String =
    if (deviceId.length > DEVICE_ID_VISIBLE_CHARS) {
        deviceId.take(DEVICE_ID_VISIBLE_CHARS) + "…"
    } else {
        deviceId
    }

/** Converts `SessionState.mintedAt` (epoch seconds) to epoch milliseconds, or null if absent. */
internal fun mintedAtSecondsToMillis(mintedAt: Double?): Long? {
    if (mintedAt == null || !mintedAt.isFinite() || mintedAt <= 0.0) return null
    return (mintedAt * 1000.0).toLong()
}
