package com.youtubelite.app

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import org.schabi.newpipe.extractor.MediaFormat as NpMediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.Executors

data class DownloadOption(
    val label: String,
    val videoUrl: String?,
    val audioUrl: String?,
    val extension: String
)

data class OfflineVideo(
    val file: File,
    val title: String,
    val sizeText: String
)

object VideoDownloadManager {

    private val executor = Executors.newCachedThreadPool()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var initialized = false

    private fun ensureInit() {
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    NewPipe.init(YoutubeDownloaderImpl())
                    initialized = true
                }
            }
        }
    }

    fun getOfflineDir(context: Context): File {
        return File(context.filesDir, "offline_videos").apply { mkdirs() }
    }

    fun listOfflineVideos(context: Context): List<OfflineVideo> {
        val dir = getOfflineDir(context)
        val files = dir.listFiles()?.filter {
            it.isFile && (it.extension == "mp4" || it.extension == "m4a")
        }?.sortedByDescending { it.lastModified() } ?: emptyList()
        return files.map { file ->
            val mb = file.length() / (1024.0 * 1024.0)
            OfflineVideo(
                file = file,
                title = file.nameWithoutExtension,
                sizeText = String.format("%.1f MB", mb)
            )
        }
    }

    fun fetchOptions(
        videoUrl: String,
        onResult: (title: String, options: List<DownloadOption>) -> Unit,
        onError: (String) -> Unit
    ) {
        executor.execute {
            try {
                ensureInit()
                val extractor = ServiceList.YouTube.getStreamExtractor(videoUrl)
                extractor.fetchPage()

                val title = extractor.name ?: "YouTube Video"
                val options = mutableListOf<DownloadOption>()

                val bestM4a = extractor.audioStreams
                    .filter { it.format == NpMediaFormat.M4A }
                    .maxByOrNull { it.averageBitrate }

                // Adaptive MP4 video streams (720p, 1080p, 1440p, 2160p, etc.)
                if (bestM4a != null) {
                    extractor.videoOnlyStreams
                        .filter { it.format == NpMediaFormat.MPEG_4 }
                        .distinctBy { it.resolution }
                        .sortedByDescending { parseHeight(it.resolution) }
                        .forEach { vs ->
                            options.add(
                                DownloadOption(
                                    label = "${vs.resolution} (MP4)",
                                    videoUrl = vs.content,
                                    audioUrl = bestM4a.content,
                                    extension = "mp4"
                                )
                            )
                        }
                }

                // Progressive muxed MP4 streams (usually 360p)
                extractor.videoStreams
                    .filter { it.format == NpMediaFormat.MPEG_4 }
                    .distinctBy { it.resolution }
                    .forEach { vs ->
                        if (options.none { it.label.startsWith(vs.resolution) }) {
                            options.add(
                                DownloadOption(
                                    label = "${vs.resolution} (MP4 Fast)",
                                    videoUrl = vs.content,
                                    audioUrl = null,
                                    extension = "mp4"
                                )
                            )
                        }
                    }

                // Audio-only M4A
                if (bestM4a != null) {
                    options.add(
                        DownloadOption(
                            label = "Audio Only (${bestM4a.averageBitrate} kbps M4A)",
                            videoUrl = null,
                            audioUrl = bestM4a.content,
                            extension = "m4a"
                        )
                    )
                }

                mainHandler.post { onResult(title, options) }
            } catch (e: Exception) {
                mainHandler.post { onError(e.message ?: "Failed to fetch video qualities") }
            }
        }
    }

    fun startDownload(context: Context, rawTitle: String, option: DownloadOption) {
        val appCtx = context.applicationContext
        val safeTitle = rawTitle.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(80).trim()
        val qualityTag = option.label.substringBefore(" ")
        val outDir = getOfflineDir(appCtx)
        val outFile = File(outDir, "$safeTitle [$qualityTag].${option.extension}")

        mainHandler.post {
            Toast.makeText(appCtx, "Downloading $safeTitle ($qualityTag)...", Toast.LENGTH_SHORT).show()
        }

        executor.execute {
            val tmpVideo = File(appCtx.cacheDir, "dl_v_${System.currentTimeMillis()}.mp4")
            val tmpAudio = File(appCtx.cacheDir, "dl_a_${System.currentTimeMillis()}.m4a")
            try {
                when {
                    option.videoUrl != null && option.audioUrl != null -> {
                        downloadFile(option.videoUrl, tmpVideo)
                        downloadFile(option.audioUrl, tmpAudio)
                        muxMp4(tmpVideo, tmpAudio, outFile)
                    }
                    option.videoUrl != null -> {
                        downloadFile(option.videoUrl, outFile)
                    }
                    option.audioUrl != null -> {
                        downloadFile(option.audioUrl, outFile)
                    }
                }
                mainHandler.post {
                    Toast.makeText(appCtx, "Saved offline: ${outFile.name}", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                outFile.delete()
                mainHandler.post {
                    Toast.makeText(appCtx, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            } finally {
                tmpVideo.delete()
                tmpAudio.delete()
            }
        }
    }

    private fun downloadFile(urlStr: String, dest: File) {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:133.0) Gecko/20100101 Firefox/133.0"
            )
        }
        conn.inputStream.use { input ->
            FileOutputStream(dest).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
    }

    private fun muxMp4(videoFile: File, audioFile: File, outFile: File) {
        val videoExtractor = MediaExtractor().apply { setDataSource(videoFile.absolutePath) }
        val audioExtractor = MediaExtractor().apply { setDataSource(audioFile.absolutePath) }
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        try {
            val vTrack = selectTrack(videoExtractor, "video/")
            val aTrack = selectTrack(audioExtractor, "audio/")
            val outVTrack = if (vTrack >= 0) muxer.addTrack(videoExtractor.getTrackFormat(vTrack)) else -1
            val outATrack = if (aTrack >= 0) muxer.addTrack(audioExtractor.getTrackFormat(aTrack)) else -1

            muxer.start()
            val buffer = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()

            if (outVTrack >= 0) copyTrack(videoExtractor, muxer, outVTrack, buffer, info)
            if (outATrack >= 0) copyTrack(audioExtractor, muxer, outATrack, buffer, info)
        } finally {
            runCatching { muxer.stop() }
            runCatching { muxer.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
    }

    private fun selectTrack(extractor: MediaExtractor, prefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith(prefix)) {
                extractor.selectTrack(i)
                return i
            }
        }
        return -1
    }

    private fun copyTrack(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        outTrack: Int,
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo
    ) {
        while (true) {
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            info.offset = 0
            info.size = size
            info.presentationTimeUs = extractor.sampleTime
            info.flags = extractor.sampleFlags
            muxer.writeSampleData(outTrack, buffer, info)
            extractor.advance()
        }
    }

    private fun parseHeight(res: String): Int {
        return Regex("(\\d+)").find(res)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }
}
