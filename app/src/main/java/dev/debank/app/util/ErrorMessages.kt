package dev.debank.app.util

import dev.debank.app.data.documents.PdfTooLargeException
import dev.debank.core.api.UnexpectedResponseException
import dev.debank.core.errors.ApiException
import dev.debank.core.errors.ConfirmationPendingException
import dev.debank.core.errors.InvalidPdfException
import dev.debank.core.errors.LoginException
import dev.debank.core.errors.NotAuthenticatedException
import dev.debank.core.errors.SessionExpiredException
import dev.debank.core.errors.TransportException
import dev.debank.core.errors.ValidationException
import dev.debank.core.protocol.Envelope
import dev.debank.core.transport.Redact

/** Maps exceptions from :core to short Russian user-facing messages. */
object ErrorMessages {
    private const val SESSION_EXPIRED_MESSAGE = "Сессия истекла. Войдите снова."
    private const val LOGIN_FALLBACK = "Не удалось войти. Проверьте данные и попробуйте снова."
    private const val GENERIC_MESSAGE = "Произошла ошибка. Попробуйте ещё раз."

    private val SESSION_CODES = setOf(
        "NOT_AUTHORIZED",
        "SESSION_EXPIRED",
        "SESSION_NOT_FOUND",
        "NO_SESSION",
        "UNAUTHORIZED",
        "INVALID_SESSION",
        "REAUTH",
        "DEVICE_LINK_REMOVED",
        "invalid_grant",
        "invalid_token",
    )

    fun userMessage(error: Throwable): String = when (error) {
        is ValidationException -> when (error.code) {
            "INVALID_PHONE" -> "Введите российский номер телефона"
            "INVALID_AMOUNT" -> "Проверьте сумму"
            else -> "Проверьте введённые данные."
        }

        is TransportException ->
            "Нет соединения с банком. Проверьте интернет и повторите."

        is SessionExpiredException, is NotAuthenticatedException -> SESSION_EXPIRED_MESSAGE

        is ConfirmationPendingException -> "Требуется подтверждение операции."

        is LoginException -> safeText(error.bankMessage) ?: LOGIN_FALLBACK

        is ApiException -> safeText(error.bankMessage)
            ?: "Ошибка банка (код ${Redact.redact(error.code)})"

        is InvalidPdfException -> invalidPdfMessage(error)

        is PdfTooLargeException -> "PDF слишком большой для загрузки на устройстве."

        is UnexpectedResponseException -> "Банк вернул ответ в неожиданном формате (${
            safeText(error.shape) ?: "unknown"
        })."

        else -> GENERIC_MESSAGE
    }

    /** True when the error means the stored session is no longer usable. */
    fun isSessionExpired(error: Throwable): Boolean = when (error) {
        is SessionExpiredException, is NotAuthenticatedException -> true
        is ApiException -> error.code in SESSION_CODES || Envelope.isSessionError(error.code)
        else -> false
    }

    private fun invalidPdfMessage(error: InvalidPdfException): String {
        val details = listOfNotNull(
            error.httpStatus?.let { "HTTP $it" },
            safeText(error.contentType.orEmpty())?.takeIf { it.isNotEmpty() },
            pdfShapeLabel(error.shape),
        ).joinToString(", ")
        return if (details.isEmpty()) {
            "Банк вернул ответ не в формате PDF."
        } else {
            "Банк вернул ответ не в формате PDF ($details)."
        }
    }

    private fun pdfShapeLabel(shape: String): String? = when (shape.trim().lowercase()) {
        "", "unknown" -> null
        "empty", "blank" -> "пустой ответ"
        "json" -> "JSON"
        "html" -> "HTML"
        "text" -> "текст"
        "binary" -> "двоичные данные"
        else -> safeText(shape)
    }

    private fun safeText(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return Redact.redact(trimmed)
    }
}

fun userMessage(error: Throwable): String = ErrorMessages.userMessage(error)

fun isSessionExpired(error: Throwable): Boolean = ErrorMessages.isSessionExpired(error)
