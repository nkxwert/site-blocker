package io.github.siteblocker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Site icons for the lists, cached in memory and on disk.
 *
 * The site itself can't be asked (its name doesn't resolve while it's blocked), so
 * icons come from Google's favicon service, with DuckDuckGo's as a fallback. Only the
 * domain is sent, once per site; after that the cached file is used.
 */
object SiteIcons {
    private const val DIR = "site_icons"
    private const val TIMEOUT_MS = 6_000
    private const val MAX_BYTES = 512 * 1024
    private const val ICON_PX = 96
    /** Larger than any real favicon; anything bigger is refused unread. */
    private const val MAX_SIDE = 1024
    /** A site with no icon anywhere is asked again after this long. */
    private const val RETRY_MISSING_MS = 3L * 24 * 60 * 60 * 1000

    private val memory = LruCache<String, ImageBitmap>(96)
    private val inFlight = ConcurrentHashMap<String, Deferred<ImageBitmap?>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun sources(domain: String) = listOf(
        "https://www.google.com/s2/favicons?domain=$domain&sz=128",
        "https://icons.duckduckgo.com/ip3/$domain.ico",
    )

    /** The icon if it's already in memory, for the first frame. */
    fun cached(domain: String): ImageBitmap? = memory.get(domain)

    /** Names are checked before they go into a URL or a file name. */
    private val SAFE_DOMAIN = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")

    /** The icon for [domain] from memory, disk or the network; null if there is none. */
    suspend fun load(context: Context, domain: String): ImageBitmap? {
        if (!SAFE_DOMAIN.matches(domain)) return null
        memory.get(domain)?.let { return it }
        val app = context.applicationContext
        // One request per domain, however many rows ask at once.
        val job = inFlight.computeIfAbsent(domain) {
            scope.async(start = CoroutineStart.LAZY) {
                try {
                    loadBlocking(app, domain)?.also { memory.put(domain, it) }
                } finally {
                    inFlight.remove(domain)
                }
            }
        }
        return job.await()
    }

    private fun loadBlocking(context: Context, domain: String): ImageBitmap? {
        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        val file = File(dir, "$domain.png")
        val miss = File(dir, "$domain.none")
        if (file.exists()) {
            BitmapFactory.decodeFile(file.path)?.let { return it.asImageBitmap() }
            file.delete()
        }
        if (miss.exists() && System.currentTimeMillis() - miss.lastModified() < RETRY_MISSING_MS) return null

        var offline = false
        for (url in sources(domain)) {
            val bitmap = try {
                fetch(url)
            } catch (e: IOException) {
                offline = true
                null
            } ?: continue
            runCatching { file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            miss.delete()
            return bitmap.asImageBitmap()
        }
        // Only remember "no icon" when the services answered; offline, try again next time.
        if (!offline) runCatching { miss.writeText("") ; miss.setLastModified(System.currentTimeMillis()) }
        return null
    }

    private fun fetch(url: String): Bitmap? {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.instanceFollowRedirects = true
            // Both services answer 404 (with a generic globe) when they have nothing.
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val bytes = conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_BYTES) return null
                }
                out.toByteArray()
            }
            // Read the size first: a tiny file can claim a huge image and exhaust memory.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > MAX_SIDE || bounds.outHeight > MAX_SIDE) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= ICON_PX && bounds.outHeight / (sample * 2) >= ICON_PX) sample *= 2
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return null
            // A 1-2 px image is a placeholder, not an icon.
            if (bitmap.width < 8 || bitmap.height < 8) return null
            // Shown at most 40 dp; larger only costs memory and disk.
            return if (bitmap.width > ICON_PX || bitmap.height > ICON_PX) {
                Bitmap.createScaledBitmap(bitmap, ICON_PX, ICON_PX, true)
            } else {
                bitmap
            }
        } finally {
            conn.disconnect()
        }
    }
}
