package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class RoomVisibility(val labelTr: String) {
    PRIVATE("Özel Oda");

    companion object {
        fun fromRaw(raw: String?): RoomVisibility = PRIVATE
    }
}

enum class VideoSourceType(val labelTr: String) {
    YOUTUBE("YouTube"),
    DIRECT("Direkt Video");

    companion object {
        fun fromRaw(raw: String?): VideoSourceType =
            entries.firstOrNull { it.name == raw } ?: DIRECT
    }
}

enum class MessageKind {
    CHAT,
    SYSTEM,
    REACTION;

    companion object {
        fun fromRaw(raw: String?): MessageKind =
            entries.firstOrNull { it.name == raw } ?: CHAT
    }
}

enum class MemberRole(val labelTr: String) {
    HOST("Kurucu"),
    MODERATOR("Moderatör"),
    MEMBER("İzleyici");

    companion object {
        fun fromRaw(raw: String?): MemberRole =
            entries.firstOrNull { it.name == raw } ?: MEMBER
    }
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val photoUrl: String? = null,
    val friendCode: String? = null,
    val roomsJoinedCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Room(
    @DocumentId val id: String = "",
    val hostId: String = "",
    val hostName: String = "",
    val hostPhotoUrl: String? = null,
    val title: String = "",
    val description: String? = null,
    val roomCode: String = "",
    val visibility: String = RoomVisibility.PRIVATE.name,
    val sourceType: String = VideoSourceType.YOUTUBE.name,
    val mediaUrl: String = "",
    val mediaTitle: String = "",
    val mediaHeaders: Map<String, String> = emptyMap(),
    val isLive: Boolean = false,
    val youtubeId: String? = null,
    val backdropUrl: String? = null,
    val posterUrl: String? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackRate: Double = 1.0,
    val syncNonce: Long = 0L,
    val updatedByUid: String = "",
    val updatedByName: String = "",
    val memberUids: List<String> = emptyList(),
    val memberCount: Long = 1L,
    val moderatorIds: List<String> = emptyList(),
    val mutedUserIds: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val visibilityEnum: RoomVisibility get() = RoomVisibility.fromRaw(visibility)
    val sourceTypeEnum: VideoSourceType get() = VideoSourceType.fromRaw(sourceType)

    fun isHost(userId: String): Boolean = userId.isNotBlank() && userId == hostId

    fun isModerator(userId: String): Boolean = userId.isNotBlank() && userId in moderatorIds

    fun canControl(userId: String): Boolean = isHost(userId) || isModerator(userId)

    fun canModerate(userId: String): Boolean = isHost(userId) || isModerator(userId)

    fun isUserMuted(userId: String): Boolean =
        userId.isNotBlank() && !isHost(userId) && userId in mutedUserIds

    fun roleOf(userId: String): MemberRole = when {
        isHost(userId) -> MemberRole.HOST
        isModerator(userId) -> MemberRole.MODERATOR
        else -> MemberRole.MEMBER
    }

    /**
     * Host can moderate any non-host member.
     * Moderators can only moderate regular MEMBERs (never the host or fellow moderators).
     */
    fun canModerateTarget(actorUid: String, targetUid: String): Boolean {
        if (actorUid.isBlank() || targetUid.isBlank() || actorUid == targetUid) return false
        if (isHost(targetUid)) return false
        if (isHost(actorUid)) return true
        return isModerator(actorUid) && !isModerator(targetUid)
    }

    /**
     * Estimates the live synchronized playback position in milliseconds based on
     * when the server timestamp was recorded while playing.
     */
    fun estimatedPositionMs(nowMillis: Long = System.currentTimeMillis()): Long {
        if (!playing) return positionMs.coerceAtLeast(0L)
        val referenceMillis = updatedAt?.toDate()?.time ?: return positionMs.coerceAtLeast(0L)
        val elapsedMs = (nowMillis - referenceMillis).coerceIn(0L, 6 * 60 * 60 * 1000L)
        val estimated = positionMs + (elapsedMs * playbackRate).toLong()
        return if (durationMs > 0L) estimated.coerceIn(0L, durationMs) else estimated.coerceAtLeast(0L)
    }
}

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val roomId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val senderPhotoUrl: String? = null,
    val text: String = "",
    val kind: String = MessageKind.CHAT.name,
    val videoTimeMs: Long? = null,
    val visibility: String = RoomVisibility.PRIVATE.name,
    val memberUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    val kindEnum: MessageKind get() = MessageKind.fromRaw(kind)
}

@Keep
@IgnoreExtraProperties
data class QueueItem(
    @DocumentId val id: String = "",
    val roomId: String = "",
    val addedByUid: String = "",
    val addedByName: String = "",
    val title: String = "",
    val url: String = "",
    val sourceType: String = VideoSourceType.YOUTUBE.name,
    val mediaHeaders: Map<String, String> = emptyMap(),
    val isLive: Boolean = false,
    val youtubeId: String? = null,
    val backdropUrl: String? = null,
    val posterUrl: String? = null,
    val visibility: String = RoomVisibility.PRIVATE.name,
    val memberUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    val sourceTypeEnum: VideoSourceType get() = VideoSourceType.fromRaw(sourceType)
}

@Keep
@IgnoreExtraProperties
data class RoomMember(
    @DocumentId val id: String = "",
    val roomId: String = "",
    val userId: String = "",
    val displayName: String = "",
    val photoUrl: String? = null,
    val role: String = MemberRole.MEMBER.name,
    val visibility: String = RoomVisibility.PRIVATE.name,
    val memberUids: List<String> = emptyList(),
    @ServerTimestamp val joinedAt: Timestamp? = null,
    @ServerTimestamp val lastSeenAt: Timestamp? = null
) {
    val roleEnum: MemberRole get() = MemberRole.fromRaw(role)
}

enum class FriendshipStatus {
    PENDING,
    ACCEPTED;

    companion object {
        fun fromRaw(raw: String?): FriendshipStatus =
            entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

enum class RoomInviteStatus {
    PENDING,
    DISMISSED;

    companion object {
        fun fromRaw(raw: String?): RoomInviteStatus =
            entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

@Keep
@IgnoreExtraProperties
data class Friendship(
    @DocumentId val id: String = "",
    val memberUids: List<String> = emptyList(),
    val requesterId: String = "",
    val requesterName: String = "",
    val requesterPhotoUrl: String? = null,
    val recipientId: String = "",
    val recipientName: String = "",
    val recipientPhotoUrl: String? = null,
    val status: String = FriendshipStatus.PENDING.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val statusEnum: FriendshipStatus get() = FriendshipStatus.fromRaw(status)

    fun otherUid(myUid: String): String =
        if (requesterId == myUid) recipientId else requesterId

    fun otherName(myUid: String): String =
        if (requesterId == myUid) recipientName else requesterName

    fun otherPhotoUrl(myUid: String): String? =
        if (requesterId == myUid) recipientPhotoUrl else requesterPhotoUrl
}

@Keep
@IgnoreExtraProperties
data class RoomInvite(
    @DocumentId val id: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val senderPhotoUrl: String? = null,
    val recipientId: String = "",
    val roomId: String = "",
    val roomTitle: String = "",
    val roomCode: String = "",
    val status: String = RoomInviteStatus.PENDING.name,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    val statusEnum: RoomInviteStatus get() = RoomInviteStatus.fromRaw(status)
}
