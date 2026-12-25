package dev.debank.core.api

import com.google.common.truth.Truth.assertThat
import dev.debank.core.errors.ApiException
import dev.debank.core.errors.ValidationException
import dev.debank.core.model.parseProvider
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class ProvidersApiTest {
    @Test
    fun qrResolveUsesOfficialQueryAndQrOnlyJsonBody() = runTest {
        TestBank().use { bank ->
            val qr = "https://qr.nspk.ru/TESTMERCHANTQR1234567890"
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/providers/providers/qr/resolve" -> okResponseJson(
                        """{"providersList":{"providers":[{"id":"transfer-legal","name":"Юридическому лицу","fields":[]}]}}"""
                    )
                    else -> errorResponse(404, "{}")
                }
            }

            val resolution = bank.client.payments.providers.resolveQr(qr)

            assertThat(resolution.providers).hasSize(1)
            assertThat(resolution.providers[0].id).isEqualTo("transfer-legal")
            assertThat(resolution.amount).isNull()
            val request = bank.requestsTo("/providers/providers/qr/resolve", "POST").single()
            assertThat(request.query["fullInfo"]).isEqualTo("true")
            assertThat(request.query["frontendFeatureFlag"]).isEqualTo("SHAWithSubs")
            assertThat(request.query).doesNotContainKey("barcodeHash")
            assertThat(request.query).doesNotContainKey("qr")
            val body = parseJson(request.body).jsonObject
            assertThat(body.keys.toList()).containsExactly("qr")
            assertThat(body.string("qr")).isEqualTo(qr)
        }
    }

    @Test
    fun qrResolveParsesProvidersListAmount() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/providers/providers/qr/resolve" -> okResponseJson(
                        """{"providersList":{"providers":[{"id":"bill-1","name":"Провайдер","fields":[]}],"amount":{"value":73.5,"currency":{"name":"RUB","code":643,"strCode":"643"}}}}"""
                    )
                    else -> errorResponse(404, "{}")
                }
            }

            val resolution = bank.client.payments.providers.resolveQr("https://qr.nspk.ru/TESTER")

            assertThat(resolution.providers.map { it.id }).containsExactly("bill-1")
            assertThat(resolution.amount?.value?.toPlainString()).isEqualTo("73.5")
            assertThat(resolution.amount?.currency).isEqualTo("RUB")
        }
    }

    @Test
    fun qrResolveAcceptsProvidersListArrayAndTopLevelAmount() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/providers/providers/qr/resolve" -> okResponseJson(
                        """{"providersList":[{"id":"bill-1","name":"Провайдер","fields":[]}],"amount":{"value":73.5,"currency":{"code":"RUB"}}}"""
                    )
                    else -> errorResponse(404, "{}")
                }
            }

            val resolution = bank.client.payments.providers.resolveQr("ST00012|Name=Test")

            assertThat(resolution.providers.map { it.id }).containsExactly("bill-1")
            assertThat(resolution.amount?.value?.toPlainString()).isEqualTo("73.5")
        }
    }

    @Test
    fun qrResolveTopLevelQrInvalidThrowsApiExceptionWithBankMessage() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/providers/providers/qr/resolve" -> okResponseJson(
                        """{"code":"QR_INVALID","message":"Этот QR-код не работает"}"""
                    )
                    else -> errorResponse(404, "{}")
                }
            }

            val error = expectThrowsSuspend<ApiException> {
                bank.client.payments.providers.resolveQr("https://qr.nspk.ru/EXPIRED")
            }

            assertThat(error.code).isEqualTo("QR_INVALID")
            assertThat(error.bankMessage).isEqualTo("Этот QR-код не работает")
        }
    }

    @Test
    fun qrResolveWithOnlySbpSubscriptionInfoYieldsNoProviders() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/providers/providers/qr/resolve" -> okResponseJson(
                        """{"sbpSubscriptionInfo":{"legalInfo":{"legalName":"Test"},"qrData":{"qrId":"q1"}}}"""
                    )
                    else -> errorResponse(404, "{}")
                }
            }

            val resolution = bank.client.payments.providers.resolveQr(
                "https://qr.nspk.ru/TESTMERCHANTQR1234567890",
            )

            assertThat(resolution.providers).isEmpty()
            assertThat(resolution.amount).isNull()
        }
    }

    @Test
    fun qrResolveKeepsHiddenProviderDefaultsForPaymentFields() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/providers/providers/qr/resolve" -> okResponseJson(
                        """{"providersList":{"providers":[{"id":"qr-pay","name":"Оплата по QR","fields":[""" +
                            """{"id":"description","name":"Описание","defaultValue":"Invoice","usageTypes":[{"code":"Pay","visible":true}]},""" +
                            """{"id":"qrId","name":"QR","defaultValue":"q123456789","usageTypes":[{"code":"Pay","visible":false,"required":true}]},""" +
                            """{"id":"mcc","name":"MCC","defaultValue":"5812","usageTypes":[{"code":"Pay","visible":false,"required":true}]}""" +
                            """]}]}}""",
                    )
                    else -> errorResponse(404, "{}")
                }
            }

            val provider = bank.client.payments.providers.resolveQr("https://qr.nspk.ru/TESTER")
                .providers.single()
            val fields = payFields(provider).associateBy { it.id }

            assertThat(fields.keys).containsExactly("description", "qrId", "mcc")
            assertThat(fields.getValue("description").visible).isTrue()
            assertThat(fields.getValue("qrId").visible).isFalse()
            assertThat(fields.getValue("qrId").required).isTrue()
            assertThat(fields.getValue("qrId").defaultValue).isEqualTo("q123456789")

            val values = mapOf(
                "description" to "Invoice",
                "qrId" to "q123456789",
                "mcc" to "5812",
            )
            assertThat(validateFields(provider, values)).isEmpty()
        }
    }

    @Test
    fun bankByBikValidatesDigitsAndQueriesBankInfo() = runTest {
        TestBank().use { bank ->
            val capture = readJsonResource("/api/transfer_legal.json")
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/bank_info" -> okResponse(capture["bank_info"]!!)
                    else -> errorResponse(404, "{}")
                }
            }

            val info = bank.client.payments.providers.bankByBik("044-525-000")
            assertThat(info.string("name")).isEqualTo(capture.string("bank_info_name"))
            val request = bank.requestsTo("/v1/bank_info", "GET").single()
            assertThat(request.query["bik"]).isEqualTo("044525000")

            val error = expectThrowsSuspend<ValidationException> {
                bank.client.payments.providers.bankByBik("12345")
            }
            assertThat(error.code).isEqualTo("INVALID_BIK")
            assertThat(bank.requestsTo("/v1/bank_info")).hasSize(1)
        }
    }

    @Test
    fun groupsAndPageUseAliasesAndExpectedQuery() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/providers/providers/groups/filter" -> okResponseJson(
                        """[{"groups":[{"id":"g1","name":"ЖКХ"}]}]"""
                    )
                    "/providers/compatible/page" -> okResponseJson(
                        """{"providersPage":{"providers":[],"totalPages":1}}"""
                    )
                    else -> errorResponse(404, "{}")
                }
            }

            val groups = bank.client.payments.providers.groups()
            assertThat(groups).hasSize(1)
            assertThat(groups[0].string("name")).isEqualTo("ЖКХ")

            val page = bank.client.payments.providers.page("ЖКХ", page = 2, pageSize = 50)
            assertThat(page.containsKey("providers")).isTrue()
            val pageRequest = bank.requestsTo("/providers/compatible/page", "GET").single()
            assertThat(pageRequest.query["groups"]).isEqualTo("Коммунальные платежи")
            assertThat(pageRequest.query["page"]).isEqualTo("2")
            assertThat(pageRequest.query["pageSize"]).isEqualTo("50")
            assertThat(pageRequest.query["frontendFeatureFlag"]).isEqualTo("SHAWithSubs")

            bank.client.payments.providers.page("Интернет, ТВ и телефония")
            val aliasRequests = bank.requestsTo("/providers/compatible/page", "GET")
            assertThat(aliasRequests).hasSize(2)
            assertThat(aliasRequests[1].query["groups"]).isEqualTo("Интернет ТВ и телефония")
        }
    }

    @Test
    fun findFallsBackToCataloguePagesAndCaches() = runTest {
        TestBank().use { bank ->
            val providerJson = """{"id":"mts","name":"МТС","fields":[]}"""
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/providers/compatible/filter" -> okResponseJson("""{"providers":[]}""")
                    "/providers/compatible/page" -> okResponseJson(
                        """{"providers":[$providerJson],"totalPages":3}"""
                    )
                    else -> errorResponse(404, "{}")
                }
            }

            val provider = bank.client.payments.providers.find("mts", group = "ЖКХ")
            assertThat(provider.id).isEqualTo("mts")
            assertThat(provider.name).isEqualTo("МТС")
            val filter = bank.requestsTo("/providers/compatible/filter", "GET").single()
            assertThat(filter.query["ids"]).isEqualTo("mts")
            val pages = bank.requestsTo("/providers/compatible/page", "GET")
            assertThat(pages).hasSize(1)
            assertThat(pages[0].query["groups"]).isEqualTo("Коммунальные платежи")
            assertThat(pages[0].query["page"]).isEqualTo("1")
            assertThat(pages[0].query["pageSize"]).isEqualTo("100")

            val again = bank.client.payments.providers.find("mts", group = "ЖКХ")
            assertThat(again.id).isEqualTo("mts")
            assertThat(bank.requestsTo("/providers/compatible/page")).hasSize(1)
            assertThat(bank.requestsTo("/providers/compatible/filter")).hasSize(1)
        }
    }

    @Test
    fun providerSchemasParseAndValidateFields() {
        val capture = readJsonResource("/api/transfer_legal.json")
        val provider = parseProvider(capture["provider_catalogue"]!!.jsonObject)
        val resolved = parseProvider(capture["provider_resolved"]!!.jsonObject)

        val fields = payFields(provider).associateBy { it.id }
        val resolvedFields = payFields(resolved).associateBy { it.id }
        assertThat(fields.keys).containsAtLeast("bankAcnt", "bankBik", "inn", "addressee", "nds")
        assertThat(resolvedFields.keys).containsAtLeast("bankAcnt", "bankBik", "inn", "addressee", "nds")
        assertThat(fields["addressee"]!!.required).isTrue()
        assertThat(resolvedFields["addressee"]!!.required).isTrue()
        assertThat(fields["comment"]!!.required).isTrue()
        assertThat(fields["kpp"]!!.required).isFalse()
        assertThat(fields["bankBik"]!!.regexp).isEqualTo("(^(?![0]{9})[012]\\d{8}$)")

        val values = linkedMapOf<String, String>()
        for ((key, value) in capture["commission_request"]!!.jsonObject["providerFields"]!!
            .jsonObject) {
            values[key] = value.jsonPrimitive.content
        }
        assertThat(validateFields(provider, values)).isEmpty()

        val mutated = LinkedHashMap(values)
        mutated["bankBik"] = "12"
        mutated.remove("inn")
        mutated["surprise"] = "x"
        val problems = validateFields(provider, mutated)
        assertThat(problems.any { it.startsWith("bankBik") }).isTrue()
        assertThat(problems.any { it.contains("inn") && it.contains("missing") }).isTrue()
        assertThat(problems.any { it.contains("surprise") }).isTrue()
    }
}
