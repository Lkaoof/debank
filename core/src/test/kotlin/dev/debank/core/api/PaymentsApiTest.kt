package dev.debank.core.api

import com.google.common.truth.Truth.assertThat
import dev.debank.core.errors.ApiException
import dev.debank.core.errors.PaymentOutcomeUnknownException
import dev.debank.core.errors.ValidationException
import dev.debank.core.model.AwaitingConfirmation
import dev.debank.core.model.BillPayment
import dev.debank.core.model.LegalTransfer
import dev.debank.core.model.PaymentCompleted
import dev.debank.core.model.Recipient
import dev.debank.core.model.SbpTransfer
import dev.debank.core.protocol.QrProtocol
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import java.math.BigDecimal

class PaymentsApiTest {
    private fun recipientFixture(): JsonObject = readJsonResource("/api/recipient.json")

    private fun internalRecipient(fixture: JsonObject): Recipient {
        val phone = fixture["phone"]!!.jsonPrimitive.content
        val payload = fixture["internal"]!!.jsonObject["payload"]!!.jsonArray
            .map { it.jsonObject }
        return RecipientsApi.parseRecipients(payload, phone).first()
    }

    private fun externalRecipient(fixture: JsonObject): Recipient {
        val phone = fixture["phone"]!!.jsonPrimitive.content
        val payload = fixture["external"]!!.jsonObject["payload"]!!.jsonArray
            .map { it.jsonObject }
        return RecipientsApi.parseRecipients(payload, phone).first()
    }

