package dev.debank.core.api

import dev.debank.core.errors.TBankException
import dev.debank.core.errors.ValidationException
import dev.debank.core.model.Recipient

/** The amount is not positive or is outside the payment's limits. */
class InvalidAmountException(message: String) : ValidationException("INVALID_AMOUNT", message)

/** Payment fields do not match the provider's schema. */
class ProviderFieldsInvalidException(
    val providerId: String,
    val problems: List<String>,
) : ValidationException("PROVIDER_FIELDS_INVALID", "$providerId: ${problems.joinToString("; ")}")

/** No account can be charged implicitly; set `sourceAccount` on the order. */
class NoSourceAccountException(message: String) : ValidationException("NO_SOURCE_ACCOUNT", message)

/** The provider is not in the catalogue. */
class ProviderNotFoundException(message: String) : ValidationException("PROVIDER_NOT_FOUND", message)

/** The bank answered successfully but not in the shape this library expects. */
class UnexpectedResponseException(val path: String, val shape: String) :
    TBankException("$path: unexpected response shape: $shape", "UNEXPECTED_RESPONSE")

/** The phone is neither a T-Bank client nor registered in SBP. */
class RecipientNotFoundException(message: String) : TBankException(message, "RECIPIENT_NOT_FOUND")

/** The phone maps to several banks and none is the default. */
class AmbiguousRecipientException(
    val phone: String,
    val candidates: List<Recipient>,
) : TBankException("$phone maps to ${candidates.size} accounts; choose one explicitly", "AMBIGUOUS_RECIPIENT")
