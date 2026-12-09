package dev.spin.patchdroid

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Icons: memory LRU (bytes), disk for cold starts, one shared download per URL.
 * Decoding asks the bitmap bounds first and samples down in powers of two, so a
 * big source image never allocates its full pixel buffer on this phone.
 */
object IconStore {
    private const val MAX_PX = 128
    private const val MAX_BYTES = 4_000_000L
    private const val MAX_FILES = 400

    private val memory = object : LruCache<String, ImageBitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) =
            value.width * value.height * 4 / 1024
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inflight = ConcurrentHashMap<String, Deferred<ImageBitmap?>>()
    // A fast scroll composes a lot of rows at once; keep the network calm.
    private val gate = Semaphore(4)

    fun cached(url: String): ImageBitmap? = memory.get(url)

    suspend fun get(context: Context, url: String): ImageBitmap? {
        if (url.isBlank()) return null
        memory.get(url)?.let { return it }
        val app = context.applicationContext
        val job = inflight.compute(url) { key, existing ->
            existing ?: scope.async { load(app, key) }
        }!!
        return try {
            job.await()?.also { memory.put(url, it) }
        } catch (_: Exception) {
            null
        } finally {
            inflight.remove(url, job)
        }
    }

    // The permit covers the download too: a fast scroll composes many rows at
    // once and must not open a connection per row.
    private suspend fun load(context: Context, url: String): ImageBitmap? = gate.withPermit {
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "icons").apply { mkdirs() }
            val file = File(dir, name(url))
            if (!file.exists() && !download(url, file)) return@withContext null
            decode(file).also { prune(dir) }
        }
    }

    private fun download(url: String, file: File): Boolean {
        val connection = try {
            (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "patchdroid/0.2")
            }
        } catch (_: Exception) {
            return false
        }
        val temp = File(file.path + ".tmp")
        return try {
            if (connection.responseCode !in 200..299) return false
            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_BYTES) {
                            temp.delete()
                            return false
                        }
                        output.write(buffer, 0, read)
                    }
                }
            }
            temp.renameTo(file)
        } catch (_: Exception) {
            temp.delete()
            false
        } finally {
            connection.disconnect()
        }
    }

    private fun decode(file: File): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > MAX_PX * 2 || bounds.outHeight / sample > MAX_PX * 2) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeFile(file.path, options) ?: return null
        val largest = maxOf(decoded.width, decoded.height)
        if (largest <= MAX_PX) return decoded.asImageBitmap()
        val factor = MAX_PX.toFloat() / largest
        val scaled = Bitmap.createScaledBitmap(
            decoded,
            maxOf(1, (decoded.width * factor).toInt()),
            maxOf(1, (decoded.height * factor).toInt()),
            true,
        )
        if (scaled !== decoded) decoded.recycle()
        return scaled.asImageBitmap()
    }

    private fun name(url: String): String =
        MessageDigest.getInstance("MD5").digest(url.toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun prune(dir: File) {
        val files = dir.listFiles() ?: return
        if (files.size <= MAX_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_FILES)
            .forEach { it.delete() }
    }
}
