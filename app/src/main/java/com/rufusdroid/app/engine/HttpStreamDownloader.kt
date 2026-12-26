package com.rufusdroid.app.engine

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.util.Locale

data class DownloadRequest(
    val url: String,
    val suggestedFileName: String = "",
    val userAgent: String = "",
    val cookie: String = "",
    val referer: String = ""
)

data class DownloadMeta(
    val finalUrl: String,
    val fileName: String,
    val totalBytes: Long, // -1L when unknown (chunked)
    val acceptRanges: Boolean,
    val contentType: String
)

data class DownloadCatalogItem(
    val name: String,
    val category: String,
    val url: String,
    val description: String
)

/**
 * Zero-dependency HTTP/HTTPS streaming downloader with manual cross-protocol redirect
 * handling, RFC 5987 Content-Disposition filename parsing, and automatic retry + HTTP
 * Range resume for large ISO downloads written directly to USB.
 */
object HttpStreamDownloader {
    const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private const val MAX_REDIRECTS = 10
    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_RETRIES = 6

    val OFFICIAL_CATALOG = listOf(
        DownloadCatalogItem(
            name = "Windows 11",
            category = "Windows",
            url = "https://www.microsoft.com/software-download/windows11",
            description = "ISO resmi Microsoft"
        ),
        DownloadCatalogItem(
            name = "Windows 10",
            category = "Windows",
            url = "https://www.microsoft.com/software-download/windows10ISO",
            description = "ISO resmi Microsoft"
        ),
        DownloadCatalogItem(
            name = "Ubuntu Desktop",
            category = "Linux",
            url = "https://ubuntu.com/download/desktop",
            description = "LTS & rilis terbaru"
        ),
        DownloadCatalogItem(
            name = "Linux Mint",
            category = "Linux",
            url = "https://linuxmint.com/download.php",
            description = "Cinnamon / MATE / Xfce"
        ),
        DownloadCatalogItem(
            name = "CachyOS",
            category = "Linux",
            url = "https://cachyos.org/download/",
            description = "Arch-based, dioptimalkan"
        ),
        DownloadCatalogItem(
            name = "Arch Linux",
            category = "Linux",
            url = "https://archlinux.org/download/",
            description = "ISO resmi & mirror"
        ),
        DownloadCatalogItem(
            name = "Debian",
            category = "Linux",
            url = "https://www.debian.org/download",
            description = "Stabil & Live ISO"
        ),
        DownloadCatalogItem(
            name = "Fedora Workstation",
            category = "Linux",
            url = "https://fedoraproject.org/workstation/download",
            description = "ISO Live resmi"
        ),
        DownloadCatalogItem(
            name = "Kali Linux",
            category = "Linux",
            url = "https://www.kali.org/get-kali/#kali-installer-images",
            description = "Installer & Live"
        ),
        DownloadCatalogItem(
            name = "Alpine Linux",
            category = "Linux",
            url = "https://alpinelinux.org/downloads/",
            description = "Sangat ringan (~60–200 MB)"
        ),
        DownloadCatalogItem(
            name = "MemTest86+",
            category = "Utilitas",
            url = "https://www.memtest.org/",
            description = "Tes kesehatan RAM (ISO)"
        )
    )

