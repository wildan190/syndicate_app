package com.jetamp.syndicate_app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.Keep
import com.jetamp.syndicate_app.R
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.exp

/**
 * Offscreen OpenGL ES 3.0 color pipeline. All EGL/GL calls run on one private
 * worker thread, so rendering and readback never block the Android UI thread.
 * The camera SurfaceTexture returned here must be fed by Camera2 and rendered
 * through this same renderer instance/context.
 */
@Keep
class AppleColorGlRenderer(context: Context) : Closeable {
    private val appContext = context.applicationContext
    private val glThread = HandlerThread("SyndicAppleColorGL").apply { start() }
    private val glHandler = Handler(glThread.looper)

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var pbuffer: EGLSurface = EGL14.EGL_NO_SURFACE
    private var lutTexture = 0
    private var outputTexture = 0
    private var framebuffer = 0
    private var bitmapTexture = 0
    private var cameraTexture = 0
    private var vertexArray = 0
    private var vertexBuffer = 0
    private var bitmapProgram = 0
    private var cameraProgram = 0
    private var cameraInput: SurfaceTexture? = null
    private var outputWidth = 0
    private var outputHeight = 0
    @Volatile private var closed = false

    suspend fun render(bitmap: Bitmap, sharpenStrength: Float = 0.22f): Bitmap = onGlThread {
        require(!bitmap.isRecycled) { "Bitmap sudah dilepas" }
        require(bitmap.width > 0 && bitmap.height > 0)
        ensureGl()
        ensureOutput(bitmap.width, bitmap.height)
        if (bitmapTexture == 0) bitmapTexture = createTexture(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bitmapTexture)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        draw(bitmapProgram, bitmapTexture, GLES30.GL_TEXTURE_2D, bitmap.width, bitmap.height, null, sharpenStrength)
        readOutput(bitmap.width, bitmap.height)
    }

    /** Creates the GL-owned camera input SurfaceTexture for a Camera2 output Surface. */
    suspend fun createCameraInputSurfaceTexture(width: Int, height: Int): SurfaceTexture = onGlThread {
        require(width > 0 && height > 0)
        ensureGl()
        cameraInput?.release()
        if (cameraTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(cameraTexture), 0)
        cameraTexture = createTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        SurfaceTexture(cameraTexture).also {
            it.setDefaultBufferSize(width, height)
            cameraInput = it
        }
    }

    /** Consumes the newest frame from the renderer-owned camera SurfaceTexture and returns a Bitmap. */
    suspend fun render(surfaceTexture: SurfaceTexture, width: Int, height: Int, sharpenStrength: Float = 0.22f): Bitmap = onGlThread {
        require(width > 0 && height > 0)
        ensureGl()
        require(surfaceTexture === cameraInput) {
            "Gunakan SurfaceTexture yang dibuat oleh createCameraInputSurfaceTexture() pada renderer ini"
        }
        ensureOutput(width, height)
        surfaceTexture.updateTexImage()
        val transform = FloatArray(16)
        surfaceTexture.getTransformMatrix(transform)
        draw(cameraProgram, cameraTexture, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, width, height, transform, sharpenStrength)
        readOutput(width, height)
    }

    private suspend fun <T> onGlThread(block: () -> T): T = suspendCancellableCoroutine { continuation ->
        if (closed) {
            continuation.resumeWithException(IllegalStateException("Renderer sudah ditutup"))
            return@suspendCancellableCoroutine
        }
        glHandler.post {
            if (!continuation.isActive) return@post
            try {
                continuation.resume(block())
            } catch (error: Throwable) {
                continuation.resumeWithException(error)
            }
        }
    }

