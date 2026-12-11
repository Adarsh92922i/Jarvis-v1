package com.example.device

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.JarvisTheme
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.TextPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private const val TAG = "QuickCameraCapture"

sealed interface CapturedPhotoEvent {
    data class Success(val uri: Uri, val isSelfie: Boolean) : CapturedPhotoEvent
    data class Failure(val reason: String) : CapturedPhotoEvent
}

object CapturedPhotoBus {
    private val _events = MutableSharedFlow<CapturedPhotoEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<CapturedPhotoEvent> = _events.asSharedFlow()

    fun emit(event: CapturedPhotoEvent) {
        _events.tryEmit(event)
    }
}

class QuickCameraCaptureActivity : ComponentActivity() {

    private lateinit var cameraExecutor: ExecutorService
    private var imageCapture: ImageCapture? = null
    private var hasTriggeredCapture = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            CapturedPhotoBus.emit(CapturedPhotoEvent.Failure("Camera permission is required to click photos."))
            finish()
            return
        }

        cameraExecutor = Executors.newSingleThreadExecutor()
        val useFront = intent.getBooleanExtra(EXTRA_USE_FRONT_CAMERA, false)

        setContent {
            JarvisTheme {
                QuickCaptureHudScreen(
                    useFrontCamera = useFront,
                    onBindCamera = { previewView, onReady ->
                        bindCamera(previewView, useFront, onReady)
                    },
                    onCaptureNow = {
                        capturePhoto(useFront)
                    },
                    onCancel = {
                        CapturedPhotoBus.emit(CapturedPhotoEvent.Failure("Photo capture cancelled."))
                        finish()
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::cameraExecutor.isInitialized) {
            cameraExecutor.shutdown()
        }
    }

    private fun bindCamera(
        previewView: PreviewView,
        useFront: Boolean,
        onReady: () -> Unit
    ) {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            runCatching {
                val cameraProvider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                imageCapture = capture

                val selector = if (useFront && cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }

                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this, selector, preview, capture)
                onReady()
            }.onFailure { err ->
                Log.e(TAG, "Failed to bind CameraX", err)
                CapturedPhotoBus.emit(CapturedPhotoEvent.Failure(err.localizedMessage ?: "Camera unavailable."))
                finish()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun capturePhoto(useFront: Boolean) {
        if (hasTriggeredCapture) return
        val capture = imageCapture ?: return
        hasTriggeredCapture = true

        val name = "JARVIS_CAM_${System.currentTimeMillis()}.jpg"
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/JARVIS")
            }
        }

        val outputOptions = ImageCapture.OutputFileOptions.Builder(
            contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            contentValues
        ).build()

        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    val savedUri = outputFileResults.savedUri
                    if (savedUri != null) {
                        CapturedPhotoBus.emit(CapturedPhotoEvent.Success(savedUri, useFront))
                    } else {
                        CapturedPhotoBus.emit(CapturedPhotoEvent.Failure("Photo captured, but gallery URI was empty."))
                    }
                    finish()
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "Photo capture failed", exception)
                    CapturedPhotoBus.emit(
                        CapturedPhotoEvent.Failure(exception.localizedMessage ?: "Photo capture failed.")
                    )
                    finish()
                }
            }
        )
    }

    companion object {
        const val EXTRA_USE_FRONT_CAMERA = "extra_use_front_camera"
    }
}

@Composable
private fun QuickCaptureHudScreen(
    useFrontCamera: Boolean,
    onBindCamera: (PreviewView, () -> Unit) -> Unit,
    onCaptureNow: () -> Unit,
    onCancel: () -> Unit
) {
    var cameraReady by remember { mutableStateOf(false) }
    var statusText by remember {
        mutableStateOf(if (useFrontCamera) "Locking front optics..." else "Locking optics...")
    }

    LaunchedEffect(cameraReady) {
        if (cameraReady) {
            statusText = "Focus locked — clicking in 1s..."
            delay(1000L)
            statusText = "Capturing..."
            onCaptureNow()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
    ) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    onBindCamera(this) { cameraReady = true }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            color = DeepNavy.copy(alpha = 0.88f),
            border = BorderStroke(1.5.dp, CyanGlow)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "J.A.R.V.I.S. OPTICS • ${if (useFrontCamera) "SELFIE" else "REAR"}",
                    style = MaterialTheme.typography.labelLarge,
                    color = CyanGlow
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(text = statusText, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, CyanGlow)
                    ) {
                        Text("Cancel", color = CyanGlow)
                    }
                    Button(
                        onClick = onCaptureNow,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = CyanGlow, contentColor = ObsidianBlack)
                    ) {
                        Text("Snap Now")
                    }
                }
            }
        }
    }
}
