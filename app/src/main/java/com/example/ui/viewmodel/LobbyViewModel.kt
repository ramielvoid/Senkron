package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ControlMode
import com.example.data.MediaUrlParser
import com.example.data.Room
import com.example.data.RoomVisibility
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
    private val initialPhotoUrl: String?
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

    val publicRooms: StateFlow<UiState<List<Room>>> = repository.observePublicRooms(currentUserId)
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

    init {
        viewModelScope.launch {
            repository.ensureUserProfile(initialDisplayName, initialPhotoUrl)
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
        visibility: RoomVisibility,
        controlMode: ControlMode,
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
                visibility = visibility,
                controlMode = controlMode,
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

    fun joinRoomByCode(rawCode: String) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.joinRoomByCode(
                rawCode = rawCode,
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

    fun openOrJoinRoom(room: Room) {
        if (currentUserId in room.memberUids) {
            _events.tryEmit(LobbyEvent.OpenRoom(room.id))
            return
        }
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.joinPublicRoom(
                roomId = room.id,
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

    fun updateDisplayName(newName: String) {
        val cleaned = newName.trim()
        if (cleaned.length < 2) {
            _events.tryEmit(LobbyEvent.ShowMessage("Görünen ad en az 2 karakter olmalıdır.", isError = true))
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.updateDisplayName(cleaned)
            _isBusy.value = false
            result.onSuccess {
                _events.tryEmit(LobbyEvent.ShowMessage("Profil adınız güncellendi."))
            }.onFailure { err ->
                _events.tryEmit(LobbyEvent.ShowMessage(friendlyFirestoreMessage(err), isError = true))
            }
        }
    }
}
