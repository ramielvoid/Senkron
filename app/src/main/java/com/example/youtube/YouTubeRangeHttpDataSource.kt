package com.example.youtube

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource

/**
 * Helpers for byte-addressed googlevideo requests.
 *
 * YouTube's CDN accepts both the HTTP `Range` header and its own `range=start-end` query
 * parameter. Sending both means a seek still asks for the exact target byte slice when a
 * carrier proxy or CDN edge drops the `Range` header.
 */
object YouTubeByteRange {
    const val LOG_TAG = "SenkronYT"

    /** Returns `start-end` (inclusive) for a known byte length, otherwise null. */
    fun queryValue(position: Long, length: Long): String? {
        if (position < 0L) return null
        if (length < 0L || length == C.LENGTH_UNSET.toLong()) return null
        val end = position + length - 1L
        if (end < position) return null
        return "$position-$end"
    }

    /** Replaces any existing `range` parameter with the exact requested byte slice. */
    fun withRangeParam(url: String, position: Long, length: Long): String {
        val range = queryValue(position, length) ?: return url
        val hashIndex = url.indexOf('#')
        val withoutFragment = if (hashIndex >= 0) url.substring(0, hashIndex) else url
        val fragment = if (hashIndex >= 0) url.substring(hashIndex) else ""
        val queryStart = withoutFragment.indexOf('?')
        val base = if (queryStart >= 0) withoutFragment.substring(0, queryStart) else withoutFragment
        val existingQuery = if (queryStart >= 0) withoutFragment.substring(queryStart + 1) else ""
        val kept = existingQuery.split('&').filter { part ->
            part.isNotEmpty() && !part.startsWith("range=")
        }
        val query = (kept + "range=$range").joinToString("&")
        return "$base?$query$fragment"
    }
}

/**
 * HttpDataSource that rewrites every [DataSpec] with an explicit googlevideo `range` parameter
 * while [DefaultHttpDataSource] also sends the standard `Range: bytes=...` header.
 * It logs each request and the bytes actually read so seek behavior is measurable with
 * `adb logcat -s SenkronYT`.
 */
@OptIn(UnstableApi::class)
class YouTubeRangeHttpDataSource(
    private val delegate: HttpDataSource
) : BaseDataSource(/* isNetwork = */ true) {

    private var requestStart = 0L
    private var expectedBytes = -1L
    private var bytesReadTotal = 0L
    private var openStartedAtMs = 0L
    private var requestRangeParam: String? = null
    private var requestMime: String = "?"
    private var requestItag: String = "?"
    private var currentUri: Uri? = null

    override fun getUri(): Uri? = currentUri ?: delegate.uri

    override fun open(dataSpec: DataSpec): Long {
        val position = dataSpec.position
        val length = dataSpec.length
        val rewrittenUrl = YouTubeByteRange.withRangeParam(dataSpec.uri.toString(), position, length)
        val rewrittenSpec = if (rewrittenUrl != dataSpec.uri.toString()) {
            dataSpec.withUri(Uri.parse(rewrittenUrl))
        } else {
            dataSpec
        }
        currentUri = rewrittenSpec.uri
        requestStart = position
        expectedBytes = if (length >= 0L && length != C.LENGTH_UNSET.toLong()) length else -1L
        requestRangeParam = YouTubeByteRange.queryValue(position, length)
        requestMime = runCatching { dataSpec.uri.getQueryParameter("mime") }.getOrNull() ?: "?"
        requestItag = runCatching { dataSpec.uri.getQueryParameter("itag") }.getOrNull() ?: "?"
        bytesReadTotal = 0L
        openStartedAtMs = SystemClock.elapsedRealtime()

        transferInitializing(rewrittenSpec)
        val contentLength = try {
            delegate.open(rewrittenSpec)
        } catch (e: HttpDataSource.HttpDataSourceException) {
            Log.d(
                YouTubeByteRange.LOG_TAG,
                "open FAILED mime=$requestMime itag=$requestItag host=${rewrittenSpec.uri.host} " +
                    "pos=$requestStart len=$expectedBytes rangeParam=$requestRangeParam " +
                    "ms=${SystemClock.elapsedRealtime() - openStartedAtMs} err=${e.message}"
            )
            throw e
        }
        transferStarted(rewrittenSpec)
        Log.d(
            YouTubeByteRange.LOG_TAG,
            "open mime=$requestMime itag=$requestItag host=${rewrittenSpec.uri.host} " +
                "pos=$requestStart len=$expectedBytes rangeParam=$requestRangeParam " +
                "response=${delegate.responseCode} contentLength=$contentLength " +
                "ms=${SystemClock.elapsedRealtime() - openStartedAtMs}"
        )
        return contentLength
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val read = delegate.read(buffer, offset, length)
        if (read > 0) {
            bytesReadTotal += read
            bytesTransferred(read)
        }
        return read
    }

    override fun close() {
        val elapsedMs = SystemClock.elapsedRealtime() - openStartedAtMs
        try {
            delegate.close()
        } finally {
            transferEnded()
            Log.d(
                YouTubeByteRange.LOG_TAG,
                "close mime=$requestMime itag=$requestItag pos=$requestStart expected=$expectedBytes " +
                    "read=$bytesReadTotal ms=$elapsedMs"
            )
        }
    }

    /** Creates [YouTubeRangeHttpDataSource] instances that share the given HTTP settings. */
    @OptIn(UnstableApi::class)
    class Factory(
        userAgent: String,
        defaultRequestProperties: Map<String, String>,
        connectTimeoutMs: Int = 10_000,
        readTimeoutMs: Int = 15_000
    ) : DataSource.Factory {
        private val delegateFactory: DefaultHttpDataSource.Factory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(connectTimeoutMs)
            .setReadTimeoutMs(readTimeoutMs)
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(defaultRequestProperties)

        override fun createDataSource(): DataSource =
            YouTubeRangeHttpDataSource(delegateFactory.createDataSource())
    }
}