    fun isValidHttpUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase(Locale.US)
            (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    fun open(
        request: DownloadRequest,
        isCancelled: () -> Boolean = { false },
        logger: (String) -> Unit = {}
    ): Session {
        require(isValidHttpUrl(request.url)) { "URL tidak valid. Gunakan tautan http:// atau https://." }
        val session = Session(request, isCancelled, logger)
        try {
            session.connect(startOffset = 0L)
            return session
        } catch (t: Throwable) {
            session.close()
            throw t
        }
    }

    class Session internal constructor(
        private val request: DownloadRequest,
        private val isCancelled: () -> Boolean,
        private val logger: (String) -> Unit
    ) : Closeable {

        @Volatile
        private var currentConn: HttpURLConnection? = null
        @Volatile
        private var currentStream: InputStream? = null
        @Volatile
        private var closed = false

        lateinit var meta: DownloadMeta
            private set

        var bytesRead: Long = 0L
            private set

        var resumeCount: Int = 0
            private set

        internal fun connect(startOffset: Long) {
            disconnectCurrent()
            if (closed || isCancelled()) throw IOException("Unduhan dibatalkan.")

            var currentUrl = if (startOffset > 0L && ::meta.isInitialized) meta.finalUrl else request.url.trim()
            val originalHost = runCatching { URI(request.url.trim()).host?.lowercase(Locale.US) }.getOrNull()
            val ua = request.userAgent.trim().ifEmpty { DEFAULT_USER_AGENT }

            for (hop in 0..MAX_REDIRECTS) {
                if (closed || isCancelled()) throw IOException("Unduhan dibatalkan.")
                val urlObj = URL(currentUrl)
                val conn = (urlObj.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    useCaches = false
                    setRequestProperty("User-Agent", ua)
                    setRequestProperty("Accept", "*/*")
                    setRequestProperty("Accept-Encoding", "identity")
                    val host = urlObj.host?.lowercase(Locale.US)
                    if (request.cookie.isNotBlank() && host != null && host == originalHost) {
                        setRequestProperty("Cookie", request.cookie)
                    }
                    if (request.referer.isNotBlank() && hop == 0) {
                        setRequestProperty("Referer", request.referer)
                    }
                    if (startOffset > 0L) {
                        setRequestProperty("Range", "bytes=$startOffset-")
                    }
                }
                currentConn = conn
                conn.connect()

                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == HttpURLConnection.HTTP_SEE_OTHER ||
                    code == 307 || code == 308
                ) {
                    val loc = conn.getHeaderField("Location")
                        ?: throw IOException("Server mengembalikan redirect ($code) tanpa header Location.")
                    conn.disconnect()
                    currentConn = null
                    currentUrl = URI(currentUrl).resolve(loc).toString()
                    if (!isValidHttpUrl(currentUrl)) {
                        throw IOException("Redirect mengarah ke URL yang tidak didukung: $currentUrl")
                    }
                    if (hop == MAX_REDIRECTS) {
                        throw IOException("Terlalu banyak redirect (>$MAX_REDIRECTS).")
                    }
                    continue
                }

                if (startOffset == 0L) {
                    if (code !in 200..299) {
                        val msg = conn.responseMessage ?: ""
                        conn.disconnect()
                        currentConn = null
                        throw IOException("Server menolak unduhan (HTTP $code $msg).".trim())
                    }
                    val contentLen = conn.contentLengthLong
                    val cd = conn.getHeaderField("Content-Disposition")
                    val ct = conn.contentType ?: "application/octet-stream"
                    val acceptRanges = conn.getHeaderField("Accept-Ranges")
                        ?.contains("bytes", ignoreCase = true) == true
                    val resolvedName = resolveFileName(
                        suggested = request.suggestedFileName,
                        contentDisposition = cd,
                        finalUrl = currentUrl,
                        contentType = ct
                    )
                    meta = DownloadMeta(
                        finalUrl = currentUrl,
                        fileName = resolvedName,
                        totalBytes = if (contentLen >= 0L) contentLen else -1L,
                        acceptRanges = acceptRanges,
                        contentType = ct
                    )
                } else {
                    if (code != HttpURLConnection.HTTP_PARTIAL) {
                        conn.disconnect()
                        currentConn = null
                        throw IOException(
                            "Koneksi terputus di ${Formatters.formatBytes(startOffset)} dan server tidak mendukung resume (HTTP $code)."
                        )
                    }
                    val contentRange = conn.getHeaderField("Content-Range")
                    val rangeStart = parseContentRangeStart(contentRange)
                    if (rangeStart != null && rangeStart != startOffset) {
                        conn.disconnect()
                        currentConn = null
                        throw IOException(
                            "Offset resume tidak cocok (diminta $startOffset, server mengirim $rangeStart)."
                        )
                    }
                }

                currentStream = conn.inputStream
                return
            }
            throw IOException("Gagal membuka koneksi unduhan.")
        }

        /**
         * Reads up to [maxLen] bytes into [buffer][0..n-1]. Returns 0 on EOF.
         * Transparently retries with HTTP Range resume if the connection drops mid-stream.
         */
        fun read(buffer: ByteArray, maxLen: Int): Int {
            var attempt = 0
            while (true) {
                if (closed || isCancelled()) throw IOException("Unduhan dibatalkan.")
                val stream = currentStream
                if (stream == null) {
                    if (meta.totalBytes >= 0L && bytesRead >= meta.totalBytes) return 0
                    throw IOException("Stream unduhan tertutup sebelum selesai.")
                }

                try {
                    val n = stream.read(buffer, 0, maxLen)
                    if (n > 0) {
                        bytesRead += n.toLong()
                        return n
                    }
                    // Stream returned EOF (-1) or 0
                    if (meta.totalBytes < 0L || bytesRead >= meta.totalBytes) {
                        return 0
                    }
                    throw IOException(
                        "Koneksi terputus sebelum selesai (${Formatters.formatBytes(bytesRead)} / ${Formatters.formatBytes(meta.totalBytes)})."
                    )
                } catch (e: IOException) {
                    if (closed || isCancelled()) throw IOException("Unduhan dibatalkan.", e)
                    val canResume = bytesRead == 0L || meta.totalBytes != 0L
                    if (!canResume || attempt >= MAX_RETRIES) {
                        throw e
                    }
                    attempt++
                    resumeCount++
                    val delayMs = minOf(10_000L, 1_000L shl (attempt - 1))
                    logger(
                        "DL WARN: Koneksi terganggu (${e.message ?: "I/O"}). " +
                            "Mencoba lanjutkan ($attempt/$MAX_RETRIES) dari ${Formatters.formatBytes(bytesRead)} dalam ${delayMs / 1000}d..."
                    )
                    disconnectCurrent()
                    sleepInterruptible(delayMs)
                    if (closed || isCancelled()) throw IOException("Unduhan dibatalkan.", e)
                    connect(startOffset = bytesRead)
                }
            }
        }

        private fun sleepInterruptible(ms: Long) {
            var rem = ms
            while (rem > 0L && !closed && !isCancelled()) {
                val step = minOf(200L, rem)
                try {
                    Thread.sleep(step)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("Unduhan dibatalkan.")
                }
                rem -= step
            }
        }

        private fun disconnectCurrent() {
            try {
                currentStream?.close()
            } catch (_: Exception) {
            }
            currentStream = null
            try {
                currentConn?.disconnect()
            } catch (_: Exception) {
            }
            currentConn = null
        }

        override fun close() {
            closed = true
            disconnectCurrent()
        }
    }

