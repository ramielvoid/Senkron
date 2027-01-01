package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ChatMessage
import com.example.data.Friendship
import com.example.data.FriendshipStatus
import com.example.data.MediaUrlParser
import com.example.data.MessageKind
import com.example.data.ParsedMedia
import com.example.data.QueueItem
import com.example.data.Room
import com.example.data.RoomMember
import com.example.data.SenkronRepository
import com.example.data.UiState
import com.example.data.VideoSourceType
import com.example.nuvio.NuvioLanguageFilter
import com.example.nuvio.NuvioLanguageTier
import com.example.nuvio.NuvioScraper
import com.example.nuvio.NuvioStream
import com.example.ui.screens.FilmSourceCache
import com.example.data.friendlyFirestoreMessage
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface RoomEvent {
    data object CloseRoom : RoomEvent
    data class ShowMessage(val message: String, val isError: Boolean = false) : RoomEvent
    data class FloatingReaction(val emoji: String, val id: Long) : RoomEvent
    data class NewChatMessage(val message: ChatMessage, val eventId: Long) : RoomEvent
    data object EnterFullscreen : RoomEvent
}

class RoomViewModel(
    private val repository: SenkronRepository,
    val roomId: String,
    val currentUserId: String,
    private val userDisplayName: String,
    private val userPhotoUrl: String?
) : ViewModel() {

    private val _events = MutableSharedFlow<RoomEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<RoomEvent> = _events.asSharedFlow()

    private val _localPositionMs = MutableStateFlow(0L)
    val localPositionMs: StateFlow<Long> = _localPositionMs.asStateFlow()

    private val _localDurationMs = MutableStateFlow(0L)
    val localDurationMs: StateFlow<Long> = _localDurationMs.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private var hasLoadedMessagesOnce = false
    private var lastReactionIdSeen: String? = null
    private var lastChatIdSeen: String? = null
    private var wasMemberInRoom = false
    private var kickedTriggered = false

    data class FilmSourceOption(
        val url: String,
        val languageLabel: String,
        val scraperName: String,
        val quality: Int = 0
    )

    private val _filmSources = MutableStateFlow<List<FilmSourceOption>>(emptyList())
    val filmSources: StateFlow<List<FilmSourceOption>> = _filmSources.asStateFlow()

    private val _currentFilmSourceUrl = MutableStateFlow("")
    val currentFilmSourceUrl: StateFlow<String> = _currentFilmSourceUrl.asStateFlow()

    private val _filmBaseTitle = MutableStateFlow("")
    val filmBaseTitle: StateFlow<String> = _filmBaseTitle.asStateFlow()

    private val _sourceStatusMessage = MutableStateFlow<String?>(null)
    val sourceStatusMessage: StateFlow<String?> = _sourceStatusMessage.asStateFlow()

    val roomState: StateFlow<UiState<Room?>> = repository.observeRoom(currentUserId, roomId)
        .map<Room?, UiState<Room?>> { room ->
            if (room != null) {
                if (currentUserId in room.memberUids) {
                    wasMemberInRoom = true
                } else if (wasMemberInRoom && !kickedTriggered) {
                    kickedTriggered = true
                    _events.tryEmit(RoomEvent.ShowMessage("Odadan çıkarıldın.", isError = true))
                    _events.tryEmit(RoomEvent.CloseRoom)
                }
            }
            UiState.Success(room)
        }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(UiState.Error(friendlyFirestoreMessage(firestoreError ?: error)))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val messagesState: StateFlow<UiState<List<ChatMessage>>> = repository.observeMessages(currentUserId, roomId)
        .map<List<ChatMessage>, UiState<List<ChatMessage>>> { list ->
            val latestReaction = list.lastOrNull { it.kindEnum == MessageKind.REACTION }
            val latestChat = list.lastOrNull { it.kindEnum == MessageKind.CHAT }

            if (!hasLoadedMessagesOnce) {
                hasLoadedMessagesOnce = true
                lastReactionIdSeen = latestReaction?.id
                lastChatIdSeen = latestChat?.id
            } else {
                if (latestReaction != null && latestReaction.id != lastReactionIdSeen) {
                    lastReactionIdSeen = latestReaction.id
                    _events.tryEmit(
                        RoomEvent.FloatingReaction(
                            emoji = latestReaction.text,
                            id = System.nanoTime()
                        )
                    )
                }
                if (latestChat != null && latestChat.id != lastChatIdSeen) {
                    lastChatIdSeen = latestChat.id
                    _events.tryEmit(
                        RoomEvent.NewChatMessage(
                            message = latestChat,
                            eventId = System.nanoTime()
                        )
                    )
                }
            }
            UiState.Success(list)
        }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(UiState.Error(friendlyFirestoreMessage(firestoreError ?: error)))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val queueState: StateFlow<UiState<List<QueueItem>>> = repository.observeQueue(currentUserId, roomId)
        .map<List<QueueItem>, UiState<List<QueueItem>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(UiState.Error(friendlyFirestoreMessage(firestoreError ?: error)))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val membersState: StateFlow<UiState<List<RoomMember>>> = repository.observeMembers(currentUserId, roomId)
        .map<List<RoomMember>, UiState<List<RoomMember>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(UiState.Error(friendlyFirestoreMessage(firestoreError ?: error)))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val acceptedFriends: StateFlow<List<Friendship>> = repository.observeFriendships(currentUserId)
        .map { list -> list.filter { it.statusEnum == FriendshipStatus.ACCEPTED } }
        .catch { emit(emptyList()) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    private fun currentRoom(): Room? = (roomState.value as? UiState.Success)?.data

    fun updateLocalProgress(positionMs: Long, durationMs: Long) {
        _localPositionMs.value = positionMs.coerceAtLeast(0L)
        if (durationMs > 0L) {
            _localDurationMs.value = durationMs
        }
    }

    fun togglePlayPause(positionMs: Long = _localPositionMs.value) {
        val room = currentRoom() ?: return
        if (!room.canControl(currentUserId)) {
            _events.tryEmit(RoomEvent.ShowMessage("Oynatma kontrolü kurucu ve moderatörlere açık.", isError = true))
            return
        }
        if (room.mediaUrl.isBlank()) {
            _events.tryEmit(RoomEvent.ShowMessage("Önce bir video bağlantısı ekleyin.", isError = true))
            return
        }
        val targetPlaying = !room.playing
        viewModelScope.launch {
            val result = repository.updatePlaybackState(
                roomId = room.id,
                playing = targetPlaying,
                positionMs = positionMs,
                durationMs = _localDurationMs.value.takeIf { it > 0L },
                playbackRate = room.playbackRate,
                currentSyncNonce = room.syncNonce,
                actorName = userDisplayName
            )
            result.onFailure { err ->
                _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun pausePlaybackForPip() {
        val room = currentRoom() ?: return
        if (!room.playing) return
        if (!room.canControl(currentUserId)) return
        viewModelScope.launch {
            repository.updatePlaybackState(
                roomId = room.id,
                playing = false,
                positionMs = _localPositionMs.value,
                durationMs = _localDurationMs.value.takeIf { it > 0L },
                playbackRate = room.playbackRate,
                currentSyncNonce = room.syncNonce,
                actorName = userDisplayName
            )
        }
    }

    fun seekTo(positionMs: Long) {
        val room = currentRoom() ?: return
        if (!room.canControl(currentUserId)) {
            _events.tryEmit(RoomEvent.ShowMessage("Oynatma kontrolü kurucu ve moderatörlere açık.", isError = true))
            return
        }
        val clamped = if (_localDurationMs.value > 0L) {
            positionMs.coerceIn(0L, _localDurationMs.value)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        _localPositionMs.value = clamped
        viewModelScope.launch {
            val result = repository.updatePlaybackState(
                roomId = room.id,
                playing = room.playing,
                positionMs = clamped,
                durationMs = _localDurationMs.value.takeIf { it > 0L },
                playbackRate = room.playbackRate,
                currentSyncNonce = room.syncNonce,
                actorName = userDisplayName
            )
            result.onFailure { err ->
                _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun changePlaybackRate(rate: Double) {
        val room = currentRoom() ?: return
        if (!room.canControl(currentUserId)) {
            _events.tryEmit(RoomEvent.ShowMessage("Oynatma kontrolü kurucu ve moderatörlere açık.", isError = true))
            return
        }
        viewModelScope.launch {
            val result = repository.updatePlaybackState(
                roomId = room.id,
                playing = room.playing,
                positionMs = _localPositionMs.value,
                durationMs = _localDurationMs.value.takeIf { it > 0L },
                playbackRate = rate,
                currentSyncNonce = room.syncNonce,
                actorName = userDisplayName
            )
            result.onFailure { err ->
                _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun playMedia(media: ParsedMedia, autoFullscreen: Boolean = false) {
        val room = currentRoom() ?: return
        if (!room.canControl(currentUserId)) {
            _events.tryEmit(RoomEvent.ShowMessage("Video değiştirme yetkisi kurucu ve moderatörlerde.", isError = true))
            return
        }
        setParsedMedia(room, media, autoFullscreen)
    }

    fun setMediaAndPlay(rawUrl: String, customTitle: String, backdropUrl: String? = null, posterUrl: String? = null, autoFullscreen: Boolean = false) {
        val parsed = MediaUrlParser.parse(rawUrl, customTitle).getOrElse { err ->
            _events.tryEmit(RoomEvent.ShowMessage(err.message ?: "Geçersiz bağlantı.", isError = true))
            return
        }.copy(backdropUrl = backdropUrl, posterUrl = posterUrl)
        playMedia(parsed, autoFullscreen)
    }

    fun playYouTubeVideo(videoId: String, title: String, autoFullscreen: Boolean = false) {
        if (!MediaUrlParser.isSafeYouTubeId(videoId)) {
            _events.tryEmit(RoomEvent.ShowMessage("Geçersiz YouTube videosu.", isError = true))
            return
        }
        val cleanTitle = title.trim().ifBlank { "YouTube videosu" }.take(160)
        // Use the same parse path as Link Ekle so a YouTube URL is handled like a pasted link.
        setMediaAndPlay("https://www.youtube.com/watch?v=$videoId", cleanTitle, autoFullscreen = autoFullscreen)
    }

    fun playFromQueue(item: QueueItem) {
        val room = currentRoom() ?: return
        if (!room.canControl(currentUserId)) {
            _events.tryEmit(RoomEvent.ShowMessage("Video değiştirme yetkisi kurucu ve moderatörlerde.", isError = true))
            return
        }
        val parsed = ParsedMedia(
            sourceType = item.sourceTypeEnum,
            canonicalUrl = item.url,
            title = item.title,
            youtubeId = item.youtubeId,
            headers = item.mediaHeaders,
            isLive = item.isLive,
            backdropUrl = item.backdropUrl,
            posterUrl = item.posterUrl
        )
        setParsedMedia(room, parsed)
        viewModelScope.launch {
            repository.removeQueueItem(room.id, item.id)
        }
    }

    private fun setParsedMedia(room: Room, parsed: ParsedMedia, autoFullscreen: Boolean = false) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.changeMedia(room, parsed, userDisplayName, autoPlay = true)
            _isBusy.value = false
            result.onSuccess {
                _localPositionMs.value = 0L
                _localDurationMs.value = 0L
                _events.tryEmit(RoomEvent.ShowMessage("Oynatılıyor: ${parsed.title}"))
                if (autoFullscreen) _events.tryEmit(RoomEvent.EnterFullscreen)
            }.onFailure { err ->
                _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun playLiveChannel(url: String, title: String, headers: Map<String, String>, autoFullscreen: Boolean = false) {
        val room = currentRoom() ?: return
        if (!room.canControl(currentUserId)) {
            _events.tryEmit(RoomEvent.ShowMessage("Video değiştirme yetkisi kurucu ve moderatörlere açık.", isError = true))
            return
        }
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) {
            _events.tryEmit(RoomEvent.ShowMessage("Geçersiz canlı yayın adresi.", isError = true))
            return
        }
        val cleanHeaders = headers.filter { it.key.isNotBlank() && it.value.isNotBlank() }
        val parsed = ParsedMedia(
            sourceType = VideoSourceType.DIRECT,
            canonicalUrl = cleanUrl,
            title = title.trim().ifBlank { "Canlı TV" }.take(160),
            headers = cleanHeaders,
            isLive = true
        )
        setParsedMedia(room, parsed, autoFullscreen)
    }

    fun queueLiveChannel(url: String, title: String, headers: Map<String, String>) {
        val room = currentRoom() ?: return
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) {
            _events.tryEmit(RoomEvent.ShowMessage("Geçersiz canlı yayın adresi.", isError = true))
            return
        }
        val cleanHeaders = headers.filter { it.key.isNotBlank() && it.value.isNotBlank() }
        val parsed = ParsedMedia(
            sourceType = VideoSourceType.DIRECT,
            canonicalUrl = cleanUrl,
            title = title.trim().ifBlank { "Canlı TV" }.take(160),
            headers = cleanHeaders,
            isLive = true
        )
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.addToQueue(room, userDisplayName, parsed)
            _isBusy.value = false
            result.onSuccess {
                _events.tryEmit(RoomEvent.ShowMessage("Sıraya eklendi: ${parsed.title}"))
            }.onFailure { err ->
                _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun setFilmSources(entries: List<Pair<NuvioScraper, NuvioStream>>, currentUrl: String, baseTitle: String) {
        val sorted = entries.mapNotNull { (scraper, stream) ->
            val tier = NuvioLanguageFilter.classify(stream) ?: return@mapNotNull null
            val label = when (tier) {
                NuvioLanguageTier.TURKCE_ALTYAZI -> "Alt Yazılı"
                else -> tier.label
            }
            FilmSourceOption(
                url = stream.url,
                languageLabel = label,
                scraperName = scraper.name,
                quality = NuvioLanguageFilter.qualityScore(stream)
            )
        }.sortedWith(
            compareBy<FilmSourceOption>(
                { labelOrdinal(it.languageLabel) },
                { -it.quality }
            )
        )
        _filmSources.value = sorted
        _currentFilmSourceUrl.value = currentUrl
        _filmBaseTitle.value = baseTitle.ifBlank { _filmBaseTitle.value }
        _sourceStatusMessage.value = null
    }

    private fun labelOrdinal(label: String): Int = when (label) {
        "Türkçe Dublaj" -> 0
        "Çift Ses" -> 1
        "Alt Yazılı" -> 2
        else -> 3
    }

    private fun qualityFromUrl(url: String): Int = 0

    fun selectFilmSource(option: FilmSourceOption) {
        val room = currentRoom() ?: return
        if (!room.canControl(currentUserId)) {
            _events.tryEmit(RoomEvent.ShowMessage("Kaynak değiştirme yetkisi kurucu ve moderatörlere açık.", isError = true))
            return
        }
        val base = _filmBaseTitle.value.ifBlank { room.mediaTitle.substringBefore(" - ").trim() }
        val title = if (base.isNotBlank()) "$base - ${option.languageLabel}" else room.mediaTitle
        _sourceStatusMessage.value = null
        _currentFilmSourceUrl.value = option.url
        val parsed = com.example.data.ParsedMedia(
            sourceType = com.example.data.VideoSourceType.DIRECT,
            canonicalUrl = option.url,
            title = title,
            backdropUrl = room.backdropUrl,
            posterUrl = room.posterUrl
        )
        playMedia(parsed)
    }


    fun tryNextFilmSource() {
        val sources = _filmSources.value
        if (sources.isEmpty()) return
        val currentUrl = _currentFilmSourceUrl.value
        val currentIndex = sources.indexOfFirst { it.url == currentUrl }
        val nextIndex = if (currentIndex < 0) 0 else currentIndex + 1
        if (nextIndex >= sources.size) {
            _sourceStatusMessage.value = null
            _events.tryEmit(RoomEvent.ShowMessage("Bu içerik için açık kaynak bulunamadı.", isError = true))
            return
        }
        val next = sources[nextIndex]
        _sourceStatusMessage.value = "farklı bir kaynak deneniyor..."
        _currentFilmSourceUrl.value = next.url
        val room = currentRoom() ?: return
        val base = _filmBaseTitle.value.ifBlank { room.mediaTitle.substringBefore(" - ").trim() }
        val title = if (base.isNotBlank()) "$base - ${next.languageLabel}" else room.mediaTitle
        val parsed = com.example.data.ParsedMedia(
            sourceType = com.example.data.VideoSourceType.DIRECT,
            canonicalUrl = next.url,
            title = title,
            backdropUrl = room.backdropUrl,
            posterUrl = room.posterUrl
        )
        playMedia(parsed)
    }

    fun clearSourceStatus() {
        _sourceStatusMessage.value = null
    }

    fun addVideoToQueue(rawUrl: String, customTitle: String, backdropUrl: String? = null, posterUrl: String? = null) {
        val room = currentRoom() ?: return
        val parsed = MediaUrlParser.parse(rawUrl, customTitle).getOrElse { err ->
            _events.tryEmit(RoomEvent.ShowMessage(err.message ?: "Geçersiz bağlantı.", isError = true))
            return
        }.copy(backdropUrl = backdropUrl, posterUrl = posterUrl)
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.addToQueue(room, userDisplayName, parsed)
            _isBusy.value = false
            result.onSuccess {
                _events.tryEmit(RoomEvent.ShowMessage("Sıraya eklendi: ${parsed.title}"))
            }.onFailure { err ->
                _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun removeFromQueue(item: QueueItem) {
        val room = currentRoom() ?: return
        viewModelScope.launch {
            val result = repository.removeQueueItem(room.id, item.id)
            result.onFailure { err ->
                _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun sendChatMessage(text: String) {
        val room = currentRoom() ?: return
        if (room.isUserMuted(currentUserId)) {
            _events.tryEmit(RoomEvent.ShowMessage("Bu odada susturulduğun için mesaj gönderemezsin.", isError = true))
            return
        }
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            val result = repository.sendMessage(
                room = room,
                senderName = userDisplayName,
                senderPhotoUrl = userPhotoUrl,
                text = cleaned,
                kind = MessageKind.CHAT,
                videoTimeMs = _localPositionMs.value.takeIf { room.mediaUrl.isNotBlank() }
            )
            result.onFailure { err ->
                _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }.onSuccess {
                val botUid = SenkronRepository.testBotUidFor(currentUserId)
                val botPing = cleaned.equals("bot", ignoreCase = true) ||
                    cleaned.startsWith("bot ", ignoreCase = true) ||
                    cleaned.startsWith("@bot", ignoreCase = true)
                val latestRoom = currentRoom() ?: room
                if (botPing && botUid in latestRoom.memberUids && !latestRoom.isUserMuted(botUid)) {
                    delay(500L)
                    repository.sendTestBotMessage(latestRoom, "Buradayım! Mesajım sohbete ulaştı.")
                }
            }
        }
    }

    fun sendReaction(emoji: String) {
        val room = currentRoom() ?: return
        if (room.isUserMuted(currentUserId)) {
            _events.tryEmit(RoomEvent.ShowMessage("Susturulduğun için tepki gönderemezsin.", isError = true))
            return
        }
        _events.tryEmit(RoomEvent.FloatingReaction(emoji, System.nanoTime()))
        viewModelScope.launch {
            repository.sendMessage(
                room = room,
                senderName = userDisplayName,
                senderPhotoUrl = userPhotoUrl,
                text = emoji,
                kind = MessageKind.REACTION,
                videoTimeMs = _localPositionMs.value.takeIf { room.mediaUrl.isNotBlank() }
            )
        }
    }

    fun updateSettings(title: String, description: String) {
        val room = currentRoom() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.updateRoomSettings(room.id, title, description)
            _isBusy.value = false
            result.onSuccess {
                _events.tryEmit(RoomEvent.ShowMessage("Oda ayarları kaydedildi."))
            }.onFailure { err ->
                _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun toggleModerator(member: RoomMember) {
        val room = currentRoom() ?: return
        if (!room.isHost(currentUserId) || member.userId == room.hostId) return
        val currentlyMod = room.isModerator(member.userId)
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.setMemberModerator(
                room = room,
                targetUid = member.userId,
                targetName = member.displayName,
                makeModerator = !currentlyMod
            )
            _isBusy.value = false
            result.onSuccess {
                val msg = if (!currentlyMod) {
                    "${member.displayName} moderatör yapıldı."
                } else {
                    "${member.displayName} moderatörlükten alındı."
                }
                _events.tryEmit(RoomEvent.ShowMessage(msg))
            }.onFailure { err ->
                _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun toggleMuteMember(member: RoomMember) {
        val room = currentRoom() ?: return
        if (!room.canModerateTarget(currentUserId, member.userId)) return
        val currentlyMuted = room.isUserMuted(member.userId)
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.setMemberMuted(
                room = room,
                targetUid = member.userId,
                targetName = member.displayName,
                muted = !currentlyMuted
            )
            _isBusy.value = false
            result.onSuccess {
                val msg = if (!currentlyMuted) {
                    "${member.displayName} susturuldu."
                } else {
                    "${member.displayName} susturması kaldırıldı."
                }
                _events.tryEmit(RoomEvent.ShowMessage(msg))
            }.onFailure { err ->
                _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun kickMember(member: RoomMember) {
        val room = currentRoom() ?: return
        if (!room.canModerateTarget(currentUserId, member.userId)) return
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.kickMember(
                room = room,
                targetUid = member.userId,
                targetName = member.displayName
            )
            _isBusy.value = false
            result.onSuccess {
                _events.tryEmit(RoomEvent.ShowMessage("${member.displayName} odadan çıkarıldı."))
            }.onFailure { err ->
                _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun deleteMessage(message: ChatMessage) {
        val room = currentRoom() ?: return
        val canDelete = message.senderId == currentUserId ||
            room.isHost(currentUserId) ||
            (room.isModerator(currentUserId) && !room.isHost(message.senderId) && !room.isModerator(message.senderId))
        if (!canDelete || message.kindEnum == MessageKind.SYSTEM) return

        viewModelScope.launch {
            val result = repository.deleteChatMessage(room.id, message.id)
            result.onFailure { err ->
                _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun leaveRoom() {
        val room = currentRoom() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.leaveRoom(room.id)
            _isBusy.value = false
            result.onSuccess {
                _events.tryEmit(RoomEvent.CloseRoom)
            }.onFailure { err ->
                _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun deleteRoom() {
        val room = currentRoom() ?: return
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.deleteRoom(room.id, room.roomCode)
            _isBusy.value = false
            result.onSuccess {
                _events.tryEmit(RoomEvent.CloseRoom)
            }.onFailure { err ->
                _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun inviteFriendToRoom(friendship: Friendship) {
        val room = currentRoom() ?: return
        val friendUid = friendship.otherUid(currentUserId)
        val friendName = friendship.otherName(currentUserId)
        if (SenkronRepository.isTestBotUid(currentUserId, friendUid)) {
            if (friendUid in room.memberUids) {
                _events.tryEmit(RoomEvent.ShowMessage("$friendName zaten odada."))
                return
            }
            viewModelScope.launch {
                _events.tryEmit(RoomEvent.ShowMessage("$friendName davet edildi, daveti otomatik kabul ediyor..."))
                delay(800L)
                val result = repository.acceptRoomInviteAsTestBot(room)
                result.onSuccess {
                    _events.tryEmit(RoomEvent.ShowMessage("$friendName daveti kabul etti ve odaya katıldı!"))
                }.onFailure { err ->
                    _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
                }
            }
            return
        }
        viewModelScope.launch {
            val result = repository.sendRoomInvite(
                room = room,
                recipientId = friendUid,
                senderName = userDisplayName,
                senderPhotoUrl = userPhotoUrl
            )
            result.onSuccess {
                _events.tryEmit(RoomEvent.ShowMessage("$friendName odaya davet edildi!"))
            }.onFailure { err ->
                _events.tryEmit(RoomEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }
}
