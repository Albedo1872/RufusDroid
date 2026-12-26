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
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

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
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/start") { ex ->
                ex.responseHeaders.add("Location", "/final/download")
                ex.sendResponseHeaders(302, -1)
                ex.close()
            }
            server.createContext("/final/download") { ex ->
                ex.responseHeaders.add("Content-Disposition", "attachment; filename=\"distro-test.iso\"")
                ex.responseHeaders.add("Accept-Ranges", "bytes")
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { it.write(payload) }
            }
            server.start()
            val port = server.address.port

            val out = ByteArrayOutputStream()
            HttpStreamDownloader.open(DownloadRequest("http://127.0.0.1:$port/start")).use { session ->
                assertEquals("distro-test.iso", session.meta.fileName)
                assertEquals(payload.size.toLong(), session.meta.totalBytes)
                assertTrue(session.meta.acceptRanges)
                val buf = ByteArray(16_384)
                while (true) {
                    val n = session.read(buf, buf.size)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
            }
            assertArrayEquals(payload, out.toByteArray())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun download_resumesAutomaticallyWithRangeHeaderAfterDrop() {
        val payload = ByteArray(300_000) { i -> ((i * 29 + 11) and 0xFF).toByte() }
        val hits = AtomicInteger(0)
        val resumedFrom = AtomicLong(-1L)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/flaky.iso") { ex ->
                val attempt = hits.incrementAndGet()
                val rangeHeader = ex.requestHeaders.getFirst("Range")
                if (attempt == 1) {
                    // Send Content-Length for full payload, then drop after 100 KB
                    ex.responseHeaders.add("Accept-Ranges", "bytes")
                    ex.responseHeaders.add("Connection", "close")
                    ex.sendResponseHeaders(200, payload.size.toLong())
                    ex.responseBody.write(payload, 0, 100_000)
                    ex.responseBody.flush()
                    runCatching { ex.close() }
                } else {
                    val start = HttpStreamDownloader.parseContentRangeStart(rangeHeader?.replace("bytes=", "bytes ")) ?: 0L
                    resumedFrom.set(start)
                    val rem = payload.size - start.toInt()
                    ex.responseHeaders.add("Content-Range", "bytes $start-${payload.size - 1}/${payload.size}")
                    ex.sendResponseHeaders(206, rem.toLong())
                    ex.responseBody.use { it.write(payload, start.toInt(), rem) }
                }
            }
            server.start()
            val port = server.address.port

            val out = ByteArrayOutputStream()
            HttpStreamDownloader.open(DownloadRequest("http://127.0.0.1:$port/flaky.iso")).use { session ->
                val buf = ByteArray(32_768)
                while (true) {
                    val n = session.read(buf, buf.size)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
                assertTrue("Expected at least 1 resume", session.resumeCount >= 1)
            }
            assertTrue("Expected Range resume offset > 0, got ${resumedFrom.get()}", resumedFrom.get() in 1L until payload.size.toLong())
            assertTrue(hits.get() >= 2)
            assertArrayEquals(payload, out.toByteArray())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun download_handlesChunkedUnknownLength() {
        val payload = ByteArray(64_321) { i -> (i and 0xFF).toByte() }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/chunked.bin") { ex ->
                ex.sendResponseHeaders(200, 0) // 0 = chunked transfer encoding
                ex.responseBody.use { it.write(payload) }
            }
            server.start()
            val port = server.address.port

            val out = ByteArrayOutputStream()
            HttpStreamDownloader.open(DownloadRequest("http://127.0.0.1:$port/chunked.bin")).use { session ->
                assertEquals(-1L, session.meta.totalBytes)
                val buf = ByteArray(8_192)
                while (true) {
                    val n = session.read(buf, buf.size)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
            }
            assertArrayEquals(payload, out.toByteArray())
        } finally {
            server.stop(0)
        }
    }

    @Test(expected = IOException::class)
    fun download_failsCleanlyWhenServerIgnoresRangeOnResume() {
        val payload = ByteArray(100_000) { i -> (i and 0xFF).toByte() }
        val hits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/no-resume.iso") { ex ->
                if (hits.incrementAndGet() == 1) {
                    ex.responseHeaders.add("Connection", "close")
                    ex.sendResponseHeaders(200, payload.size.toLong())
                    ex.responseBody.write(payload, 0, 20_000)
                    ex.responseBody.flush()
                    runCatching { ex.close() }
                } else {
                    // Server ignores Range and replies 200 OK
                    ex.sendResponseHeaders(200, payload.size.toLong())
                    ex.responseBody.use { it.write(payload) }
                }
            }
            server.start()
            val port = server.address.port

            HttpStreamDownloader.open(DownloadRequest("http://127.0.0.1:$port/no-resume.iso")).use { session ->
                val buf = ByteArray(8_192)
                while (session.read(buf, buf.size) > 0) {
                    // consume
                }
            }
        } finally {
            server.stop(0)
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
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/alpine.iso") { ex ->
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { it.write(payload) }
            }
            server.start()
            val port = server.address.port

            val imgFile = tempFolder.newFile("dl-exfat.img")
            val blocks = 40L * 1024L * 1024L / 512L
            FileMockBlockDevice(imgFile, blockCount = blocks).use { dev ->
                DiskFormatter.execute(dev, FormatRequest(scheme = PartitionScheme.MBR, filesystem = TargetFilesystem.EXFAT, volumeLabel = "DL_TEST"))
                val part = PartitionScanner.scan(dev).single()
                HttpStreamDownloader.open(DownloadRequest("http://127.0.0.1:$port/alpine.iso")).use { session ->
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
        } finally {
            server.stop(0)
        }
    }
}