    private fun ensureGl() {
        if (eglContext != EGL14.EGL_NO_CONTEXT) {
            check(EGL14.eglMakeCurrent(display, pbuffer, pbuffer, eglContext)) { "Tidak dapat mengaktifkan EGL context" }
            return
        }
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "EGL display tidak tersedia" }
        val versions = IntArray(2)
        check(EGL14.eglInitialize(display, versions, 0, versions, 1)) { "Inisialisasi EGL gagal" }
        val configAttrs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, 0x40, // EGL_OPENGL_ES3_BIT_KHR
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, configAttrs, 0, configs, 0, configs.size, count, 0) && count[0] > 0) {
            "EGL tidak menyediakan konfigurasi OpenGL ES 3"
        }
        val contextAttrs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, contextAttrs, 0)
        check(eglContext != EGL14.EGL_NO_CONTEXT) { "Pembuatan OpenGL ES 3 context gagal" }
        val surfaceAttrs = intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE)
        pbuffer = EGL14.eglCreatePbufferSurface(display, configs[0], surfaceAttrs, 0)
        check(pbuffer != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display, pbuffer, pbuffer, eglContext)) {
            "Pembuatan EGL pbuffer gagal"
        }
        setupGeometry()
        bitmapProgram = createProgram(R.raw.apple_color_fullscreen, R.raw.apple_color_bitmap)
        cameraProgram = createProgram(R.raw.apple_color_fullscreen, R.raw.apple_color_camera)
        lutTexture = createTexture(GLES30.GL_TEXTURE_3D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexture)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
        val lut = generateDefaultColorLut3D()
        GLES30.glTexImage3D(GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA8, DEFAULT_LUT_SIZE, DEFAULT_LUT_SIZE, DEFAULT_LUT_SIZE, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, lut)
        checkGl("upload 3D LUT")
    }

    private fun setupGeometry() {
        val vertices = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f
        )
        val data = ByteBuffer.allocateDirect(vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        data.put(vertices).position(0)
        val vaos = IntArray(1)
        val buffers = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, buffers, 0)
        vertexArray = vaos[0]
        vertexBuffer = buffers[0]
        GLES30.glBindVertexArray(vertexArray)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vertexBuffer)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertices.size * 4, data, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)
        GLES30.glBindVertexArray(0)
    }

    private fun ensureOutput(width: Int, height: Int) {
        if (outputWidth == width && outputHeight == height && framebuffer != 0) return
        if (framebuffer != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(framebuffer), 0)
        if (outputTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(outputTexture), 0)
        val textures = IntArray(1)
        val fbos = IntArray(1)
        GLES30.glGenTextures(1, textures, 0)
        outputTexture = textures[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, outputTexture)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glGenFramebuffers(1, fbos, 0)
        framebuffer = fbos[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, outputTexture, 0)
        check(GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) { "Framebuffer OpenGL tidak lengkap" }
        outputWidth = width
        outputHeight = height
    }

    private fun draw(program: Int, inputTexture: Int, inputTarget: Int, width: Int, height: Int, transform: FloatArray?, strength: Float) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(program)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(inputTarget, inputTexture)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uImage"), 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexture)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uColorLut"), 1)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "uTexelSize"), 1f / width, 1f / height)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uStrength"), strength.coerceIn(0f, 1f))
        if (transform != null) GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(program, "uSurfaceTransform"), 1, false, transform, 0)
        GLES30.glBindVertexArray(vertexArray)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
        checkGl("render frame")
    }

    private fun readOutput(width: Int, height: Int): Bitmap {
        val rowBytes = Math.multiplyExact(width, 4)
        val byteCount = Math.multiplyExact(rowBytes, height)
        val bottomUp = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
        GLES30.glReadPixels(0, 0, width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, bottomUp)
        val topDown = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())
        val row = ByteArray(rowBytes)
        bottomUp.position(0)
        for (y in 0 until height) {
            bottomUp.position((height - 1 - y) * rowBytes)
            bottomUp.get(row)
            topDown.put(row)
        }
        topDown.position(0)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(topDown) }
    }

    private fun createTexture(target: Int): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(target, ids[0])
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    private fun createProgram(vertexResource: Int, fragmentResource: Int): Int {
        val vertex = compileShader(GLES30.GL_VERTEX_SHADER, appContext.resources.openRawResource(vertexResource).bufferedReader().use { it.readText() })
        val fragment = compileShader(GLES30.GL_FRAGMENT_SHADER, appContext.resources.openRawResource(fragmentResource).bufferedReader().use { it.readText() })
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, vertex)
        GLES30.glAttachShader(program, fragment)
        GLES30.glLinkProgram(program)
        val status = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
        val log = GLES30.glGetProgramInfoLog(program)
        GLES30.glDeleteShader(vertex)
        GLES30.glDeleteShader(fragment)
        check(status[0] == GLES30.GL_TRUE) { "GLSL link gagal: $log" }
        return program
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        val log = GLES30.glGetShaderInfoLog(shader)
        check(status[0] == GLES30.GL_TRUE) { "GLSL compile gagal: $log" }
        return shader
    }

    private fun checkGl(label: String) {
        val error = GLES30.glGetError()
        check(error == GLES30.GL_NO_ERROR) { "OpenGL $label error=0x${error.toString(16)}" }
    }

    override fun close() {
        if (closed) return
        closed = true
        glHandler.post {
            if (eglContext != EGL14.EGL_NO_CONTEXT && display != EGL14.EGL_NO_DISPLAY) {
                runCatching { EGL14.eglMakeCurrent(display, pbuffer, pbuffer, eglContext) }
                cameraInput?.release()
                if (cameraTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(cameraTexture), 0)
                if (bitmapTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(bitmapTexture), 0)
                if (outputTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(outputTexture), 0)
                if (lutTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(lutTexture), 0)
                if (framebuffer != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(framebuffer), 0)
                if (vertexBuffer != 0) GLES30.glDeleteBuffers(1, intArrayOf(vertexBuffer), 0)
                if (vertexArray != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vertexArray), 0)
                if (bitmapProgram != 0) GLES30.glDeleteProgram(bitmapProgram)
                if (cameraProgram != 0) GLES30.glDeleteProgram(cameraProgram)
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(display, pbuffer)
                EGL14.eglDestroyContext(display, eglContext)
                EGL14.eglTerminate(display)
            }
            glThread.quitSafely()
        }
    }

    companion object {
        const val DEFAULT_LUT_SIZE = 33

        /** 33³ warm-neutral LUT generated in memory; GL_LINEAR supplies trilinear interpolation. */
        fun generateDefaultColorLut3D(size: Int = DEFAULT_LUT_SIZE): ByteBuffer {
            require(size >= 2)
            val bytes = ByteBuffer.allocateDirect(Math.multiplyExact(Math.multiplyExact(size, size), Math.multiplyExact(size, 4)))
                .order(ByteOrder.nativeOrder())
            for (blue in 0 until size) {
                val b = blue.toFloat() / (size - 1)
                for (green in 0 until size) {
                    val g = green.toFloat() / (size - 1)
                    for (red in 0 until size) {
                        val r = red.toFloat() / (size - 1)
                        val matrixR = (0.990f * r + 0.018f * g - 0.008f * b + 0.003f).coerceIn(0f, 1f)
                        val matrixG = (0.006f * r + 1.008f * g + 0.006f * b).coerceIn(0f, 1f)
                        val matrixB = (-0.006f * r + 0.008f * g + 1.018f * b).coerceIn(0f, 1f)
                        bytes.put((toneCurve(matrixR) * 255f + 0.5f).toInt().toByte())
                        bytes.put((toneCurve(matrixG) * 255f + 0.5f).toInt().toByte())
                        bytes.put((toneCurve(matrixB) * 255f + 0.5f).toInt().toByte())
                        bytes.put(0xff.toByte())
                    }
                }
            }
            return bytes.apply { position(0) }
        }

        private fun toneCurve(value: Float): Float {
            val s = value + 0.10f * value * (1f - value) * (2f * value - 1f)
            val lifted = s + 0.020f * (1f - value) * (1f - value) * (1f - value) * (1f - value)
            val white = 1f - exp(-1.65f * 1.020f)
            return ((1f - exp(-1.65f * lifted)) / white).coerceIn(0f, 1f)
        }
    }
}
