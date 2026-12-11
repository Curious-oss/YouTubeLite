package com.youtubelite.app

import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class YoutubeDownloaderImpl : Downloader() {

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val url = URL(request.url())
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = request.httpMethod()
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:133.0) Gecko/20100101 Firefox/133.0"
            )
            request.headers().forEach { (key, values) ->
                if (values.isNotEmpty()) {
                    setRequestProperty(key, values.joinToString(", "))
                }
            }
            request.dataToSend()?.let { body ->
                doOutput = true
                outputStream.use { it.write(body) }
            }
        }

        val code = conn.responseCode
        if (code == 429) {
            throw ReCaptchaException("reCaptcha Challenge requested", request.url())
        }

        val stream = if (code in 200..399) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        val responseBody = stream?.bufferedReader()?.use { it.readText() } ?: ""
        return Response(
            code,
            conn.responseMessage ?: "",
            conn.headerFields,
            responseBody,
            conn.url.toString()
        )
    }
}
