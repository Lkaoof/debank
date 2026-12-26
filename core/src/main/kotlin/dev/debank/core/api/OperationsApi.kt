package dev.debank.core.api

import dev.debank.core.model.Operation
import dev.debank.core.model.Period
import dev.debank.core.model.parseOperation
import dev.debank.core.protocol.Endpoints

class OperationsApi(private val caller: ApiCaller) {
    suspend fun history(period: Period, accountId: String? = null): List<Operation> {
        val query = linkedMapOf(
            "start" to period.startMs.toString(),
            "end" to period.endMs.toString(),
        )
        val data = caller.getJson(Endpoints.OPERATIONS, query = query)
        return caller.offMain {
            val operations = asList(data).map(::parseOperation)
            if (accountId != null) {
                operations.filter { it.account == accountId }
            } else {
                operations
            }
        }
    }
}
