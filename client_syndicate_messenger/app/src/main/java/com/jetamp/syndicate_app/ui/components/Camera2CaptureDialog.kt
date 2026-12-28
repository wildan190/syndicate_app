package com.jetamp.syndicate_app.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.media.MediaActionSound
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.util.Range
import android.util.Rational
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.jetamp.syndicate_app.data.CameraImageOptimizer
import com.jetamp.syndicate_app.data.HardwareProfiler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun Camera2CaptureDialog(
    onDismiss: () -> Unit,
    onCaptured: (File) -> Unit
) {
    val context = LocalContext.current
    val cameraUiView = LocalView.current
    val previewRef = remember { mutableStateOf<Camera2PreviewView?>(null) }
    val shutterSound = remember { MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK) } }
    var flashEnabled by remember { mutableStateOf(false) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var focusPulse by remember { mutableStateOf(0) }
    var exposureLabel by remember { mutableStateOf("0.0 EV") }

    LaunchedEffect(focusPulse) {
        if (focusPulse > 0) {
            kotlinx.coroutines.delay(1_250)
            focusPoint = null
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { HardwareProfiler.logOnce() }
    }

    DisposableEffect(shutterSound) {
        onDispose { shutterSound.release() }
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
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .width(previewWidth)
                        .height(previewWidth / 0.75f)
                        .pointerInput(previewRef.value) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val start = down.position
                                focusPoint = start
                                focusPulse += 1
                                previewRef.value?.focusAt(start.x, start.y)
                                var previousStep = 0
                                val stepPixels = 48.dp.toPx()
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    val step = (-(change.position.y - start.y) / stepPixels).roundToInt()
                                    if (step != previousStep) {
                                        previewRef.value?.adjustExposureCompensation(step - previousStep) { ev ->
                                            exposureLabel = String.format(Locale.US, "%+.1f EV", ev)
                                            focusPoint = change.position
                                            focusPulse += 1
                                        }
                                        previousStep = step
                                    }
                                    change.consume()
                                }
                            }
                        }
                ) {
                    focusPoint?.let { point ->
                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        point.x.roundToInt() - (64.dp.toPx() / 2f).roundToInt(),
                                        point.y.roundToInt() - (64.dp.toPx() / 2f).roundToInt()
                                    )
                                }
                                .size(64.dp)
                                .border(1.5.dp, Color(0xFFFFD66B), CircleShape)
                        )
                        Text(
                            text = exposureLabel,
                            color = Color.White,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .offset {
                                    IntOffset(
                                        point.x.roundToInt() - (31.dp.toPx()).roundToInt(),
                                        point.y.roundToInt() - (88.dp.toPx()).roundToInt()
                                    )
                                }
                                .clip(CircleShape)
                                .background(Color(0xB51A2635))
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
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
                        cameraUiView.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
                        shutterSound.play(MediaActionSound.SHUTTER_CLICK)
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

    @Volatile private var facing = CameraCharacteristics.LENS_FACING_BACK
    private var cameraId: String? = null
    @Volatile private var sensorOrientation = 0
    private var hasFlash = false
    private var activeArray: Rect? = null
    private var maxAfRegions = 0

    @Volatile private var exposureRange: Range<Int>? = null
    @Volatile private var exposureStep = Rational(1, 3)
    @Volatile private var currentExposureCompensation = 0
    @Volatile private var focusMeteringRegion: MeteringRectangle? = null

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
        updatePreviewTransform()
        cameraHandler.post { openCamera() }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        updatePreviewTransform()
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        Log.w(TAG, "Preview surface destroyed released=$released")
        surfaceReady = false
        if (!released) {
            cameraHandler.post { closeCamera() }
        }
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
            currentExposureCompensation = 0
            focusMeteringRegion = null
            closeCamera()
            if (!restartRequested) openCamera()
        }
    }

    fun focusAt(viewX: Float, viewY: Float) {
        cameraHandler.post {
            val device = cameraDevice ?: return@post
            val session = captureSession ?: return@post
            val array = activeArray ?: return@post
            val surface = previewSurface ?: return@post
            if (maxAfRegions <= 0 || width <= 0 || height <= 0) return@post

            var nx = (viewX / width).coerceIn(0f, 1f)
            val ny = (viewY / height).coerceIn(0f, 1f)
            // Preview kamera depan tampil seperti cermin
            if (facing == CameraCharacteristics.LENS_FACING_FRONT) nx = 1f - nx

            val sensorPoint = when (previewRotationDegrees()) {
                90 -> ny to (1f - nx)
                180 -> (1f - nx) to (1f - ny)
                270 -> (1f - ny) to nx
                else -> nx to ny
            }
            val centerX = array.left + (sensorPoint.first * array.width()).roundToInt()
            val centerY = array.top + (sensorPoint.second * array.height()).roundToInt()
            val regionWidth = (array.width() * 0.12f).roundToInt().coerceAtLeast(1)
            val regionHeight = (array.height() * 0.12f).roundToInt().coerceAtLeast(1)
            val left = (centerX - regionWidth / 2).coerceIn(array.left, array.right - regionWidth)
            val top = (centerY - regionHeight / 2).coerceIn(array.top, array.bottom - regionHeight)
            val region = MeteringRectangle(left, top, regionWidth, regionHeight, MeteringRectangle.METERING_WEIGHT_MAX)
            focusMeteringRegion = region

            runCatching {
                val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surface)
                    set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                    set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(region))
                    set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(region))
                    set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, currentExposureCompensation)
                }.build()
                session.capture(request, null, cameraHandler)

                cameraHandler.postDelayed({
                    if (captureSession === session && cameraDevice === device) {
                        runCatching {
                            val repeating = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                addTarget(surface)
                                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(region))
                                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                                set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(region))
                                set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, currentExposureCompensation)
                                set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
                            }.build()
                            session.setRepeatingRequest(repeating, null, cameraHandler)
                        }
                    }
                }, 180)
            }.onFailure { Log.w(TAG, "Tap-to-focus request failed", it) }
        }
    }

    fun adjustExposureCompensation(deltaSteps: Int, onChanged: (Float) -> Unit) {
        cameraHandler.post {
            val device = cameraDevice ?: return@post
            val session = captureSession ?: return@post
            val surface = previewSurface ?: return@post
            val range = exposureRange ?: return@post
            val target = (currentExposureCompensation + deltaSteps).coerceIn(range.lower, range.upper)
            currentExposureCompensation = target
            val region = focusMeteringRegion
            runCatching {
                val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surface)
                    set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, target)
                    region?.let {
                        set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(it))
                        set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(it))
                    }
                    set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
                }.build()
                session.setRepeatingRequest(request, null, cameraHandler)
                val ev = target * exposureStep.numerator.toFloat() / exposureStep.denominator.toFloat()
                mainHandler.post { onChanged(ev) }
            }.onFailure { Log.w(TAG, "Exposure adjustment failed", it) }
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
                set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, currentExposureCompensation)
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
                    failure: CaptureFailure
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
            val surface = previewSurface ?: return@post
            runCatching {
                val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surface)
                    set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, currentExposureCompensation)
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
            if (!openingCamera && !cameraClosePending && cameraDevice == null) {
                cameraThread.quitSafely()
            }
        }
    }

    private fun closeCamera() {
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { previewSurface?.release() }
        previewSurface = null
        runCatching { imageReader?.close() }
        imageReader = null

        val device = cameraDevice
        if (device != null) {
            cameraClosePending = true
            runCatching { device.close() }
            cameraDevice = null
        }
        openingCamera = false
    }

    private fun finishCloseOrRestart() {
        if (released) {
            if (!openingCamera && !cameraClosePending && cameraDevice == null) {
                cameraThread.quitSafely()
            }
            return
        }
        if (restartRequested && !openingCamera && !cameraClosePending && cameraDevice == null) {
            restartRequested = false
            if (surfaceReady) openCamera()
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
            activeArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            maxAfRegions = characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
            exposureRange = characteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
            exposureStep = characteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP) ?: Rational(1, 3)
            currentExposureCompensation = 0.coerceIn(
                exposureRange?.lower ?: 0,
                exposureRange?.upper ?: 0
            )
            previewSize = selectedPreview

            Log.i(
                TAG,
                "Opening camera=$selected facing=$facing sensorOrientation=$sensorOrientation " +
                    "preview=${selectedPreview.width}x${selectedPreview.height} jpeg=${selectedJpeg.width}x${selectedJpeg.height}"
            )

            val texture = surfaceTexture
            mainHandler.post {
                texture?.setDefaultBufferSize(selectedPreview.width, selectedPreview.height)
                updatePreviewTransform()
            }

            imageReader = ImageReader.newInstance(selectedJpeg.width, selectedJpeg.height, ImageFormat.JPEG, 2)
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
            mainHandler.post { updatePreviewTransform() }
            if (released || !surfaceReady || restartRequested) {
                closeCamera()
                return
            }
            createPreviewSession(camera)
        }

        override fun onDisconnected(camera: CameraDevice) {
            Log.w(TAG, "Camera disconnected id=${camera.id}")
            cameraClosePending = true
            runCatching { camera.close() }
            if (cameraDevice === camera) cameraDevice = null
            openingCamera = false
            finishCloseOrRestart()
        }

        override fun onError(camera: CameraDevice, error: Int) {
            Log.e(TAG, "Camera error id=${camera.id} code=$error")
            cameraClosePending = true
            runCatching { camera.close() }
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
            @Suppress("DEPRECATION")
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
                                set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, currentExposureCompensation)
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

    private fun displayRotationDegrees(): Int {
        val rotation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.display?.rotation ?: Surface.ROTATION_0
        } else {
            @Suppress("DEPRECATION")
            (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                .defaultDisplay?.rotation ?: Surface.ROTATION_0
        }
        return when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
    }

    private fun previewRotationDegrees(): Int {
        val displayDeg = displayRotationDegrees()
        return if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
            (sensorOrientation + displayDeg) % 360
        } else {
            (sensorOrientation - displayDeg + 360) % 360
        }
    }

    private fun jpegRotation(): Int = previewRotationDegrees()

    /**
     * Menyesuaikan buffer SurfaceTexture (landscape 4:3) ke TextureView portrait (3:4).
     * Orientasi sensor dan mirror kamera depan sudah ditangani otomatis oleh
     * SurfaceTexture, jadi di sini cukup skala dan kompensasi rotasi layar.
     */
    private fun updatePreviewTransform() {
        val size = previewSize ?: return
        val applyMatrix = {
            val viewW = width.toFloat()
            val viewH = height.toFloat()
            if (viewW > 0f && viewH > 0f && !released) {
                val displayDeg = displayRotationDegrees()
                val rotationDegrees = previewRotationDegrees()
                val swap = rotationDegrees == 90 || rotationDegrees == 270

                val viewRect = RectF(0f, 0f, viewW, viewH)
                val bufferRect = RectF(0f, 0f, size.height.toFloat(), size.width.toFloat())
                val centerX = viewRect.centerX()
                val centerY = viewRect.centerY()

                val matrix = Matrix()
                if (swap) {
                    bufferRect.offset(centerX - bufferRect.centerX(), centerY - bufferRect.centerY())
                    matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL)

                    // Center-crop agar mengisi penuh kotak 3:4 tanpa gepeng
                    val bufferRatio = size.height.toFloat() / size.width.toFloat()
                    val viewRatio = viewW / viewH
                    val scale = max(viewRatio / bufferRatio, bufferRatio / viewRatio)
                    matrix.postScale(scale, scale, centerX, centerY)
                } else {
                    val bufferRatio = size.width.toFloat() / size.height.toFloat()
                    val viewRatio = viewW / viewH
                    val scaleX = if (bufferRatio > viewRatio) bufferRatio / viewRatio else 1f
                    val scaleY = if (bufferRatio < viewRatio) viewRatio / bufferRatio else 1f
                    matrix.postScale(scaleX, scaleY, centerX, centerY)
                }

                matrix.postRotate(-displayDeg.toFloat(), centerX, centerY)

                setTransform(matrix)
            }
        }

        if (Looper.myLooper() == mainHandler.looper) {
            applyMatrix()
        } else {
            mainHandler.post { applyMatrix() }
        }
    }
}
