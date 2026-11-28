package ru.mangavoice

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.webkit.CookieManager
import java.net.HttpURLConnection
import java.net.URL

/** Скачивает картинку и режет длинные ленты (вебтуны) на части. */
class PageLoader(
    private val referer: String?,
    private val agent: String?,
    private val pageCookies: String?
) {
    fun download(url: String): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        referer?.let { connection.setRequestProperty("Referer", it) }
        agent?.let { connection.setRequestProperty("User-Agent", it) }
        // Куки самой картинки; куки страницы — только если домен тот же
        val cookies = CookieManager.getInstance().getCookie(url)
            ?: pageCookies?.takeIf { referer != null && URL(referer).host == connection.url.host }
        cookies?.let { connection.setRequestProperty("Cookie", it) }
        try {
            if (connection.responseCode != 200) error("HTTP ${connection.responseCode}")
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    fun slices(data: ByteArray): Sequence<Bitmap> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) return emptySequence()
        var sample = 1
        while (width / sample > 1600) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        if (height <= width * 5 / 2) {
            val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size, options)
            return if (bitmap == null) emptySequence() else sequenceOf(bitmap)
        }
        @Suppress("DEPRECATION")
        val decoder = BitmapRegionDecoder.newInstance(data, 0, data.size, false) ?: return emptySequence()
        val part = width * 8 / 5
        return (0 until height step part).asSequence().mapNotNull { top ->
            decoder.decodeRegion(Rect(0, top, width, minOf(top + part, height)), options)
        }
    }
}
