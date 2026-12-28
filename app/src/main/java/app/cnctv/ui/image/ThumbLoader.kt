package app.cnctv.ui.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class ThumbLoader(private val diskCacheDir: File? = null) {

    private enum class FitKind {
        FULL_BLEED,
        SOLID_BG_LOGO,
        TRANSPARENT_LOGO
    }

    private data class CachedThumb(
        val bitmap: Bitmap,
        val fitKind: FitKind,
        val edgeColor: Int
    )

    private val maxCacheBytes: Int =
        min(16 * 1024 * 1024, (Runtime.getRuntime().maxMemory() / 12L).toInt().coerceAtLeast(4 * 1024 * 1024))

    private val cache = object : LruCache<String, CachedThumb>(maxCacheBytes) {
        override fun sizeOf(key: String, value: CachedThumb): Int = value.bitmap.byteCount
    }

    private val executor = Executors.newFixedThreadPool(4)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val diskTrimCounter = java.util.concurrent.atomic.AtomicInteger(0)

    init {
        diskCacheDir?.let {
            try {
                if (!it.exists()) it.mkdirs()
            } catch (_: Throwable) {
            }
        }
    }

    fun load(
        imageView: ImageView,
        url: String,
        reqWidth: Int = 192,
        reqHeight: Int = 108,
        showPlaceholder: Boolean = true,
        autoFit: Boolean = true,
        fallbackBgColor: Int = if (showPlaceholder) DEFAULT_CARD_BG else Color.TRANSPARENT,
        logoPaddingPx: Int = 0,
        onResult: ((Boolean) -> Unit)? = null
    ) {
        val cacheKey = if (url.isBlank()) "" else "$url#${reqWidth}x$reqHeight"
        imageView.tag = cacheKey
        if (url.isBlank()) {
            applyEmptyState(imageView, fallbackBgColor)
            onResult?.invoke(false)
            return
        }
        cache.get(cacheKey)?.let { cached ->
            applyLoadedThumb(imageView, cached, autoFit, fallbackBgColor, logoPaddingPx)
            onResult?.invoke(true)
            return
        }
        applyEmptyState(imageView, fallbackBgColor)
        if (executor.isShutdown) return
        try {
            executor.execute {
                if (imageView.tag != cacheKey) return@execute
                val bmp = readFromDiskCache(url, reqWidth, reqHeight)
                    ?: fetchScaledBitmapAndCache(url, reqWidth, reqHeight)
                if (bmp == null) {
                    mainHandler.post {
                        if (imageView.tag == cacheKey) {
                            applyEmptyState(imageView, fallbackBgColor)
                            onResult?.invoke(false)
                        }
                    }
                    return@execute
                }
                val (fitKind, edgeColor) = analyzeFit(bmp)
                val entry = CachedThumb(bmp, fitKind, edgeColor)
                cache.put(cacheKey, entry)
                mainHandler.post {
                    if (imageView.tag == cacheKey) {
                        applyLoadedThumb(imageView, entry, autoFit, fallbackBgColor, logoPaddingPx)
                        onResult?.invoke(true)
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun diskFileFor(url: String): File? {
        val dir = diskCacheDir ?: return null
        val name = "${url.hashCode().toUInt().toString(16)}_${url.length}.img"
        return File(dir, name)
    }

    private fun readFromDiskCache(url: String, reqWidth: Int, reqHeight: Int): Bitmap? {
        val f = diskFileFor(url) ?: return null
        if (!f.exists() || f.length() == 0L) return null
        return try {
            val bytes = f.readBytes()
            decodeScaled(bytes, reqWidth, reqHeight)
        } catch (_: OutOfMemoryError) {
            cache.evictAll()
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeToDiskCache(url: String, bytes: ByteArray) {
        val dir = diskCacheDir ?: return
        if (bytes.isEmpty() || bytes.size > 512 * 1024) return
        val f = diskFileFor(url) ?: return
        try {
            if (!dir.exists()) dir.mkdirs()
            f.writeBytes(bytes)
            if (diskTrimCounter.incrementAndGet() % 40 == 0) {
                val files = dir.listFiles() ?: return
                if (files.size > MAX_DISK_ENTRIES) {
                    files.sortBy { it.lastModified() }
                    val removeCount = files.size - MAX_DISK_ENTRIES
                    for (i in 0 until removeCount) {
                        try { files[i].delete() } catch (_: Throwable) {}
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun applyEmptyState(imageView: ImageView, fallbackBgColor: Int) {
        imageView.setImageDrawable(null)
        imageView.setPadding(0, 0, 0, 0)
        imageView.setBackgroundColor(fallbackBgColor)
    }

    private fun applyLoadedThumb(
        imageView: ImageView,
        entry: CachedThumb,
        autoFit: Boolean,
        fallbackBgColor: Int,
        logoPaddingPx: Int
    ) {
        if (!autoFit) {
            imageView.setPadding(0, 0, 0, 0)
            imageView.scaleType = ImageView.ScaleType.CENTER_CROP
            imageView.setBackgroundColor(fallbackBgColor)
            imageView.setImageBitmap(entry.bitmap)
            return
        }
        when (entry.fitKind) {
            FitKind.FULL_BLEED -> {
                imageView.setPadding(0, 0, 0, 0)
                imageView.scaleType = ImageView.ScaleType.CENTER_CROP
                imageView.setBackgroundColor(Color.TRANSPARENT)
            }
            FitKind.SOLID_BG_LOGO -> {
                imageView.setPadding(0, 0, 0, 0)
                imageView.scaleType = ImageView.ScaleType.FIT_CENTER
                imageView.setBackgroundColor(entry.edgeColor)
            }
            FitKind.TRANSPARENT_LOGO -> {
                val p = logoPaddingPx.coerceAtLeast(0)
                imageView.setPadding(p, p, p, p)
                imageView.scaleType = ImageView.ScaleType.FIT_CENTER
                imageView.setBackgroundColor(
                    if (fallbackBgColor != Color.TRANSPARENT) fallbackBgColor else DEFAULT_CARD_BG
                )
            }
        }
        imageView.setImageBitmap(entry.bitmap)
    }

    private fun analyzeFit(bmp: Bitmap): Pair<FitKind, Int> {
        val w = bmp.width
        val h = bmp.height
        if (w < 6 || h < 6) return FitKind.FULL_BLEED to Color.TRANSPARENT

        val insetX = (w * 0.04f).toInt().coerceIn(2, 6).coerceAtMost(w / 4)
        val insetY = (h * 0.04f).toInt().coerceIn(2, 6).coerceAtMost(h / 4)

        val corners = intArrayOf(
            bmp.getPixel(insetX, insetY),
            bmp.getPixel(w - 1 - insetX, insetY),
            bmp.getPixel(insetX, h - 1 - insetY),
            bmp.getPixel(w - 1 - insetX, h - 1 - insetY)
        )

        var transparentCorners = 0
        for (c in corners) {
            if (Color.alpha(c) < 190) transparentCorners++
        }
        if (transparentCorners >= 2) {
            return FitKind.TRANSPARENT_LOGO to Color.TRANSPARENT
        }

        val edgeMids = intArrayOf(
            bmp.getPixel(w / 2, insetY),
            bmp.getPixel(w / 2, h - 1 - insetY),
            bmp.getPixel(insetX, h / 2),
            bmp.getPixel(w - 1 - insetX, h / 2)
        )
        var transparentEdges = 0
        for (c in edgeMids) {
            if (Color.alpha(c) < 190) transparentEdges++
        }
        if (transparentEdges >= 3) {
            return FitKind.TRANSPARENT_LOGO to Color.TRANSPARENT
        }

        var maxDist = 0
        var sumR = 0
        var sumG = 0
        var sumB = 0
        for (i in corners.indices) {
            val ci = corners[i]
            sumR += Color.red(ci)
            sumG += Color.green(ci)
            sumB += Color.blue(ci)
            for (j in i + 1 until corners.size) {
                val cj = corners[j]
                val dist = max(
                    abs(Color.red(ci) - Color.red(cj)),
                    max(abs(Color.green(ci) - Color.green(cj)), abs(Color.blue(ci) - Color.blue(cj)))
                )
                if (dist > maxDist) maxDist = dist
            }
        }
        if (maxDist <= SOLID_CORNER_TOLERANCE) {
            val avgColor = Color.rgb(sumR / 4, sumG / 4, sumB / 4)
            return FitKind.SOLID_BG_LOGO to avgColor
        }

        return FitKind.FULL_BLEED to Color.TRANSPARENT
    }

    private fun fetchScaledBitmapAndCache(url: String, reqWidth: Int, reqHeight: Int): Bitmap? {
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 6_000
                setRequestProperty("User-Agent", "cnc-tv/1.0")
            }
            val bytes = try {
                if (conn.responseCode !in 200..299) return null
                conn.inputStream.use { it.readBytes() }
            } finally {
                conn.disconnect()
            }
            writeToDiskCache(url, bytes)
            decodeScaled(bytes, reqWidth, reqHeight)
        } catch (_: OutOfMemoryError) {
            cache.evictAll()
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeScaled(bytes: ByteArray, reqWidth: Int, reqHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds, reqWidth, reqHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun calculateInSampleSize(
        options: BitmapFactory.Options,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        val height = options.outHeight
        val width = options.outWidth
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    fun clear(clearDisk: Boolean = false) {
        cache.evictAll()
        if (clearDisk) {
            diskCacheDir?.let { dir ->
                try {
                    dir.listFiles()?.forEach { it.delete() }
                } catch (_: Throwable) {
                }
            }
        }
    }

    fun shutdown() {
        executor.shutdownNow()
        cache.evictAll()
    }

    companion object {
        private val DEFAULT_CARD_BG: Int = Color.parseColor("#CC141E30")
        private const val SOLID_CORNER_TOLERANCE = 28
        private const val MAX_DISK_ENTRIES = 180
    }
}
