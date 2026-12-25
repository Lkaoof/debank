package dev.debank.cli

import dev.debank.core.api.AmbiguousRecipientException
import dev.debank.core.api.LEGAL_PROVIDER
import dev.debank.core.api.RecipientNotFoundException
import dev.debank.core.api.payFields
import dev.debank.core.auth.LoginOutcome
import dev.debank.core.client.TBankClient
import dev.debank.core.errors.ValidationException
import dev.debank.core.model.BillPayment
import dev.debank.core.model.LegalTransfer
import dev.debank.core.model.Money
import dev.debank.core.model.PaymentOrder
import dev.debank.core.model.Period
import dev.debank.core.model.Provider
import dev.debank.core.model.Recipient
import dev.debank.core.model.SbpTransfer
import dev.debank.core.protocol.Formats
import dev.debank.core.protocol.PaymentQr
import dev.debank.core.protocol.QrProtocol
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class Commands(
    private val client: TBankClient,
    private val io: ConsoleIO,
    private val attempts: AttemptsStore,
    private val sessionPath: Path,
) {
    private val runner = PaymentRunner(client, attempts, io)

    suspend fun dispatch(parsed: ParsedCommand): Int = when (parsed.name) {
        "login" -> login(parsed)
        "status" -> status(parsed)
        "accounts" -> accounts(parsed)
        "operations" -> operations(parsed)
        "receipt" -> receipt(parsed)
        "resolve-phone" -> resolvePhone(parsed)
        "qr-resolve" -> qrResolve(parsed)
        "pay-phone" -> payPhone(parsed)
        "pay-qr" -> payQr(parsed)
        "pay-retry" -> payRetry(parsed)
        "logout" -> logout(parsed)
        else -> throw UsageException("unknown command '${parsed.name}'")
    }

    private suspend fun login(parsed: ParsedCommand): Int {
        val phone = parsed.require("phone")
        val flow = client.login()
        var outcome: LoginOutcome = flow.start(phone)
        while (true) {
            val challenge = outcome as? LoginOutcome.Challenge ?: break
            val step = challenge.step
            val prompt = when (step) {
                "otp" -> "SMS code: "
                "totp" -> "Authenticator code: "
                "password" -> "Password: "
                "pin" -> "PIN: "
                else -> {
                    println("Unsupported login step '$step'. Complete this login in the official T-Bank app and try again.")
                    return 1
                }
            }
            println("Challenge: $step")
            val value = io.readSecret(prompt)
            outcome = flow.submit(value)
        }
        val completed = outcome as? LoginOutcome.Completed
            ?: throw CliException("login did not complete", 1)
        println("OK: logged in (device ${completed.state.deviceId})")
        return 0
    }

    private suspend fun status(parsed: ParsedCommand): Int {
        val state = client.sessions.state
        if (state == null) {
            println("authenticated: no")
            println("session file: $sessionPath (not found)")
            return 0
        }
        println("authenticated: ${if (state.authenticated) "yes" else "no"}")
        println("device id: ${state.deviceId}")
        val minted = state.mintedAt
        if (minted == null) {
            println("token: not minted")
        } else {
            val now = System.currentTimeMillis() / 1000.0
            val age = (now - minted).coerceAtLeast(0.0)
            val maxAge = minOf(6000.0, maxOf(60.0, (state.expiresIn - 600).toDouble()))
            println(
                "token minted: ${Format.formatIso(minted)} " +
                    "(age ${age.toLong()}s, expiresIn ${state.expiresIn}s, " +
                    "refresh after ${maxAge.toLong()}s, needs refresh: ${state.needsMint(now)})",
            )
        }
        println("can relogin silently: ${if (state.canRelogin) "yes" else "no"}")
        return 0
    }

    private suspend fun accounts(parsed: ParsedCommand): Int {
        val list = client.accounts.all()
        if (list.isEmpty()) {
            println("No accounts.")
            return 0
        }
        for (account in list) {
            val currency = account.currency?.name ?: account.balance?.currency ?: "RUB"
            val balance = account.balance?.let { Format.money(it.value, it.currency.ifEmpty { currency }) } ?: "—"
            println(
                "Account ${account.id} [${account.accountType.ifEmpty { "?" }}/${account.status.ifEmpty { "?" }}] " +
                    account.name,
            )
            println("  balance: $balance")
            val cards = account.allCards
            if (cards.isEmpty()) {
                println("  cards: none")
            } else {
                for (card in cards) {
                    val label = listOf(card.name, card.paymentSystem, card.status)
                        .filter { it.isNotBlank() }
                        .joinToString(", ")
                    val suffix = if (label.isNotEmpty()) " ($label)" else ""
                    println("  card: ${Format.maskCard(card.cardNumber)}$suffix")
                }
            }
        }
        return 0
    }

    private suspend fun operations(parsed: ParsedCommand): Int {
        val daysRaw = parsed.value("days") ?: "30"
        val days = daysRaw.toIntOrNull()
            ?: throw UsageException("--days must be a positive integer")
        if (days <= 0) throw UsageException("--days must be a positive integer")
        val operations = client.operations.history(Period.lastDays(days))
        if (operations.isEmpty()) {
            println("No operations in the last $days days.")
            return 0
        }
        for (op in operations) {
            println(
                "${Format.formatTime(op.time)}  ${Format.signedAmount(op)}  " +
                    "${op.status.ifEmpty { "—" }}  ${op.description.ifEmpty { "(no description)" }}  " +
                    "account=${op.account}",
            )
        }
        return 0
    }

    private suspend fun receipt(parsed: ParsedCommand): Int {
        val paymentId = parsed.require("payment-id")
        val out = Paths.get(parsed.require("out")).toAbsolutePath().normalize()
        val bytes = client.documents.receiptPdf(paymentId)
        out.parent?.let { Files.createDirectories(it) }
        Files.write(out, bytes)
        println("Saved receipt (${bytes.size} bytes) to $out")
        return 0
    }

    private suspend fun resolvePhone(parsed: ParsedCommand): Int {
        val phone = parsed.require("phone")
        val candidates = client.payments.resolveRecipient(phone)
        if (candidates.isEmpty()) {
            println("No recipients found for $phone.")
            return 0
        }
        println("Recipients for $phone:")
        candidates.forEachIndexed { index, recipient ->
            println(Format.recipientLine(index, recipient))
        }
        return 0
    }

    private suspend fun qrResolve(parsed: ParsedCommand): Int {
        val qrText = readQr(parsed)
        if (!QrProtocol.looksResolvableQr(qrText)) {
            println(UNSUPPORTED_QR_MESSAGE)
            return 1
        }
        val resolution = client.payments.providers.resolveQr(qrText)
        val providers = resolution.providers
        if (providers.isEmpty()) {
            println(UNSUPPORTED_QR_MESSAGE)
            return 1
        }
        if (QrProtocol.isGostPaymentQr(qrText)) {
            val qr = parseGostQr(qrText)
            println("QR format: ${qr.format}")
            println("QR hash: ${qr.hash}")
            println("QR amount: ${qr.amount?.let { Format.money(it) } ?: "(not specified)"}")
            if (qr.requisites.isNotEmpty()) {
                println("QR requisites:")
                for ((key, value) in qr.requisites) {
                    println("  $key: $value")
                }
            }
        }
        resolution.amount?.let { amount ->
            println("Resolved amount: ${Format.money(amount.value, amount.currency)}")
        }
        println("Providers:")
        for (provider in providers) {
            println(Format.providerLine(provider))
            for (line in Format.providerFieldLines(provider)) {
                println(line)
            }
        }
        return 0
    }

    private suspend fun payPhone(parsed: ParsedCommand): Int {
        val phone = parsed.require("phone")
        val amount = parseAmount(parsed.require("amount"))
        val account = parsed.value("account")
        val message = parsed.value("message") ?: ""
        val candidates = client.payments.resolveRecipient(phone)
        val recipient = selectRecipient(phone, candidates, parsed.value("bank"))
        val order = SbpTransfer(
            phone = phone,
            amount = amount,
            message = message,
            recipient = recipient,
            sourceAccount = account,
        )
        val prepared = client.payments.prepare(order)
        val key = parsed.value("key") ?: client.payments.newIdempotencyKey()
        val label = buildString {
            append(recipient.maskedName.ifEmpty { "(name hidden)" })
            append(" — ")
            append(recipient.bankName.ifEmpty { if (recipient.isTbank) "T-Bank" else "SBP" })
            append(" (")
            append(recipient.phone)
            append(")")
        }
        val summary = buildAttemptSummary(order, prepared, label)
        return runner.run(prepared, key, summary, parsed.flag("yes"))
    }

    private suspend fun payQr(parsed: ParsedCommand): Int {
        val qrText = readQr(parsed)
        if (!QrProtocol.looksResolvableQr(qrText)) {
            throw CliException(UNSUPPORTED_QR_MESSAGE, 1)
        }
        val resolution = client.payments.providers.resolveQr(qrText)
        val providers = resolution.providers
        if (providers.isEmpty()) {
            throw CliException(UNSUPPORTED_QR_MESSAGE, 1)
        }
        val fieldOverrides = parseFieldOverrides(parsed.all("field"))
        val account = parsed.value("account")
        val nds = parsed.value("nds")
        if (nds != null && nds != "322" && nds != "323") {
            throw UsageException("--nds must be 322 or 323")
        }
        val gostQr = if (QrProtocol.isGostPaymentQr(qrText)) parseGostQr(qrText) else null
        val legal = providers.firstOrNull { it.id == LEGAL_PROVIDER }
        val order: PaymentOrder
        val label: String
        if (legal != null) {
            val requestedProvider = parsed.value("provider")
            if (requestedProvider != null && requestedProvider != LEGAL_PROVIDER) {
                throw UsageException(
                    "this QR resolves to $LEGAL_PROVIDER; --provider '$requestedProvider' is not applicable",
                )
            }
            val qr = gostQr ?: throw CliException(
                "this QR resolves to $LEGAL_PROVIDER but is not a GOST R 56042-2014 QR; cannot read requisites",
                1,
            )
            val requisites = LinkedHashMap<String, String>()
            requisites.putAll(qr.requisites)
            for ((name, value) in fieldOverrides) {
                requisites[name] = value
            }
            if (nds != null) requisites["nds"] = nds
            val comment = parsed.value("comment")?.takeIf { it.isNotBlank() }
                ?: requisites["comment"]?.takeIf { it.isNotBlank() }
                ?: promptComment()
            requisites["comment"] = comment
            val amount = resolveAmount(parsed, qr, resolution.amount)
            order = LegalTransfer(
                amount = amount,
                requisites = requisites,
                fromQr = true,
                sourceAccount = account,
            )
            val addressee = requisites["addressee"]?.takeIf { it.isNotBlank() }
                ?: legal.name.ifEmpty { LEGAL_PROVIDER }
            val bankName = requisites["bankName"]?.takeIf { it.isNotBlank() }
            label = if (bankName != null) "$addressee — $bankName" else addressee
        } else {
            val chosen = selectProvider(providers, parsed.value("provider"))
            val schema = payFields(chosen)
            val knownIds = schema.map { it.id }.toSet()
            val fields = LinkedHashMap<String, String>()
            for (field in schema) {
                if (field.defaultValue.isNotEmpty()) fields[field.id] = field.defaultValue
            }
            if (gostQr != null) {
                for ((name, value) in gostQr.requisites) {
                    if (name in knownIds) fields[name] = value
                }
            }
            for ((name, value) in fieldOverrides) {
                fields[name] = value
            }
            if (nds != null && "nds" in knownIds) fields["nds"] = nds
            val comment = parsed.value("comment")
            if (comment != null && "comment" in knownIds) fields["comment"] = comment
            val amount = resolveAmount(parsed, gostQr, resolution.amount)
            order = BillPayment(
                providerId = chosen.id,
                fields = fields,
                amount = amount,
                group = parsed.value("group") ?: "",
                sourceAccount = account,
            )
            label = "${chosen.name.ifEmpty { chosen.id }} (${chosen.id})"
        }
        val prepared = client.payments.prepare(order)
        val key = parsed.value("key") ?: client.payments.newIdempotencyKey()
        val summary = buildAttemptSummary(order, prepared, label)
        return runner.run(prepared, key, summary, parsed.flag("yes"))
    }

    private suspend fun payRetry(parsed: ParsedCommand): Int {
        val key = parsed.require("key")
        return runner.retry(key, parsed.flag("yes"))
    }

    private suspend fun logout(parsed: ParsedCommand): Int {
        val existed = Files.deleteIfExists(sessionPath)
        if (existed) {
            println("Logged out: deleted $sessionPath")
        } else {
            println("Logged out: no session file at $sessionPath")
        }
        if (Files.exists(attempts.path)) {
            println("Stored payment attempts kept at ${attempts.path}")
        }
        return 0
    }

    private fun selectRecipient(phone: String, candidates: List<Recipient>, bank: String?): Recipient {
        if (candidates.isEmpty()) {
            throw RecipientNotFoundException("$phone is neither a T-Bank client nor registered in SBP")
        }
        if (bank == null) {
            return try {
                client.payments.recipients.pick(phone, candidates)
            } catch (e: AmbiguousRecipientException) {
                println(
                    "Phone $phone maps to ${candidates.size} accounts; " +
                        "choose one with --bank INDEX or --bank POINTER_LINK_ID:",
                )
                candidates.forEachIndexed { index, recipient ->
                    println(Format.recipientLine(index, recipient))
                }
                throw CliException("ambiguous recipient: pass --bank", 1)
            }
        }
        candidates.firstOrNull { it.pointerLinkId == bank }?.let { return it }
        val index = bank.toIntOrNull()
        if (index != null) {
            if (index !in candidates.indices) {
                throw CliException(
                    "--bank index $index is out of range (0..${candidates.size - 1})",
                    1,
                )
            }
            return candidates[index]
        }
        candidates.firstOrNull { it.bankMemberId == bank }?.let { return it }
        throw CliException("no recipient for $phone matches --bank '$bank'", 1)
    }

    private fun selectProvider(providers: List<Provider>, requested: String?): Provider {
        if (requested != null) {
            return providers.firstOrNull { it.id == requested }
                ?: throw CliException(
                    "provider '$requested' is not among the QR providers: " +
                        providers.joinToString(", ") { it.id },
                    1,
                )
        }
        if (providers.size == 1) return providers[0]
        println("This QR matches ${providers.size} providers; choose one with --provider:")
        for (provider in providers) {
            println(Format.providerLine(provider))
        }
        throw CliException("ambiguous QR provider: pass --provider", 1)
    }

    private fun resolveAmount(
        parsed: ParsedCommand,
        qr: PaymentQr?,
        resolvedAmount: Money?,
    ): BigDecimal {
        val raw = parsed.value("amount")
            ?: qr?.amount?.toPlainString()
            ?: resolvedAmount?.value?.toPlainString()
            ?: throw UsageException("amount is required: QR has no sum, pass --amount")
        return parseAmount(raw)
    }

    private fun parseAmount(raw: String): BigDecimal = Formats.normalizeAmount(raw)

    private fun parseFieldOverrides(raw: List<String>): LinkedHashMap<String, String> {
        val result = LinkedHashMap<String, String>()
        for (item in raw) {
            val eq = item.indexOf('=')
            if (eq <= 0) throw UsageException("--field expects key=value, got '$item'")
            result[item.substring(0, eq)] = item.substring(eq + 1)
        }
        return result
    }

    private fun readQr(parsed: ParsedCommand): String {
        val qr = parsed.value("qr")
        val qrFile = parsed.value("qr-file")
        if (qr != null && qrFile != null) {
            throw UsageException("pass either --qr or --qr-file, not both")
        }
        if (qr == null && qrFile == null) {
            throw UsageException("one of --qr or --qr-file is required")
        }
        val text = if (qr != null) {
            qr
        } else {
            val path = Paths.get(qrFile!!)
            try {
                String(Files.readAllBytes(path), Charsets.UTF_8)
            } catch (e: Exception) {
                throw CliException("cannot read QR file $path: ${e.message}", 1)
            }
        }
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw UsageException("QR text is empty")
        return trimmed
    }

    private fun parseGostQr(qr: String): PaymentQr = try {
        client.payments.parseQr(qr)
    } catch (e: ValidationException) {
        if (e.code == "INVALID_QR") {
            throw CliException(
                "Invalid GOST R 56042-2014 QR: ${e.message}",
                1,
            )
        }
        throw e
    }

    private fun promptComment(): String {
        if (!io.hasConsole()) {
            throw UsageException("comment is required: pass --comment (QR has no purpose field)")
        }
        val text = io.readLine("Payment purpose/comment: ").trim()
        if (text.isEmpty()) throw UsageException("comment is required: pass --comment")
        return text
    }

    private companion object {
        const val UNSUPPORTED_QR_MESSAGE = "Этот QR пока не поддерживается"
    }
}
