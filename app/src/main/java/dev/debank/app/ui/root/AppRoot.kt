package dev.debank.app.ui.root

import android.content.Context
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel as composeViewModel
import dev.debank.app.AppContainer
import dev.debank.app.feature.home.HomeScreen
import dev.debank.app.feature.home.HomeViewModel
import dev.debank.app.feature.lock.LockScreen
import dev.debank.app.feature.login.LoginScreen
import dev.debank.app.feature.login.LoginViewModel
import dev.debank.app.feature.operations.OperationsScreen
import dev.debank.app.feature.operations.OperationsViewModel
import dev.debank.app.feature.payments.PaymentsExtrasViewModel
import dev.debank.app.feature.payments.PaymentsScreen
import dev.debank.app.feature.payments.PaymentsViewModel
import dev.debank.app.feature.payments.TransferScreen
import dev.debank.app.feature.payments.TransferViewModel
import dev.debank.app.feature.qr.QrPaymentScreen
import dev.debank.app.feature.qr.QrPaymentViewModel
import dev.debank.app.feature.settings.SettingsScreen
import dev.debank.app.feature.settings.SettingsViewModel

inline fun <reified T : ViewModel> simpleFactory(
    crossinline create: () -> T,
): ViewModelProvider.Factory {
    val targetClass = T::class.java
    return object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <VM : ViewModel> create(modelClass: Class<VM>): VM {
            require(modelClass.isAssignableFrom(targetClass)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return create() as VM
        }
    }
}

@Composable
fun AppRoot(
    container: AppContainer,
    viewModel: AppRootViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activity = LocalContext.current as FragmentActivity

    // Keep screenshots and the recents thumbnail blocked on every screen, including
    // payment confirmation/code entry and receipt dialogs.
    LaunchedEffect(Unit) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onForeground(System.currentTimeMillis())
                Lifecycle.Event.ON_STOP -> viewModel.onBackground(System.currentTimeMillis())
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        when {
            state.loading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            !state.authenticated -> {
                val loginVm: LoginViewModel = composeViewModel<LoginViewModel>(
                    key = "login-${state.loginGeneration}",
                    factory = simpleFactory {
                        LoginViewModel(container.client) { viewModel.onLoggedIn() }
                    },
                )
                LoginScreen(
                    viewModel = loginVm,
                    modifier = Modifier.fillMaxSize(),
                    notice = state.notice,
                )
            }

            state.locked -> {
                LockScreen(
                    activity = activity,
                    onUnlocked = viewModel::unlock,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            else -> {
                AuthenticatedRoot(
                    container = container,
                    viewModel = viewModel,
                    state = state,
                )
            }
        }
    }
}

@Composable
private fun AuthenticatedRoot(
    container: AppContainer,
    viewModel: AppRootViewModel,
    state: AppRootState,
) {
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var transferOpen by remember { mutableStateOf(false) }
    var qrOpen by remember { mutableStateOf(false) }
    val generation = state.loginGeneration
    val sessionExpired: () -> Unit = { viewModel.onSessionExpired(generation) }

    val homeVm: HomeViewModel = composeViewModel<HomeViewModel>(
        key = "home-$generation",
        factory = simpleFactory {
            HomeViewModel(
                container.accountsRepository,
                container.operationsRepository,
                sessionExpired,
                container.paymentJournal,
            )
        },
    )
    val operationsVm: OperationsViewModel = composeViewModel<OperationsViewModel>(
        key = "ops-$generation",
        factory = simpleFactory {
            OperationsViewModel(
                container.operationsRepository,
                sessionExpired,
            )
        },
    )
    val paymentsVm: PaymentsViewModel = composeViewModel<PaymentsViewModel>(
        key = "payments-$generation",
        factory = simpleFactory {
            PaymentsViewModel(
                container.paymentJournal,
                container.receiptStore,
                sessionExpired,
            )
        },
    )
    val paymentsExtrasVm: PaymentsExtrasViewModel =
        composeViewModel<PaymentsExtrasViewModel>(
            key = "payments-extras-$generation",
            factory = simpleFactory {
                PaymentsExtrasViewModel(
                    container.operationsRepository,
                    container.accountsRepository,
                    container.documentsRepository,
                    container.pdfFileCache,
                    sessionExpired,
                )
            },
        )
    val transferVm: TransferViewModel = composeViewModel<TransferViewModel>(
        key = "transfer-$generation",
        factory = simpleFactory {
            TransferViewModel(
                container.paymentJournal,
                container.accountsRepository,
                sessionExpired,
            )
        },
    )
    val qrVm: QrPaymentViewModel = composeViewModel<QrPaymentViewModel>(
        key = "qr-$generation",
        factory = simpleFactory {
            QrPaymentViewModel(
                container.paymentJournal,
                container.accountsRepository,
                sessionExpired,
            )
        },
    )
    val settingsVm: SettingsViewModel = composeViewModel<SettingsViewModel>(
        key = "settings-$generation",
        factory = simpleFactory { SettingsViewModel(container) },
    )

    val openNewTransfer: () -> Unit = {
        transferVm.reset()
        selectedTab = 2
        transferOpen = true
    }
    val openNewQr: () -> Unit = {
        qrVm.reset()
        transferOpen = false
        qrOpen = true
    }
    val openTransferFor: (dev.debank.app.data.payments.PaymentAttempt) -> Unit = { attempt ->
        transferVm.resume(attempt)
        selectedTab = 2
        transferOpen = true
    }

    if (qrOpen) {
        QrPaymentScreen(
            viewModel = qrVm,
            onBack = { qrOpen = false },
            onOpenReceipt = { paymentId ->
                qrOpen = false
                paymentsVm.requestReceipt(paymentId)
            },
            modifier = Modifier.fillMaxSize(),
        )
    } else if (selectedTab == 2 && transferOpen) {
        TransferScreen(
            viewModel = transferVm,
            onBack = { transferOpen = false },
            onOpenReceipt = { paymentId ->
                transferOpen = false
                paymentsVm.requestReceipt(paymentId)
            },
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .imePadding(),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when (selectedTab) {
                    0 -> HomeScreen(
                        viewModel = homeVm,
                        onOpenHistory = { selectedTab = 1 },
                        onTransfer = openNewTransfer,
                        onQrPay = openNewQr,
                        onResumePending = openTransferFor,
                        modifier = Modifier.fillMaxSize(),
                    )

                    1 -> OperationsScreen(
                        viewModel = operationsVm,
                        modifier = Modifier.fillMaxSize(),
                    )

                    2 -> PaymentsScreen(
                        viewModel = paymentsVm,
                        extrasViewModel = paymentsExtrasVm,
                        onNewTransfer = openNewTransfer,
                        onNewQr = openNewQr,
                        onResumeAttempt = openTransferFor,
                        modifier = Modifier.fillMaxSize(),
                    )

                    3 -> SettingsScreen(
                        viewModel = settingsVm,
                        lockAvailable = state.lockAvailable,
                        versionName = appVersionName(container.appContext),
                        onLogout = viewModel::logout,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            BottomTabs(
                selectedTab = selectedTab,
                onSelect = {
                    transferOpen = false
                    qrOpen = false
                    selectedTab = it
                },
            )
        }
    }
}

@Composable
private fun BottomTabs(
    selectedTab: Int,
    onSelect: (Int) -> Unit,
) {
    val tabs = listOf("Главная", "История", "Платежи", "Настройки")
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp,
        shadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { index, label ->
                val selected = selectedTab == index
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(onClick = { onSelect(index) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun appVersionName(context: Context): String = try {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.1.0"
} catch (_: Exception) {
    "0.1.0"
}
