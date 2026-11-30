package com.opentunes.app.service

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import com.opentunes.app.core.youtube.InnerTubeStreamResolver
import okhttp3.Call
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException

/**
 * Low-latency Media3 HTTP [DataSource] backed by the shared [okhttp3.OkHttpClient]
 * so InnerTube resolution, connection warmup, pre-buffering, and ExoPlayer media
 * fetches share one DNS/TLS/HTTP2 socket pool and exact minting-client headers.
 */
@UnstableApi
class OkHttpStreamDataSource private constructor(
    private val callFactory: Call.Factory
) : BaseDataSource(/* isNetwork = */ true), HttpDataSource {

    companion object {
        private const val MAX_ERROR_BODY_BYTES = 64 * 1024
        private const val SKIP_BUFFER_BYTES = 4096
    }

    internal class HttpErrorResponseException(
        val responseCode: Int,
        val errorBody: ByteArray
    ) : IOException("HTTP $responseCode")

    private val requestProperties = LinkedHashMap<String, String>()
    private var dataSpec: DataSpec? = null
    private var activeUrl: String? = null
    private var response: Response? = null
    private var responseBody: ResponseBody? = null
    private var responseStream: InputStream? = null
    private var opened = false
    private var bytesRemaining = 0L
    private var bytesRead = 0L

    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        transferInitializing(dataSpec)
        val length = openInternal(
            url = dataSpec.uri.toString(),
            position = dataSpec.position,
            requestedLength = dataSpec.length,
            specHeaders = dataSpec.httpRequestHeaders,
            httpMethod = dataSpec.httpMethod,
            httpBody = dataSpec.httpBody,
            specForErrors = dataSpec
        )
        transferStarted(dataSpec)
        return length
    }

    internal fun openForTest(
        url: String,
        position: Long = 0L,
        length: Long = C.LENGTH_UNSET.toLong(),
        headers: Map<String, String> = emptyMap()
    ): Long {
        this.dataSpec = null
        return openInternal(
            url = url,
            position = position,
            requestedLength = length,
            specHeaders = headers,
            httpMethod = DataSpec.HTTP_METHOD_GET,
            httpBody = null,
            specForErrors = null
        )
    }

    private fun openInternal(
        url: String,
        position: Long,
        requestedLength: Long,
        specHeaders: Map<String, String>,
        httpMethod: Int,
        httpBody: ByteArray?,
        specForErrors: DataSpec?
    ): Long {
        closeConnectionQuietly()
        this.activeUrl = url
        this.bytesRead = 0L
        this.bytesRemaining = 0L

        val request = buildHttpRequest(
            url = url,
            position = position,
            requestedLength = requestedLength,
            specHeaders = specHeaders,
            httpMethod = httpMethod,
            httpBody = httpBody
        )
        val executed = try {
            callFactory.newCall(request).execute()
        } catch (e: IOException) {
            if (specForErrors != null) {
                throw HttpDataSource.HttpDataSourceException.createForIOException(
                    e,
                    specForErrors,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN
                )
            }
            throw e
        }
        response = executed

        val code = executed.code
        val headers = executed.headers.toMultimap()
        val body = executed.body

        if (!executed.isSuccessful) {
            if (code == 403 || code == 410) {
                InnerTubeStreamResolver.reportStreamHttpFailure(url, code)
                android.util.Log.w(
                    "OkHttpStreamDataSource",
                    "HTTP $code on open pos=$position len=$requestedLength ua=${request.header("User-Agent")?.take(48)} hasRange=${request.header("Range") != null}"
                )
            }
            val errBody = readBoundedErrorBody(body)
            closeConnectionQuietly()
            if (specForErrors != null) {
                throw HttpDataSource.InvalidResponseCodeException(
                    code,
                    executed.message,
                    null,
                    headers,
                    specForErrors,
                    errBody
                )
            }
            throw HttpErrorResponseException(code, errBody)
        }

        val stream = body?.byteStream()
        if (stream == null) {
            closeConnectionQuietly()
            if (specForErrors != null) {
                throw HttpDataSource.HttpDataSourceException(
                    IOException("Empty response body"),
                    specForErrors,
                    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN
                )
            }
            throw IOException("Empty response body")
        }
        responseBody = body
        responseStream = stream

        val contentLength = body.contentLength()
        // If upstream responded 200 OK instead of 206 Partial Content for a ranged seek,
        // skip position bytes before exposing bytes to ExoPlayer.
        val bytesToSkip = if (code == 200 && position > 0L) position else 0L
        if (bytesToSkip > 0L) {
            try {
                skipFully(stream, bytesToSkip)
            } catch (e: IOException) {
                closeConnectionQuietly()
                if (e is EOFException) {
                    throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
                }
                if (specForErrors != null) {
                    throw HttpDataSource.HttpDataSourceException.createForIOException(
                        e,
                        specForErrors,
                        HttpDataSource.HttpDataSourceException.TYPE_OPEN
                    )
                }
                throw e
            }
        }

        val effectiveContentLength = if (contentLength >= 0L && bytesToSkip > 0L) {
            (contentLength - bytesToSkip).coerceAtLeast(0L)
        } else {
            contentLength
        }
        val lengthToRead = if (requestedLength != C.LENGTH_UNSET.toLong()) {
            requestedLength
        } else if (effectiveContentLength >= 0L) {
            effectiveContentLength
        } else {
            C.LENGTH_UNSET.toLong()
        }
        bytesRemaining = lengthToRead
        opened = true
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (!opened) throw IOException("OkHttpStreamDataSource is not opened")
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        val activeSpec = dataSpec
        val toRead = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            minOf(length.toLong(), bytesRemaining).toInt()
        }

        val read = try {
            responseStream?.read(buffer, offset, toRead) ?: -1
        } catch (e: InterruptedIOException) {
            if (activeSpec != null) {
                throw HttpDataSource.HttpDataSourceException.createForIOException(
                    e,
                    activeSpec,
                    HttpDataSource.HttpDataSourceException.TYPE_READ
                )
            }
            throw e
        } catch (e: IOException) {
            if (activeSpec != null) {
                throw HttpDataSource.HttpDataSourceException.createForIOException(
                    e,
                    activeSpec,
                    HttpDataSource.HttpDataSourceException.TYPE_READ
                )
            }
            throw e
        }

        if (read == -1) return C.RESULT_END_OF_INPUT

        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= read.toLong()
        }
        bytesRead += read.toLong()
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = response?.request?.url?.toString()?.let(Uri::parse) ?: dataSpec?.uri

    override fun getResponseCode(): Int = response?.code ?: -1

    override fun getResponseHeaders(): Map<String, List<String>> = response?.headers?.toMultimap().orEmpty()

    override fun setRequestProperty(name: String, value: String) {
        synchronized(requestProperties) {
            requestProperties[name] = value
        }
    }

    override fun clearRequestProperty(name: String) {
        synchronized(requestProperties) {
            requestProperties.remove(name)
        }
    }

    override fun clearAllRequestProperties() {
        synchronized(requestProperties) {
            requestProperties.clear()
        }
    }

    override fun close() {
        try {
            closeConnectionQuietly()
        } finally {
            val notifyEnded = opened && dataSpec != null
            opened = false
            dataSpec = null
            activeUrl = null
            if (notifyEnded) {
                transferEnded()
            }
        }
    }

    private fun readBoundedErrorBody(body: ResponseBody?): ByteArray {
        val stream = body?.byteStream() ?: return ByteArray(0)
        return runCatching {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(SKIP_BUFFER_BYTES)
            var total = 0
            while (total < MAX_ERROR_BODY_BYTES) {
                val n = stream.read(buf, 0, minOf(buf.size, MAX_ERROR_BODY_BYTES - total))
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
            }
            out.toByteArray()
        }.getOrDefault(ByteArray(0))
    }

    private fun skipFully(stream: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val skipBuf = ByteArray(SKIP_BUFFER_BYTES)
        while (remaining > 0L) {
            if (Thread.currentThread().isInterrupted) {
                throw InterruptedIOException("Interrupted while skipping stream offset")
            }
            val n = stream.read(skipBuf, 0, minOf(skipBuf.size.toLong(), remaining).toInt())
            if (n == -1) {
                throw EOFException("Unexpected EOF while skipping to position $bytesToSkip")
            }
            remaining -= n.toLong()
        }
    }

    private fun closeConnectionQuietly() {
        runCatching { responseStream?.close() }
        runCatching { responseBody?.close() }
        runCatching { response?.close() }
        responseStream = null
        responseBody = null
        response = null
    }

    private fun buildHttpRequest(
        url: String,
        position: Long,
        requestedLength: Long,
        specHeaders: Map<String, String>,
        httpMethod: Int,
        httpBody: ByteArray?
    ): Request {
        val builder = Request.Builder().url(url)
        val mergedHeaders = LinkedHashMap<String, String>()
        synchronized(requestProperties) {
            mergedHeaders.putAll(requestProperties)
        }
        mergedHeaders.putAll(specHeaders)
        mergedHeaders.forEach { (key, value) ->
            builder.header(key, value)
        }
        if (position > 0L || requestedLength != C.LENGTH_UNSET.toLong()) {
            val start = position
            val end = if (requestedLength != C.LENGTH_UNSET.toLong()) {
                (start + requestedLength - 1).coerceAtLeast(start)
            } else {
                null
            }
            val rangeValue = if (end != null) "bytes=$start-$end" else "bytes=$start-"
            builder.header("Range", rangeValue)
        }
        if (mergedHeaders.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            val inferred = InnerTubeStreamResolver.resolveMediaHeadersForUrl(url)
            inferred.forEach { (k, v) -> builder.header(k, v) }
        }
        when (httpMethod) {
            DataSpec.HTTP_METHOD_HEAD -> builder.head()
            DataSpec.HTTP_METHOD_POST -> builder.post((httpBody ?: ByteArray(0)).toRequestBody())
            else -> builder.get()
        }
        return builder.build()
    }

    class Factory(
        private val callFactory: Call.Factory,
        private val transferListener: TransferListener? = null
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource {
            return OkHttpStreamDataSource(callFactory).apply {
                transferListener?.let(::addTransferListener)
            }
        }
    }
}
