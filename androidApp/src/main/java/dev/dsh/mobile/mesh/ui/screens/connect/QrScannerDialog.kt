package dev.dsh.mobile.mesh.ui.screens.connect

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.ui.components.AppDialog
import dev.dsh.mobile.mesh.ui.theme.DsSpacing
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Full-screen camera scanner for the Remote connection login QR code. */
@Composable
internal fun QrScannerDialog(
    onDismiss: () -> Unit,
    onScanned: (String) -> Unit,
) {
    AppDialog(
        title = stringResource(R.string.connect_qr_scan_title),
        onDismiss = onDismiss,
        fullScreen = true,
    ) {
        QrScannerContent(
            modifier = Modifier.fillMaxWidth().weight(1f),
            onScanned = onScanned,
        )
    }
}

@Composable
internal fun QrScannerContent(
    modifier: Modifier = Modifier,
    onScanned: (String) -> Unit,
) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var denied by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        granted = allowed
        denied = !allowed
    }
    LaunchedEffect(Unit) {
        if (!granted) permission.launch(Manifest.permission.CAMERA)
    }
    Column(modifier = modifier) {
        if (granted) {
            Text(
                stringResource(R.string.connect_qr_scan_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            QrScannerPreview(
                modifier = Modifier.fillMaxWidth().weight(1f),
                onScanned = onScanned,
            )
        } else {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(
                    stringResource(
                        if (denied) R.string.connect_qr_camera_denied
                        else R.string.connect_qr_camera_permission,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (denied) {
                    Text(
                        stringResource(R.string.connect_qr_camera_permission),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = DsSpacing.small),
                    )
                    Button(
                        onClick = { permission.launch(Manifest.permission.CAMERA) },
                        modifier = Modifier.padding(top = DsSpacing.medium),
                    ) { Text(stringResource(R.string.connect_qr_camera_allow)) }
                }
            }
        }
    }
}

@Composable
private fun QrScannerPreview(
    modifier: Modifier,
    onScanned: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }
    var cameraFailed by remember { mutableStateOf(false) }
    val found = remember { AtomicBoolean(false) }
    val cancelled = remember { AtomicBoolean(false) }
    DisposableEffect(previewView, lifecycleOwner) {
        val analysisExecutor = Executors.newSingleThreadExecutor()
        var provider: ProcessCameraProvider? = null
        var analysis: ImageAnalysis? = null
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val cameraProvider = future.get()
                provider = cameraProvider
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val analyzer = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { imageAnalysis ->
                        imageAnalysis.setAnalyzer(analysisExecutor) { image ->
                            try {
                                if (found.get()) return@setAnalyzer
                                val text = decodeQrImage(image) ?: return@setAnalyzer
                                if (found.compareAndSet(false, true)) {
                                    mainExecutor.execute { if (!cancelled.get()) onScanned(text) }
                                }
                            } finally {
                                image.close()
                            }
                        }
                    }
                analysis = analyzer
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analyzer,
                )
            } catch (_: Exception) {
                cameraFailed = true
            }
        }, mainExecutor)
        onDispose {
            cancelled.set(true)
            found.set(true)
            analysis?.clearAnalyzer()
            provider?.unbindAll()
            analysisExecutor.shutdown()
        }
    }
    Box(modifier) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        if (cameraFailed) {
            Text(
                stringResource(R.string.connect_qr_camera_unavailable),
                modifier = Modifier.padding(DsSpacing.medium),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

private fun decodeQrImage(image: ImageProxy): String? {
    val plane = image.planes.firstOrNull() ?: return null
    val width = image.width
    val height = image.height
    if (width <= 0 || height <= 0) return null
    val buffer = plane.buffer
    val rowStride = plane.rowStride
    val data = ByteArray(width * height)
    buffer.rewind()
    if (rowStride == width) {
        val length = minOf(data.size, buffer.remaining())
        if (length > 0) buffer.get(data, 0, length)
    } else {
        val row = ByteArray(width)
        for (y in 0 until height) {
            val offset = y * rowStride
            if (offset >= buffer.limit()) break
            buffer.position(offset)
            val length = minOf(width, buffer.remaining())
            if (length <= 0) break
            buffer.get(row, 0, length)
            System.arraycopy(row, 0, data, y * width, length)
        }
    }
    val source = PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false)
    val hints = mapOf(DecodeHintType.TRY_HARDER to true)
    return runCatching {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), hints).text
    }.getOrNull()
}
