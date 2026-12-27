package com.jetamp.syndicate_app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Pengelola Cache Blur Dua Tingkat (Memory LruCache + Storage Disk Cache).
 *
 * Mengoptimalkan perenderan efek blur pada GPU & memicu cache hasil render
 * ke penyimpanan lokal (disk cache) agar gambar/latar yang telah diblur
 * dapat dipanggil seketika (0ms) tanpa perlu komputasi ulang shader blur.
 */
object BlurCacheManager {

    private const val CACHE_DIR_NAME = "blur_cache"

    // Cache Memori LRU (Maksimal 25% dari ketersediaan memori heap)
    private val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024).toInt()
    private val cacheSizeKb = maxMemoryKb / 4

    private val memoryCache = object : LruCache<String, Bitmap>(cacheSizeKb) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int {
            return bitmap.byteCount / 1024
        }
    }

    /**
     * Mengambil Bitmap yang sudah diblur dari Memory Cache atau Disk Cache Storage.
     * Jika belum ada, gambar diblur, disimpan ke disk storage & memory cache, lalu dikembalikan.
     */
    suspend fun getOrGenerateBlurredBitmap(
        context: Context,
        sourceKey: String,
        originalBitmap: Bitmap,
        radiusPx: Float = 25f
    ): Bitmap = withContext(Dispatchers.IO) {
        val cacheKey = generateCacheKey(sourceKey, radiusPx)

        // 1. Cek Memory Cache (LruCache)
        memoryCache.get(cacheKey)?.let { cachedMemBitmap ->
            if (!cachedMemBitmap.isRecycled) return@withContext cachedMemBitmap
        }

        // 2. Cek Disk Cache (App Storage Directory)
        val diskCacheFile = getDiskCacheFile(context, cacheKey)
        if (diskCacheFile.exists()) {
            runCatching {
                val diskBitmap = BitmapFactory.decodeFile(diskCacheFile.absolutePath)
                if (diskBitmap != null) {
                    memoryCache.put(cacheKey, diskBitmap)
                    return@withContext diskBitmap
                }
            }
        }

        // 3. Jika tidak ada di cache, buat versi blur GPU/Software & simpan ke Storage
        val blurredBitmap = renderBlurredBitmap(originalBitmap, radiusPx)
        memoryCache.put(cacheKey, blurredBitmap)
        saveBitmapToDiskCache(diskCacheFile, blurredBitmap)

        return@withContext blurredBitmap
    }

    /**
     * Memuat Bitmap ter-blur langsung dari Disk Storage jika sudah pernah disimpan sebelumnya.
     */
    suspend fun loadFromDiskCache(context: Context, sourceKey: String, radiusPx: Float = 25f): Bitmap? =
        withContext(Dispatchers.IO) {
            val cacheKey = generateCacheKey(sourceKey, radiusPx)
            memoryCache.get(cacheKey)?.let { if (!it.isRecycled) return@withContext it }

            val file = getDiskCacheFile(context, cacheKey)
            if (file.exists()) {
                runCatching {
                    val bitmap = BitmapFactory.decodeFile(file.absolutePath)
                    if (bitmap != null) {
                        memoryCache.put(cacheKey, bitmap)
                        return@withContext bitmap
                    }
                }
            }
            return@withContext null
        }

    /**
     * Membersihkan seluruh cache blur baik dari RAM maupun Disk Storage.
     */
    suspend fun clearCache(context: Context) = withContext(Dispatchers.IO) {
        memoryCache.evictAll()
        runCatching {
            val dir = File(context.cacheDir, CACHE_DIR_NAME)
            if (dir.exists()) {
                dir.deleteRecursively()
            }
        }
    }

    private fun renderBlurredBitmap(source: Bitmap, radiusPx: Float): Bitmap {
        // High performance hardware downsampling for smooth blur
        val sampleFactor = (radiusPx / 6f).coerceIn(2f, 8f)
        val scaledWidth = (source.width / sampleFactor).toInt().coerceAtLeast(1)
        val scaledHeight = (source.height / sampleFactor).toInt().coerceAtLeast(1)

        val scaledBitmap = Bitmap.createScaledBitmap(source, scaledWidth, scaledHeight, true)
        val outputBitmap = Bitmap.createBitmap(scaledWidth, scaledHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outputBitmap)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

        canvas.drawBitmap(scaledBitmap, 0f, 0f, paint)
        return outputBitmap
    }

    private fun saveBitmapToDiskCache(file: File, bitmap: Bitmap) {
        runCatching {
            file.parentFile?.mkdirs()
            FileOutputStream(file).use { out ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, out)
                } else {
                    @Suppress("DEPRECATION")
                    bitmap.compress(Bitmap.CompressFormat.WEBP, 80, out)
                }
            }
        }
    }

    private fun getDiskCacheFile(context: Context, cacheKey: String): File {
        val dir = File(context.cacheDir, CACHE_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$cacheKey.webp")
    }

    private fun generateCacheKey(sourceKey: String, radiusPx: Float): String {
        val rawKey = "${sourceKey}_r${radiusPx.toInt()}"
        return try {
            val md = MessageDigest.getInstance("MD5")
            val bytes = md.digest(rawKey.toByteArray())
            bytes.joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            rawKey.replace("[^a-zA-Z0-9]".toRegex(), "_")
        }
    }
}
