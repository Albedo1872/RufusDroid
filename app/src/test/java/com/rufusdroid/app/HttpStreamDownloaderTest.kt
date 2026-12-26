package com.rufusdroid.app

import com.rufusdroid.app.engine.DiskFormatter
import com.rufusdroid.app.engine.DownloadRequest
import com.rufusdroid.app.engine.FormatRequest
import com.rufusdroid.app.engine.HttpStreamDownloader
import com.rufusdroid.app.engine.NativeBridge
import com.rufusdroid.app.engine.PartitionScanner
import com.rufusdroid.app.engine.PartitionScheme
import com.rufusdroid.app.engine.TargetFilesystem
import com.rufusdroid.app.engine.UsbFileManager
import com.rufusdroid.app.usb.FileMockBlockDevice
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

private data class MiniHttpRequest(
    val path: String,
    val headers: Map<String, String>
)

/**
 * Lightweight loopback HTTP/1.1 test server built solely on java.net.ServerSocket
 * so unit tests compile cleanly against android.jar without JDK-only HTTP server
 * modules or extra Gradle dependencies.
 */
private class MiniHttpServer(
    private val handler: (MiniHttpRequest, OutputStream) -> Unit
) : Closeable {
    private val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = serverSocket.localPort

    private val acceptThread = Thread({
        while (!serverSocket.isClosed) {
            val socket = try {
                serverSocket.accept()
            } catch (_: IOException) {
                break
            }
            Thread({
                socket.use { s ->
                    runCatching {
                        val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.US_ASCII))
                        val requestLine = reader.readLine() ?: return@runCatching
                        val path = requestLine.split(" ").getOrNull(1) ?: "/"
                        val headers = mutableMapOf<String, String>()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            val colon = line.indexOf(':')
                            if (colon > 0) {
                                val key = line.substring(0, colon).trim().lowercase(Locale.US)
                                val value = line.substring(colon + 1).trim()
                                headers[key] = value
                            }
                        }
                        handler(MiniHttpRequest(path, headers), s.getOutputStream())
                        s.getOutputStream().flush()
                    }
                }
            }, "mini-http-worker").apply {
                isDaemon = true
                start()
            }
        }
    }, "mini-http-accept").apply {
        isDaemon = true
        start()
    }

    override fun close() {
        runCatching { serverSocket.close() }
        runCatching { acceptThread.join(1_000) }
    }

    companion object {
        fun writeHeaders(out: OutputStream, statusLine: String, headers: Map<String, String> = emptyMap()) {
            val sb = StringBuilder()
            sb.append("HTTP/1.1 ").append(statusLine).append("\r\n")
            headers.forEach { (k, v) ->
                sb.append(k).append(": ").append(v).append("\r\n")
            }
            sb.append("Connection: close\r\n\r\n")
            out.write(sb.toString().toByteArray(Charsets.US_ASCII))
            out.flush()
        }

        fun writeChunked(out: OutputStream, data: ByteArray, chunkSize: Int = 4096) {
            var off = 0
            while (off < data.size) {
                val len = minOf(chunkSize, data.size - off)
                out.write("${Integer.toHexString(len)}\r\n".toByteArray(Charsets.US_ASCII))
                out.write(data, off, len)
                out.write("\r\n".toByteArray(Charsets.US_ASCII))
                off += len
            }
            out.write("0\r\n\r\n".toByteArray(Charsets.US_ASCII))
            out.flush()
        }
    }
}

class HttpStreamDownloaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun resolveFileName_parsesRfc5987AndSanitizes() {
        assertEquals(
            "Ubuntu 24.04.iso",
            HttpStreamDownloader.resolveFileName(
                contentDisposition = "attachment; filename=\"fallback.iso\"; filename*=UTF-8''Ubuntu%2024.04.iso",
                finalUrl = "https://example.com/dl?id=123"
            )
        )
        assertEquals(
            "cachyos.iso",
            HttpStreamDownloader.resolveFileName(
                finalUrl = "https://cdn.example.com/releases/cachyos.iso?token=abc"
            )
        )
        assertEquals(
            "a_b_c.iso",
            HttpStreamDownloader.sanitizeFileName("../../a:b*c.iso")
        )
        assertEquals("download.bin", HttpStreamDownloader.sanitizeFileName(".."))
    }

    @Test
    fun isValidHttpUrl_checksSchemeAndHost() {
        assertTrue(HttpStreamDownloader.isValidHttpUrl("https://example.com/file.iso"))
        assertTrue(HttpStreamDownloader.isValidHttpUrl("http://mirror.local/a.img"))
        assertFalse(HttpStreamDownloader.isValidHttpUrl("ftp://example.com/file.iso"))
        assertFalse(HttpStreamDownloader.isValidHttpUrl("file:///etc/passwd"))
        assertFalse(HttpStreamDownloader.isValidHttpUrl("not a url"))
    }

    @Test
    fun download_followsRedirectAndReadsContentDisposition() {
        val payload = ByteArray(128_000) { i -> ((i * 17 + 3) and 0xFF).toByte() }
        MiniHttpServer { req, out ->
            when (req.path) {
                "/start" -> MiniHttpServer.writeHeaders(
                    out,
                    "302 Found",
                    mapOf("Location" to "/final/download", "Content-Length" to "0")
                )
                "/final/download" -> {
                    MiniHttpServer.writeHeaders(
                        out,
                        "200 OK",
                        mapOf(
                            "Content-Disposition" to "attachment; filename=\"distro-test.iso\"",
                            "Accept-Ranges" to "bytes",
                            "Content-Length" to payload.size.toString()
                        )
                    )
                    out.write(payload)
                }
                else -> MiniHttpServer.writeHeaders(out, "404 Not Found", mapOf("Content-Length" to "0"))
            }
        }.use { server ->
            val downloaded = ByteArrayOutputStream()
            HttpStreamDownloader.open(DownloadRequest("http://127.0.0.1:${server.port}/start")).use { session ->
                assertEquals("distro-test.iso", session.meta.fileName)
                assertEquals(payload.size.toLong(), session.meta.totalBytes)
                assertTrue(session.meta.acceptRanges)
                val buf = ByteArray(16_384)
                while (true) {
                    val n = session.read(buf, buf.size)
                    if (n <= 0) break
                    downloaded.write(buf, 0, n)
                }
            }
            assertArrayEquals(payload, downloaded.toByteArray())
        }
    }

    @Test
    fun download_resumesAutomaticallyWithRangeHeaderAfterDrop() {
        val payload = ByteArray(300_000) { i -> ((i * 29 + 11) and 0xFF).toByte() }
        val hits = AtomicInteger(0)
        val resumedFrom = AtomicLong(-1L)

        MiniHttpServer { req, out ->
            val attempt = hits.incrementAndGet()
            val rangeHeader = req.headers["range"]
            if (attempt == 1) {
                // Advertise full Content-Length, then close socket after 100 KB
                MiniHttpServer.writeHeaders(
                    out,
                    "200 OK",
                    mapOf(
                        "Accept-Ranges" to "bytes",
                        "Content-Length" to payload.size.toString()
                    )
                )
                out.write(payload, 0, 100_000)
                out.flush()
            } else {
                val start = HttpStreamDownloader.parseContentRangeStart(rangeHeader?.replace("bytes=", "bytes ")) ?: 0L
                resumedFrom.set(start)
                val rem = payload.size - start.toInt()
                MiniHttpServer.writeHeaders(
                    out,
                    "206 Partial Content",
                    mapOf(
                        "Content-Range" to "bytes $start-${payload.size - 1}/${payload.size}",
                        "Content-Length" to rem.toString()
                    )
                )
                out.write(payload, start.toInt(), rem)
            }
        }.use { server ->
            val downloaded = ByteArrayOutputStream()
            HttpStreamDownloader.open(DownloadRequest("http://127.0.0.1:${server.port}/flaky.iso")).use { session ->
                val buf = ByteArray(32_768)
                while (true) {
                    val n = session.read(buf, buf.size)
                    if (n <= 0) break
                    downloaded.write(buf, 0, n)
                }
                assertTrue("Expected at least 1 resume", session.resumeCount >= 1)
            }
            assertTrue(
                "Expected Range resume offset > 0, got ${resumedFrom.get()}",
                resumedFrom.get() in 1L until payload.size.toLong()
            )
            assertTrue(hits.get() >= 2)
            assertArrayEquals(payload, downloaded.toByteArray())
        }
    }

    @Test
    fun download_handlesChunkedUnknownLength() {
        val payload = ByteArray(64_321) { i -> (i and 0xFF).toByte() }
        MiniHttpServer { _, out ->
            MiniHttpServer.writeHeaders(
                out,
                "200 OK",
                mapOf("Transfer-Encoding" to "chunked")
            )
            MiniHttpServer.writeChunked(out, payload)
        }.use { server ->
            val downloaded = ByteArrayOutputStream()
            HttpStreamDownloader.open(DownloadRequest("http://127.0.0.1:${server.port}/chunked.bin")).use { session ->
                assertEquals(-1L, session.meta.totalBytes)
                val buf = ByteArray(8_192)
                while (true) {
                    val n = session.read(buf, buf.size)
                    if (n <= 0) break
                    downloaded.write(buf, 0, n)
                }
            }
            assertArrayEquals(payload, downloaded.toByteArray())
        }
    }

    @Test(expected = IOException::class)
    fun download_failsCleanlyWhenServerIgnoresRangeOnResume() {
        val payload = ByteArray(100_000) { i -> (i and 0xFF).toByte() }
        val hits = AtomicInteger(0)
        MiniHttpServer { _, out ->
            if (hits.incrementAndGet() == 1) {
                MiniHttpServer.writeHeaders(
                    out,
                    "200 OK",
                    mapOf("Content-Length" to payload.size.toString())
                )
                out.write(payload, 0, 20_000)
                out.flush()
            } else {
                // Server ignores Range header and returns full 200 OK
                MiniHttpServer.writeHeaders(
                    out,
                    "200 OK",
                    mapOf("Content-Length" to payload.size.toString())
                )
                out.write(payload)
            }
        }.use { server ->
            HttpStreamDownloader.open(DownloadRequest("http://127.0.0.1:${server.port}/no-resume.iso")).use { session ->
                val buf = ByteArray(8_192)
                while (session.read(buf, buf.size) > 0) {
                    // consume
                }
            }
        }
    }

    @Test
    fun download_streamsDirectlyIntoExfatMockUsb() = runTest {
        if (System.getenv("RUFUS_REQUIRE_NATIVE") == "true") {
            assertTrue("Native library required in CI: ${NativeBridge.loadError}", NativeBridge.isLoaded)
        } else {
            assumeTrue("Native library not loaded", NativeBridge.isLoaded)
        }

        val payload = ByteArray(200_000) { i -> ((i * 41 + 5) and 0xFF).toByte() }
        MiniHttpServer { _, out ->
            MiniHttpServer.writeHeaders(
                out,
                "200 OK",
                mapOf("Content-Length" to payload.size.toString())
            )
            out.write(payload)
        }.use { server ->
            val imgFile = tempFolder.newFile("dl-exfat.img")
            val blocks = 40L * 1024L * 1024L / 512L
            FileMockBlockDevice(imgFile, blockCount = blocks).use { dev ->
                DiskFormatter.execute(
                    dev,
                    FormatRequest(
                        scheme = PartitionScheme.MBR,
                        filesystem = TargetFilesystem.EXFAT,
                        volumeLabel = "DL_TEST"
                    )
                )
                val part = PartitionScanner.scan(dev).single()
                HttpStreamDownloader.open(DownloadRequest("http://127.0.0.1:${server.port}/alpine.iso")).use { session ->
                    val written = UsbFileManager.importStream(
                        device = dev,
                        partition = part,
                        destPath = "/alpine.iso",
                        readChunk = { buf, maxLen -> session.read(buf, maxLen) }
                    )
                    assertEquals(payload.size.toLong(), written)
                }
                val exported = ByteArrayOutputStream()
                UsbFileManager.exportFile(dev, part, "/alpine.iso", exported)
                assertArrayEquals(payload, exported.toByteArray())
            }
        }
    }
}
