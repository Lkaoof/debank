package dev.debank.app.ui.root

import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel as composeViewModel
import dev.debank.app.AppContainer
import dev.debank.app.R
import dev.debank.app.data.AnimationsMode
import dev.debank.app.data.OperationView
import dev.debank.app.data.TabId
import dev.debank.app.data.payments.PaymentAttempt
import dev.debank.app.data.payments.PaymentAttemptKind
import dev.debank.app.feature.home.HomeScreen
import dev.debank.app.feature.home.HomeViewModel
import dev.debank.app.feature.licenses.LicenseNoticesScreen
import dev.debank.app.feature.lock.LockScreen
import dev.debank.app.feature.login.LoginScreen
import dev.debank.app.feature.login.LoginViewModel
import dev.debank.app.feature.operations.OperationDetailScreen
import dev.debank.app.feature.operations.OperationsScreen
import dev.debank.app.feature.operations.OperationsViewModel
import dev.debank.app.feature.payments.PaymentsExtrasViewModel
import dev.debank.app.feature.payments.PaymentsScreen
import dev.debank.app.feature.payments.PaymentsViewModel
import dev.debank.app.feature.payments.TransferScreen
import dev.debank.app.feature.payments.TransferViewModel
import dev.debank.app.feature.qr.QrPaymentScreen
import dev.debank.app.feature.qr.QrPaymentViewModel
import dev.debank.app.feature.settings.InterfaceCustomizationScreen
import dev.debank.app.feature.settings.SettingsScreen
import dev.debank.app.feature.settings.SettingsViewModel
import dev.debank.app.ui.theme.AmountMaskState
import dev.debank.app.ui.theme.Dimens
import dev.debank.app.ui.theme.LocalAmountMask
import dev.debank.app.ui.theme.LocalReduceMotion
import dev.debank.app.ui.theme.Motion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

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

private enum class RootStage {
    LOADING,
    LOGIN,
    LOCK,
    AUTHENTICATED,
}

private const val ROUTE_HISTORY = "history"
private const val ROUTE_PAYMENTS = "payments"
private const val ROUTE_OPERATION_DETAIL = "operation_detail"
private const val ROUTE_SETTINGS_INTERFACE = "settings_interface"
private const val ROUTE_SETTINGS_LICENSES = "settings_licenses"

private const val FLOW_TRANSFER = "transfer"
private const val FLOW_QR = "qr"

private const val ROUTE_FORWARD = 1
private const val ROUTE_BACK = -1

private data class TabSpec(
    val id: TabId,
    val labelRes: Int,
    val iconRes: Int,
)

private val TAB_SPECS = listOf(
    TabSpec(TabId.HOME, R.string.root_tab_home, R.drawable.ic_home),
    TabSpec(TabId.HISTORY, R.string.root_tab_history, R.drawable.ic_history),
    TabSpec(TabId.PAYMENTS, R.string.root_tab_payments, R.drawable.ic_payments),
    TabSpec(TabId.SETTINGS, R.string.root_tab_settings, R.drawable.ic_settings),
)

private fun tabSpec(tab: TabId): TabSpec = TAB_SPECS.first { it.id == tab }

