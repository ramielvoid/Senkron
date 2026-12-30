package com.example.ui.viewmodel

import android.content.SharedPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.Friendship
import com.example.data.MediaUrlParser
import com.example.data.Room
import com.example.data.RoomInvite
import com.example.data.SenkronRepository
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.data.friendlyFirestoreMessage
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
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

sealed interface LobbyEvent {
    data class OpenRoom(val roomId: String) : LobbyEvent
    data class ShowMessage(val message: String, val isError: Boolean = false) : LobbyEvent
}

class LobbyViewModel(
    private val repository: SenkronRepository,
    val currentUserId: String,
    private val initialDisplayName: String,
    private val initialPhotoUrl: String?,
    private val testBotPrefs: SharedPreferences? = null
) : ViewModel() {

    private val _events = MutableSharedFlow<LobbyEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<LobbyEvent> = _events.asSharedFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    val userProfile: StateFlow<UiState<UserProfile?>> = repository.observeUserProfile(currentUserId)
        .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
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

    val myRooms: StateFlow<UiState<List<Room>>> = repository.observeMyRooms(currentUserId)
        .map<List<Room>, UiState<List<Room>>> { UiState.Success(it) }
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

    val friendships: StateFlow<UiState<List<Friendship>>> = repository.observeFriendships(currentUserId)
        .map<List<Friendship>, UiState<List<Friendship>>> { UiState.Success(it) }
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

    val roomInvites: StateFlow<UiState<List<RoomInvite>>> = repository.observeIncomingRoomInvites(currentUserId)
        .map<List<RoomInvite>, UiState<List<RoomInvite>>> { UiState.Success(it) }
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

    init {
        viewModelScope.launch {
            val profileResult = repository.ensureUserProfile(initialDisplayName, initialPhotoUrl)
            val botRemoved = testBotPrefs?.getBoolean("bot_removed_$currentUserId", false) == true
            if (!botRemoved) {
                val resolvedName = profileResult.getOrNull()?.displayName ?: initialDisplayName
                val resolvedPhoto = profileResult.getOrNull()?.photoUrl ?: initialPhotoUrl
                repository.ensureTestBotFriend(resolvedName, resolvedPhoto).onFailure { err ->
                    _events.tryEmit(LobbyEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
                }
            }
        }
    }

    fun currentDisplayName(): String {
        val loaded = (userProfile.value as? UiState.Success)?.data?.displayName
        return loaded?.takeIf { it.isNotBlank() } ?: initialDisplayName.ifBlank { "İzleyici" }
    }

    fun currentPhotoUrl(): String? {
        val loaded = (userProfile.value as? UiState.Success)?.data?.photoUrl
        return loaded ?: initialPhotoUrl
    }

    fun createRoom(
        title: String,
        description: String,
        initialVideoUrl: String
    ) {
        if (_isBusy.value) return
        val trimmedTitle = title.trim()
        if (trimmedTitle.length < 2) {
            _events.tryEmit(LobbyEvent.ShowMessage("Oda adı en az 2 karakter olmalıdır.", isError = true))
            return
        }

        val parsedMedia = if (initialVideoUrl.isNotBlank()) {
            val result = MediaUrlParser.parse(initialVideoUrl)
            if (result.isFailure) {
                _events.tryEmit(
                    LobbyEvent.ShowMessage(
                        result.exceptionOrNull()?.message ?: "Geçersiz video bağlantısı.",
                        isError = true
                    )
                )
                return
            }
            result.getOrNull()
        } else {
            null
        }

        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.createRoom(
                title = trimmedTitle,
                description = description.trim().takeIf { it.isNotBlank() },
                hostName = currentDisplayName(),
                hostPhotoUrl = currentPhotoUrl(),
                initialMedia = parsedMedia
            )
            _isBusy.value = false
            result.onSuccess { roomId ->
                _events.tryEmit(LobbyEvent.OpenRoom(roomId))
            }.onFailure { err ->
                _events.tryEmit(LobbyEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun joinRoomByCodeOrLink(rawInput: String) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.joinRoomByCode(
                rawCodeOrLink = rawInput,
                displayName = currentDisplayName(),
                photoUrl = currentPhotoUrl()
            )
            _isBusy.value = false
            result.onSuccess { roomId ->
                _events.tryEmit(LobbyEvent.OpenRoom(roomId))
            }.onFailure { err ->
                _events.tryEmit(LobbyEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun openRoom(room: Room) {
        _events.tryEmit(LobbyEvent.OpenRoom(room.id))
    }

    fun updateDisplayName(newName: String) {
        val cleaned = newName.trim()
        if (cleaned.length < 2) {
            _events.tryEmit(LobbyEvent.ShowMessage("Görünen ad en az 2 karakter olmalıdır.", isError = true))
            return
        }
        val currentCode = (userProfile.value as? UiState.Success)?.data?.friendCode
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.updateDisplayName(cleaned, currentCode)
            _isBusy.value = false
            result.onSuccess {
                _events.tryEmit(LobbyEvent.ShowMessage("Profil adınız güncellendi."))
            }.onFailure { err ->
                _events.tryEmit(LobbyEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun sendFriendRequest(rawCode: String) {
        if (_isBusy.value) return
        val normalized = rawCode.trim().uppercase().filter { it.isLetterOrDigit() }
        val isBotCode = normalized == SenkronRepository.TEST_BOT_FRIEND_CODE
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.sendFriendRequestByCode(
                rawCode = rawCode,
                myDisplayName = currentDisplayName(),
                myPhotoUrl = currentPhotoUrl()
            )
            _isBusy.value = false
            result.onSuccess { targetName ->
                if (isBotCode) {
                    testBotPrefs?.edit()?.putBoolean("bot_removed_$currentUserId", false)?.apply()
                    _events.tryEmit(LobbyEvent.ShowMessage("$targetName arkadaş listene eklendi!"))
                } else {
                    _events.tryEmit(LobbyEvent.ShowMessage("$targetName kullanıcısına arkadaşlık isteği gönderildi."))
                }
            }.onFailure { err ->
                _events.tryEmit(LobbyEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun acceptFriendRequest(friendship: Friendship) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.acceptFriendRequest(friendship.id)
            _isBusy.value = false
            result.onSuccess {
                _events.tryEmit(LobbyEvent.ShowMessage("${friendship.requesterName} arkadaş listene eklendi!"))
            }.onFailure { err ->
                _events.tryEmit(LobbyEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun removeFriendship(friendship: Friendship) {
        if (_isBusy.value) return
        val otherUid = friendship.otherUid(currentUserId)
        if (SenkronRepository.isTestBotUid(currentUserId, otherUid)) {
            testBotPrefs?.edit()?.putBoolean("bot_removed_$currentUserId", true)?.apply()
        }
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.removeFriendship(friendship.id)
            _isBusy.value = false
            result.onFailure { err ->
                _events.tryEmit(LobbyEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun acceptRoomInvite(invite: RoomInvite) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            val joinResult = repository.joinRoomByCode(
                rawCodeOrLink = invite.roomCode,
                displayName = currentDisplayName(),
                photoUrl = currentPhotoUrl()
            )
            repository.dismissRoomInvite(invite.id)
            _isBusy.value = false
            joinResult.onSuccess { roomId ->
                _events.tryEmit(LobbyEvent.OpenRoom(roomId))
            }.onFailure { err ->
                _events.tryEmit(LobbyEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }

    fun dismissRoomInvite(invite: RoomInvite) {
        viewModelScope.launch {
            repository.dismissRoomInvite(invite.id)
        }
    }

    fun deleteOrLeaveRooms(rooms: List<Room>) {
        if (_isBusy.value || rooms.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            var removedCount = 0
            var firstError: Throwable? = null
            rooms.forEach { room ->
                val res = if (room.isHost(currentUserId)) {
                    repository.deleteRoom(room.id, room.roomCode)
                } else {
                    repository.leaveRoom(room.id)
                }
                if (res.isSuccess) {
                    removedCount++
                } else if (firstError == null) {
                    firstError = res.exceptionOrNull()
                }
            }
            _isBusy.value = false
            if (firstError != null) {
                _events.tryEmit(LobbyEvent.ShowMessage(friendlyFirestoreMessage(firstError!!), isError = true))
            } else if (removedCount > 0) {
                val msg = if (removedCount == 1) "Oda silindi." else "$removedCount oda silindi."
                _events.tryEmit(LobbyEvent.ShowMessage(msg))
            }
        }
    }
}