    internal fun parseContentRangeStart(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val m = Regex("""bytes\s+(\d+)-""", RegexOption.IGNORE_CASE).find(header) ?: return null
        return m.groupValues[1].toLongOrNull()
    }

    fun resolveFileName(
        suggested: String? = null,
        contentDisposition: String? = null,
        finalUrl: String? = null,
        contentType: String? = null
    ): String {
        val fromSuggested = suggested?.trim()?.takeIf { it.isNotEmpty() }
        val fromCd = parseContentDispositionFilename(contentDisposition)
        val fromUrl = parseUrlFilename(finalUrl)

        val candidate = fromSuggested ?: fromCd ?: fromUrl ?: defaultNameForMime(contentType)
        return sanitizeFileName(candidate)
    }

    internal fun parseContentDispositionFilename(header: String?): String? {
        if (header.isNullOrBlank()) return null
        // RFC 5987: filename*=UTF-8''encoded%20name.iso
        val starMatch = Regex("""filename\*\s*=\s*(?:[^']*)'[^']*'([^;\r\n]+)""", RegexOption.IGNORE_CASE)
            .find(header)
        if (starMatch != null) {
            val raw = starMatch.groupValues[1].trim().trim('"')
            val decoded = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            if (decoded.isNotBlank()) return decoded
        }
        // Standard: filename="name.iso" or filename=name.iso
        val quotedMatch = Regex("""filename\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE).find(header)
        if (quotedMatch != null) {
            val v = quotedMatch.groupValues[1].trim()
            if (v.isNotBlank()) return v
        }
        val plainMatch = Regex("""filename\s*=\s*([^;\r\n]+)""", RegexOption.IGNORE_CASE).find(header)
        if (plainMatch != null) {
            val v = plainMatch.groupValues[1].trim().trim('"')
            if (v.isNotBlank()) return v
        }
        return null
    }

    internal fun parseUrlFilename(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        return try {
            val path = URI(rawUrl.trim()).rawPath ?: return null
            val seg = path.substringAfterLast('/').trim()
            if (seg.isEmpty() || seg == "." || seg == "..") return null
            val decoded = runCatching { URLDecoder.decode(seg.replace("+", "%2B"), "UTF-8") }.getOrDefault(seg)
            decoded.takeIf { it.isNotBlank() && '.' in it }
        } catch (_: Exception) {
            null
        }
    }

    private fun defaultNameForMime(contentType: String?): String {
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.US) ?: ""
        return when (mime) {
            "application/x-iso9660-image" -> "download.iso"
            "application/zip" -> "download.zip"
            "application/gzip" -> "download.gz"
            "application/x-xz" -> "download.xz"
            else -> "download.bin"
        }
    }

    fun sanitizeFileName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        val sb = StringBuilder(base.length)
        for (ch in base) {
            when {
                ch.code < 0x20 || ch == '<' || ch == '>' || ch == ':' || ch == '"' ||
                    ch == '/' || ch == '\\' || ch == '|' || ch == '?' || ch == '*' -> sb.append('_')
                else -> sb.append(ch)
            }
            if (sb.length >= 200) break
        }
        val cleaned = sb.toString().trim().trimEnd('.')
        return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") "download.bin" else cleaned
    }
}