@Composable
fun AppRoot(
    container: AppContainer,
    viewModel: AppRootViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // MainActivity applies FLAG_SECURE in onCreate; keep the activity reference for
    // the lock screen's biometric prompt host.
    val context = LocalContext.current
    val activity = context as FragmentActivity

    // Keep screenshots and the recents thumbnail blocked on every screen, including
    // payment confirmation/code entry and receipt sheets.
    LaunchedEffect(activity) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    val systemAnimationsOff = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    }.getOrDefault(false)
    val reduceMotion = state.preferences.animationsMode == AnimationsMode.REDUCED ||
        (state.preferences.animationsMode == AnimationsMode.SYSTEM && systemAnimationsOff)

    var revealed by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onForeground(System.currentTimeMillis())
                Lifecycle.Event.ON_STOP -> {
                    viewModel.onBackground(System.currentTimeMillis())
                    revealed = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(state.locked, state.authenticated) {
        if (state.locked || !state.authenticated) {
            revealed = false
        }
    }

    LaunchedEffect(state.preferences.hideBalances) {
        if (!state.preferences.hideBalances) {
            revealed = false
        }
    }

    // Feature ViewModels live in a clearable owner scoped to the login generation.
    val generationOwner: ViewModelStoreOwner = remember(state.loginGeneration) {
        object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = ViewModelStore()
        }
    }
    DisposableEffect(generationOwner) {
        onDispose {
            generationOwner.viewModelStore.clear()
        }
    }

    val authStateHolder = rememberSaveableStateHolder()
    var lastLoginGeneration by remember { mutableStateOf(state.loginGeneration) }
    LaunchedEffect(state.loginGeneration) {
        if (lastLoginGeneration != state.loginGeneration) {
            authStateHolder.removeState("auth-$lastLoginGeneration")
            lastLoginGeneration = state.loginGeneration
        }
    }
    val stage = when {
        state.loading -> RootStage.LOADING
        !state.authenticated -> RootStage.LOGIN
        state.locked -> RootStage.LOCK
        else -> RootStage.AUTHENTICATED
    }
    val authAnimationSpec = tween<Float>(
        durationMillis = if (reduceMotion) 0 else Motion.Medium,
        easing = Motion.enterEasing,
    )

    CompositionLocalProvider(
        LocalReduceMotion provides reduceMotion,
        LocalAmountMask provides AmountMaskState(
            hideBalances = state.preferences.hideBalances,
            revealed = revealed,
            onReveal = { revealed = !revealed },
        ),
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            Crossfade(
                targetState = stage,
                animationSpec = authAnimationSpec,
                label = "root-auth",
                modifier = Modifier.fillMaxSize(),
            ) { target ->
                when (target) {
                    RootStage.LOADING -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }

                    RootStage.LOGIN -> {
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

                    RootStage.LOCK -> {
                        LockScreen(
                            activity = activity,
                            onUnlocked = viewModel::unlock,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    RootStage.AUTHENTICATED -> {
                        // The outgoing auth Crossfade frame can still be composed
                        // after logout/session expiry. Do not build feature screens
                        // (and their generation-scoped ViewModels) while unauthenticated.
                        if (state.authenticated) {
                            authStateHolder.SaveableStateProvider("auth-${state.loginGeneration}") {
                                AuthenticatedRoot(
                                    container = container,
                                    viewModel = viewModel,
                                    state = state,
                                    generationOwner = generationOwner,
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.background),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthenticatedRoot(
    container: AppContainer,
    viewModel: AppRootViewModel,
    state: AppRootState,
    generationOwner: ViewModelStoreOwner,
) {
    val generation = state.loginGeneration
    val sessionExpired: () -> Unit = { viewModel.onSessionExpired(generation) }

    val preferences = state.preferences
    val visibleTabs = remember(preferences.tabsOrder, preferences.tabsHidden) {
        val base = preferences.tabsOrder
            .filter { it !in preferences.tabsHidden }
            .distinct()
        val withHome = if (TabId.HOME in base) base else listOf(TabId.HOME) + base
        if (TabId.SETTINGS in withHome) withHome else withHome + TabId.SETTINGS
    }

    var selectedTabName by rememberSaveable { mutableStateOf(TabId.HOME.name) }
    val requestedTab = TabId.entries.firstOrNull { it.name == selectedTabName } ?: TabId.HOME
    val selectedTab = if (requestedTab in visibleTabs) requestedTab else TabId.HOME
    LaunchedEffect(selectedTab) {
        if (selectedTabName != selectedTab.name) {
            selectedTabName = selectedTab.name
        }
    }

    var pushedRoute by rememberSaveable { mutableStateOf<String?>(null) }
    // Persist only the opaque operation id; the payload is re-read from the
    // Room cache after configuration change/process death so the detail route
    // survives rotation without putting raw operation JSON in saved state.
    var selectedOperationId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedOperation by remember { mutableStateOf<OperationView?>(null) }
    var activeFlow by rememberSaveable { mutableStateOf<String?>(null) }
    var resumeAttemptKey by rememberSaveable { mutableStateOf<String?>(null) }
    var receiptPaymentId by rememberSaveable { mutableStateOf<String?>(null) }
    var routeDirection by remember { mutableStateOf(ROUTE_FORWARD) }

    val tabStateHolder = rememberSaveableStateHolder()
    val routeStateHolder = rememberSaveableStateHolder()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val closePushedRoute: () -> Unit = {
        routeDirection = ROUTE_BACK
        pushedRoute = null
        selectedOperationId = null
    }
    val openHistory: () -> Unit = {
        if (TabId.HISTORY in visibleTabs) {
            selectedTabName = TabId.HISTORY.name
        } else {
            routeDirection = ROUTE_FORWARD
            pushedRoute = ROUTE_HISTORY
        }
    }
    val openPayments: () -> Unit = {
        if (TabId.PAYMENTS in visibleTabs) {
            selectedTabName = TabId.PAYMENTS.name
        } else {
            routeDirection = ROUTE_FORWARD
            pushedRoute = ROUTE_PAYMENTS
        }
    }
    val openSettingsInterface: () -> Unit = {
        selectedTabName = TabId.SETTINGS.name
        routeDirection = ROUTE_FORWARD
        pushedRoute = ROUTE_SETTINGS_INTERFACE
    }
    val openSettingsLicenses: () -> Unit = {
        routeDirection = ROUTE_FORWARD
        pushedRoute = ROUTE_SETTINGS_LICENSES
    }
    val openOperationDetail: (OperationView) -> Unit = { operation ->
        selectedOperationId = operation.id
        selectedOperation = operation
        routeDirection = ROUTE_FORWARD
        pushedRoute = ROUTE_OPERATION_DETAIL
    }

    val openNewTransfer: () -> Unit = {
        resumeAttemptKey = null
        routeDirection = ROUTE_FORWARD
        activeFlow = FLOW_TRANSFER
    }
    val openNewQr: () -> Unit = {
        resumeAttemptKey = null
        routeDirection = ROUTE_FORWARD
        activeFlow = FLOW_QR
    }
    val openResumeAttempt: (PaymentAttempt) -> Unit = { attempt ->
        resumeAttemptKey = attempt.key
        routeDirection = ROUTE_FORWARD
        activeFlow = when (attempt.kind) {
            PaymentAttemptKind.QR -> FLOW_QR
            PaymentAttemptKind.TRANSFER -> FLOW_TRANSFER
        }
    }
    val closeFlow: () -> Unit = {
        routeDirection = ROUTE_BACK
        activeFlow = null
        resumeAttemptKey = null
    }
    val openReceipt: (String) -> Unit = { paymentId ->
        receiptPaymentId = paymentId
    }

    LaunchedEffect(selectedTab, pushedRoute) {
        if (selectedTab == TabId.SETTINGS ||
            pushedRoute == ROUTE_SETTINGS_INTERFACE ||
            pushedRoute == ROUTE_SETTINGS_LICENSES
        ) {
            viewModel.refreshLockAvailability()
        }
    }
    LaunchedEffect(pushedRoute, selectedOperationId) {
        if (pushedRoute != ROUTE_OPERATION_DETAIL) return@LaunchedEffect
        val operationId = selectedOperationId
        if (operationId == null) {
            routeDirection = ROUTE_BACK
            pushedRoute = null
            return@LaunchedEffect
        }
        if (selectedOperation?.id == operationId) return@LaunchedEffect
        val loaded = try {
            container.operationsRepository.getOperation(operationId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (pushedRoute != ROUTE_OPERATION_DETAIL || selectedOperationId != operationId) {
            return@LaunchedEffect
        }
        if (loaded == null) {
            routeDirection = ROUTE_BACK
            pushedRoute = null
            selectedOperationId = null
        } else {
            selectedOperation = loaded
        }
    }

    val secondaryTabSelected = selectedTab == TabId.HISTORY || selectedTab == TabId.PAYMENTS
    // Registered before child content so pushed routes/screens' own BackHandlers
    // (and tab detail views) take precedence while this one handles the tab root.
    BackHandler(
        enabled = state.authenticated &&
            !state.locked &&
            activeFlow == null &&
            pushedRoute == null &&
            receiptPaymentId == null &&
            secondaryTabSelected,
    ) {
        selectedTabName = TabId.HOME.name
    }

    val overlayKey: String? = activeFlow?.let { "flow:$it" }
        ?: pushedRoute?.let { "route:$it" }
    val reduceMotion = LocalReduceMotion.current
    val slidePx = with(LocalDensity.current) { 20.dp.roundToPx() }
    val overlayFadeInSpec = tween<Float>(
        durationMillis = if (reduceMotion) 0 else Motion.Medium,
        easing = Motion.enterEasing,
    )
    val overlaySlideInSpec = tween<IntOffset>(
        durationMillis = if (reduceMotion) 0 else Motion.Medium,
        easing = Motion.enterEasing,
    )
    val overlaySlideOutSpec = tween<IntOffset>(
        durationMillis = if (reduceMotion) 0 else Motion.Medium,
        easing = Motion.exitEasing,
    )
    val overlayFadeOutFastSpec = tween<Float>(
        durationMillis = if (reduceMotion) 0 else Motion.Fast,
        easing = Motion.exitEasing,
    )
    val overlayFadeOutSpec = tween<Float>(
        durationMillis = if (reduceMotion) 0 else Motion.Medium,
        easing = Motion.exitEasing,
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        AnimatedContent(
            targetState = overlayKey,
            transitionSpec = {
                if (reduceMotion) {
                    fadeIn(tween(durationMillis = 0)) togetherWith fadeOut(tween(durationMillis = 0))
                } else if (routeDirection >= ROUTE_FORWARD) {
                    (slideInHorizontally(overlaySlideInSpec) { slidePx } +
                        fadeIn(overlayFadeInSpec)) togetherWith
                        fadeOut(overlayFadeOutFastSpec)
                } else {
                    fadeIn(overlayFadeInSpec) togetherWith
                        (slideOutHorizontally(overlaySlideOutSpec) { slidePx } +
                            fadeOut(overlayFadeOutSpec))
                }
            },
            label = "root-overlay",
            modifier = Modifier.fillMaxSize(),
        ) { key ->
            if (key == null) {
                TabShell(
                    container = container,
                    state = state,
                    generation = generation,
                    sessionExpired = sessionExpired,
                    owner = generationOwner,
                    visibleTabs = visibleTabs,
                    selectedTab = selectedTab,
                    onSelectTab = { tab ->
                        selectedTabName = if (tab in visibleTabs) tab.name else TabId.HOME.name
                    },
                    stateHolder = tabStateHolder,
                    onOpenHistory = openHistory,
                    onOpenPayments = openPayments,
                    onTransfer = openNewTransfer,
                    onQrPay = openNewQr,
                    onResumeAttempt = openResumeAttempt,
                    onOpenOperation = openOperationDetail,
                    onOpenSettingsInterface = openSettingsInterface,
                    onOpenReceipt = openReceipt,
                    onOpenSettingsLicenses = openSettingsLicenses,
                    onLogout = viewModel::logout,
                )
            } else if (key.startsWith("flow:")) {
                val flow = key.removePrefix("flow:")
                FlowHost(
                    flow = flow,
                    isActive = activeFlow == flow,
                    container = container,
                    generation = generation,
                    sessionExpired = sessionExpired,
                    owner = generationOwner,
                    resumeAttemptKey = resumeAttemptKey,
                    onBack = closeFlow,
                    onOpenReceipt = openReceipt,
                )
            } else {
                val route = key.removePrefix("route:")
                routeStateHolder.SaveableStateProvider("route-$route") {
                    PushedRouteHost(
                        route = route,
                        container = container,
                        state = state,
                        generation = generation,
                        sessionExpired = sessionExpired,
                        owner = generationOwner,
                        selectedOperation = selectedOperation,
                        onBack = closePushedRoute,
                        onOpenReceipt = openReceipt,
                        onNewTransfer = openNewTransfer,
                        onNewQr = openNewQr,
                        onResumeAttempt = openResumeAttempt,
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (overlayKey == null) 80.dp else Dimens.spaceSm)
                .padding(horizontal = Dimens.spaceLg),
        )

        receiptPaymentId?.let { paymentId ->
            RootReceiptSheet(
                paymentId = paymentId,
                container = container,
                onSessionExpired = { viewModel.onSessionExpired(generation) },
                onDismiss = { receiptPaymentId = null },
                onMessage = { message ->
                    scope.launch {
                        snackbarHostState.showSnackbar(message)
                    }
                },
            )
        }
    }
}

@Composable
private fun TabShell(
    container: AppContainer,
    state: AppRootState,
    generation: Int,
    sessionExpired: () -> Unit,
    owner: ViewModelStoreOwner,
    visibleTabs: List<TabId>,
    selectedTab: TabId,
    onSelectTab: (TabId) -> Unit,
    stateHolder: SaveableStateHolder,
    onOpenHistory: () -> Unit,
    onOpenPayments: () -> Unit,
    onTransfer: () -> Unit,
    onQrPay: () -> Unit,
    onResumeAttempt: (PaymentAttempt) -> Unit,
    onOpenOperation: (OperationView) -> Unit,
    onOpenSettingsInterface: () -> Unit,
    onOpenSettingsLicenses: () -> Unit,
    onOpenReceipt: (String) -> Unit,
    onLogout: () -> Unit,
) {
    val reduceMotion = LocalReduceMotion.current
    val settlePx = with(LocalDensity.current) { 8.dp.roundToPx() }
    val fadeInSpec = tween<Float>(
        durationMillis = if (reduceMotion) 0 else Motion.Short,
        easing = Motion.enterEasing,
    )
    val slideSpec = tween<IntOffset>(
        durationMillis = if (reduceMotion) 0 else Motion.Short,
        easing = Motion.enterEasing,
    )
    val fadeOutSpec = tween<Float>(
        durationMillis = if (reduceMotion) 0 else Motion.Fast,
        easing = Motion.exitEasing,
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    if (reduceMotion) {
                        fadeIn(tween(durationMillis = 0)) togetherWith
                            fadeOut(tween(durationMillis = 0))
                    } else {
                        (fadeIn(fadeInSpec) +
                            slideInVertically(slideSpec) { settlePx }) togetherWith
                            fadeOut(fadeOutSpec)
                    }
                },
                label = "tab-content",
                modifier = Modifier.fillMaxSize(),
            ) { tab ->
                stateHolder.SaveableStateProvider("tab-${tab.name}") {
                    when (tab) {
                        TabId.HOME -> {
                            val homeVm: HomeViewModel = composeViewModel<HomeViewModel>(
                                viewModelStoreOwner = owner,
                                key = "home-$generation",
                                factory = simpleFactory {
                                    HomeViewModel(
                                        container.accountsRepository,
                                        container.operationsRepository,
                                        sessionExpired,
                                        container.paymentJournal,
                                        container.settingsStore,
                                    )
                                },
                            )
                            HomeScreen(
                                viewModel = homeVm,
                                onOpenHistory = onOpenHistory,
                                onOpenPayments = onOpenPayments,
                                onTransfer = onTransfer,
                                onQrPay = onQrPay,
                                onResumePending = onResumeAttempt,
                                onOpenOperation = onOpenOperation,
                                onOpenSettingsInterface = onOpenSettingsInterface,
                                showPaymentsEntry = TabId.PAYMENTS in state.preferences.tabsHidden,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        TabId.HISTORY -> {
                            val operationsVm: OperationsViewModel =
                                composeViewModel<OperationsViewModel>(
                                    viewModelStoreOwner = owner,
                                    key = "ops-tab-$generation",
                                    factory = simpleFactory {
                                        OperationsViewModel(
                                            container.operationsRepository,
                                            sessionExpired,
                                            container.settingsStore,
                                        )
                                    },
                                )
                            OperationsScreen(
                                viewModel = operationsVm,
                                onOpenReceipt = onOpenReceipt,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        TabId.PAYMENTS -> {
                            val paymentsVm: PaymentsViewModel = composeViewModel<PaymentsViewModel>(
                                viewModelStoreOwner = owner,
                                key = "payments-$generation",
                                factory = simpleFactory {
                                    PaymentsViewModel(
                                        container.paymentJournal,
                                        sessionExpired,
                                    )
                                },
                            )
                            val extrasVm: PaymentsExtrasViewModel =
                                composeViewModel<PaymentsExtrasViewModel>(
                                    viewModelStoreOwner = owner,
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
                            PaymentsScreen(
                                viewModel = paymentsVm,
                                extrasViewModel = extrasVm,
                                onNewTransfer = onTransfer,
                                onNewQr = onQrPay,
                                onResumeAttempt = onResumeAttempt,
                                onOpenReceipt = onOpenReceipt,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        TabId.SETTINGS -> {
                            val settingsVm: SettingsViewModel = composeViewModel<SettingsViewModel>(
                                viewModelStoreOwner = owner,
                                key = "settings-$generation",
                                factory = simpleFactory { SettingsViewModel(container) },
                            )
                            SettingsScreen(
                                viewModel = settingsVm,
                                lockAvailable = state.lockAvailable,
                                onLogout = onLogout,
                                onOpenInterface = onOpenSettingsInterface,
                                onOpenLicenses = onOpenSettingsLicenses,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
        NavigationBar(modifier = Modifier.fillMaxWidth()) {
            visibleTabs.forEach { tab ->
                val spec = tabSpec(tab)
                NavigationBarItem(
                    selected = selectedTab == tab,
                    onClick = { onSelectTab(tab) },
                    icon = {
                        Icon(
                            painter = painterResource(spec.iconRes),
                            contentDescription = null,
                        )
                    },
                    label = { Text(stringResource(spec.labelRes)) },
                    alwaysShowLabel = true,
                )
            }
        }
    }
}

@Composable
private fun PushedRouteHost(
    route: String,
    container: AppContainer,
    state: AppRootState,
    generation: Int,
    sessionExpired: () -> Unit,
    owner: ViewModelStoreOwner,
    selectedOperation: OperationView?,
    onBack: () -> Unit,
    onOpenReceipt: (String) -> Unit,
    onNewTransfer: () -> Unit,
    onNewQr: () -> Unit,
    onResumeAttempt: (PaymentAttempt) -> Unit,
) {
    when (route) {
        ROUTE_HISTORY -> {
            val operationsVm: OperationsViewModel = composeViewModel<OperationsViewModel>(
                viewModelStoreOwner = owner,
                key = "ops-pushed-$generation",
                factory = simpleFactory {
                    OperationsViewModel(
                        container.operationsRepository,
                        sessionExpired,
                        container.settingsStore,
                    )
                },
            )
            OperationsScreen(
                viewModel = operationsVm,
                onOpenReceipt = onOpenReceipt,
                onBack = onBack,
                modifier = Modifier.fillMaxSize(),
            )
        }

        ROUTE_PAYMENTS -> {
            val paymentsVm: PaymentsViewModel = composeViewModel<PaymentsViewModel>(
                viewModelStoreOwner = owner,
                key = "payments-$generation",
                factory = simpleFactory {
                    PaymentsViewModel(
                        container.paymentJournal,
                        sessionExpired,
                    )
                },
            )
            val extrasVm: PaymentsExtrasViewModel = composeViewModel<PaymentsExtrasViewModel>(
                viewModelStoreOwner = owner,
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
            PaymentsScreen(
                viewModel = paymentsVm,
                extrasViewModel = extrasVm,
                onNewTransfer = onNewTransfer,
                onNewQr = onNewQr,
                onResumeAttempt = onResumeAttempt,
                onOpenReceipt = onOpenReceipt,
                onBack = onBack,
                modifier = Modifier.fillMaxSize(),
            )
        }

        ROUTE_OPERATION_DETAIL -> {
            val operation = selectedOperation
            if (operation != null) {
                OperationDetailScreen(
                    operation = operation,
                    onBack = onBack,
                    onOpenReceipt = onOpenReceipt,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                )
            }
        }

        ROUTE_SETTINGS_INTERFACE -> {
            val settingsVm: SettingsViewModel = composeViewModel<SettingsViewModel>(
                viewModelStoreOwner = owner,
                key = "settings-$generation",
                factory = simpleFactory { SettingsViewModel(container) },
            )
            InterfaceCustomizationScreen(
                viewModel = settingsVm,
                onBack = onBack,
                modifier = Modifier.fillMaxSize(),
            )
        }

        ROUTE_SETTINGS_LICENSES -> {
            LicenseNoticesScreen(
                onBack = onBack,
                modifier = Modifier.fillMaxSize(),
            )
        }

        else -> {
            LaunchedEffect(route) {
                onBack()
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            )
        }
    }
}

@Composable
private fun FlowHost(
    flow: String,
    isActive: Boolean,
    container: AppContainer,
    generation: Int,
    sessionExpired: () -> Unit,
    owner: ViewModelStoreOwner,
    resumeAttemptKey: String?,
    onBack: () -> Unit,
    onOpenReceipt: (String) -> Unit,
) {
    val currentIsActive by rememberUpdatedState(isActive)
    val currentResumeKey by rememberUpdatedState(resumeAttemptKey)

    when (flow) {
        FLOW_TRANSFER -> {
            val transferVm: TransferViewModel = composeViewModel<TransferViewModel>(
                viewModelStoreOwner = owner,
                key = "transfer-$generation",
                factory = simpleFactory {
                    TransferViewModel(
                        container.paymentJournal,
                        container.accountsRepository,
                        sessionExpired,
                    )
                },
            )
            LaunchedEffect(flow, resumeAttemptKey, isActive) {
                if (!isActive) return@LaunchedEffect
                val launchedKey = resumeAttemptKey
                if (launchedKey == null) {
                    transferVm.reset()
                } else {
                    val attempt = try {
                        container.paymentJournal.get(launchedKey)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (!currentIsActive || currentResumeKey != launchedKey) {
                        return@LaunchedEffect
                    }
                    if (attempt != null && attempt.kind == PaymentAttemptKind.TRANSFER) {
                        transferVm.resume(attempt)
                    } else {
                        transferVm.reset()
                    }
                }
            }
            TransferScreen(
                viewModel = transferVm,
                onBack = onBack,
                onOpenReceipt = onOpenReceipt,
                modifier = Modifier.fillMaxSize(),
            )
        }

        FLOW_QR -> {
            val qrVm: QrPaymentViewModel = composeViewModel<QrPaymentViewModel>(
                viewModelStoreOwner = owner,
                key = "qr-$generation",
                factory = simpleFactory {
                    QrPaymentViewModel(
                        container.paymentJournal,
                        container.accountsRepository,
                        sessionExpired,
                    )
                },
            )
            LaunchedEffect(flow, resumeAttemptKey, isActive) {
                if (!isActive) return@LaunchedEffect
                val launchedKey = resumeAttemptKey
                if (launchedKey == null) {
                    qrVm.reset()
                } else {
                    val attempt = try {
                        container.paymentJournal.get(launchedKey)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (!currentIsActive || currentResumeKey != launchedKey) {
                        return@LaunchedEffect
                    }
                    if (attempt != null && attempt.kind == PaymentAttemptKind.QR) {
                        qrVm.resume(attempt)
                    } else {
                        qrVm.reset()
                    }
                }
            }
            QrPaymentScreen(
                viewModel = qrVm,
                onBack = onBack,
                onOpenReceipt = onOpenReceipt,
                modifier = Modifier.fillMaxSize(),
            )
        }

        else -> {
            LaunchedEffect(flow) {
                onBack()
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            )
        }
    }
}
