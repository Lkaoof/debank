package dev.debank.app.qr

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.debank.app.R
import dev.debank.app.ui.components.DebankCard
import dev.debank.app.ui.components.EmptyState
import dev.debank.app.ui.components.ErrorBanner
import dev.debank.app.ui.components.PrimaryButton
import dev.debank.app.ui.components.SecondaryButton
import dev.debank.app.ui.theme.Dimens
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private const val MIN_ANALYSIS_INTERVAL_MS = 150L
private const val TARGET_ANALYSIS_WIDTH = 640
private const val TARGET_ANALYSIS_HEIGHT = 480
private const val PREVIEW_ASPECT_RATIO = 4f / 3f
private const val MIN_PREVIEW_HEIGHT_DP = 160
private const val MAX_PREVIEW_HEIGHT_DP = 360
private const val MAX_PREVIEW_WIDTH_DP = 480
private const val VIEWFINDER_CORNER_DP = 24
private const val VIEWFINDER_STROKE_DP = 3
private const val VIEWFINDER_SIZE_FRACTION = 0.68f

/**
 * CameraX QR scanner panel (preview + analysis) with a manual text fallback.
 *
 * Camera permission is requested only while [active] is true. Decoded text is delivered at most
 * once per active scan; the guard resets when [active] toggles false -> true.
 */
