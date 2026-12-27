package com.jetamp.syndicate_app.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.jetamp.syndicate_app.data.CameraImageOptimizer
import com.jetamp.syndicate_app.data.HardwareProfiler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max

@Composable
fun Camera2CaptureDialog(
    onDismiss: () -> Unit,
    onCaptured: (File) -> Unit
) {
    val context = LocalContext.current
    val previewRef = remember { mutableStateOf<Camera2PreviewView?>(null) }
    var flashEnabled by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { HardwareProfiler.logOnce() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val previewWidth = minOf(maxWidth, maxHeight * 0.75f)
                AndroidView(
                    factory = { viewContext ->
                        Camera2PreviewView(viewContext).also { previewRef.value = it }
                    },
                    modifier = Modifier
                        .align(Alignment.Center)
                        .width(previewWidth)
                        .height(previewWidth / 0.75f)
                )
            }
            DisposableEffect(Unit) {
                Log.i("SyndicCamera2", "Camera dialog composition attached")
                onDispose {
                    Log.i("SyndicCamera2", "Camera dialog composition disposed")
                    previewRef.value?.release()
                }
            }

            CameraControlButton(
                modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(16.dp),
                icon = Icons.Default.Close,
                contentDescription = "Tutup kamera",
                onClick = onDismiss
            )
            CameraControlButton(
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 16.dp, top = 16.dp),
                icon = if (flashEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                contentDescription = if (flashEnabled) "Matikan flash" else "Nyalakan flash",
                onClick = {
                    flashEnabled = !flashEnabled
                    previewRef.value?.setFlashEnabled(flashEnabled)
                }
            )
            CameraControlButton(
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 70.dp, top = 16.dp),
                icon = Icons.Default.Cameraswitch,
                contentDescription = "Ganti kamera",
                onClick = { previewRef.value?.switchCamera() }
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 22.dp)
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.96f))
                    .padding(5.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF0C1726))
                    .clickable {
                        previewRef.value?.capture { file ->
                            onCaptured(file)
                            onDismiss()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PhotoCamera,
                    contentDescription = "Ambil foto",
                    tint = Color.White,
                    modifier = Modifier.size(32.dp)
                )
            }
        }
    }
}

@Composable
private fun CameraControlButton(
    modifier: Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(Color(0xB8182538))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription, tint = Color.White, modifier = Modifier.size(23.dp))
    }
}

