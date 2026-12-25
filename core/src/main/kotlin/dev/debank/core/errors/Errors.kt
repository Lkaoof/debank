package dev.debank.core.errors

/** Base class of all errors raised by :core. */
open class TBankException(
    message: String,
    val code: String = "",
    val status: Int? = null,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/** The request failed before a bank response could be read: network, TLS or timeout. */
open class TransportException(
    message: String,
    code: String = "TRANSPORT",
    cause: Throwable? = null,
) : TBankException(message, code, null, cause)

/** The bank answered 2xx but the body is not valid JSON. */
class UnreadableResponseException(val httpStatus: Int, message: String) :
    TransportException(message, "UNREADABLE_RESPONSE")

/** The bank rejected a request. */
open class ApiException(code: String, message: String = "", status: Int? = null) :
    TBankException(if (message.isNotEmpty()) "$code: $message" else code, code, status) {
    val bankMessage: String = message
}

/** The session could not be renewed automatically; log in again. */
class SessionExpiredException(code: String, message: String = "", status: Int? = null) :
    ApiException(code, message, status)

/** The bank rejected a login step. */
class LoginException(code: String, message: String = "", status: Int? = null) :
    ApiException(code, message, status)

/** The bank asks for a one-time code (SMS or PIN) before the payment completes. */
data class PendingConfirmation(
    val ticket: String,
    val initialOperation: String,
    val confirmationType: String,
    val codeLength: Int,
    val paymentId: String,
)

class ConfirmationPendingException(code: String, message: String, val pending: PendingConfirmation) :
    TBankException(if (message.isNotEmpty()) "$code: $message" else code, code)

/** A payment request failed in a way that does not tell whether it was executed. */
class PaymentOutcomeUnknownException(val idempotencyKey: String, cause: Throwable) :
    TBankException("payment $idempotencyKey: outcome unknown (${cause.message})", "OUTCOME_UNKNOWN", null, cause)

/** Input was rejected before contacting the bank (INVALID_PHONE, INVALID_AMOUNT, ...). */
open class ValidationException(code: String, message: String) : TBankException(message, code)

/** The bank answered 2xx but the body (or decoded payload) is not a PDF. */
class InvalidPdfException(
    val shape: String = "unknown",
    val httpStatus: Int? = null,
    val contentType: String? = null,
) : TBankException(
    buildString {
        append("not a PDF")
        if (shape.isNotBlank()) append(": $shape")
        if (httpStatus != null) append(", HTTP $httpStatus")
        if (!contentType.isNullOrBlank()) append(", $contentType")
    },
    "INVALID_PDF",
    httpStatus,
)

/** The request needs a session but none is loaded; log in first. */
class NotAuthenticatedException(message: String = "no session; complete the login flow first") :
    TBankException(message, "NOT_AUTHENTICATED")