@Composable
fun QrScannerPanel(
    active: Boolean,
    onDecoded: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val onDecodedState = rememberUpdatedState(onDecoded)
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val delivered = remember { AtomicBoolean(false) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose { analysisExecutor.shutdownNow() }
    }

    val scannerTitle = stringResource(R.string.flow_scanner_title)
    val scannerOff = stringResource(R.string.flow_scanner_off)
    val cameraTitle = stringResource(R.string.flow_camera_access_title)
    val cameraDeniedSettings = stringResource(R.string.flow_camera_denied_settings)
    val cameraDeniedRequest = stringResource(R.string.flow_camera_denied_request)
    val cameraAllow = stringResource(R.string.flow_camera_allow)
    val cameraOpenSettings = stringResource(R.string.flow_camera_open_settings)
    val cameraRequesting = stringResource(R.string.flow_camera_requesting)
    val cameraRationale = stringResource(R.string.flow_camera_rationale)
    val cameraStartError = stringResource(R.string.flow_camera_start_error)
    val torchLabel = stringResource(R.string.flow_torch)
    val torchOnState = stringResource(R.string.flow_torch_on)
    val torchOffState = stringResource(R.string.flow_torch_off)
    val manualTitle = stringResource(R.string.flow_manual_qr_title)
    val manualDescription = stringResource(R.string.flow_manual_qr_description)
    val manualLabel = stringResource(R.string.flow_manual_qr_label)
    val manualPlaceholder = stringResource(R.string.flow_manual_qr_placeholder)
    val continueLabel = stringResource(R.string.flow_continue)

    var hasPermission by remember {
        mutableStateOf(hasCameraPermission(context))
    }
    var permissionRequested by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    var canRequestAgain by remember { mutableStateOf(true) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    var torchAvailable by remember { mutableStateOf(false) }
    var manualText by rememberSaveable { mutableStateOf("") }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        permissionRequested = true
        hasPermission = granted
        permissionDenied = !granted
        if (!granted) {
            val activity = context.findActivity()
            canRequestAgain = if (activity == null) {
                true
            } else {
                ActivityCompat.shouldShowRequestPermissionRationale(
                    activity,
                    Manifest.permission.CAMERA,
                )
            }
        } else {
            canRequestAgain = true
        }
    }

    val requestCameraPermission: () -> Unit = {
        permissionRequested = true
        permissionDenied = false
        try {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        } catch (_: Exception) {
            permissionDenied = true
        }
    }

    val openAppSettings: () -> Unit = {
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            // Settings screen unavailable; manual QR input stays visible below.
        }
    }

    LaunchedEffect(active) {
        delivered.set(false)
        cameraError = null
        torchOn = false
        camera = null
        if (active) {
            val granted = hasCameraPermission(context)
            hasPermission = granted
            if (granted) {
                permissionDenied = false
                permissionRequested = false
            } else {
                requestCameraPermission()
            }
        } else {
            torchAvailable = false
            permissionRequested = false
        }
    }

    LaunchedEffect(hasPermission) {
        if (!hasPermission) {
            camera = null
            torchOn = false
            torchAvailable = false
            cameraError = null
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = hasCameraPermission(context)
                val wasGranted = hasPermission
                hasPermission = granted
                if (granted) {
                    permissionDenied = false
                    canRequestAgain = true
                } else if (wasGranted) {
                    permissionDenied = true
                    val activity = context.findActivity()
                    canRequestAgain = if (activity == null) {
                        true
                    } else {
                        ActivityCompat.shouldShowRequestPermissionRationale(
                            activity,
                            Manifest.permission.CAMERA,
                        )
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val toggleTorch: () -> Unit = {
        val bound = camera
        if (bound != null) {
            val next = !torchOn
            torchOn = next
            try {
                val future = bound.cameraControl.enableTorch(next)
                future.addListener(
                    {
                        try {
                            future.get()
                        } catch (_: Exception) {
                            torchOn = !next
                        }
                    },
                    ContextCompat.getMainExecutor(context),
                )
            } catch (_: Exception) {
                torchOn = !next
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
    ) {
        Text(
            text = scannerTitle,
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )

        when {
            !active -> {
                DebankCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = scannerOff,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            !hasPermission -> {
                when {
                    permissionDenied && !canRequestAgain -> {
                        EmptyState(
                            title = cameraTitle,
                            text = cameraDeniedSettings,
                            icon = painterResource(R.drawable.ic_settings),
                            actionLabel = cameraOpenSettings,
                            onAction = openAppSettings,
                        )
                    }

                    permissionDenied -> {
                        CameraPermissionCard(
                            title = cameraTitle,
                            message = cameraDeniedRequest,
                            actionLabel = cameraAllow,
                            onAction = requestCameraPermission,
                            secondaryActionLabel = cameraOpenSettings,
                            onSecondaryAction = openAppSettings,
                        )
                    }

                    permissionRequested -> {
                        CameraPermissionCard(
                            title = cameraTitle,
                            message = cameraRequesting,
                        )
                    }

                    else -> {
                        CameraPermissionCard(
                            title = cameraTitle,
                            message = cameraRationale,
                            actionLabel = cameraAllow,
                            onAction = requestCameraPermission,
                        )
                    }
                }
            }

            cameraError != null -> {
                ErrorBanner(message = cameraError.orEmpty())
            }

            else -> {
                val previewView = remember(context) {
                    PreviewView(context).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                    }
                }

                Box(
                    modifier = Modifier
                        .widthIn(max = MAX_PREVIEW_WIDTH_DP.dp)
                        .fillMaxWidth()
                        .heightIn(
                            min = MIN_PREVIEW_HEIGHT_DP.dp,
                            max = MAX_PREVIEW_HEIGHT_DP.dp,
                        )
                        .aspectRatio(PREVIEW_ASPECT_RATIO),
                ) {
                    AndroidView(
                        factory = { previewView },
                        modifier = Modifier.fillMaxSize(),
                    )
                    ViewfinderOverlay(modifier = Modifier.matchParentSize())
                    if (torchAvailable) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(Dimens.spaceSm),
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.45f),
                            contentColor = Color.White,
                        ) {
                            IconButton(
                                onClick = toggleTorch,
                                modifier = Modifier
                                    .size(Dimens.touchTarget)
                                    .semantics {
                                        contentDescription = torchLabel
                                        stateDescription = if (torchOn) {
                                            torchOnState
                                        } else {
                                            torchOffState
                                        }
                                    },
                            ) {
                                Icon(
                                    painter = painterResource(
                                        if (torchOn) {
                                            R.drawable.ic_torch
                                        } else {
                                            R.drawable.ic_torch_off
                                        },
                                    ),
                                    contentDescription = null,
                                    modifier = Modifier.size(Dimens.iconSize),
                                )
                            }
                        }
                    }
                }

                DisposableEffect(active, hasPermission, lifecycleOwner, previewView) {
                    var disposed = false
                    var provider: ProcessCameraProvider? = null
                    var preview: Preview? = null
                    var analysis: ImageAnalysis? = null
                    var boundCamera: Camera? = null
                    val mainExecutor = ContextCompat.getMainExecutor(context)
                    val displayManager =
                        context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
                    val displayListener = object : DisplayManager.DisplayListener {
                        override fun onDisplayAdded(displayId: Int) = Unit
                        override fun onDisplayRemoved(displayId: Int) = Unit

                        override fun onDisplayChanged(displayId: Int) {
                            val display = previewView.display ?: return
                            if (display.displayId != displayId) return
                            val rotation = display.rotation
                            preview?.targetRotation = rotation
                            analysis?.targetRotation = rotation
                        }
                    }
                    displayManager?.registerDisplayListener(displayListener, mainHandler)
                    val providerFuture = ProcessCameraProvider.getInstance(context)
                    val analyzer = QrFrameAnalyzer(
                        isActive = { !disposed && active },
                        delivered = delivered,
                        mainHandler = mainHandler,
                    ) { text ->
                        if (!disposed && active) {
                            vibrateOnScan(context)
                            onDecodedState.value(text)
                        } else {
                            delivered.set(false)
                        }
                    }

                    providerFuture.addListener(
                        Runnable {
                            if (disposed) return@Runnable
                            try {
                                val cameraProvider = providerFuture.get()
                                provider = cameraProvider
                                val rotation =
                                    previewView.display?.rotation ?: Surface.ROTATION_0
                                val previewUseCase = Preview.Builder()
                                    .setTargetRotation(rotation)
                                    .build()
                                previewUseCase.setSurfaceProvider(previewView.surfaceProvider)
                                preview = previewUseCase
                                val resolutionSelector = ResolutionSelector.Builder()
                                    .setResolutionStrategy(
                                        ResolutionStrategy(
                                            android.util.Size(
                                                TARGET_ANALYSIS_WIDTH,
                                                TARGET_ANALYSIS_HEIGHT,
                                            ),
                                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                        ),
                                    )
                                    .build()
                                val imageAnalysis = ImageAnalysis.Builder()
                                    .setResolutionSelector(resolutionSelector)
                                    .setTargetRotation(rotation)
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                imageAnalysis.setAnalyzer(analysisExecutor, analyzer)
                                analysis = imageAnalysis
                                val cam = cameraProvider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    previewUseCase,
                                    imageAnalysis,
                                )
                                if (disposed) {
                                    try {
                                        imageAnalysis.clearAnalyzer()
                                    } catch (_: Exception) {
                                    }
                                    try {
                                        cameraProvider.unbindAll()
                                    } catch (_: Exception) {
                                    }
                                    return@Runnable
                                }
                                boundCamera = cam
                                camera = cam
                                torchAvailable = try {
                                    cam.cameraInfo.hasFlashUnit()
                                } catch (_: Exception) {
                                    false
                                }
                                cameraError = null
                            } catch (_: Exception) {
                                try {
                                    analysis?.clearAnalyzer()
                                } catch (_: Exception) {
                                }
                                analysis = null
                                preview = null
                                try {
                                    provider?.unbindAll()
                                } catch (_: Exception) {
                                }
                                if (!disposed) {
                                    camera = null
                                    torchOn = false
                                    torchAvailable = false
                                    cameraError = cameraStartError
                                }
                            }
                        },
                        mainExecutor,
                    )

                    onDispose {
                        disposed = true
                        displayManager?.unregisterDisplayListener(displayListener)
                        try {
                            boundCamera?.cameraControl?.enableTorch(false)
                        } catch (_: Exception) {
                        }
                        try {
                            analysis?.clearAnalyzer()
                        } catch (_: Exception) {
                        }
                        try {
                            provider?.unbindAll()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }

        DebankCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = manualTitle,
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Dimens.spaceXs))
            Text(
                text = manualDescription,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Dimens.spaceSm))
            OutlinedTextField(
                value = manualText,
                onValueChange = { manualText = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(manualLabel) },
                placeholder = { Text(manualPlaceholder) },
                minLines = 2,
                maxLines = 4,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            )
            Spacer(Modifier.height(Dimens.spaceSm))
            PrimaryButton(
                text = continueLabel,
                onClick = {
                    val text = manualText.trim()
                    if (text.isNotEmpty()) {
                        // When the camera is inactive (permission denied/error) there is
                        // no analyzer to race with, so allow retrying rejected text.
                        if (!active) delivered.set(false)
                        if (delivered.compareAndSet(false, true)) {
                            onDecodedState.value(text)
                        }
                    }
                },
                enabled = manualText.isNotBlank(),
            )
        }
    }
}

@Composable
private fun CameraPermissionCard(
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    DebankCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Dimens.spaceXs))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Dimens.spaceMd))
            SecondaryButton(
                text = actionLabel,
                onClick = onAction,
            )
        }
        if (secondaryActionLabel != null && onSecondaryAction != null) {
            Spacer(Modifier.height(Dimens.spaceSm))
            SecondaryButton(
                text = secondaryActionLabel,
                onClick = onSecondaryAction,
            )
        }
    }
}

