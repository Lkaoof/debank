package dev.debank.app.feature.operations

/**
 * Formats the account identifier shown on the operation detail screen.
 * Short ids are shown as-is; long account ids are truncated to their last 4
 * characters so the full identifier is never exposed in the UI.
 */
fun operationAccountLabel(accountId: String): String {
    val trimmed = accountId.trim()
    return when {
        trimmed.isEmpty() -> "—"
        trimmed.length <= 8 -> trimmed
        else -> "…" + trimmed.takeLast(4)
    }
}

/**
 * Defensive card label for operation detail: masks anything that still looks
 * like a card number and keeps already-masked values readable.
 */
fun operationCardLabel(cardMasked: String): String =
    dev.debank.app.util.MoneyFormat.maskCardNumber(cardMasked)
