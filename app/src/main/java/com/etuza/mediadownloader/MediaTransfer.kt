package com.etuza.mediadownloader

import android.content.Context
import android.net.Uri
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

object MediaTransfer {
    private val client = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
    @Volatile private var serverStarted = false
    private const val PORT = 8765

    fun download(context: Context, url: String, title: String, status: (String) -> Unit) {
        Thread {
            try {
                val dir = File(context.getExternalFilesDir(null), "ETUZA/Media").apply { mkdirs() }
                val base = title.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_', '.').take(70).ifBlank { "etuza_media" }
                val target = File(dir, if (base.endsWith(".mp4", true)) base else "$base.mp4")
                val part = File(dir, target.name + ".part")
                val database = EtuzaDatabase.get(context)
                val meta = File(dir, target.name + ".url")
                if (meta.exists() && meta.readText() != url) { part.delete(); meta.delete() }
                var offset = if (part.exists()) part.length() else 0L
                val request = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 ETUZA Media Downloader")
                if (offset > 0) request.header("Range", "bytes=$offset-")
                database.recordDownload(title, url, target.absolutePath, offset, -1L, "downloading")
                status(if (offset > 0) "Inaendelea download kutoka ${offset / 1024} KB..." else "Download inaanza...")
                client.newCall(request.build()).execute().use { response ->
                    if (!response.isSuccessful) throw Exception("HTTP ${response.code}")
                    val append = response.code == 206 && offset > 0
                    if (!append) { offset = 0; part.delete() }
                    val body = response.body ?: throw Exception("Empty response")
                    FileOutputStream(part, append).use { out ->
                            val input = body.byteStream()
                            val buffer = ByteArray(64 * 1024)
                            var total = offset
                            while (true) {
                                val count = input.read(buffer)
                                if (count == -1) break
                                out.write(buffer, 0, count)
                                total += count
                                if (total % (2L * 1024 * 1024) < count) {
                                    database.recordDownload(title, url, target.absolutePath, total, body.contentLength(), "downloading")
                                    status("Inapakua... ${total / (1024 * 1024)} MB")
                                }
                            }
                            out.flush()
                    }
                }
                if (!part.renameTo(target)) { target.delete(); if (!part.renameTo(target)) throw Exception("Imeshindwa kuhifadhi faili") }
                meta.delete()
                database.recordDownload(title, url, target.absolutePath, target.length(), target.length(), "completed")
                status("Download imekamilika: ${target.name}")
            } catch (e: Exception) {
                try { EtuzaDatabase.get(context).recordDownload(title, url, File(context.getExternalFilesDir(null), "ETUZA/Media/${title}.mp4").absolutePath, 0L, -1L, "paused_or_failed") } catch (_: Exception) { }
                status("Download imesimama; bonyeza SAVE tena kuendelea. ${e.message}")
            }
        }.start()
    }

    fun files(context: Context): List<File> {
        val dir = File(context.getExternalFilesDir(null), "ETUZA/Media")
        return dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".url") }?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    fun urlFor(file: File): String = "http://127.0.0.1:$PORT/media/" + Uri.encode(file.name)

    fun startServer(context: Context) {
        if (serverStarted) return
        synchronized(this) {
            if (serverStarted) return
            serverStarted = true
            Thread {
                try {
                    ServerSocket(PORT, 20, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
                        while (true) {
                            val socket = server.accept()
                            Thread { handle(context.applicationContext, socket) }.start()
                        }
                    }
                } catch (_: Exception) { serverStarted = false }
            }.apply { name = "etuza-local-http"; isDaemon = true }.start()
        }
    }

    private fun handle(context: Context, socket: Socket) {
        socket.use { client ->
            try {
                client.soTimeout = 10000
                val input = BufferedInputStream(client.getInputStream())
                val first = readLine(input) ?: return
                val bits = first.split(" ")
                if (bits.size < 2 || (bits[0] != "GET" && bits[0] != "HEAD")) {
                    reply(client, "405 Method Not Allowed", "text/plain", "Method not allowed".toByteArray()); return
                }
                var range: String? = null
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Range:", true)) range = line.substringAfter(":").trim()
                }
                val rawName = bits[1].substringBefore("?").removePrefix("/media/")
                val name = URLDecoder.decode(rawName, "UTF-8")
                val dir = File(context.getExternalFilesDir(null), "ETUZA/Media").canonicalFile
                val file = File(dir, name).canonicalFile
                if (!file.path.startsWith(dir.path + File.separator) || !file.isFile || name.endsWith(".part")) {
                    reply(client, "404 Not Found", "text/plain", "Not found".toByteArray()); return
                }
                val length = file.length()
                var start = 0L
                var end = length - 1
                var partial = false
                if (range != null && range.startsWith("bytes=")) {
                    val pair = range.removePrefix("bytes=").substringBefore(",").split("-")
                    start = pair[0].toLongOrNull() ?: 0L
                    end = pair.getOrNull(1)?.toLongOrNull() ?: end
                    if (start >= length || start > end) {
                        val out = client.getOutputStream()
                        out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$length\r\nConnection: close\r\n\r\n".toByteArray()); out.flush(); return
                    }
                    end = minOf(end, length - 1); partial = true
                }
                val count = (end - start + 1).coerceAtLeast(0)
                val mime = when (file.extension.lowercase()) { "mp4" -> "video/mp4"; "mkv" -> "video/x-matroska"; "mp3" -> "audio/mpeg"; "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; else -> "application/octet-stream" }
                val out = client.getOutputStream()
                val headers = StringBuilder("HTTP/1.1 ${if (partial) "206 Partial Content" else "200 OK"}\r\n")
                    .append("Content-Type: $mime\r\nAccept-Ranges: bytes\r\nContent-Length: $count\r\n")
                    .append("Access-Control-Allow-Origin: *\r\nConnection: close\r\n")
                if (partial) headers.append("Content-Range: bytes $start-$end/$length\r\n")
                headers.append("\r\n")
                out.write(headers.toString().toByteArray())
                if (bits[0] != "HEAD") {
                    RandomAccessFile(file, "r").use { raf ->
                        raf.seek(start)
                        val buffer = ByteArray(64 * 1024)
                        var remaining = count
                        while (remaining > 0) {
                            val n = raf.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                            if (n <= 0) break
                            out.write(buffer, 0, n); remaining -= n
                        }
                    }
                }
                out.flush()
            } catch (_: Exception) { }
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val bytes = ArrayList<Byte>()
        while (true) {
            val value = input.read()
            if (value == -1) return if (bytes.isEmpty()) null else String(bytes.toByteArray(), Charsets.UTF_8)
            if (value == 10) break
            if (value != 13) bytes.add(value.toByte())
            if (bytes.size > 8192) return null
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    private fun reply(socket: Socket, status: String, mime: String, body: ByteArray) {
        val out = socket.getOutputStream()
        out.write("HTTP/1.1 $status\r\nContent-Type: $mime\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(body); out.flush()
    }
}