/**
 * Decorative static viewfinder: translucent 45% dim outside a rounded square
 * frame (24 dp corners, 3 dp stroke). Purely visual, no scan-line animation and
 * no semantics.
 */
@Composable
private fun ViewfinderOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.clearAndSetSemantics { }) {
        val side = minOf(size.width, size.height) * VIEWFINDER_SIZE_FRACTION
        val left = (size.width - side) / 2f
        val top = (size.height - side) / 2f
        val corner = VIEWFINDER_CORNER_DP.dp.toPx()
        val radius = CornerRadius(corner, corner)
        val frame = RoundRect(
            rect = Rect(left = left, top = top, right = left + side, bottom = top + side),
            cornerRadius = radius,
        )
        val scrim = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(
                Rect(
                    left = 0f,
                    top = 0f,
                    right = size.width,
                    bottom = size.height,
                ),
            )
            addRoundRect(frame)
        }
        drawPath(path = scrim, color = Color.Black.copy(alpha = 0.45f))
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(left, top),
            size = Size(side, side),
            cornerRadius = radius,
            style = Stroke(width = VIEWFINDER_STROKE_DP.dp.toPx()),
        )
    }
}

private fun hasCameraPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.CAMERA,
    ) == PackageManager.PERMISSION_GRANTED

private class QrFrameAnalyzer(
    private val isActive: () -> Boolean,
    private val delivered: AtomicBoolean,
    private val mainHandler: Handler,
    private val onFrameDecoded: (String) -> Unit,
) : ImageAnalysis.Analyzer {
    private val decoder = QrLumaDecoder()
    private var lastAnalysisAtMs = 0L

    override fun analyze(image: ImageProxy) {
        if (!isActive() || delivered.get()) {
            image.close()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (lastAnalysisAtMs != 0L && now - lastAnalysisAtMs < MIN_ANALYSIS_INTERVAL_MS) {
            image.close()
            return
        }
        lastAnalysisAtMs = now
        val text = try {
            decoder.decode(image)
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        }
        val trimmed = text?.trim()
        if (trimmed.isNullOrEmpty()) return
        if (delivered.compareAndSet(false, true)) {
            mainHandler.post {
                if (isActive()) {
                    onFrameDecoded(trimmed)
                } else {
                    delivered.set(false)
                }
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private fun vibrateOnScan(context: Context) {
    try {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator != null && vibrator.hasVibrator()) {
            vibrator.vibrate(
                VibrationEffect.createOneShot(80L, VibrationEffect.DEFAULT_AMPLITUDE),
            )
        }
    } catch (_: Exception) {
        // Vibration is optional; without VIBRATE permission or hardware simply skip it.
    } catch (_: LinkageError) {
        // Missing vibrator service on some devices.
    }
}
