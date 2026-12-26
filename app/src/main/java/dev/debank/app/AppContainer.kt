package dev.debank.app

import android.content.Context
import dev.debank.app.data.AccountsRepository
import dev.debank.app.data.OperationsRepository
import dev.debank.app.data.SettingsStore
import dev.debank.app.data.db.DebankDatabase
import dev.debank.app.data.documents.BankDocumentsRepository
import dev.debank.app.data.documents.PdfFileCache
import dev.debank.app.data.payments.CorePaymentGateway
import dev.debank.app.data.payments.PaymentJournal
import dev.debank.app.data.payments.RoomPaymentAttemptStore
import dev.debank.app.data.receipts.ReceiptStore
import dev.debank.app.security.KeystoreSessionStore
import dev.debank.core.client.TBankClient
import dev.debank.core.protocol.HttpRequest
import dev.debank.core.transport.HttpEngine
import dev.debank.core.transport.HttpResponse
import dev.debank.core.transport.OkHttpEngine
import dev.debank.core.transport.RateLimiter
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext

    private val databaseLazy = lazy { DebankDatabase.build(appContext) }
    val database: DebankDatabase by databaseLazy

    val sessionStore: KeystoreSessionStore by lazy { KeystoreSessionStore(appContext) }

    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build()
    }

    private val transportLazy = lazy {
        OkHttpEngine(httpClient, RateLimiter())
    }

    // Session restore and cached Home startup must not pay OkHttpClient construction.
    // The first actual request builds the transport off Main.
    private val lazyTransport = object : HttpEngine {
        override suspend fun send(request: HttpRequest): HttpResponse =
            withContext(Dispatchers.IO) { transportLazy.value }.send(request)

        override fun close() {
            if (transportLazy.isInitialized()) {
                try {
                    transportLazy.value.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    private val clientLazy = lazy {
        TBankClient(
            transport = lazyTransport,
            store = sessionStore,
            qrResolveDiagnostics = ::qrResolveDiagnostics,
        )
    }
    val client: TBankClient by clientLazy

    val accountsRepository: AccountsRepository by lazy { AccountsRepository(database, client) }

    val operationsRepository: OperationsRepository by lazy { OperationsRepository(database, client) }

    val documentsRepository: BankDocumentsRepository by lazy { BankDocumentsRepository(client) }

    val pdfFileCache: PdfFileCache by lazy {
        PdfFileCache(java.io.File(appContext.filesDir, "documents"))
    }

    val paymentGateway: CorePaymentGateway by lazy { CorePaymentGateway(client) }

    val paymentJournal: PaymentJournal by lazy {
        PaymentJournal(
            store = RoomPaymentAttemptStore(database.paymentAttemptDao()),
            gateway = paymentGateway,
        )
    }

    val receiptStore: ReceiptStore by lazy {
        ReceiptStore(
            cacheDir = java.io.File(appContext.filesDir, "receipts"),
            fetch = { paymentId -> client.documents.receiptPdf(paymentId) },
        )
    }

    val settingsStore: SettingsStore by lazy { SettingsStore(appContext) }

    private val loadMutex = Mutex()

    @Volatile
    private var sessionLoaded = false

    suspend fun loadSession() {
        if (sessionLoaded) return
        loadMutex.withLock {
            if (sessionLoaded) return@withLock
            withContext(Dispatchers.IO) {
                client.load()
            }
            sessionLoaded = true
        }
    }

    /**
     * Best-effort warm-up of the Room database while the encrypted session is being
     * restored. Only opens the DB and runs a couple of trivial indexed queries; all
     * work stays off Main and failures are ignored.
     */
    suspend fun warmUpCache() {
        withContext(Dispatchers.IO) {
            try {
                val syncDao = database.syncDao()
                syncDao.getSync("accounts")
                syncDao.getSync("operations")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // HomeViewModel will open/query the DB when it is needed.
            }
        }
    }

    suspend fun logout() {
        client.logout()
    }

    /** Load a fresh device identity after logout so the next login starts cleanly. */
    suspend fun reloadSession() {
        loadMutex.withLock {
            withContext(Dispatchers.IO) {
                client.load()
            }
            sessionLoaded = true
        }
    }

    fun close() {
        if (clientLazy.isInitialized()) {
            try {
                client.close()
            } catch (_: Exception) {
            }
        }
        if (databaseLazy.isInitialized()) {
            try {
                database.close()
            } catch (_: Exception) {
            }
        }
    }
}
