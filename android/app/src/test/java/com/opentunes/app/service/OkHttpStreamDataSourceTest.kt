package com.opentunes.app.service

import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSourceException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class OkHttpStreamDataSourceTest {

    private val payload = ByteArray(256) { idx -> (idx % 251).toByte() }
    private var capturedHeaders: Map<String, String> = emptyMap()

    private fun mockHttpClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                capturedHeaders = req.headers.names().associate { name ->
                    name.lowercase() to req.header(name).orEmpty()
                }
                when (req.url.encodedPath) {
                    "/ok200" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(payload.toResponseBody("audio/mp4".toMediaType()))
                        .build()

                    "/ranged" -> {
                        val range = req.header("Range").orEmpty()
                        val slice = if (range.startsWith("bytes=")) {
                            val bounds = range.removePrefix("bytes=").split('-')
                            val start = bounds[0].toInt()
                            val end = bounds.getOrNull(1)?.toIntOrNull() ?: (payload.size - 1)
                            payload.copyOfRange(start, (end + 1).coerceAtMost(payload.size))
                        } else {
                            payload
                        }
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(if (range.isNotEmpty()) 206 else 200)
                            .message("Partial Content")
                            .body(slice.toResponseBody("audio/mp4".toMediaType()))
                            .build()
                    }

                    "/err403" -> {
                        val bigError = ByteArray(100 * 1024) { 'x'.code.toByte() }
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(403)
                            .message("Forbidden")
                            .body(bigError.toResponseBody("text/plain".toMediaType()))
                            .build()
                    }

                    else -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body(ByteArray(0).toResponseBody(null))
                        .build()
                }
            }
            .build()
    }

    @Test
    fun `200 OK response skips position bytes when upstream ignores Range`() {
        val ds = OkHttpStreamDataSource.Factory(mockHttpClient()).createDataSource() as OkHttpStreamDataSource
        val len = ds.openForTest(
            url = "https://cdn.example/ok200",
            position = 40L,
            length = 32L
        )
        assertEquals(32L, len)

        val out = ByteArray(32)
        var total = 0
        while (total < out.size) {
            val read = ds.read(out, total, out.size - total)
            if (read == C.RESULT_END_OF_INPUT) break
            total += read
        }
        assertEquals(32, total)
        assertArrayEquals(payload.copyOfRange(40, 72), out)
        ds.close()
    }

    @Test
    fun `200 OK seek past EOF throws position out of range`() {
        val ds = OkHttpStreamDataSource.Factory(mockHttpClient()).createDataSource() as OkHttpStreamDataSource
        try {
            ds.openForTest(url = "https://cdn.example/ok200", position = 512L)
            fail("Expected out of range exception")
        } catch (e: DataSourceException) {
            assertEquals(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE, e.reason)
        } finally {
            ds.close()
        }
    }

    @Test
    fun `setRequestProperty merges with spec headers on ranged 206 fetch`() {
        val ds = OkHttpStreamDataSource.Factory(mockHttpClient()).createDataSource() as OkHttpStreamDataSource
        ds.setRequestProperty("X-Custom-Prop", "alpha")
        ds.setRequestProperty("Origin", "https://www.youtube.com")

        ds.openForTest(
            url = "https://cdn.example/ranged",
            position = 10L,
            length = 20L,
            headers = mapOf("User-Agent" to "CustomUA/1.0")
        )
        val buf = ByteArray(20)
        val n = ds.read(buf, 0, buf.size)
        assertEquals(20, n)
        assertArrayEquals(payload.copyOfRange(10, 30), buf)
        assertEquals("alpha", capturedHeaders["x-custom-prop"])
        assertEquals("https://www.youtube.com", capturedHeaders["origin"])
        assertEquals("CustomUA/1.0", capturedHeaders["user-agent"])
        assertEquals("bytes=10-29", capturedHeaders["range"])
        ds.close()
    }

    @Test
    fun `non-2xx response bounds error body allocation to 64KB`() {
        val ds = OkHttpStreamDataSource.Factory(mockHttpClient()).createDataSource() as OkHttpStreamDataSource
        try {
            ds.openForTest(url = "https://cdn.example/err403")
            fail("Expected HttpErrorResponseException")
        } catch (e: OkHttpStreamDataSource.HttpErrorResponseException) {
            assertEquals(403, e.responseCode)
            assertTrue(e.errorBody.size <= 64 * 1024)
            assertEquals(64 * 1024, e.errorBody.size)
        } finally {
            ds.close()
        }
    }

    @Test
    fun `read when unopened throws IOException instead of NPE`() {
        val ds = OkHttpStreamDataSource.Factory(mockHttpClient()).createDataSource() as OkHttpStreamDataSource
        try {
            ds.read(ByteArray(8), 0, 8)
            fail("Expected IOException")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("not opened"))
        }
    }
}
