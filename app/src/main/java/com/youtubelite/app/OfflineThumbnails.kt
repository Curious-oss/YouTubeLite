package com.youtubelite.app

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors

object OfflineThumbnails {

    data class Meta(val bitmap: Bitmap?, val durationText: String)

    private val cache = object : LruCache<String, Meta>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Meta): Int =
            value.bitmap?.byteCount ?: 64
    }
    private val executor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun load(file: File, imageView: ImageView, durationView: TextView) {
        val key = file.absolutePath
        imageView.tag = key
        cache.get(key)?.let { meta ->
            imageView.setImageBitmap(meta.bitmap)
            if (meta.durationText.isNotEmpty()) {
                durationView.text = meta.durationText
                durationView.visibility = View.VISIBLE
            } else {
                durationView.visibility = View.GONE
            }
            return
        }

        imageView.setImageBitmap(null)
        durationView.visibility = View.GONE

        executor.execute {
            val retriever = MediaMetadataRetriever()
            var bmp: Bitmap? = null
            var durText = ""
            try {
                retriever.setDataSource(key)
                val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                if (durMs > 0) {
                    val totalSec = durMs / 1000
                    val h = totalSec / 3600
                    val m = (totalSec % 3600) / 60
                    val s = totalSec % 60
                    durText = if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%d:%02d", m, s)
                }
                if (file.extension.lowercase() == "mp4") {
                    val frameTimeUs = minOf(2_000_000L, (durMs * 1000L) / 4L)
                    bmp = retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
            } catch (_: Exception) {
            } finally {
                runCatching { retriever.release() }
            }

            val meta = Meta(bmp, durText)
            cache.put(key, meta)
            mainHandler.post {
                if (imageView.tag == key) {
                    imageView.setImageBitmap(meta.bitmap)
                    if (meta.durationText.isNotEmpty()) {
                        durationView.text = meta.durationText
                        durationView.visibility = View.VISIBLE
                    }
                }
            }
        }
    }
}