    @Test
    fun recipientsResolveMakesInternalAndExternalRequests() = runTest {
        TestBank().use { bank ->
            val fixture = recipientFixture()
            val phone = fixture["phone"]!!.jsonPrimitive.content
            val masked = fixture["masked_fio"]!!.jsonPrimitive.content
            val internalPayload = fixture["internal"]!!.jsonObject["payload"]!!
            val externalPayload = fixture["external"]!!.jsonObject["payload"]!!
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/get_requisites" -> {
                        val payload = if (request.query["pointerSource"] == "internal") {
                            internalPayload
                        } else {
                            externalPayload
                        }
                        jsonResponse(okBody(payload))
                    }
                    else -> errorResponse(404, "{}")
                }
            }

            val candidates = bank.client.payments.resolveRecipient(phone)

            assertThat(candidates).hasSize(3)
            val internal = candidates.first()
            assertThat(internal.isTbank).isTrue()
            assertThat(internal.bankMemberId).isNull()
            assertThat(internal.maskedName).isEqualTo(masked)
            assertThat(internal.workflowType).isEqualTo("TinkoffInner")
            val external = candidates.drop(1)
            assertThat(external.all { it.bankMemberId != null && !it.isTbank }).isTrue()
            assertThat(external.map { it.bankName }).containsExactly("Сбербанк", "ВТБ").inOrder()

            val requests = bank.requestsTo("/v1/get_requisites", "GET")
            assertThat(requests).hasSize(2)
            val first = requests[0]
            val second = requests[1]
            assertThat(first.query["pointerType"]).isEqualTo("phone")
            assertThat(first.query["pointer"]).isEqualTo(phone)
            assertThat(first.query["pointerSource"]).isEqualTo("internal")
            assertThat(first.query.containsKey("withTinkoff")).isFalse()
            assertThat(first.query.containsKey("gapBanks")).isFalse()
            assertThat(second.query["pointerSource"]).isEqualTo("external")
            assertThat(second.query["withTinkoff"]).isEqualTo("true")
            assertThat(second.query["gapBanks"]).isEqualTo("true")
        }
    }

    @Test
    fun pickRecipientSelectsDefaultOrSingleAndRefusesAmbiguous() {
        TestBank().use { bank ->
            val phone = "+79991234567"
            val bankA = Recipient(phone = phone, maskedName = "A", bankName = "A", bankId = "1",
                bankMemberId = "11", pointerLinkId = "pl1", workflowType = "SBPTransfer")
            val bankB = Recipient(phone = phone, maskedName = "B", bankName = "B", bankId = "2",
                bankMemberId = "22", pointerLinkId = "pl2", workflowType = "SBPTransfer",
                isDefaultBank = true)

            assertThat(bank.client.payments.recipients.pick(phone, listOf(bankA))).isEqualTo(bankA)
            assertThat(bank.client.payments.recipients.pick(phone, listOf(bankA, bankB)))
                .isEqualTo(bankB)
            val ambiguous = expectThrows<AmbiguousRecipientException> {
                bank.client.payments.recipients.pick(
                    phone,
                    listOf(bankA, bankB.copy(isDefaultBank = false)),
                )
            }
            assertThat(ambiguous.phone).isEqualTo(phone)
            assertThat(ambiguous.candidates).hasSize(2)
            val missing = expectThrows<RecipientNotFoundException> {
                bank.client.payments.recipients.pick(phone, emptyList<Recipient>())
            }
            assertThat(missing.message).contains("neither a T-Bank client")
        }
    }

    @Test
    fun ambiguousRecipientPreparationNeverQuotesCommission() = runTest {
        TestBank().use { bank ->
            val fixture = recipientFixture()
            val phone = fixture["phone"]!!.jsonPrimitive.content
            val externalPayload = fixture["external"]!!.jsonObject["payload"]!!
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/get_requisites" -> {
                        if (request.query["pointerSource"] == "internal") {
                            okResponseJson("[]")
                        } else {
                            jsonResponse(okBody(externalPayload))
                        }
                    }
                    else -> errorResponse(404, "{}")
                }
            }
            val error = expectThrowsSuspend<AmbiguousRecipientException> {
                bank.client.payments.prepare(
                    SbpTransfer(phone = phone, amount = BigDecimal(10), sourceAccount = SOURCE)
                )
            }
            assertThat(error.candidates).hasSize(2)
            assertThat(bank.requestsTo("/v1/payment_commission")).isEmpty()
        }
    }

    @Test
    fun commissionUsesFormBodyAndEnforcesLimits() = runTest {
        TestBank().use { bank ->
            val legal = readJsonResource("/api/transfer_legal.json")
            val commissionBody = legal["commission_response"]!!
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/payment_commission" -> okResponse(commissionBody)
                    else -> errorResponse(404, "{}")
                }
            }

            val fields = linkedMapOf(
                "pointerType" to "8276",
                "pointer" to "+79991234567",
                "maskedFIO" to "И. И.",
                "pointerLinkId" to "10000000000",
            )
            val commission = bank.client.payments.commission(
                provider = "p2p-anybank",
                paymentType = "Transfer",
                sourceAccount = SOURCE,
                amount = BigDecimal("1000"),
                providerFields = fields,
            )
            assertThat(commission.value!!.value.compareTo(BigDecimal.ZERO)).isEqualTo(0)
            assertThat(commission.unfinishedFlag).isFalse()

            val request = bank.requestsTo("/v1/payment_commission", "POST").single()
            assertThat(request.header("Content-Type"))
                .startsWith("application/x-www-form-urlencoded")
            val form = request.form()
            assertThat(form.keys).containsExactly("payParameters")
            val params = parseJson(form["payParameters"]!!).jsonObject
            assertThat(params.keys.toList()).containsExactly(
                "account", "moneyAmount", "currency", "paymentType", "provider",
                "providerFields", "isTransferStatus", "isUrgentTransfer",
            ).inOrder()
            assertThat(params.string("account")).isEqualTo(SOURCE)
            assertThat(params["moneyAmount"]!!.jsonPrimitive.content).isEqualTo("1000")
            assertThat(params.string("currency")).isEqualTo("RUB")
            assertThat(params.string("paymentType")).isEqualTo("Transfer")
            assertThat(params.string("provider")).isEqualTo("p2p-anybank")
            assertThat(params.string("isTransferStatus")).isEqualTo("false")
            assertThat(params.string("isUrgentTransfer")).isEqualTo("false")
            assertThat(params["providerFields"]!!.jsonObject).isEqualTo(toJsonElement(fields))

            bank.route { request ->
                when (request.path) {
                    "/v1/payment_commission" -> okResponseJson(
                        """{"minAmount":10,"maxAmount":15000,"value":{"value":0,"currency":{"name":"RUB"}}}"""
                    )
                    else -> errorResponse(404, "{}")
                }
            }
            val tooSmall = expectThrowsSuspend<InvalidAmountException> {
                bank.client.payments.commission(
                    provider = "p2p-anybank",
                    paymentType = "Transfer",
                    sourceAccount = SOURCE,
                    amount = BigDecimal("5"),
                    providerFields = fields,
                )
            }
            assertThat(tooSmall.message).contains("minimum amount")
            val tooLarge = expectThrowsSuspend<InvalidAmountException> {
                bank.client.payments.commission(
                    provider = "p2p-anybank",
                    paymentType = "Transfer",
                    sourceAccount = SOURCE,
                    amount = BigDecimal("20000"),
                    providerFields = fields,
                )
            }
            assertThat(tooLarge.message).contains("maximum amount")
        }
    }

    @Test
    fun sbpTransferPrepareAndExecuteMatchCapturedShape() = runTest {
        TestBank().use { bank ->
            val recipients = recipientFixture()
            val phone = recipients["phone"]!!.jsonPrimitive.content
            val internal = internalRecipient(recipients)
            val legal = readJsonResource("/api/transfer_legal.json")
            val transfer = readJsonResource("/api/transfer.json")
            val commissionBody = legal["commission_response"]!!
            val payResponse = transfer["pay_response"]!!
            val expectedPay = recipients["internal_pay"]!!.jsonObject["pay_parameters"]!!.jsonObject
            bank.client.load()
            bank.route { request ->
                when {
                    request.path == "/v1/payment_commission" -> okResponse(commissionBody)
                    request.path == "/v1/pay" -> okResponse(payResponse)
                    else -> errorResponse(404, "{}")
                }
            }

            val prepared = bank.client.payments.prepare(
                SbpTransfer(
                    phone = phone,
                    amount = BigDecimal("1000"),
                    recipient = internal,
                    sourceAccount = SOURCE,
                )
            )
            val commissionRequest = bank.requestsTo("/v1/payment_commission", "POST").single()
            val commissionParams = parseJson(commissionRequest.form()["payParameters"]!!).jsonObject
            assertThat(commissionParams.string("paymentType")).isEqualTo("Transfer")
            assertThat(commissionParams["providerFields"]!!.jsonObject.containsKey("message")).isFalse()

            assertThat(prepared.payParameters.keys.toList()).containsExactly(
                "provider", "currency", "account", "moneyAmount", "providerFields",
                "isTransferStatus", "isUrgentTransfer", "cellularService", "frontCamera",
            ).inOrder()
            val providerFields = prepared.payParameters["providerFields"] as Map<*, *>
            assertThat(providerFields.keys.toList()).containsExactly(
                "pointerType", "pointer", "maskedFIO", "pointerLinkId",
            ).inOrder()
            assertThat((providerFields["pointerType"] as String)).isEqualTo("8276")
            assertThat((providerFields["pointer"] as String)).isEqualTo(phone)
            assertThat((providerFields["maskedFIO"] as String)).isEqualTo(internal.maskedName)
            assertThat((providerFields["pointerLinkId"] as String)).isEqualTo("10000000000")
            assertThat(providerFields.containsKey("bankMemberId")).isFalse()
            val expectedPrepared = JsonObject(expectedPay.filterKeys { it != "userPaymentId" })
            assertThat(toJsonElement(prepared.payParameters).jsonObject).isEqualTo(expectedPrepared)

            val result = bank.client.payments.execute(prepared, "1700000000000")
            assertThat(result).isInstanceOf(PaymentCompleted::class.java)
            val completed = result as PaymentCompleted
            assertThat(completed.paymentId).isEqualTo("100000000001")
            assertThat(completed.idempotencyKey).isEqualTo("1700000000000")
            assertThat(completed.amount!!.value.compareTo(BigDecimal("1000"))).isEqualTo(0)
            assertThat(completed.commission!!.value.compareTo(BigDecimal.ZERO)).isEqualTo(0)
            assertThat(completed.debited!!.value.compareTo(BigDecimal("1000"))).isEqualTo(0)
            assertThat(completed.raw["paymentId"]!!.jsonPrimitive.content).isEqualTo("100000000001")

            val payRequest = bank.requestsTo("/v1/pay", "POST").single()
            assertThat(payRequest.header("x-api-signature")).isNotNull()
            assertThat(payRequest.header("x-api-signature")).isNotEmpty()
            val form = payRequest.form()
            assertThat(form.keys).contains("payParameters")
            val payParams = parseJson(form["payParameters"]!!).jsonObject
            assertThat(payParams).isEqualTo(expectedPay)
            assertThat(payParams.keys.toList().last()).isEqualTo("userPaymentId")
        }
    }

    @Test
    fun sbpMessageAndBankMemberIdReachPayButNotCommission() = runTest {
        TestBank().use { bank ->
            val recipients = recipientFixture()
            val phone = recipients["phone"]!!.jsonPrimitive.content
            val external = externalRecipient(recipients)
            val commissionBody = readJsonResource("/api/transfer_legal.json")["commission_response"]!!
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/payment_commission" -> okResponse(commissionBody)
                    else -> errorResponse(404, "{}")
                }
            }

            val prepared = bank.client.payments.prepare(
                SbpTransfer(
                    phone = phone,
                    amount = BigDecimal(10),
                    message = "за обед",
                    recipient = external,
                    sourceAccount = SOURCE,
                )
            )
            val fields = prepared.payParameters["providerFields"] as Map<*, *>
            assertThat(fields["message"]).isEqualTo("за обед")
            assertThat(fields["bankMemberId"]).isEqualTo("400000000002")
            val commissionFields = parseJson(
                bank.requestsTo("/v1/payment_commission").single().form()["payParameters"]!!
            ).jsonObject["providerFields"]!!.jsonObject
            assertThat(commissionFields.containsKey("message")).isFalse()
            assertThat(commissionFields.string("bankMemberId")).isEqualTo("400000000002")
        }
    }

    @Test
    fun legalTransferFromQrValidatesAndBuildsPaidByPhoto() = runTest {
        TestBank().use { bank ->
            val capture = readJsonResource("/api/transfer_legal.json")
            val commissionBody = capture["commission_response"]!!
            val catalogue = capture["provider_catalogue"]!!
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/providers/compatible/filter" -> okResponseJson(
                        """{"providers":[$catalogue]}"""
                    )
                    "/v1/payment_commission" -> okResponse(commissionBody)
                    else -> errorResponse(404, "{}")
                }
            }

            val qrText = capture["qr"]!!.jsonPrimitive.content
            val qr = bank.client.payments.parseQr(qrText)
            assertThat(qr.format).isEqualTo("ST00012")
            assertThat(qr.amount!!.compareTo(BigDecimal("1234.56"))).isEqualTo(0)
            assertThat(toJsonElement(qr.requisites))
                .isEqualTo(capture["provider_defaults"]!!)
            assertThat(qr.hash).isEqualTo(QrProtocol.qrHash(qrText))

            val comment = capture["commission_request"]!!.jsonObject["providerFields"]!!
                .jsonObject.string("comment")
            val requisites = LinkedHashMap(qr.requisites)
            requisites["comment"] = comment
            val prepared = bank.client.payments.prepare(
                LegalTransfer(
                    amount = qr.amount!!,
                    requisites = requisites,
                    fromQr = true,
                    sourceAccount = SOURCE,
                )
            )
            assertThat(prepared.provider!!.id).isEqualTo("transfer-legal")
            assertThat(prepared.payParameters.keys.toList()).containsExactly(
                "provider", "currency", "account", "moneyAmount", "providerFields",
                "isTransferStatus", "isUrgentTransfer", "cellularService", "frontCamera",
                "paidByPhoto",
            ).inOrder()
            assertThat(prepared.payParameters["paidByPhoto"]).isEqualTo("QR")
            val expected = JsonObject(
                (capture["pay_parameters"]!!.jsonObject).filterKeys { it != "userPaymentId" }
            )
            assertThat(toJsonElement(prepared.payParameters).jsonObject).isEqualTo(expected)

            val commissionParams = parseJson(
                bank.requestsTo("/v1/payment_commission").single().form()["payParameters"]!!
            ).jsonObject
            assertThat(commissionParams.string("paymentType")).isEqualTo("Transfer")
            val commissionFields = commissionParams["providerFields"]!!.jsonObject
            assertThat(commissionFields.string("nds")).isEqualTo("322")
            assertThat(commissionFields.string("comment")).isEqualTo(comment)
        }
    }

    @Test
    fun invalidLegalRequisitesNeverReachCommission() = runTest {
        TestBank().use { bank ->
            val capture = readJsonResource("/api/transfer_legal.json")
            val catalogue = capture["provider_catalogue"]!!
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/providers/compatible/filter" -> okResponseJson(
                        """{"providers":[$catalogue]}"""
                    )
                    else -> errorResponse(404, "{}")
                }
            }
            val requisites = LinkedHashMap<String, String>()
            for ((key, value) in capture["commission_request"]!!.jsonObject["providerFields"]!!
                .jsonObject) {
                requisites[key] = value.jsonPrimitive.content
            }
            requisites["bankBik"] = "1"
            val error = expectThrowsSuspend<ProviderFieldsInvalidException> {
                bank.client.payments.prepare(
                    LegalTransfer(
                        amount = BigDecimal.ONE,
                        requisites = requisites,
                        sourceAccount = SOURCE,
                    )
                )
            }
            assertThat(error.providerId).isEqualTo("transfer-legal")
            assertThat(error.problems.any { it.startsWith("bankBik") }).isTrue()
            assertThat(bank.requestsTo("/v1/payment_commission")).isEmpty()
        }
    }

    @Test
    fun legalTransferFillsMissingBankNameAndCorrAccountFromBankInfo() = runTest {
        TestBank().use { bank ->
            val capture = readJsonResource("/api/transfer_legal.json")
            val catalogue = capture["provider_catalogue"]!!
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/providers/compatible/filter" -> okResponseJson(
                        """{"providers":[$catalogue]}"""
                    )
                    "/v1/bank_info" -> okResponse(capture["bank_info"]!!)
                    "/v1/payment_commission" -> okResponse(capture["commission_response"]!!)
                    else -> errorResponse(404, "{}")
                }
            }
            val requisites = LinkedHashMap<String, String>()
            for ((key, value) in capture["provider_defaults"]!!.jsonObject) {
                if (key == "bankName" || key == "bankCorrAcnt") continue
                requisites[key] = value.jsonPrimitive.content
            }
            requisites["comment"] = "Оплата по счёту"

            val prepared = bank.client.payments.prepare(
                LegalTransfer(
                    amount = BigDecimal("1234.56"),
                    requisites = requisites,
                    fromQr = true,
                    sourceAccount = SOURCE,
                )
            )

            val bankInfoRequests = bank.requestsTo("/v1/bank_info", "GET")
            assertThat(bankInfoRequests).hasSize(1)
            assertThat(bankInfoRequests.single().query["bik"])
                .isEqualTo(capture.string("bank_info_bik"))
            val payFields = prepared.payParameters["providerFields"] as Map<*, *>
            assertThat(payFields["bankName"]).isEqualTo(capture.string("bank_info_name"))
            assertThat(payFields["bankCorrAcnt"]).isEqualTo(capture.string("bank_info_corr"))
            val commissionParams = parseJson(
                bank.requestsTo("/v1/payment_commission").single().form()["payParameters"]!!
            ).jsonObject
            val commissionFields = commissionParams["providerFields"]!!.jsonObject
            assertThat(commissionFields.string("bankName"))
                .isEqualTo(capture.string("bank_info_name"))
            assertThat(commissionFields.string("bankCorrAcnt"))
                .isEqualTo(capture.string("bank_info_corr"))
            assertThat(commissionFields.string("nds")).isEqualTo("322")
            assertThat(commissionFields.string("comment")).isEqualTo("Оплата по счёту")
        }
    }

    @Test
    fun legalTransferKeepsProvidedBankNameAndFillsOnlyCorrAccount() = runTest {
        TestBank().use { bank ->
            val capture = readJsonResource("/api/transfer_legal.json")
            val catalogue = capture["provider_catalogue"]!!
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/providers/compatible/filter" -> okResponseJson(
                        """{"providers":[$catalogue]}"""
                    )
                    "/v1/bank_info" -> okResponse(capture["bank_info"]!!)
                    "/v1/payment_commission" -> okResponse(capture["commission_response"]!!)
                    else -> errorResponse(404, "{}")
                }
            }
            val requisites = LinkedHashMap<String, String>()
            for ((key, value) in capture["provider_defaults"]!!.jsonObject) {
                if (key == "bankCorrAcnt") continue
                requisites[key] = value.jsonPrimitive.content
            }
            requisites["bankName"] = "Собственный банк"
            requisites["comment"] = "Оплата по счёту"

            val prepared = bank.client.payments.prepare(
                LegalTransfer(
                    amount = BigDecimal("100"),
                    requisites = requisites,
                    sourceAccount = SOURCE,
                )
            )

            assertThat(bank.requestsTo("/v1/bank_info", "GET")).hasSize(1)
            val payFields = prepared.payParameters["providerFields"] as Map<*, *>
            assertThat(payFields["bankName"]).isEqualTo("Собственный банк")
            assertThat(payFields["bankCorrAcnt"]).isEqualTo(capture.string("bank_info_corr"))
            val commissionFields = parseJson(
                bank.requestsTo("/v1/payment_commission").single().form()["payParameters"]!!
            ).jsonObject["providerFields"]!!.jsonObject
            assertThat(commissionFields.string("bankName")).isEqualTo("Собственный банк")
            assertThat(commissionFields.string("bankCorrAcnt"))
                .isEqualTo(capture.string("bank_info_corr"))
        }
    }

    @Test
    fun invalidBikSkipsBankInfoAndNeverReachesCommission() = runTest {
        TestBank().use { bank ->
            val capture = readJsonResource("/api/transfer_legal.json")
            val catalogue = capture["provider_catalogue"]!!
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/providers/compatible/filter" -> okResponseJson(
                        """{"providers":[$catalogue]}"""
                    )
                    "/v1/bank_info" -> okResponse(capture["bank_info"]!!)
                    "/v1/payment_commission" -> okResponse(capture["commission_response"]!!)
                    else -> errorResponse(404, "{}")
                }
            }
            val requisites = LinkedHashMap<String, String>()
            for ((key, value) in capture["provider_defaults"]!!.jsonObject) {
                if (key == "bankName" || key == "bankCorrAcnt" || key == "bankBik") continue
                requisites[key] = value.jsonPrimitive.content
            }
            requisites["bankBik"] = "000000000"
            requisites["comment"] = "Оплата по счёту"

            val error = expectThrowsSuspend<ProviderFieldsInvalidException> {
                bank.client.payments.prepare(
                    LegalTransfer(
                        amount = BigDecimal("100"),
                        requisites = requisites,
                        sourceAccount = SOURCE,
                    )
                )
            }
            assertThat(error.providerId).isEqualTo("transfer-legal")
            assertThat(error.problems.any { it.startsWith("bankBik") }).isTrue()
            assertThat(bank.requestsTo("/v1/bank_info")).isEmpty()
            assertThat(bank.requestsTo("/v1/payment_commission")).isEmpty()
        }
    }

    @Test
    fun billPaymentValidatesFieldsAndUsesPaymentCommissionType() = runTest {
        TestBank().use { bank ->
            val providerJson = """{"id":"mts","name":"МТС","fields":[{"id":"phone","name":"Телефон","regexp":"\\d{10}","usageTypes":[{"code":"Pay","required":true,"visible":true}]}]}"""
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/providers/compatible/filter" -> okResponseJson(
                        """{"providers":[$providerJson]}"""
                    )
                    "/v1/payment_commission" -> okResponseJson(
                        """{"minAmount":10,"maxAmount":15000,"value":{"value":0,"currency":{"name":"RUB"}}}"""
                    )
                    else -> errorResponse(404, "{}")
                }
            }

            val tooSmall = expectThrowsSuspend<InvalidAmountException> {
                bank.client.payments.prepare(
                    BillPayment(
                        providerId = "mts",
                        fields = mapOf("phone" to "9991234567"),
                        amount = BigDecimal(5),
                        sourceAccount = SOURCE,
                    )
                )
            }
            assertThat(tooSmall.message).contains("minimum amount")
            val firstCommission = parseJson(
                bank.requestsTo("/v1/payment_commission").single().form()["payParameters"]!!
            ).jsonObject
            assertThat(firstCommission.string("paymentType")).isEqualTo("Payment")
            assertThat(firstCommission.string("provider")).isEqualTo("mts")

            val invalid = expectThrowsSuspend<ProviderFieldsInvalidException> {
                bank.client.payments.prepare(
                    BillPayment(
                        providerId = "mts",
                        fields = mapOf("phone" to "abc", "surprise" to "x"),
                        amount = BigDecimal(100),
                        sourceAccount = SOURCE,
                    )
                )
            }
            assertThat(invalid.problems.any { it.startsWith("phone") }).isTrue()
            assertThat(invalid.problems.any { it.contains("surprise") }).isTrue()

            val prepared = bank.client.payments.prepare(
                BillPayment(
                    providerId = "mts",
                    fields = mapOf("phone" to "9991234567"),
                    amount = BigDecimal(100),
                    sourceAccount = SOURCE,
                )
            )
            assertThat(prepared.payParameters.keys.toList()).containsExactly(
                "provider", "currency", "account", "moneyAmount", "providerFields",
                "cellularService", "frontCamera",
            ).inOrder()
            val lastCommission = parseJson(
                bank.requestsTo("/v1/payment_commission").last().form()["payParameters"]!!
            ).jsonObject
            assertThat(lastCommission.string("paymentType")).isEqualTo("Payment")
            assertThat(lastCommission.string("isTransferStatus")).isEqualTo("false")
            assertThat(lastCommission.string("isUrgentTransfer")).isEqualTo("false")
            assertThat(lastCommission["providerFields"]!!.jsonObject.string("phone"))
                .isEqualTo("9991234567")
        }
    }

    @Test
    fun unobservedPaymentOutcomeIsUnknownAndNeverRetried() = runTest {
        for ((status, body) in listOf(500 to "oops", 200 to "<html>proxy</html>")) {
            TestBank().use { bank ->
                val fixture = recipientFixture()
                val phone = fixture["phone"]!!.jsonPrimitive.content
                val internal = internalRecipient(fixture)
                val commissionBody = readJsonResource("/api/transfer_legal.json")["commission_response"]!!
                bank.client.load()
                bank.route { request ->
                    when (request.path) {
                        "/v1/payment_commission" -> okResponse(commissionBody)
                        "/v1/pay" -> errorResponse(status, body)
                        else -> errorResponse(404, "{}")
                    }
                }
                val prepared = bank.client.payments.prepare(
                    SbpTransfer(
                        phone = phone,
                        amount = BigDecimal(10),
                        recipient = internal,
                        sourceAccount = SOURCE,
                    )
                )
                val error = expectThrowsSuspend<PaymentOutcomeUnknownException> {
                    bank.client.payments.execute(prepared, "42")
                }
                assertThat(error.idempotencyKey).isEqualTo("42")
                assertThat(bank.requestsTo("/v1/pay", "POST")).hasSize(1)
            }
        }
    }

    @Test
    fun confirmationPendingParsesAndRetriesWithCode() = runTest {
        TestBank().use { bank ->
            val fixture = recipientFixture()
            val phone = fixture["phone"]!!.jsonPrimitive.content
            val internal = internalRecipient(fixture)
            val transfer = readJsonResource("/api/transfer.json")
            val commissionBody = readJsonResource("/api/transfer_legal.json")["commission_response"]!!
            val payResponse = transfer["pay_response"]!!
            var confirmCalls = 0
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/payment_commission" -> okResponse(commissionBody)
                    "/v1/pay" -> jsonResponse(
                        """{"resultCode":"WAITING_CONFIRMATION","operationTicket":"ticket-1","confirmations":["SMSBYID"],"confirmationData":{"SMSBYID":{"codeLength":4,"paymentId":"p-1"}}}"""
                    )
                    "/v1/confirm" -> {
                        confirmCalls += 1
                        if (confirmCalls == 1) {
                            jsonResponse("""{"resultCode":"WRONG_CODE","errorMessage":"bad code"}""")
                        } else {
                            okResponse(payResponse)
                        }
                    }
                    else -> errorResponse(404, "{}")
                }
            }
            val prepared = bank.client.payments.prepare(
                SbpTransfer(
                    phone = phone,
                    amount = BigDecimal(10),
                    recipient = internal,
                    sourceAccount = SOURCE,
                )
            )
            val pending = bank.client.payments.execute(prepared, "1700000000000")
            assertThat(pending).isInstanceOf(AwaitingConfirmation::class.java)
            val awaiting = pending as AwaitingConfirmation
            assertThat(awaiting.idempotencyKey).isEqualTo("1700000000000")
            assertThat(awaiting.ticket).isEqualTo("ticket-1")
            assertThat(awaiting.initialOperation).isEqualTo("pay")
            assertThat(awaiting.confirmationType).isEqualTo("SMSBYID")
            assertThat(awaiting.codeLength).isEqualTo(4)
            assertThat(awaiting.paymentId).isEqualTo("p-1")

            val wrong = expectThrowsSuspend<ApiException> {
                bank.client.payments.confirm(awaiting, "0000")
            }
            assertThat(wrong.code).isEqualTo("WRONG_CODE")

            val done = bank.client.payments.confirm(awaiting, "1234")
            assertThat(done).isInstanceOf(PaymentCompleted::class.java)
            val completed = done as PaymentCompleted
            assertThat(completed.idempotencyKey).isEqualTo("1700000000000")
            assertThat(completed.paymentId).isEqualTo("100000000001")

            val confirms = bank.requestsTo("/v1/confirm", "POST")
            assertThat(confirms).hasSize(2)
            val secondForm = confirms[1].form()
            assertThat(secondForm["secretValue"]).isEqualTo("1234")
            assertThat(secondForm["initialOperationTicket"]).isEqualTo("ticket-1")
            assertThat(secondForm["initialOperation"]).isEqualTo("pay")
            assertThat(secondForm["confirmationType"]).isEqualTo("SMSBYID")
            assertThat(secondForm["deviceId"]).isEqualTo(DEVICE_ID)
            assertThat(confirms[1].query["sessionid"]).isEqualTo(SESSION_ID)
            assertThat(bank.requestsTo("/v1/pay", "POST")).hasSize(1)
        }
    }

    @Test
    fun parseQrRejectsNonPaymentQr() {
        val error = expectThrows<ValidationException> {
            TestBank().use { bank ->
                bank.client.payments.parseQr("https://example.com")
            }
        }
        assertThat(error.code).isEqualTo("INVALID_QR")
    }

    @Test
    fun idempotencyKeysStayDistinct() {
        TestBank().use { bank ->
            val keys = (1..1000).map { bank.client.payments.newIdempotencyKey() }
            assertThat(keys.toSet()).hasSize(1000)
        }
    }
}