@SuppressLint("MissingPermission")
private class Camera2PreviewView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    companion object {
        private const val TAG = "SyndicCamera2"
    }

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val cameraThread = HandlerThread("SyndicCamera2").apply { start() }
    private val cameraHandler = Handler(cameraThread.looper)
    private val mainHandler = Handler(context.mainLooper)
    private val captureInFlight = AtomicBoolean(false)
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var previewSurface: Surface? = null
    private var previewSize: android.util.Size? = null
    private var facing = CameraCharacteristics.LENS_FACING_BACK
    private var cameraId: String? = null
    private var sensorOrientation = 0
    private var hasFlash = false
    private var released = false
    private var surfaceReady = false
    private var openingCamera = false
    private var cameraClosePending = false
    private var restartRequested = false
    @Volatile private var flashEnabled = false

    init {
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        surfaceReady = true
        cameraHandler.post { openCamera() }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        updatePreviewTransform()
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        Log.w(TAG, "Preview surface destroyed released=$released")
        surfaceReady = false
        if (!released) cameraHandler.post { closeCamera() }
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    fun switchCamera() {
        cameraHandler.post {
            if (released) return@post
            facing = if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                CameraCharacteristics.LENS_FACING_FRONT
            } else {
                CameraCharacteristics.LENS_FACING_BACK
            }
            restartRequested = cameraDevice != null || openingCamera
            closeCamera()
            if (!restartRequested) openCamera()
        }
    }

    fun capture(onCaptured: (File) -> Unit) {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val reader = imageReader ?: return
        if (!captureInFlight.compareAndSet(false, true)) return

        reader.setOnImageAvailableListener({ imageReader ->
            val image = imageReader.acquireLatestImage() ?: return@setOnImageAvailableListener
            val jpegBytes = try {
                val buffer = image.planes[0].buffer
                ByteArray(buffer.remaining()).also(buffer::get)
            } finally {
                image.close()
            }
            val rotation = jpegRotation()
            Thread({
                val result = runCatching {
                    CameraImageOptimizer.saveCameraHeic(context, jpegBytes, rotation)
                }
                mainHandler.post {
                    captureInFlight.set(false)
                    result.onSuccess(onCaptured)
                }
            }, "SyndicCameraImage").start()
        }, cameraHandler)

        try {
            val request = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(reader.surface)
                set(CaptureRequest.CONTROL_CAPTURE_INTENT, CaptureRequest.CONTROL_CAPTURE_INTENT_STILL_CAPTURE)
                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(
                    CaptureRequest.CONTROL_AE_MODE,
                    if (flashEnabled && hasFlash) CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                    else CaptureRequest.CONTROL_AE_MODE_ON
                )
                set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
                set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
                set(CaptureRequest.JPEG_QUALITY, 94.toByte())
            }.build()
            session.capture(request, object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureFailed(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    failure: android.hardware.camera2.CaptureFailure
                ) {
                    captureInFlight.set(false)
                }
            }, cameraHandler)
        } catch (_: Throwable) {
            captureInFlight.set(false)
        }
    }

    fun setFlashEnabled(enabled: Boolean) {
        flashEnabled = enabled
        cameraHandler.post {
            val session = captureSession ?: return@post
            val device = cameraDevice ?: return@post
            runCatching {
                val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(previewSurface ?: return@post)
                    set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    set(
                        CaptureRequest.FLASH_MODE,
                        if (enabled && hasFlash) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
                    )
                    set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
                }.build()
                session.setRepeatingRequest(request, null, cameraHandler)
            }
        }
    }

    fun release() {
        if (released) return
        released = true
        cameraHandler.post {
            surfaceReady = false
            restartRequested = false
            closeCamera()
            if (!openingCamera && !cameraClosePending && cameraDevice == null) cameraThread.quitSafely()
        }
    }

    private fun openCamera() {
        if (released || !surfaceReady || !isAvailable) return
        if (cameraClosePending || cameraDevice != null || openingCamera) {
            restartRequested = true
            return
        }
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return

        try {
            val selected = cameraManager.cameraIdList.firstNotNullOfOrNull { id ->
                val characteristics = cameraManager.getCameraCharacteristics(id)
                if (characteristics.get(CameraCharacteristics.LENS_FACING) == facing) id else null
            } ?: cameraManager.cameraIdList.firstOrNull() ?: return
            val characteristics = cameraManager.getCameraCharacteristics(selected)
            val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return
            val previewSizes = map.getOutputSizes(SurfaceTexture::class.java).orEmpty()
            val targetRatio = 4f / 3f
            val boundedPreviewSizes = previewSizes.filter {
                it.width <= 1920 && it.height <= 1440 &&
                    abs(it.width.toFloat() / it.height - targetRatio) < 0.04f
            }
            val candidates = boundedPreviewSizes.ifEmpty { previewSizes.toList() }
            val selectedPreview = candidates.minByOrNull { size ->
                abs(size.width.toFloat() / size.height - targetRatio) * 10_000f -
                    minOf(size.width * size.height, 1920 * 1080).toFloat() / 1_000_000f
            } ?: return
            val jpegSizes = map.getOutputSizes(ImageFormat.JPEG).orEmpty()
            val cappedJpegs = jpegSizes.filter {
                it.width.toLong() * it.height <= 8_000_000L &&
                    abs(it.width.toFloat() / it.height - targetRatio) < 0.015f
            }
            val selectedJpeg = (cappedJpegs.ifEmpty {
                jpegSizes.filter { it.width.toLong() * it.height <= 8_000_000L }
            }).maxByOrNull { size ->
                size.width.toLong() * size.height -
                    (abs(size.width.toFloat() / size.height - targetRatio) * 100_000_000f).toLong()
            } ?: return

            cameraId = selected
            sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
            hasFlash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            previewSize = selectedPreview
            Log.i(TAG, "Opening camera=$selected preview=${selectedPreview.width}x${selectedPreview.height} jpeg=${selectedJpeg.width}x${selectedJpeg.height}")
            surfaceTexture?.setDefaultBufferSize(selectedPreview.width, selectedPreview.height)
            imageReader = ImageReader.newInstance(selectedJpeg.width, selectedJpeg.height, ImageFormat.JPEG, 2)
            updatePreviewTransform()
            openingCamera = true
            cameraManager.openCamera(selected, stateCallback, cameraHandler)
        } catch (error: SecurityException) {
            openingCamera = false
            Log.e(TAG, "Camera permission/open rejected", error)
            closeCamera()
        } catch (error: android.hardware.camera2.CameraAccessException) {
            openingCamera = false
            Log.e(TAG, "Camera open failed", error)
            closeCamera()
        }
    }

    private val stateCallback = object : CameraDevice.StateCallback() {
        override fun onOpened(camera: CameraDevice) {
            openingCamera = false
            Log.i(TAG, "Camera opened id=${camera.id} surfaceReady=$surfaceReady released=$released")
            cameraDevice = camera
            if (released || !surfaceReady || restartRequested) {
                closeCamera()
                return
            }
            createPreviewSession(camera)
        }

        override fun onDisconnected(camera: CameraDevice) {
            Log.w(TAG, "Camera disconnected id=${camera.id}")
            cameraClosePending = true
            camera.close()
            if (cameraDevice === camera) cameraDevice = null
            openingCamera = false
            finishCloseOrRestart()
        }

        override fun onError(camera: CameraDevice, error: Int) {
            Log.e(TAG, "Camera error id=${camera.id} code=$error")
            cameraClosePending = true
            camera.close()
            if (cameraDevice === camera) cameraDevice = null
            openingCamera = false
            finishCloseOrRestart()
        }

        override fun onClosed(camera: CameraDevice) {
            Log.i(TAG, "Camera closed id=${camera.id}")
            cameraClosePending = false
            if (cameraDevice === camera) cameraDevice = null
            finishCloseOrRestart()
        }
    }

    private fun createPreviewSession(device: CameraDevice) {
        val texture = surfaceTexture ?: return
        val reader = imageReader ?: return
        val size = previewSize ?: return
        texture.setDefaultBufferSize(size.width, size.height)
        previewSurface = Surface(texture)
        try {
            device.createCaptureSession(
                listOfNotNull(previewSurface, reader.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        Log.i(TAG, "Preview session configured camera=${device.id}")
                        if (released || !surfaceReady || cameraDevice !== device) {
                            session.close()
                            return
                        }
                        captureSession = session
                        runCatching {
                            val previewRequest = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                addTarget(previewSurface!!)
                                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                                set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
                            }.build()
                            session.setRepeatingRequest(previewRequest, null, cameraHandler)
                            Log.i(TAG, "Preview repeating request started camera=${device.id}")
                        }.onFailure { error ->
                            Log.e(TAG, "Preview repeating request failed", error)
                            closeCamera()
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        Log.e(TAG, "Preview session configuration failed camera=${device.id}")
                        session.close()
                    }

                    override fun onClosed(session: CameraCaptureSession) {
                        if (captureSession === session) captureSession = null
                    }
                },
                cameraHandler
            )
        } catch (_: android.hardware.camera2.CameraAccessException) {
            closeCamera()
        }
    }

    private fun jpegRotation(): Int {
        val deviceDegrees = when (context.display?.rotation ?: Surface.ROTATION_0) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
            (sensorOrientation + deviceDegrees) % 360
        } else {
            (sensorOrientation - deviceDegrees + 360) % 360
        }
    }

    private fun updatePreviewTransform() {
        val size = previewSize ?: return
        if (width == 0 || height == 0) return
        // The camera screen is a portrait surface. Do not use display/device
        // rotation here: Android can report a transient 180° rotation while a
        // portrait dialog is still shown, which flips the live image. Keep the
        // preview aligned to the sensor's fixed portrait orientation; capture
        // JPEG orientation remains independently calculated in jpegRotation().
        val rotation = ((sensorOrientation % 360) + 360) % 360
        val bufferWidth = size.width.toFloat()
        val bufferHeight = size.height.toFloat()
        val viewWidth = width.toFloat()
        val viewHeight = height.toFloat()
        val rotated = rotation == 90 || rotation == 270
        val fillScale = if (rotated) {
            max(viewWidth / bufferHeight, viewHeight / bufferWidth)
        } else {
            max(viewWidth / bufferWidth, viewHeight / bufferHeight)
        }
        // TextureView maps the camera buffer into its view bounds before this
        // transform. Compensate for that non-uniform mapping, then rotate and
        // center-crop using the actual buffer aspect ratio.
        val scaleX = fillScale * bufferWidth / viewWidth
        val scaleY = fillScale * bufferHeight / viewHeight
        val viewCenterX = width / 2f
        val viewCenterY = height / 2f
        val values = when (rotation) {
            90 -> floatArrayOf(
                0f, -scaleY, viewCenterX + scaleY * viewHeight / 2f,
                scaleX, 0f, viewCenterY - scaleX * viewWidth / 2f,
                0f, 0f, 1f
            )
            180 -> floatArrayOf(
                -scaleX, 0f, viewCenterX + scaleX * viewWidth / 2f,
                0f, -scaleY, viewCenterY + scaleY * viewHeight / 2f,
                0f, 0f, 1f
            )
            270 -> floatArrayOf(
                0f, scaleY, viewCenterX - scaleY * viewHeight / 2f,
                -scaleX, 0f, viewCenterY + scaleX * viewWidth / 2f,
                0f, 0f, 1f
            )
            else -> floatArrayOf(
                scaleX, 0f, viewCenterX - scaleX * viewWidth / 2f,
                0f, scaleY, viewCenterY - scaleY * viewHeight / 2f,
                0f, 0f, 1f
            )
        }
        if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
            values[0] = -values[0]
            values[1] = -values[1]
            values[2] = width - values[2]
        }
        val transform = Matrix().apply { setValues(values) }
        setTransform(transform)
    }

    private fun closeCamera() {
        if (Looper.myLooper() !== cameraThread.looper) {
            if (!released) cameraHandler.post { closeCamera() }
            return
        }
        runCatching { captureSession?.stopRepeating() }
        captureSession?.close()
        captureSession = null
        val closingDevice = cameraDevice
        if (closingDevice != null) {
            cameraClosePending = true
            closingDevice.close()
        }
        cameraDevice = null
        imageReader?.close()
        imageReader = null
        previewSurface?.release()
        previewSurface = null
        captureInFlight.set(false)
    }

    private fun finishCloseOrRestart() {
        if (released) {
            if (!openingCamera && !cameraClosePending && cameraDevice == null) cameraThread.quitSafely()
        } else if (restartRequested && surfaceReady && cameraDevice == null && !openingCamera) {
            restartRequested = false
            openCamera()
        }
    }
}
