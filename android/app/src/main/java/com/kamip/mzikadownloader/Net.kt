package com.kamip.mzikadownloader

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class HttpError(host: String, val code: Int) : IOException("$host answered $code")

object Net {
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"

    fun text(url: String, headers: Map<String, String> = emptyMap(), body: String? = null): String =
        open(url, headers, body).inputStream.use { it.readBytes().decodeToString() }

    fun save(url: String, file: File) =
        open(url).inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }

    private fun open(url: String, headers: Map<String, String> = emptyMap(), body: String? = null): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", USER_AGENT)
        headers.forEach(connection::setRequestProperty)
        if (body != null) {
            connection.doOutput = true
            connection.outputStream.use { it.write(body.toByteArray()) }
        }
        if (connection.responseCode !in 200..299) {
            throw HttpError(URL(url).host, connection.responseCode)
        }
        return connection
    }
}
