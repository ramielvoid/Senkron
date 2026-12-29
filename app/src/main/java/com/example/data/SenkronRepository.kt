package com.example.data

import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

class SenkronRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private val secureRandom = SecureRandom()
    private val roomCodeAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Devam etmek için Google ile giriş yapmalısınız.")
    }

    private fun generateRoomCode(): String {
        return buildString(6) {
            repeat(6) {
                append(roomCodeAlphabet[secureRandom.nextInt(roomCodeAlphabet.length)])
            }
        }
    }

    private fun <T> Flow<T>.logFirestoreErrors(
        uid: String,
        operation: OperationType,
        path: String
    ): Flow<T> = catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operation, path)
        }
        throw error
    }

    // --- USER PROFILE ---

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            UserProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                }
                .logFirestoreErrors(userId, OperationType.GET, path)
        )
    }

    suspend fun ensureUserProfile(
        displayNameFallback: String,
        photoUrl: String?
    ): Result<UserProfile> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid)
            path = ref.path
            val snap = ref.get().await()
            val safeName = displayNameFallback.trim().ifBlank { "İzleyici" }.take(60)
            val safePhoto = photoUrl?.trim()?.takeIf { it.isNotBlank() }?.take(1000)

            if (!snap.exists()) {
                val friendCode = generateRoomCode()
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "photoUrl" to safePhoto,
                    "friendCode" to friendCode,
                    "roomsJoinedCount" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                val friendCodePayload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "photoUrl" to safePhoto,
                    "createdAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                val batch = db.batch()
                batch.set(ref, payload)
                batch.set(db.collection("friend_codes").document(friendCode), friendCodePayload)
                batch.commit().await()
                Result.success(
                    UserProfile(
                        id = uid,
                        userId = uid,
                        displayName = safeName,
                        photoUrl = safePhoto,
                        friendCode = friendCode,
                        roomsJoinedCount = 0L
                    )
                )
            } else {
                val existing = snap.toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: UserProfile(id = uid, userId = uid, displayName = safeName, photoUrl = safePhoto)
                if (existing.friendCode.isNullOrBlank()) {
                    // Backfill friendCode for pre-existing users
                    val friendCode = generateRoomCode()
                    val resolvedName = existing.displayName.ifBlank { safeName }
                    val resolvedPhoto = existing.photoUrl ?: safePhoto
                    val friendCodePayload = mapOf(
                        "userId" to uid,
                        "displayName" to resolvedName,
                        "photoUrl" to resolvedPhoto,
                        "createdAt" to FieldValue.serverTimestamp()
                    ).filterValues { it != null }
                    val batch = db.batch()
                    batch.update(
                        ref,
                        mapOf(
                            "friendCode" to friendCode,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    batch.set(db.collection("friend_codes").document(friendCode), friendCodePayload)
                    batch.commit().await()
                    Result.success(existing.copy(friendCode = friendCode))
                } else {
                    Result.success(existing)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateDisplayName(newName: String, currentFriendCode: String? = null): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val cleaned = newName.trim().take(60)
            require(cleaned.isNotEmpty()) { "Görünen ad boş olamaz." }
            val ref = db.collection("users").document(uid)
            path = ref.path
            ref.update(
                mapOf(
                    "displayName" to cleaned,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            val code = currentFriendCode?.takeIf { it.length == 6 }
            if (code != null) {
                runCatching {
                    db.collection("friend_codes").document(code).update(
                        mapOf("displayName" to cleaned)
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- ROOM OBSERVERS ---

    fun observeMyRooms(userId: String): Flow<List<Room>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        emitAll(
            db.collection("rooms")
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Room::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                }
                .logFirestoreErrors(userId, OperationType.LIST, "rooms")
        )
    }

    fun observePublicRooms(userId: String): Flow<List<Room>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        emitAll(
            db.collection("rooms")
                .whereEqualTo("visibility", RoomVisibility.PUBLIC.name)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Room::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareByDescending<Room> { it.playing }
                            .thenByDescending { it.memberCount }
                            .thenByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                    )
                }
                .logFirestoreErrors(userId, OperationType.LIST, "rooms")
        )
    }

    fun observeRoom(userId: String, roomId: String): Flow<Room?> = flow {
        require(userId.isNotBlank() && roomId.isNotBlank()) { "userId/roomId must not be blank" }
        val path = "rooms/$roomId"
        emitAll(
            db.collection("rooms").document(roomId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            Room::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                }
                .logFirestoreErrors(userId, OperationType.GET, path)
        )
    }

    fun observeMessages(
        userId: String,
        roomId: String,
        visibility: RoomVisibility
    ): Flow<List<ChatMessage>> = flow {
        require(userId.isNotBlank() && roomId.isNotBlank()) { "userId/roomId must not be blank" }
        val path = "rooms/$roomId/messages"
        val baseQuery = if (visibility == RoomVisibility.PUBLIC) {
            db.collection("rooms").document(roomId).collection("messages")
                .whereEqualTo("visibility", RoomVisibility.PUBLIC.name)
        } else {
            db.collection("rooms").document(roomId).collection("messages")
                .whereArrayContains("memberUids", userId)
        }
        emitAll(
            baseQuery.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt?.toDate()?.time ?: Long.MAX_VALUE }
                }
                .logFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    fun observeQueue(
        userId: String,
        roomId: String,
        visibility: RoomVisibility
    ): Flow<List<QueueItem>> = flow {
        require(userId.isNotBlank() && roomId.isNotBlank()) { "userId/roomId must not be blank" }
        val path = "rooms/$roomId/queue"
        val baseQuery = if (visibility == RoomVisibility.PUBLIC) {
            db.collection("rooms").document(roomId).collection("queue")
                .whereEqualTo("visibility", RoomVisibility.PUBLIC.name)
        } else {
            db.collection("rooms").document(roomId).collection("queue")
                .whereArrayContains("memberUids", userId)
        }
        emitAll(
            baseQuery.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        QueueItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt?.toDate()?.time ?: Long.MAX_VALUE }
                }
                .logFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    fun observeMembers(
        userId: String,
        roomId: String,
        visibility: RoomVisibility
    ): Flow<List<RoomMember>> = flow {
        require(userId.isNotBlank() && roomId.isNotBlank()) { "userId/roomId must not be blank" }
        val path = "rooms/$roomId/members"
        val baseQuery = if (visibility == RoomVisibility.PUBLIC) {
            db.collection("rooms").document(roomId).collection("members")
                .whereEqualTo("visibility", RoomVisibility.PUBLIC.name)
        } else {
            db.collection("rooms").document(roomId).collection("members")
                .whereArrayContains("memberUids", userId)
        }
        emitAll(
            baseQuery.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        RoomMember::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareBy<RoomMember> { if (it.roleEnum == MemberRole.HOST) 0 else 1 }
                            .thenBy { it.displayName.lowercase() }
                    )
                }
                .logFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    // --- ROOM LIFECYCLE MUTATIONS ---

    suspend fun createRoom(
        title: String,
        description: String?,
        visibility: RoomVisibility,
        controlMode: ControlMode,
        hostName: String,
        hostPhotoUrl: String?,
        initialMedia: ParsedMedia?
    ): Result<String> {
        var path = "rooms"
        return try {
            val uid = requireUserId()
            val cleanTitle = title.trim().take(80)
            require(cleanTitle.length >= 2) { "Oda adı en az 2 karakter olmalıdır." }
            val cleanDesc = description?.trim()?.takeIf { it.isNotBlank() }?.take(280)
            val cleanHostName = hostName.trim().ifBlank { "Kurucu" }.take(60)
            val cleanHostPhoto = hostPhotoUrl?.trim()?.takeIf { it.isNotBlank() }?.take(1000)

            val roomRef = db.collection("rooms").document()
            val roomId = roomRef.id
            path = roomRef.path

            val roomCode = generateRoomCode()
            val codeRef = db.collection("room_codes").document(roomCode)
            val memberRef = roomRef.collection("members").document(uid)
            val welcomeMsgRef = roomRef.collection("messages").document()

            val roomPayload = mapOf(
                "hostId" to uid,
                "hostName" to cleanHostName,
                "hostPhotoUrl" to cleanHostPhoto,
                "title" to cleanTitle,
                "description" to cleanDesc,
                "roomCode" to roomCode,
                "visibility" to visibility.name,
                "controlMode" to controlMode.name,
                "sourceType" to (initialMedia?.sourceType?.name ?: VideoSourceType.YOUTUBE.name),
                "mediaUrl" to (initialMedia?.canonicalUrl ?: ""),
                "mediaTitle" to (initialMedia?.title ?: ""),
                "youtubeId" to initialMedia?.youtubeId,
                "playing" to false,
                "positionMs" to 0L,
                "durationMs" to 0L,
                "playbackRate" to 1.0,
                "syncNonce" to 1L,
                "updatedByUid" to uid,
                "updatedByName" to cleanHostName,
                "memberUids" to listOf(uid),
                "memberCount" to 1L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            val codePayload = mapOf(
                "roomId" to roomId,
                "hostId" to uid,
                "title" to cleanTitle,
                "visibility" to visibility.name,
                "createdAt" to FieldValue.serverTimestamp()
            )

            val memberPayload = mapOf(
                "roomId" to roomId,
                "userId" to uid,
                "displayName" to cleanHostName,
                "photoUrl" to cleanHostPhoto,
                "role" to MemberRole.HOST.name,
                "visibility" to visibility.name,
                "memberUids" to listOf(uid),
                "joinedAt" to FieldValue.serverTimestamp(),
                "lastSeenAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            val welcomeText = if (initialMedia != null) {
                "$cleanHostName odayı oluşturdu ve \"${initialMedia.title}\" videosunu ekledi."
            } else {
                "$cleanHostName odayı oluşturdu. Oda kodu: $roomCode"
            }
            val welcomePayload = mapOf(
                "roomId" to roomId,
                "senderId" to uid,
                "senderName" to cleanHostName,
                "senderPhotoUrl" to cleanHostPhoto,
                "text" to welcomeText.take(1000),
                "kind" to MessageKind.SYSTEM.name,
                "videoTimeMs" to 0L,
                "visibility" to visibility.name,
                "memberUids" to listOf(uid),
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            val batch = db.batch()
            batch.set(roomRef, roomPayload)
            batch.set(codeRef, codePayload)
            batch.commit().await()

            // Subcollection docs reference room membership via parent get(), write right after room exists
            val subBatch = db.batch()
            subBatch.set(memberRef, memberPayload)
            subBatch.set(welcomeMsgRef, welcomePayload)
            subBatch.commit().await()

            // Increment user's roomsJoinedCount safely
            runCatching {
                db.collection("users").document(uid).update(
                    mapOf(
                        "roomsJoinedCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            Result.success(roomId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun joinRoomByCode(
        rawCode: String,
        displayName: String,
        photoUrl: String?
    ): Result<String> {
        val code = rawCode.trim().uppercase().filter { it.isLetterOrDigit() }
        if (code.length != 6) {
            return Result.failure(IllegalArgumentException("Oda kodu 6 karakter olmalıdır."))
        }
        var path = "room_codes/$code"
        return try {
            requireUserId()
            val lookupSnap = db.collection("room_codes").document(code).get().await()
            if (!lookupSnap.exists()) {
                return Result.failure(IllegalArgumentException("'$code' koduna sahip bir oda bulunamadı."))
            }
            val roomId = lookupSnap.getString("roomId")
                ?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalArgumentException("Oda kaydı geçersiz."))
            path = "rooms/$roomId"
            joinRoomInternal(roomId, displayName, photoUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun joinPublicRoom(
        roomId: String,
        displayName: String,
        photoUrl: String?
    ): Result<String> {
        return try {
            requireUserId()
            joinRoomInternal(roomId, displayName, photoUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "rooms/$roomId")
            Result.failure(e)
        }
    }

    private suspend fun joinRoomInternal(
        roomId: String,
        displayName: String,
        photoUrl: String?
    ): Result<String> {
        val uid = requireUserId()
        val roomRef = db.collection("rooms").document(roomId)
        val cleanName = displayName.trim().ifBlank { "İzleyici" }.take(60)
        val cleanPhoto = photoUrl?.trim()?.takeIf { it.isNotBlank() }?.take(1000)

        var visibility = RoomVisibility.PUBLIC.name
        var updatedMembers: List<String> = listOf(uid)
        var wasAlreadyMember = false
        var hostId = uid

        db.runTransaction { tx ->
            val snap = tx.get(roomRef)
            if (!snap.exists()) {
                throw IllegalStateException("Bu oda artık mevcut değil.")
            }
            hostId = snap.getString("hostId") ?: uid
            visibility = snap.getString("visibility") ?: RoomVisibility.PUBLIC.name
            val currentMembers = (snap.get("memberUids") as? List<*>)
                ?.filterIsInstance<String>()
                ?: emptyList()
            if (uid in currentMembers) {
                wasAlreadyMember = true
                updatedMembers = currentMembers
            } else {
                if (currentMembers.size >= 50) {
                    throw IllegalStateException("Oda maksimum 50 izleyici kapasitesine ulaştı.")
                }
                val newMembers = currentMembers + uid
                updatedMembers = newMembers
                tx.update(
                    roomRef,
                    mapOf(
                        "memberUids" to newMembers,
                        "memberCount" to newMembers.size.toLong(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
        }.await()

        val memberRef = roomRef.collection("members").document(uid)
        val memberSnap = runCatching { memberRef.get().await() }.getOrNull()
        val role = if (uid == hostId) MemberRole.HOST.name else MemberRole.MEMBER.name
        if (memberSnap == null || !memberSnap.exists()) {
            val memberPayload = mapOf(
                "roomId" to roomId,
                "userId" to uid,
                "displayName" to cleanName,
                "photoUrl" to cleanPhoto,
                "role" to role,
                "visibility" to visibility,
                "memberUids" to updatedMembers,
                "joinedAt" to FieldValue.serverTimestamp(),
                "lastSeenAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            memberRef.set(memberPayload).await()
        } else {
            runCatching {
                memberRef.update(
                    mapOf(
                        "displayName" to cleanName,
                        "photoUrl" to (cleanPhoto ?: ""),
                        "memberUids" to updatedMembers,
                        "lastSeenAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }

        if (!wasAlreadyMember) {
            runCatching {
                roomRef.collection("messages").document().set(
                    mapOf(
                        "roomId" to roomId,
                        "senderId" to uid,
                        "senderName" to cleanName,
                        "senderPhotoUrl" to cleanPhoto,
                        "text" to "$cleanName odaya katıldı.",
                        "kind" to MessageKind.SYSTEM.name,
                        "videoTimeMs" to 0L,
                        "visibility" to visibility,
                        "memberUids" to updatedMembers,
                        "createdAt" to FieldValue.serverTimestamp()
                    ).filterValues { it != null }
                ).await()
            }
            runCatching {
                db.collection("users").document(uid).update(
                    mapOf(
                        "roomsJoinedCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }

        return Result.success(roomId)
    }

    suspend fun leaveRoom(roomId: String): Result<Unit> {
        val path = "rooms/$roomId"
        return try {
            val uid = requireUserId()
            val roomRef = db.collection("rooms").document(roomId)
            db.runTransaction { tx ->
                val snap = tx.get(roomRef)
                if (!snap.exists()) return@runTransaction
                val hostId = snap.getString("hostId") ?: return@runTransaction
                if (hostId == uid) {
                    throw IllegalStateException("Kurucu odadan ayrılamaz, isterseniz odayı silebilirsiniz.")
                }
                val currentMembers = (snap.get("memberUids") as? List<*>)
                    ?.filterIsInstance<String>()
                    ?: emptyList()
                if (uid in currentMembers) {
                    val remaining = currentMembers.filterNot { it == uid }
                    tx.update(
                        roomRef,
                        mapOf(
                            "memberUids" to remaining,
                            "memberCount" to remaining.size.toLong(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()
            runCatching { roomRef.collection("members").document(uid).delete().await() }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteRoom(roomId: String, roomCode: String): Result<Unit> {
        val path = "rooms/$roomId"
        return try {
            requireUserId()
            val batch = db.batch()
            if (roomCode.length == 6) {
                batch.delete(db.collection("room_codes").document(roomCode))
            }
            batch.delete(db.collection("rooms").document(roomId))
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun updateRoomSettings(
        roomId: String,
        title: String,
        description: String?,
        controlMode: ControlMode
    ): Result<Unit> {
        val path = "rooms/$roomId"
        return try {
            requireUserId()
            val cleanTitle = title.trim().take(80)
            require(cleanTitle.length >= 2) { "Oda adı en az 2 karakter olmalıdır." }
            val cleanDesc = description?.trim()?.take(280) ?: ""
            db.collection("rooms").document(roomId).update(
                mapOf(
                    "title" to cleanTitle,
                    "description" to cleanDesc,
                    "controlMode" to controlMode.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- SYNCHRONIZED PLAYBACK ---

    suspend fun updatePlaybackState(
        roomId: String,
        playing: Boolean,
        positionMs: Long,
        durationMs: Long? = null,
        playbackRate: Double = 1.0,
        currentSyncNonce: Long,
        actorName: String
    ): Result<Unit> {
        val path = "rooms/$roomId"
        return try {
            val uid = requireUserId()
            val safePos = positionMs.coerceIn(0L, 864_000_000L)
            val safeRate = playbackRate.coerceIn(0.25, 4.0)
            val cleanActor = actorName.trim().ifBlank { "İzleyici" }.take(60)
            val payload = mutableMapOf<String, Any>(
                "playing" to playing,
                "positionMs" to safePos,
                "playbackRate" to safeRate,
                "syncNonce" to (currentSyncNonce + 1L),
                "updatedByUid" to uid,
                "updatedByName" to cleanActor,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (durationMs != null && durationMs >= 0L) {
                payload["durationMs"] = durationMs.coerceAtMost(864_000_000L)
            }
            db.collection("rooms").document(roomId).update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun changeMedia(
        room: Room,
        media: ParsedMedia,
        actorName: String,
        autoPlay: Boolean = true
    ): Result<Unit> {
        val path = "rooms/${room.id}"
        return try {
            val uid = requireUserId()
            val cleanActor = actorName.trim().ifBlank { "İzleyici" }.take(60)
            val payload = mutableMapOf<String, Any>(
                "sourceType" to media.sourceType.name,
                "mediaUrl" to media.canonicalUrl,
                "mediaTitle" to media.title.take(160),
                "playing" to autoPlay,
                "positionMs" to 0L,
                "durationMs" to 0L,
                "playbackRate" to 1.0,
                "syncNonce" to (room.syncNonce + 1L),
                "updatedByUid" to uid,
                "updatedByName" to cleanActor,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (media.youtubeId != null) {
                payload["youtubeId"] = media.youtubeId
            } else {
                payload["youtubeId"] = FieldValue.delete()
            }
            db.collection("rooms").document(room.id).update(payload).await()

            runCatching {
                sendMessage(
                    room = room,
                    senderName = cleanActor,
                    senderPhotoUrl = null,
                    text = "$cleanActor videoyu değiştirdi: ${media.title}",
                    kind = MessageKind.SYSTEM,
                    videoTimeMs = 0L
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- CHAT & QUEUE ---

    suspend fun sendMessage(
        room: Room,
        senderName: String,
        senderPhotoUrl: String?,
        text: String,
        kind: MessageKind = MessageKind.CHAT,
        videoTimeMs: Long? = null
    ): Result<Unit> {
        val path = "rooms/${room.id}/messages"
        return try {
            val uid = requireUserId()
            val cleanText = text.trim().take(1000)
            require(cleanText.isNotEmpty()) { "Mesaj boş olamaz." }
            val cleanSender = senderName.trim().ifBlank { "İzleyici" }.take(60)
            val cleanPhoto = senderPhotoUrl?.trim()?.takeIf { it.isNotBlank() }?.take(1000)
            val memberList = room.memberUids.ifEmpty { listOf(uid) }.take(50)

            val payload = mapOf(
                "roomId" to room.id,
                "senderId" to uid,
                "senderName" to cleanSender,
                "senderPhotoUrl" to cleanPhoto,
                "text" to cleanText,
                "kind" to kind.name,
                "videoTimeMs" to videoTimeMs?.coerceIn(0L, 864_000_000L),
                "visibility" to room.visibility,
                "memberUids" to memberList,
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            db.collection("rooms").document(room.id)
                .collection("messages").document()
                .set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun addToQueue(
        room: Room,
        userName: String,
        media: ParsedMedia
    ): Result<Unit> {
        val path = "rooms/${room.id}/queue"
        return try {
            val uid = requireUserId()
            val cleanName = userName.trim().ifBlank { "İzleyici" }.take(60)
            val memberList = room.memberUids.ifEmpty { listOf(uid) }.take(50)

            val payload = mapOf(
                "roomId" to room.id,
                "addedByUid" to uid,
                "addedByName" to cleanName,
                "title" to media.title.take(160),
                "url" to media.canonicalUrl,
                "sourceType" to media.sourceType.name,
                "youtubeId" to media.youtubeId,
                "visibility" to room.visibility,
                "memberUids" to memberList,
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            db.collection("rooms").document(room.id)
                .collection("queue").document()
                .set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun removeQueueItem(roomId: String, itemId: String): Result<Unit> {
        val path = "rooms/$roomId/queue/$itemId"
        return try {
            requireUserId()
            db.collection("rooms").document(roomId)
                .collection("queue").document(itemId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- FRIENDS & ROOM INVITES ---

    private fun friendshipDocId(uidA: String, uidB: String): String {
        return if (uidA < uidB) "${uidA}_$uidB" else "${uidB}_$uidA"
    }

    fun observeFriendships(userId: String): Flow<List<Friendship>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        emitAll(
            db.collection("friendships")
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Friendship::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                }
                .logFirestoreErrors(userId, OperationType.LIST, "friendships")
        )
    }

    fun observeIncomingRoomInvites(userId: String): Flow<List<RoomInvite>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        emitAll(
            db.collection("room_invites")
                .whereEqualTo("recipientId", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        RoomInvite::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                        .filter { it.statusEnum == RoomInviteStatus.PENDING }
                        .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .logFirestoreErrors(userId, OperationType.LIST, "room_invites")
        )
    }

    suspend fun sendFriendRequestByCode(
        rawCode: String,
        myDisplayName: String,
        myPhotoUrl: String?
    ): Result<String> {
        val code = rawCode.trim().uppercase().filter { it.isLetterOrDigit() }
        if (code.length != 6) {
            return Result.failure(IllegalArgumentException("Arkadaş kodu 6 karakter olmalıdır."))
        }
        var path = "friend_codes/$code"
        return try {
            val uid = requireUserId()
            val lookupSnap = db.collection("friend_codes").document(code).get().await()
            if (!lookupSnap.exists()) {
                return Result.failure(IllegalArgumentException("'$code' koduna sahip bir kullanıcı bulunamadı."))
            }
            val targetUid = lookupSnap.getString("userId")?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalArgumentException("Kullanıcı kaydı geçersiz."))
            if (targetUid == uid) {
                return Result.failure(IllegalArgumentException("Kendi arkadaş kodunu ekleyemezsin."))
            }
            val targetName = lookupSnap.getString("displayName")?.ifBlank { "İzleyici" }?.take(60) ?: "İzleyici"
            val targetPhoto = lookupSnap.getString("photoUrl")?.takeIf { it.isNotBlank() }?.take(1000)

            val pairId = friendshipDocId(uid, targetUid)
            val pairRef = db.collection("friendships").document(pairId)
            path = pairRef.path
            val existingSnap = runCatching { pairRef.get().await() }.getOrNull()
            if (existingSnap != null && existingSnap.exists()) {
                val status = existingSnap.getString("status")
                return if (status == FriendshipStatus.ACCEPTED.name) {
                    Result.failure(IllegalStateException("$targetName zaten arkadaş listenizde."))
                } else {
                    Result.failure(IllegalStateException("Zaten bekleyen bir arkadaşlık isteği var."))
                }
            }

            val cleanMyName = myDisplayName.trim().ifBlank { "İzleyici" }.take(60)
            val cleanMyPhoto = myPhotoUrl?.trim()?.takeIf { it.isNotBlank() }?.take(1000)
            val members = if (uid < targetUid) listOf(uid, targetUid) else listOf(targetUid, uid)

            val payload = mapOf(
                "memberUids" to members,
                "requesterId" to uid,
                "requesterName" to cleanMyName,
                "requesterPhotoUrl" to cleanMyPhoto,
                "recipientId" to targetUid,
                "recipientName" to targetName,
                "recipientPhotoUrl" to targetPhoto,
                "status" to FriendshipStatus.PENDING.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            pairRef.set(payload).await()
            Result.success(targetName)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun acceptFriendRequest(friendshipId: String): Result<Unit> {
        val path = "friendships/$friendshipId"
        return try {
            requireUserId()
            db.collection("friendships").document(friendshipId).update(
                mapOf(
                    "status" to FriendshipStatus.ACCEPTED.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun removeFriendship(friendshipId: String): Result<Unit> {
        val path = "friendships/$friendshipId"
        return try {
            requireUserId()
            db.collection("friendships").document(friendshipId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun sendRoomInvite(
        room: Room,
        recipientId: String,
        senderName: String,
        senderPhotoUrl: String?
    ): Result<Unit> {
        val path = "room_invites"
        return try {
            val uid = requireUserId()
            require(recipientId.isNotBlank() && recipientId != uid) { "Geçersiz alıcı." }
            val cleanSender = senderName.trim().ifBlank { "İzleyici" }.take(60)
            val cleanPhoto = senderPhotoUrl?.trim()?.takeIf { it.isNotBlank() }?.take(1000)
            val payload = mapOf(
                "senderId" to uid,
                "senderName" to cleanSender,
                "senderPhotoUrl" to cleanPhoto,
                "recipientId" to recipientId,
                "roomId" to room.id,
                "roomTitle" to room.title.take(80),
                "roomCode" to room.roomCode,
                "status" to RoomInviteStatus.PENDING.name,
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            db.collection("room_invites").document().set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun dismissRoomInvite(inviteId: String): Result<Unit> {
        val path = "room_invites/$inviteId"
        return try {
            requireUserId()
            db.collection("room_invites").document(inviteId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
