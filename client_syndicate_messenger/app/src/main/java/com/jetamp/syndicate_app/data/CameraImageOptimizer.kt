package com.jetamp.syndicate_app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Build
import androidx.annotation.Keep
import androidx.heifwriter.HeifWriter
import java.io.File

/** NDK backed resize for Camera2 JPEG output before the normal media upload flow. */
@Keep
internal object CameraImageOptimizer {
    init {
        System.loadLibrary("syndic_security")
    }

    @Keep
    private external fun scaleArgb8888(source: Bitmap, destination: Bitmap): Boolean

    @Keep
    private external fun enhanceAppleColorNative(source: Bitmap, destination: Bitmap): Boolean

    /** Returns a color-science and restrained micro-contrast processed copy. */
    fun enhanceAppleColor(source: Bitmap): Bitmap {
        require(source.config == Bitmap.Config.ARGB_8888) { "Pemrosesan warna membutuhkan RGBA_8888" }
        val destination = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        if (!enhanceAppleColorNative(source, destination)) {
            destination.recycle()
            error("NDK gagal memproses warna foto")
        }
        return destination
    }

    fun saveCameraHeic(
        context: Context,
        jpegBytes: ByteArray,
        clockwiseRotation: Int,
        maxDimension: Int = 3264,
        heicQuality: Int = 94
    ): File {
        check(Build.VERSION.SDK_INT >= 28) { "HEIC membutuhkan Android 9 atau lebih baru" }
        require(jpegBytes.isNotEmpty()) { "Foto kamera kosong" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Foto kamera tidak valid" }
        require(bounds.outWidth.toLong() * bounds.outHeight <= 8_000_000L) { "Resolusi foto melebihi 8 MP" }

        val decoded = BitmapFactory.decodeByteArray(
            jpegBytes,
            0,
            jpegBytes.size,
            BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        ) ?: error("Foto kamera gagal dibaca")
        val oriented = if (clockwiseRotation % 360 == 0) decoded else {
            val matrix = Matrix().apply { postRotate(clockwiseRotation.toFloat()) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                .also { if (it !== decoded) decoded.recycle() }
        }
        val output = if (maxOf(oriented.width, oriented.height) > maxDimension) {
            val scale = maxDimension.toFloat() / maxOf(oriented.width, oriented.height)
            Bitmap.createScaledBitmap(
                oriented,
                (oriented.width * scale).toInt().coerceAtLeast(1),
                (oriented.height * scale).toInt().coerceAtLeast(1),
                true
            ).also { if (it !== oriented) oriented.recycle() }
        } else oriented
        val colorOutput = try {
            enhanceAppleColor(output)
        } finally {
            output.recycle()
        }

        val outputFile = File(context.cacheDir, "cam_${System.currentTimeMillis()}.heic")
        var writer: HeifWriter? = null
        try {
            writer = HeifWriter.Builder(
                outputFile.absolutePath,
                colorOutput.width,
                colorOutput.height,
                HeifWriter.INPUT_MODE_BITMAP
            ).setQuality(heicQuality).build()
            writer.start()
            writer.addBitmap(colorOutput)
            writer.stop(10_000)
        } catch (error: Throwable) {
            outputFile.delete()
            throw IllegalStateException("Perangkat gagal menyimpan foto HEIC", error)
        } finally {
            runCatching { writer?.close() }
            colorOutput.recycle()
        }
        check(outputFile.exists() && outputFile.length() > 0L) { "Foto HEIC kosong" }
        return outputFile
    }

    fun saveOptimizedJpeg(
        context: Context,
        jpegBytes: ByteArray,
        clockwiseRotation: Int,
        maxDimension: Int = 3072,
        jpegQuality: Int = 94
    ): File {
        require(jpegBytes.isNotEmpty()) { "Foto kamera kosong" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Foto kamera tidak valid" }

        val rotated = clockwiseRotation % 180 != 0
        val sourceWidth = if (rotated) bounds.outHeight else bounds.outWidth
        val sourceHeight = if (rotated) bounds.outWidth else bounds.outHeight
        var sampleSize = 1
        while (maxOf(sourceWidth, sourceHeight) / sampleSize > maxDimension * 1.5f) {
            sampleSize *= 2
        }

        val decoded = BitmapFactory.decodeByteArray(
            jpegBytes,
            0,
            jpegBytes.size,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        ) ?: error("Foto kamera gagal dibaca")

        val oriented = if (clockwiseRotation % 360 == 0) decoded else {
            val matrix = Matrix().apply { postRotate(clockwiseRotation.toFloat()) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                .also { if (it !== decoded) decoded.recycle() }
        }
        val scale = minOf(1f, maxDimension.toFloat() / maxOf(oriented.width, oriented.height))
        val scaled = if (scale < 1f) {
            val target = Bitmap.createBitmap(
                (oriented.width * scale).toInt().coerceAtLeast(1),
                (oriented.height * scale).toInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888
            )
            check(scaleArgb8888(oriented, target)) { "NDK gagal mengoptimalkan foto" }
            oriented.recycle()
            target
        } else oriented
        val output = try {
            enhanceAppleColor(scaled)
        } finally {
            scaled.recycle()
        }

        val outputFile = File(context.cacheDir, "cam_${System.currentTimeMillis()}.jpg")
        try {
            outputFile.outputStream().buffered().use { stream ->
                check(output.compress(Bitmap.CompressFormat.JPEG, jpegQuality, stream)) {
                    "Foto kamera gagal disimpan"
                }
            }
        } finally {
            output.recycle()
        }
        return outputFile
    }
}
