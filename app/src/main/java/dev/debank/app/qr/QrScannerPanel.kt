package dev.debank.app.qr

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val FRAME_ANALYSIS_INTERVAL = 4
private const val PREVIEW_HEIGHT_DP = 260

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

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    var canRequestAgain by remember { mutableStateOf(true) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    var torchAvailable by remember { mutableStateOf(false) }
    var manualText by remember { mutableStateOf("") }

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

    LaunchedEffect(active) {
        delivered.set(false)
        cameraError = null
        torchOn = false
        camera = null
        if (active) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED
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
        }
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
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Наведите камеру на QR-код",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )

        when {
            !active -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Text(
                        text = "Сканер выключен.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            !hasPermission -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Доступ к камере",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        when {
                            permissionDenied && !canRequestAgain -> {
                                Text(
                                    text = "Доступ к камере запрещён. Разрешите его в настройках " +
                                        "приложения (Настройки → Приложения → Разрешения → Камера) " +
                                        "или вставьте текст QR вручную ниже.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            permissionDenied -> {
                                Text(
                                    text = "Без доступа к камере сканирование QR недоступно. " +
                                        "Камера используется только для распознавания QR-кода " +
                                        "на устройстве. Разрешите доступ или вставьте текст QR вручную ниже.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedButton(
                                    onClick = requestCameraPermission,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp),
                                ) {
                                    Text("Разрешить камеру")
                                }
                            }

                            permissionRequested -> {
                                Text(
                                    text = "Запрашиваем доступ к камере… Камера используется только " +
                                        "для сканирования QR-кода на устройстве, видео никуда не отправляется. " +
                                        "Если разрешения нет, можно вставить текст QR вручную ниже.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            else -> {
                                Text(
                                    text = "Камера используется только для сканирования QR-кода " +
                                        "на устройстве. Разрешите доступ к камере или вставьте текст QR " +
                                        "вручную ниже.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            else -> {
                val previewView = remember(context) {
                    PreviewView(context).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    }
                }

                AndroidView(
                    factory = { previewView },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(PREVIEW_HEIGHT_DP.dp),
                )

                DisposableEffect(active, hasPermission, lifecycleOwner, previewView) {
                    var disposed = false
                    var provider: ProcessCameraProvider? = null
                    var analysis: ImageAnalysis? = null
                    var boundCamera: Camera? = null
                    val analysisExecutor = Executors.newSingleThreadExecutor()
                    val mainExecutor = ContextCompat.getMainExecutor(context)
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
                                val preview = Preview.Builder().build()
                                preview.setSurfaceProvider(previewView.surfaceProvider)
                                val imageAnalysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                imageAnalysis.setAnalyzer(analysisExecutor, analyzer)
                                analysis = imageAnalysis
                                val cam = cameraProvider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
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
                                try {
                                    provider?.unbindAll()
                                } catch (_: Exception) {
                                }
                                if (!disposed) {
                                    camera = null
                                    torchOn = false
                                    torchAvailable = false
                                    cameraError = "Не удалось запустить камеру. Возможно, она занята " +
                                        "другим приложением. Вставьте текст QR вручную ниже."
                                }
                            }
                        },
                        mainExecutor,
                    )

                    onDispose {
                        disposed = true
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
                        analysisExecutor.shutdown()
                    }
                }

                OutlinedButton(
                    onClick = toggleTorch,
                    enabled = torchAvailable,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text(if (torchOn) "Фонарик выкл" else "Фонарик вкл")
                }

                cameraError?.let { error ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Text(
                            text = error,
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Вставить текст QR",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Если камера недоступна или доступ запрещён, вставьте текст QR-кода вручную.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = manualText,
                    onValueChange = { manualText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Вставить текст QR") },
                    placeholder = { Text("Например, ST00012|Name=…") },
                    minLines = 2,
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                )
                Button(
                    onClick = {
                        val text = manualText.trim()
                        if (text.isNotEmpty() && delivered.compareAndSet(false, true)) {
                            onDecodedState.value(text)
                        }
                    },
                    enabled = manualText.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text("Продолжить")
                }
            }
        }
    }
}

private class QrFrameAnalyzer(
    private val isActive: () -> Boolean,
    private val delivered: AtomicBoolean,
    private val mainHandler: Handler,
    private val onFrameDecoded: (String) -> Unit,
) : ImageAnalysis.Analyzer {
    private val frameCount = AtomicInteger(0)

    override fun analyze(image: ImageProxy) {
        if (!isActive() || delivered.get()) {
            image.close()
            return
        }
        if (frameCount.incrementAndGet() % FRAME_ANALYSIS_INTERVAL != 0) {
            image.close()
            return
        }
        val text = try {
            QrFrameDecoder.decode(image)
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
