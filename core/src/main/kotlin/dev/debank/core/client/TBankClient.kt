package dev.debank.core.client

import dev.debank.core.api.AccountsApi
import dev.debank.core.api.ApiCaller
import dev.debank.core.api.DocumentsApi
import dev.debank.core.api.OperationsApi
import dev.debank.core.api.PaymentsApi
import dev.debank.core.auth.LoginFlow
import dev.debank.core.auth.SessionManager
import dev.debank.core.auth.SessionStore
import dev.debank.core.protocol.DeviceProfile
import dev.debank.core.transport.HttpEngine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

class TBankClient(
    val transport: HttpEngine,
    val store: SessionStore,
    val deviceProfile: DeviceProfile = DeviceProfile(),
    clock: () -> Double = { System.currentTimeMillis() / 1000.0 },
    qrResolveDiagnostics: (String) -> Unit = {},
    workDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AutoCloseable {
    val sessions: SessionManager = SessionManager(transport, store, clock)
    private val caller: ApiCaller = ApiCaller(transport, sessions, workDispatcher)

    val accounts: AccountsApi = AccountsApi(caller)
    val operations: OperationsApi = OperationsApi(caller)
    val documents: DocumentsApi = DocumentsApi(caller)
    val payments: PaymentsApi = PaymentsApi(
        caller,
        accounts,
        deviceProfile,
        qrResolveDiagnostics = qrResolveDiagnostics,
    )

    val authenticated: Boolean
        get() = sessions.authenticated

    suspend fun load() {
        sessions.load()
    }

    suspend fun logout() {
        sessions.logout()
    }

    fun login(): LoginFlow = LoginFlow(sessions)

    override fun close() {
        transport.close()
    }
}
