package com.example.youtube

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.Collections

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class YouTubeByteRangeTest {

    @Test
    fun withRangeParamReplacesOldRangeAndKeepsSignatureParams() {
        val url = "https://rr1.googlevideo.com/videoplayback?id=abc&range=0-999&itag=137&expire=1900000000"
        val rewritten = YouTubeByteRange.withRangeParam(url, position = 724_363, length = 35_742)
        assertTrue(rewritten.contains("range=724363-760104"))
        assertTrue(!rewritten.contains("range=0-999"))
        assertTrue(rewritten.contains("id=abc"))
        assertTrue(rewritten.contains("itag=137"))
        assertTrue(rewritten.contains("expire=1900000000"))
        assertTrue(rewritten.startsWith("https://rr1.googlevideo.com/videoplayback?"))
    }

    @Test
    fun withRangeParamAddsRangeBeforeFragmentAndIgnoresUnknownLength() {
        assertEquals(
            "https://host/v?itag=137&range=10-19#frag",
            YouTubeByteRange.withRangeParam("https://host/v?itag=137#frag", 10L, 10L)
        )
        val unchanged = "https://host/v?itag=137"
        assertEquals(unchanged, YouTubeByteRange.withRangeParam(unchanged, 10L, C.LENGTH_UNSET.toLong()))
        assertEquals(unchanged, YouTubeByteRange.withRangeParam(unchanged, 10L, -1L))
    }

    @Test
    fun dataSourceSendsExactTargetRangeQueryAndReadsOnlyThatSlice() {
        // Simulates a CDN/proxy that ignores the HTTP Range header and only honors googlevideo's
        // query parameter. The data source must still fetch the exact seek slice.
        val totalSize = 1_500_000
        val fullData = ByteArray(totalSize) { index -> (index % 251).toByte() }
        val requests = Collections.synchronizedList(mutableListOf<Triple<String?, String?, Int>>())
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/videoplayback") { exchange ->
            val query = exchange.requestURI.rawQuery.orEmpty()
            val rangeQuery = Regex("(?:^|&)range=(\\d+)-(\\d+)").find(query)
            val rangeHeader = exchange.requestHeaders.getFirst("Range")
            val from: Int
            val to: Int
            if (rangeQuery != null) {
                from = rangeQuery.groupValues[1].toInt()
                to = rangeQuery.groupValues[2].toInt().coerceAtMost(totalSize - 1)
            } else {
                // Without the query parameter the server returns the whole stream from byte 0.
                from = 0
                to = totalSize - 1
            }
            val body = fullData.copyOfRange(from, to + 1)
            val rangeValue = rangeQuery?.let { "${it.groupValues[1]}-${it.groupValues[2]}" }
            requests.add(Triple(rangeHeader, rangeValue, body.size))
            exchange.responseHeaders.add("Content-Type", "video/mp4")
            exchange.responseHeaders.add("Accept-Ranges", "bytes")
            if (rangeQuery != null) {
                exchange.responseHeaders.add("Content-Range", "bytes $from-$to/$totalSize")
                exchange.sendResponseHeaders(206, body.size.toLong())
            } else {
                exchange.sendResponseHeaders(200, body.size.toLong())
            }
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val port = server.address.port
            val factory = YouTubeRangeHttpDataSource.Factory(
                userAgent = "test-agent",
                defaultRequestProperties = mapOf("Referer" to "https://www.youtube.com/")
            )
            val dataSource = factory.createDataSource()
            val targetStart = 724_363L
            val targetLength = 35_742L
            val url = Uri.parse("http://127.0.0.1:$port/videoplayback?id=v&itag=137&mime=video%2Fmp4&expire=1900000000")
            val opened = dataSource.open(DataSpec(url, targetStart, targetLength))
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var readTotal = 0
            while (true) {
                val read = dataSource.read(buffer, 0, buffer.size)
                if (read == C.RESULT_END_OF_INPUT) break
                out.write(buffer, 0, read)
                readTotal += read
            }
            dataSource.close()

            assertEquals(1, requests.size)
            val (header, queryRange, servedBytes) = requests[0]
            assertEquals("bytes=724363-760104", header)
            assertEquals("724363-760104", queryRange)
            assertEquals(35_742, servedBytes)
            assertEquals(35_742L, opened)
            assertEquals(35_742, readTotal)
            assertEquals(targetLength.toInt(), out.size())
            val bytes = out.toByteArray()
            assertEquals(fullData[targetStart.toInt()], bytes.first())
            assertEquals(fullData[targetStart.toInt() + targetLength.toInt() - 1], bytes.last())
            assertEquals(
                "http://127.0.0.1:$port/videoplayback?id=v&itag=137&mime=video%2Fmp4&expire=1900000000" +
                    "&range=724363-760104",
                dataSource.uri?.toString()
            )
        } finally {
            server.stop(0)
        }
    }
}
