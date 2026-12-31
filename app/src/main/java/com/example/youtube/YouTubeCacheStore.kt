package com.example.youtube

import java.io.File
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory + on-disk cache for resolved YouTube manifests. Entries are keyed by video ID
 * and invalidated when their extracted stream links expire or on a forced refresh.
 */
class YouTubeCacheStore(
    private val dir: File?,
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    private val memory = ConcurrentHashMap<String, YouTubePlayback>()

    fun get(videoId: String): YouTubePlayback? {
        val now = nowMs()
        memory[videoId]?.let { cached ->
            if (cached.isExpired(now)) {
                memory.remove(videoId)
                deleteFiles(videoId)
                return null
            }
            return cached
        }
        val fromDisk = readFromDisk(videoId) ?: return null
        if (fromDisk.isExpired(now)) {
            deleteFiles(videoId)
            return null
        }
        memory[videoId] = fromDisk
        return fromDisk
    }

    fun put(playback: YouTubePlayback) {
        memory[playback.videoId] = playback
        writeToDisk(playback)
    }

    fun remove(videoId: String) {
        memory.remove(videoId)
        deleteFiles(videoId)
    }

    fun clearMemory() {
        memory.clear()
    }

    fun pruneExpired() {
        val now = nowMs()
        memory.entries.removeIf { it.value.isExpired(now) }
        val root = dir ?: return
        root.listFiles()?.filter { it.name.endsWith(".meta") }?.forEach { meta ->
            val id = meta.name.removeSuffix(".meta")
            val cached = readFromDisk(id)
            if (cached == null || cached.isExpired(now)) deleteFiles(id)
        }
    }

    fun metaFile(videoId: String): File? = dir?.let { File(it, "$videoId.meta") }
    fun mpdFile(videoId: String): File? = dir?.let { File(it, "$videoId.mpd") }
    fun subtitleFile(videoId: String): File? = dir?.let { File(it, "$videoId.vtt") }

    private fun writeToDisk(playback: YouTubePlayback) {
        val root = dir ?: return
        runCatching {
            root.mkdirs()
            val props = Properties()
            props.setProperty("videoId", playback.videoId)
            props.setProperty("title", playback.title)
            props.setProperty("durationMs", playback.durationMs.toString())
            props.setProperty("expiresAtMs", playback.expiresAtMs.toString())
            props.setProperty("userAgent", playback.userAgent)
            props.setProperty("height", playback.height.toString())
            playback.mpdPath?.let { props.setProperty("mpdPath", it) }
            playback.fallbackUrl?.let { props.setProperty("fallbackUrl", it) }
            playback.fallbackMime?.let { props.setProperty("fallbackMime", it) }
            playback.subtitlePath?.let { props.setProperty("subtitlePath", it) }
            playback.subtitleLanguage?.let { props.setProperty("subtitleLanguage", it) }
            playback.subtitleLabel?.let { props.setProperty("subtitleLabel", it) }
            val target = File(root, "${playback.videoId}.meta")
            target.outputStream().use { props.store(it, "Senkron YouTube cache") }
        }
    }

    private fun readFromDisk(videoId: String): YouTubePlayback? {
        val root = dir ?: return null
        val meta = File(root, "$videoId.meta")
        if (!meta.isFile) return null
        return runCatching {
            val props = Properties()
            meta.inputStream().use { props.load(it) }
            val expiresAt = props.getProperty("expiresAtMs")?.toLongOrNull() ?: return null
            YouTubePlayback(
                videoId = props.getProperty("videoId") ?: videoId,
                title = props.getProperty("title").orEmpty(),
                durationMs = props.getProperty("durationMs")?.toLongOrNull() ?: 0L,
                expiresAtMs = expiresAt,
                userAgent = props.getProperty("userAgent").orEmpty(),
                height = props.getProperty("height")?.toIntOrNull() ?: 0,
                mpdPath = props.getProperty("mpdPath")?.takeIf { File(it).isFile },
                fallbackUrl = props.getProperty("fallbackUrl"),
                fallbackMime = props.getProperty("fallbackMime"),
                subtitlePath = props.getProperty("subtitlePath")?.takeIf { File(it).isFile },
                subtitleLanguage = props.getProperty("subtitleLanguage"),
                subtitleLabel = props.getProperty("subtitleLabel")
            )
        }.getOrNull()
    }

    private fun deleteFiles(videoId: String) {
        val root = dir ?: return
        runCatching {
            File(root, "$videoId.meta").delete()
            File(root, "$videoId.mpd").delete()
            File(root, "$videoId.vtt").delete()
        }
    }
}
