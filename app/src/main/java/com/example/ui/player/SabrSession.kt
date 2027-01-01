package com.example.ui.player

import com.metrolist.innertubex.extraction.PlayableStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

class SabrSession(
    val playable: PlayableStream.Sabr,
    initialStartMs: Long = 0L,
) {
    val audioBuffer = SabrSegmentBuffer()
    val videoBuffer = SabrSegmentBuffer()

    val playheadMs = AtomicLong(initialStartMs)
    val audioMimeType = playable.bootstrap.mimeType ?: "audio/mp4"
    val videoMimeType = playable.bootstrap.selectedVideoMimeType ?: "video/mp4"
    val durationMs = playable.bootstrap.durationMs

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val seekMutex = Mutex()
    private var seekJob: Job? = null

    val videoVariant = playable.videoVariants.lastOrNull()

    init {
        start(initialStartMs)
    }

    fun start(initialMs: Long) {
        playheadMs.set(initialMs)
        job?.cancel()
        audioBuffer.reset()
        videoBuffer.reset()
        job = scope.launch { collect(initialMs) }
    }

    private suspend fun collect(startMs: Long) {
        var completedNormally = false
        try {
            val audioGeneration = audioBuffer.currentGeneration()
            val videoGeneration = videoBuffer.currentGeneration()
            coroutineScope {
                launch {
                    playable.audio(
                        startMs = startMs,
                        playbackPositionMs = { playheadMs.get() },
                        partialSegments = true,
                    ).collect { audioBuffer.appendSegment(it.data, audioGeneration) }
                }
                launch {
                    playable.video(
                        variant = videoVariant,
                        startMs = startMs,
                        playbackPositionMs = { playheadMs.get() },
                        partialSegments = true,
                    ).collect { videoBuffer.appendSegment(it.data, videoGeneration) }
                }
            }
            completedNormally = true
        } finally {
            if (completedNormally) {
                audioBuffer.signalEndOfStream()
                videoBuffer.signalEndOfStream()
            }
        }
    }

    fun seek(timeMs: Long) {
        val clamped = timeMs.coerceAtLeast(0L)
        playheadMs.set(clamped)
        seekJob?.cancel()
        seekJob = scope.launch {
            seekMutex.withLock {
                job?.cancelAndJoin()
                audioBuffer.reset()
                videoBuffer.reset()
                job = scope.launch { collect(clamped) }
            }
        }
    }

    fun updatePosition(timeMs: Long) {
        playheadMs.set(timeMs)
    }

    fun close() {
        job?.cancel()
        scope.cancel()
        audioBuffer.close()
        videoBuffer.close()
    }
}