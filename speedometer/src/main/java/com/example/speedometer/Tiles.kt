package com.example.speedometer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.http.HttpResponseCache
import android.os.Handler
import android.os.Looper
import android.os.SystemClock.elapsedRealtime
import android.util.LruCache
import android.view.View
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * OpenStreetMap tiles: a small memory cache over Android's HTTP disk cache, so visited areas work offline.
 * Main thread only, apart from [Load].
 */
object Tiles {
    lateinit var cacheDir: File

    /** Views to redraw when a tile arrives. */
    val views = HashSet<View>()

    private val cache = object : LruCache<Long, Bitmap>(8 shl 20) {
        override fun sizeOf(key: Long, value: Bitmap) = value.allocationByteCount
    }

    /** Tiles not to request before the given time: in flight (never) or recently failed. */
    private val holdUntil = HashMap<Long, Long>()
    private val main = Handler(Looper.getMainLooper())

    // The queue holds a screenful. On a long fling the oldest requests, already off screen, are dropped.
    private val pool = ThreadPoolExecutor(2, 2, 10, TimeUnit.SECONDS, ArrayBlockingQueue(64)) { load, pool ->
        (pool.queue.poll() as Load?)?.let { holdUntil.remove(it.key) }
        pool.execute(load)
    }.apply { allowCoreThreadTimeOut(true) }

    private fun key(z: Int, x: Int, y: Int) = z.toLong() shl 48 or (x.toLong() shl 24) or y.toLong()

    fun cached(z: Int, x: Int, y: Int): Bitmap? = cache[key(z, x, y)]

    /** The tile if in memory; otherwise null, and [views] are redrawn once it has loaded. */
    fun get(z: Int, x: Int, y: Int): Bitmap? {
        val key = key(z, x, y)
        cache[key]?.let { return it }
        if (elapsedRealtime() >= (holdUntil[key] ?: 0)) {
            holdUntil[key] = Long.MAX_VALUE
            pool.execute(Load(key, "https://tile.openstreetmap.org/$z/$x/$y.png"))
        }
        return null
    }

    fun clear() = cache.evictAll()

    private class Load(val key: Long, val url: String) : Runnable {
        override fun run() {
            val bitmap = try {
                fetch(null)
            } catch (_: IOException) {
                try {
                    fetch("only-if-cached, max-stale=${Int.MAX_VALUE}") // offline: an old tile beats none
                } catch (_: IOException) {
                    null
                }
            }
            main.post {
                if (bitmap == null) {
                    holdUntil[key] = elapsedRealtime() + RETRY
                    main.postDelayed({ views.forEach(View::invalidate) }, RETRY)
                } else {
                    holdUntil.remove(key)
                    cache.put(key, bitmap)
                    views.forEach(View::invalidate)
                }
            }
        }

        private fun fetch(cacheControl: String?): Bitmap? {
            synchronized(Tiles) {
                if (HttpResponseCache.getInstalled() == null) {
                    HttpResponseCache.install(File(cacheDir, "tiles"), 64L shl 20)
                }
            }
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            // The tile server's usage policy requires an identifying agent.
            connection.setRequestProperty("User-Agent", "Speedometer/1.0 (Android)")
            if (cacheControl != null) connection.setRequestProperty("Cache-Control", cacheControl)
            // Read to the end, or the response is not cached.
            val bytes = connection.inputStream.use { it.readBytes() }
            val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }
    }

    private const val RETRY = 15_000L // ms
}
