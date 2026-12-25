package dev.debank.app

import android.util.Log

/**
 * Debug-only QR resolve diagnostics. The release variant replaces this file
 * with a no-op, so release builds contain no logging calls for network/QR data.
 */
internal fun qrResolveDiagnostics(message: String) {
    if (Log.isLoggable("DebankQR", Log.DEBUG)) {
        Log.d("DebankQR", message)
    }
}
