package com.example.youtube

import com.example.ui.screens.YouTubeSearchController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class YouTubeSearchTest {

    private fun result(id: String, title: String = "Video $id") = YouTubeSearchResult(
        videoId = id,
        title = title,
        channel = "Kanal",
        durationSeconds = 60L,
        thumbnailUrl = null,
        url = "https://www.youtube.com/watch?v=$id"
    )

    // --- search result mapping (null/missing fields, malformed items) ---

    @Test
    fun buildSearchResultRejectsMissingOrUnsafeUrl() {
        assertNull(YouTubeClient.buildSearchResult(null, "Başlık", "Kanal", 10L, null))
        assertNull(YouTubeClient.buildSearchResult("", "Başlık", "Kanal", 10L, null))
        assertNull(YouTubeClient.buildSearchResult("https://example.com/video", "Başlık", "Kanal", 10L, null))
        assertNull(YouTubeClient.buildSearchResult("https://www.youtube.com/watch?v=short", "Başlık", "Kanal", 10L, null))
    }

    @Test
    fun buildSearchResultFillsFallbacksForMissingFields() {
        val built = YouTubeClient.buildSearchResult(
            rawUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            rawTitle = null,
            rawChannel = null,
            durationSeconds = -5L,
            thumbnailUrl = null
        )
        assertNotNull(built)
        assertEquals("dQw4w9WgXcQ", built!!.videoId)
        assertEquals("YouTube videosu", built.title)
        assertEquals("", built.channel)
        assertEquals(0L, built.durationSeconds)
        assertNull(built.thumbnailUrl)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", built.url)
    }

    @Test
    fun buildSearchResultCarriesLiveFlag() {
        val live = YouTubeClient.buildSearchResult(
            rawUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            rawTitle = "Canlı Yayın",
            rawChannel = "Kanal",
            durationSeconds = 0L,
            thumbnailUrl = null,
            isLive = true
        )
        assertNotNull(live)
        assertTrue(live!!.isLive)
        assertTrue(live.durationLabel.isNotBlank())
        val normal = YouTubeClient.buildSearchResult(
            rawUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            rawTitle = "Video",
            rawChannel = "Kanal",
            durationSeconds = 60L,
            thumbnailUrl = null
        )
        assertNotNull(normal)
        assertFalse(normal!!.isLive)
    }

    @Test
    fun buildSearchResultTrimsFieldsAndAcceptsShortsUrl() {
        val built = YouTubeClient.buildSearchResult(
            rawUrl = "https://www.youtube.com/shorts/abcdefghijk?feature=share",
            rawTitle = "  Başlık  ",
            rawChannel = "  Kanal  ",
            durationSeconds = 42L,
            thumbnailUrl = " https://i.ytimg.com/vi/abcdefghijk/hqdefault.jpg "
        )
        assertNotNull(built)
        assertEquals("abcdefghijk", built!!.videoId)
        assertEquals("Başlık", built.title)
        assertEquals("Kanal", built.channel)
        assertEquals(42L, built.durationSeconds)
        assertEquals("https://i.ytimg.com/vi/abcdefghijk/hqdefault.jpg", built.thumbnailUrl)
    }

    @Test
    fun buildSearchResultHandlesBlankTitleAndBlankThumbnail() {
        val built = YouTubeClient.buildSearchResult(
            rawUrl = "dQw4w9WgXcQ",
            rawTitle = "   ",
            rawChannel = "   ",
            durationSeconds = 90L,
            thumbnailUrl = "   "
        )
        assertNotNull(built)
        assertEquals("YouTube videosu", built!!.title)
        assertEquals("", built.channel)
        assertNull(built.thumbnailUrl)
    }

    // --- controller state machine (errors, cancellation, rapid searches) ---

    @Test
    fun failedSearchShowsErrorAndStopsLoading() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val controller = YouTubeSearchController(scope) { Result.failure(IOException("bağlantı yok")) }
        controller.query = "elraenn"
        controller.search()
        advanceUntilIdle()

        assertEquals("bağlantı yok", controller.searchError)
        assertFalse(controller.isSearching)
        assertTrue(controller.results.isEmpty())
    }

    @Test
    fun providerThrowingUnexpectedErrorDoesNotCrash() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val controller = YouTubeSearchController(scope) { throw IllegalStateException("beklenmeyen hata") }
        controller.query = "test"
        controller.search()
        advanceUntilIdle()

        assertEquals("beklenmeyen hata", controller.searchError)
        assertFalse(controller.isSearching)
        assertTrue(controller.results.isEmpty())
    }

    @Test
    fun emptyResultsShowNotFoundMessage() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val controller = YouTubeSearchController(scope) { Result.success(emptyList()) }
        controller.query = "boş"
        controller.search()
        advanceUntilIdle()

        assertTrue(controller.results.isEmpty())
        assertEquals("Sonuç bulunamadı.", controller.searchError)
        assertFalse(controller.isSearching)
    }

    @Test
    fun resultsAreDeduplicatedByVideoId() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val controller = YouTubeSearchController(scope) {
            Result.success(listOf(result("aaaaaaaaaaa"), result("aaaaaaaaaaa", "Tekrar"), result("bbbbbbbbbbb")))
        }
        controller.query = "test"
        controller.search()
        advanceUntilIdle()

        assertEquals(listOf("aaaaaaaaaaa", "bbbbbbbbbbb"), controller.results.map { it.videoId })
        assertNull(controller.searchError)
        assertFalse(controller.isSearching)
    }

    @Test
    fun rapidSearchesKeepOnlyLatestResult() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val first = CompletableDeferred<Result<List<YouTubeSearchResult>>>()
        val second = CompletableDeferred<Result<List<YouTubeSearchResult>>>()
        var calls = 0
        val controller = YouTubeSearchController(scope) { q ->
            calls += 1
            if (q == "birinci") first.await() else second.await()
        }

        controller.query = "birinci"
        controller.search()
        advanceUntilIdle()
        assertTrue(controller.isSearching)

        controller.query = "ikinci"
        controller.search()
        advanceUntilIdle()
        assertTrue(controller.isSearching)

        second.complete(Result.success(listOf(result("bbbbbbbbbbb", "İkinci"))))
        advanceUntilIdle()
        assertEquals(listOf("bbbbbbbbbbb"), controller.results.map { it.videoId })
        assertEquals("İkinci", controller.results.first().title)
        assertNull(controller.searchError)
        assertFalse(controller.isSearching)

        // A stale result arriving after cancellation must be ignored.
        first.complete(Result.success(listOf(result("aaaaaaaaaaa", "Birinci"))))
        advanceUntilIdle()
        assertEquals(listOf("bbbbbbbbbbb"), controller.results.map { it.videoId })
        assertEquals(2, calls)
    }

    @Test
    fun emptyQueryLoadsTrendingInsteadOfSearch() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        var searchCalls = 0
        var trendingCalls = 0
        val controller = YouTubeSearchController(
            scope = scope,
            trendingProvider = {
                trendingCalls += 1
                Result.success(listOf(result("ccccccccccc", "Trend Video")))
            },
            searchProvider = {
                searchCalls += 1
                Result.success(emptyList())
            }
        )
        controller.query = "   "
        controller.search()
        advanceUntilIdle()

        assertEquals(0, searchCalls)
        assertEquals(1, trendingCalls)
        assertTrue(controller.isTrending)
        assertEquals(listOf("ccccccccccc"), controller.results.map { it.videoId })
        assertNull(controller.searchError)
        assertFalse(controller.isSearching)
    }

    @Test
    fun ensureTrendingLoadedFetchesOnceAndSearchSwitchesToResults() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        var trendingCalls = 0
        val controller = YouTubeSearchController(
            scope = scope,
            trendingProvider = {
                trendingCalls += 1
                Result.success(listOf(result("ccccccccccc", "Trend Video")))
            },
            searchProvider = { Result.success(listOf(result("aaaaaaaaaaa", "Arama Sonucu"))) }
        )
        controller.ensureTrendingLoaded()
        advanceUntilIdle()
        assertTrue(controller.isTrending)
        assertEquals(listOf("ccccccccccc"), controller.results.map { it.videoId })

        controller.ensureTrendingLoaded()
        advanceUntilIdle()
        assertEquals(1, trendingCalls)

        controller.query = "arama"
        controller.search()
        advanceUntilIdle()
        assertFalse(controller.isTrending)
        assertEquals(listOf("aaaaaaaaaaa"), controller.results.map { it.videoId })

        // Clearing the query returns to the cached trending list without another request.
        controller.onQueryChanged("")
        advanceUntilIdle()
        assertTrue(controller.isTrending)
        assertEquals(listOf("ccccccccccc"), controller.results.map { it.videoId })
        assertEquals(1, trendingCalls)
    }

    @Test
    fun cancellingScopeDuringSearchDoesNotCrash() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val pending = CompletableDeferred<Result<List<YouTubeSearchResult>>>()
        val controller = YouTubeSearchController(scope) { pending.await() }
        controller.query = "test"
        controller.search()
        advanceUntilIdle()
        assertTrue(controller.isSearching)

        scope.cancel()
        pending.complete(Result.success(listOf(result("aaaaaaaaaaa"))))
        advanceUntilIdle()
        assertTrue(controller.results.isEmpty())
    }
}
