package com.example.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.MainActivity
import com.example.R
import com.example.data.ChatMessage
import com.example.data.MediaUrlParser
import com.example.data.MemberRole
import com.example.data.MessageKind
import com.example.data.QueueItem
import com.example.data.Room
import com.example.data.RoomMember
import com.example.data.UiState
import com.example.data.VideoSourceType
import com.example.data.WebEmbedHelper
import com.example.ui.audio.WaterDropSoundPlayer
import com.example.ui.components.EmojiBurstEvent
import com.example.ui.components.EmojiBurstOverlay
import com.example.ui.components.LiveSyncPill
import com.example.ui.components.SourceTypeBadge
import com.example.ui.components.UserAvatar
import com.example.ui.player.PipController
import com.example.ui.player.DirectVideoPlayer
import com.example.ui.player.SenkronPlayer
import com.example.youtube.YouTubePlaybackDiagnostics
import com.example.ui.player.WebVideoSyncPlayer
import com.example.ui.player.YouTubeDashPlayer
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.CoralPrimaryContainer
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TealSync
import com.example.ui.theme.TealSyncContainer
import com.example.ui.theme.VioletRoom
import com.example.ui.viewmodel.RoomEvent
import com.example.ui.viewmodel.RoomViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import kotlin.math.abs

private enum class RoomTab(val label: String) {
    CHAT("Sohbet"),
    QUEUE("Sıra"),
    MEMBERS("Üyeler")
}

private val QuickReactions = listOf("🔥", "😂", "❤️", "😮", "👏", "🎉", "😍")
private val FullscreenReactions = listOf("🔥", "😂", "❤️", "😮", "👏", "🎉", "😍")

private val ChatNamePalette = listOf(
    Color(0xFF34D399), // Mint
    Color(0xFF9E8CFC), // Soft Violet
    Color(0xFF60A5FA), // Sky Blue
    Color(0xFFFBBF24), // Warm Amber
    Color(0xFFF472B6)  // Rose Pink
)

private fun senderAccentColor(senderId: String): Color {
    if (senderId.isBlank()) return TealSync
    val idx = abs(senderId.hashCode()) % ChatNamePalette.size
    return ChatNamePalette[idx]
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun applyFullscreenOrientation(
    activity: Activity?,
    view: View,
    fullscreen: Boolean
) {
    val act = activity ?: return
    val controller = WindowCompat.getInsetsController(act.window, view)
    if (fullscreen) {
        val displayManager = act.getSystemService(DisplayManager::class.java)
        val rotation = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        val alreadyLandscape = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
        // Snap straight to landscape if starting from portrait so rotation happens immediately on tap;
        // LaunchedEffect switches to SENSOR_LANDSCAPE shortly after so tilting left/right flips cleanly.
        act.requestedOrientation = if (alreadyLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    } else {
        act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        controller.show(WindowInsetsCompat.Type.systemBars())
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun RoomScreen(
    viewModel: RoomViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val roomState by viewModel.roomState.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val queueState by viewModel.queueState.collectAsStateWithLifecycle()
    val membersState by viewModel.membersState.collectAsStateWithLifecycle()
    val acceptedFriends by viewModel.acceptedFriends.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val filmSources by viewModel.filmSources.collectAsStateWithLifecycle()
    val currentFilmSourceUrl by viewModel.currentFilmSourceUrl.collectAsStateWithLifecycle()
    val filmBaseTitle by viewModel.filmBaseTitle.collectAsStateWithLifecycle()
    val sourceStatusMessage by viewModel.sourceStatusMessage.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(RoomTab.CHAT) }
    var isFullscreen by remember { mutableStateOf(false) }
    var directFullscreenMode by remember { mutableStateOf(false) }
    var topControlsVisible by remember { mutableStateOf(true) }
    var subtitlesEnabled by remember { mutableStateOf(false) }
    var showFullscreenChat by remember { mutableStateOf(false) }
    var showFullscreenEmojiPicker by remember { mutableStateOf(false) }
    var autoFocusFullscreenChat by remember { mutableStateOf(false) }
    var transientFullscreenMessages by remember { mutableStateOf<List<Pair<ChatMessage, Long>>>(emptyList()) }
    var showAddVideoSheet by remember { mutableStateOf(false) }
    var showSourceSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showInviteFriendsSheet by remember { mutableStateOf(false) }
    var moderatingMember by remember { mutableStateOf<RoomMember?>(null) }
    var messagePendingDelete by remember { mutableStateOf<ChatMessage?>(null) }
    var activeEmojiBursts by remember { mutableStateOf<List<EmojiBurstEvent>>(emptyList()) }
    val inPip by PipController.inPip

    val waterDropPlayer = remember(context) { WaterDropSoundPlayer(context.applicationContext) }
    DisposableEffect(waterDropPlayer) {
        onDispose { waterDropPlayer.release() }
    }
    val latestIsFullscreen by rememberUpdatedState(isFullscreen)
    val latestShowFullscreenChat by rememberUpdatedState(showFullscreenChat)

    val view = LocalView.current
    val activity = remember(context) { context.findActivity() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    fun closeFullscreenOverlays() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        showFullscreenEmojiPicker = false
        showFullscreenChat = false
    }

    fun setFullscreen(target: Boolean) {
        if (isFullscreen == target) return
        isFullscreen = target
        if (!target) {
            directFullscreenMode = false
            closeFullscreenOverlays()
            autoFocusFullscreenChat = false
            transientFullscreenMessages = emptyList()
        }
        applyFullscreenOrientation(activity, view, target)
    }

    // Keep system bars hidden and promote landscape lock to sensorLandscape so tilting flips left/right
    LaunchedEffect(isFullscreen) {
        if (!isFullscreen) {
            closeFullscreenOverlays()
            autoFocusFullscreenChat = false
            transientFullscreenMessages = emptyList()
            applyFullscreenOrientation(activity, view, false)
        } else {
            applyFullscreenOrientation(activity, view, true)
            delay(350L)
            activity?.let { act ->
                if (latestIsFullscreen) {
                    act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
            }
        }
    }

    DisposableEffect(activity) {
        onDispose {
            activity?.let { act ->
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowCompat.getInsetsController(act.window, view)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    BackHandler {
        when {
            showFullscreenEmojiPicker -> showFullscreenEmojiPicker = false
            showFullscreenChat -> closeFullscreenOverlays()
            isFullscreen -> setFullscreen(false)
            else -> onBack()
        }
    }

    LaunchedEffect(transientFullscreenMessages) {
        if (transientFullscreenMessages.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val nextExpiryMs = transientFullscreenMessages.minOf { it.second + 5000L }
            val waitMs = (nextExpiryMs - now).coerceAtLeast(50L)
            delay(waitMs)
            val cutoff = System.currentTimeMillis() - 5000L
            transientFullscreenMessages = transientFullscreenMessages.filter { it.second > cutoff }
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is RoomEvent.CloseRoom -> onBack()
                is RoomEvent.ShowMessage -> {
                    snackbarHostState.showSnackbar(event.message)
                    if (event.isError && directFullscreenMode) {
                        directFullscreenMode = false
                        setFullscreen(false)
                    }
                }
                is RoomEvent.FloatingReaction -> {
                    activeEmojiBursts = (activeEmojiBursts + EmojiBurstEvent(event.id, event.emoji)).takeLast(6)
                }
                is RoomEvent.EnterFullscreen -> {
                    isFullscreen = true
                    // Keep direct-fullscreen mode locked if it was requested.
                }
                is RoomEvent.NewChatMessage -> {
                    scope.launch { waterDropPlayer.play() }
                    if (latestIsFullscreen && !latestShowFullscreenChat) {
                        val now = System.currentTimeMillis()
                        transientFullscreenMessages = (transientFullscreenMessages
                            .filter { it.first.id != event.message.id } + (event.message to now))
                            .takeLast(5)
                    }
                }
            }
        }
    }

    fun copyRoomCode(code: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Senkron Oda Kodu", code))
        scope.launch { snackbarHostState.showSnackbar("Oda kodu kopyalandı: $code") }
    }

    fun copyInviteLink(code: String) {
        val link = MediaUrlParser.buildInviteLink(code)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Senkron Davet Linki", link))
        scope.launch { snackbarHostState.showSnackbar("Davet linki kopyalandı!") }
    }

    fun shareInvite(room: Room) {
        val inviteLink = MediaUrlParser.buildInviteLink(room.roomCode)
        val shareText = "Senkron'da '${room.title}' özel odasına katıl!\nKod: ${room.roomCode}\nLink: $inviteLink"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "Oda davetini paylaş"))
        }
    }

    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        modifier = modifier
            .fillMaxSize()
            .then(if (isFullscreen || inPip) Modifier else Modifier.imePadding())
    ) { _ ->
        when (val state = roomState) {
            is UiState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = CoralPrimary)
                }
            }
            is UiState.Error -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars))
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onBack,
                        colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary)
                    ) {
                        Text("Odalara Dön")
                    }
                }
            }
            is UiState.Success -> {
                val room = state.data
                if (room == null) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars))
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "Bu oda kapatılmış veya silinmiş.",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = onBack) {
                            Text("Odalara Dön")
                        }
                    }
                } else {
                    val isHost = room.isHost(viewModel.currentUserId)
                    val isModerator = room.isModerator(viewModel.currentUserId)
                    val canControl = room.canControl(viewModel.currentUserId)
                    val isMuted = room.isUserMuted(viewModel.currentUserId)
                    val memberPhotoByUid = remember(membersState) {
                        (membersState as? UiState.Success)?.data
                            ?.mapNotNull { m -> m.photoUrl?.takeIf { it.isNotBlank() }?.let { m.userId to it } }
                            ?.toMap()
                            ?: emptyMap()
                    }
                    val canDeleteMessage: (ChatMessage) -> Boolean = { msg ->
                        msg.kindEnum != MessageKind.SYSTEM && (
                            msg.senderId == viewModel.currentUserId ||
                                isHost ||
                                (isModerator && !room.isHost(msg.senderId) && !room.isModerator(msg.senderId))
                            )
                    }

                    DisposableEffect(room.id, room.mediaUrl.isNotBlank(), activity) {
                        val active = room.mediaUrl.isNotBlank()
                        PipController.hasActiveVideo = active
                        PipController.isPlaying = room.playing
                        PipController.togglePlayPause = if (active) {
                            { viewModel.togglePlayPause(viewModel.localPositionMs.value) }
                        } else null
                        PipController.stopPlayback = if (active) {
                            {
                                PipController.pauseActivePlayback?.invoke()
                                viewModel.pausePlaybackForPip()
                            }
                        } else null
                        (activity as? MainActivity)?.updatePipAvailability(active)
                        onDispose {
                            PipController.hasActiveVideo = false
                            PipController.togglePlayPause = null
                            if (activity?.isFinishing == true) {
                                PipController.pauseActivePlayback?.invoke()
                                viewModel.pausePlaybackForPip()
                            }
                            PipController.pauseActivePlayback = null
                            (activity as? MainActivity)?.updatePipAvailability(false)
                        }
                    }

                    LaunchedEffect(room.playing) {
                        PipController.isPlaying = room.playing
                        (activity as? MainActivity)?.updatePipParams()
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(ObsidianBg)
                    ) {
                        // Single persistent player tree — never destroyed/recreated on fullscreen toggle
                        BoxWithConstraints(
                            modifier = if (isFullscreen || inPip) {
                                Modifier.fillMaxSize()
                            } else {
                                Modifier
                                    .fillMaxSize()
                                    .windowInsetsPadding(WindowInsets.statusBars)
                                    .windowInsetsPadding(WindowInsets.navigationBars)
                            }
                        ) {
                            val isWide = !isFullscreen && !inPip && maxWidth >= 760.dp

                            Row(modifier = Modifier.fillMaxSize()) {
                                Column(
                                    modifier = Modifier
                                        .weight(if (isWide) 1.35f else 1f)
                                        .fillMaxHeight()
                                ) {
                                    if (!isFullscreen && !inPip) {
                                        RoomTopHeader(
                                            room = room,
                                            onBack = onBack,
                                            onCopyCode = { copyRoomCode(room.roomCode) },
                                            onAddVideoClick = { showAddVideoSheet = true },
                                            onSettingsClick = { showSettingsSheet = true }
                                        )
                                    }

                                    key("room_video_viewport") {
                                        RoomVideoViewport(
                                            room = room,
                                            canControl = canControl,
                                            isFullscreen = isFullscreen || inPip,
                                            subtitlesEnabled = subtitlesEnabled,
                                            onToggleSubtitles = { subtitlesEnabled = !subtitlesEnabled },
                                            emojiBursts = activeEmojiBursts,
                                            onBurstFinished = { id ->
                                                activeEmojiBursts = activeEmojiBursts.filterNot { it.id == id }
                                            },
                                            onToggleFullscreen = { if (!directFullscreenMode) setFullscreen(!isFullscreen) },
                                            fullscreenLocked = directFullscreenMode,
                                            onTogglePlayPause = { viewModel.togglePlayPause(it) },
                                            onSeekTo = { viewModel.seekTo(it) },
                                            onProgress = { pos, dur -> viewModel.updateLocalProgress(pos, dur) },
                                            onAddVideoClick = { showAddVideoSheet = true },
                                            filmSources = filmSources,
                                            currentSourceUrl = currentFilmSourceUrl,
                                            sourceStatusMessage = sourceStatusMessage,
                                            onOpenSources = { if (filmSources.isNotEmpty()) showSourceSheet = true },
                                            onTryNextSource = { viewModel.tryNextFilmSource() },
                                            onControlsVisibilityChanged = { topControlsVisible = it },
                                            modifier = if (isFullscreen || inPip || isWide) {
                                                Modifier
                                                    .fillMaxWidth()
                                                    .weight(1f)
                                            } else {
                                                Modifier.fillMaxWidth()
                                            }
                                        )
                                    }

                                    if (!isFullscreen && !inPip) {
                                        ReactionAndMediaStrip(
                                            room = room,
                                            onReaction = { viewModel.sendReaction(it) },
                                            onCycleSpeed = {
                                                if (canControl) {
                                                    val next = when (room.playbackRate) {
                                                        1.0 -> 1.25
                                                        1.25 -> 1.5
                                                        1.5 -> 2.0
                                                        2.0 -> 0.75
                                                        else -> 1.0
                                                    }
                                                    viewModel.changePlaybackRate(next)
                                                }
                                            },
                                            canControl = canControl
                                        )
                                    }

                                    if (!isFullscreen && !inPip && !isWide) {
                                        RoomSocialPanel(
                                            room = room,
                                            currentTab = currentTab,
                                            onTabChange = { currentTab = it },
                                            messagesState = messagesState,
                                            queueState = queueState,
                                            membersState = membersState,
                                            currentUserId = viewModel.currentUserId,
                                            canControl = canControl,
                                            isHost = isHost,
                                            isMuted = isMuted,
                                            canDeleteMessage = canDeleteMessage,
                                            memberPhotoByUid = memberPhotoByUid,
                                            onRequestDeleteMessage = { messagePendingDelete = it },
                                            onSendMessage = { viewModel.sendChatMessage(it) },
                                            onReaction = { viewModel.sendReaction(it) },
                                            onAddVideoClick = { showAddVideoSheet = true },
                                            onPlayQueueItem = { viewModel.playFromQueue(it) },
                                            onRemoveQueueItem = { viewModel.removeFromQueue(it) },
                                            onInviteFriendsClick = { showInviteFriendsSheet = true },
                                            onCopyCode = { copyRoomCode(room.roomCode) },
                                            onCopyLink = { copyInviteLink(room.roomCode) },
                                            onShareInvite = { shareInvite(room) },
                                            onModerateMember = { moderatingMember = it },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f)
                                        )
                                    }
                                }

                                if (isWide) {
                                    Box(
                                        modifier = Modifier
                                            .width(1.dp)
                                            .fillMaxHeight()
                                            .background(BorderSubtle)
                                    )

                                    RoomSocialPanel(
                                        room = room,
                                        currentTab = currentTab,
                                        onTabChange = { currentTab = it },
                                        messagesState = messagesState,
                                        queueState = queueState,
                                        membersState = membersState,
                                        currentUserId = viewModel.currentUserId,
                                        canControl = canControl,
                                        isHost = isHost,
                                        isMuted = isMuted,
                                        canDeleteMessage = canDeleteMessage,
                                        memberPhotoByUid = memberPhotoByUid,
                                        onRequestDeleteMessage = { messagePendingDelete = it },
                                        onSendMessage = { viewModel.sendChatMessage(it) },
                                        onReaction = { viewModel.sendReaction(it) },
                                        onAddVideoClick = { showAddVideoSheet = true },
                                        onPlayQueueItem = { viewModel.playFromQueue(it) },
                                        onRemoveQueueItem = { viewModel.removeFromQueue(it) },
                                        onInviteFriendsClick = { showInviteFriendsSheet = true },
                                        onCopyCode = { copyRoomCode(room.roomCode) },
                                        onCopyLink = { copyInviteLink(room.roomCode) },
                                        onShareInvite = { shareInvite(room) },
                                        onModerateMember = { moderatingMember = it },
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                    )
                                }
                            }
                        }

                        if (isFullscreen && !inPip) {
                            // Tapping anywhere on the video outside the overlay immediately dismisses chat, emoji tray & keyboard
                            if (showFullscreenChat || showFullscreenEmojiPicker) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) {
                                            closeFullscreenOverlays()
                                        }
                                        .testTag("fullscreen_chat_dismiss_scrim")
                                )
                            }

                            // Top-left invite button
                            if (!showFullscreenChat && topControlsVisible) {
                                Column(
                                    horizontalAlignment = Alignment.Start,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout))
                                        .padding(top = 12.dp, start = 14.dp)
                                ) {
                                    Surface(
                                        color = Color(0x990D1017),
                                        shape = RoundedCornerShape(999.dp),
                                        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.18f)),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .clickable { showInviteFriendsSheet = true }
                                            .testTag("fullscreen_invite_button")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 14.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.PersonAdd,
                                                contentDescription = "Davet Et",
                                                tint = Color.White,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Davet Et",
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                            }

                            // Top-right action cluster: Sohbet & Emoji buttons + dropdown reaction tray
                            if (!showFullscreenChat && topControlsVisible) {
                                Column(
                                    horizontalAlignment = Alignment.End,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout))
                                        .padding(top = 12.dp, end = 14.dp)
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            color = Color(0x990D1017),
                                            shape = RoundedCornerShape(999.dp),
                                            border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.18f)),
                                            modifier = Modifier
                                                .height(48.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .clickable {
                                                    transientFullscreenMessages = emptyList()
                                                    showFullscreenEmojiPicker = false
                                                    showFullscreenChat = true
                                                    autoFocusFullscreenChat = false
                                                }
                                                .testTag("fullscreen_chat_button")
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 14.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.ChatBubbleOutline,
                                                    contentDescription = "Sohbeti aç",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "Sohbet",
                                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                    color = Color.White
                                                )
                                            }
                                        }

                                        if (!isMuted) {
                                            Surface(
                                                color = if (showFullscreenEmojiPicker) CoralPrimary else Color(0x990D1017),
                                                shape = CircleShape,
                                                border = BorderStroke(
                                                    0.75.dp,
                                                    if (showFullscreenEmojiPicker) CoralPrimary else Color.White.copy(alpha = 0.18f)
                                                ),
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .clip(CircleShape)
                                                    .clickable {
                                                        showFullscreenEmojiPicker = !showFullscreenEmojiPicker
                                                    }
                                                    .testTag("fullscreen_emoji_button")
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Mood,
                                                        contentDescription = "Emoji gönder",
                                                        tint = Color.White,
                                                        modifier = Modifier.size(21.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    AnimatedVisibility(
                                        visible = showFullscreenEmojiPicker && !isMuted,
                                        enter = fadeIn() + scaleIn(initialScale = 0.9f),
                                        exit = fadeOut() + scaleOut(targetScale = 0.9f),
                                        modifier = Modifier.padding(top = 8.dp)
                                    ) {
                                        Surface(
                                            color = Color(0xBA0D1017),
                                            shape = RoundedCornerShape(999.dp),
                                            border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.16f))
                                        ) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                FullscreenReactions.forEach { emoji ->
                                                    Box(
                                                        modifier = Modifier
                                                            .minimumInteractiveComponentSize()
                                                            .size(48.dp)
                                                            .clip(CircleShape)
                                                            .clickable {
                                                                viewModel.sendReaction(emoji)
                                                                showFullscreenEmojiPicker = false
                                                            }
                                                            .testTag("fullscreen_reaction_$emoji"),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(text = emoji, fontSize = 22.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Bottom-left stacked 5s live messages (left/right aligned with profile avatars)
                            if (!showFullscreenChat) {
                                AnimatedVisibility(
                                    visible = transientFullscreenMessages.isNotEmpty(),
                                    enter = fadeIn() + slideInVertically { it / 4 },
                                    exit = fadeOut() + slideOutVertically { it / 4 },
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout))
                                        .padding(start = 14.dp, end = 14.dp, bottom = 146.dp)
                                        .widthIn(max = 390.dp)
                                ) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(5.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("fullscreen_message_bubble")
                                    ) {
                                        transientFullscreenMessages.forEachIndexed { index, (msg, _) ->
                                            val isMine = msg.senderId == viewModel.currentUserId
                                            val prevMsg = transientFullscreenMessages.getOrNull(index - 1)?.first
                                            val showHeader = prevMsg == null || prevMsg.senderId != msg.senderId
                                            val photoUrl = msg.senderPhotoUrl ?: memberPhotoByUid[msg.senderId]
                                            val openChatAction = {
                                                transientFullscreenMessages = emptyList()
                                                showFullscreenEmojiPicker = false
                                                showFullscreenChat = true
                                                autoFocusFullscreenChat = true
                                            }
                                            if (isMine) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.End,
                                                    verticalAlignment = Alignment.Top
                                                ) {
                                                    Surface(
                                                        color = Color(0xE6FF6B5B),
                                                        shape = RoundedCornerShape(18.dp),
                                                        modifier = Modifier
                                                            .widthIn(max = 260.dp)
                                                            .clip(RoundedCornerShape(18.dp))
                                                            .clickable(onClick = openChatAction)
                                                    ) {
                                                        Text(
                                                            text = msg.text,
                                                            style = MaterialTheme.typography.bodySmall.copy(
                                                                fontSize = 13.sp,
                                                                fontWeight = FontWeight.Medium
                                                            ),
                                                            color = Color(0xFF111318),
                                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                        )
                                                    }
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    if (showHeader) {
                                                        UserAvatar(
                                                            displayName = msg.senderName,
                                                            photoUrl = photoUrl,
                                                            size = 24.dp
                                                        )
                                                    } else {
                                                        Spacer(modifier = Modifier.width(24.dp))
                                                    }
                                                }
                                            } else {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.Start,
                                                    verticalAlignment = Alignment.Top
                                                ) {
                                                    if (showHeader) {
                                                        UserAvatar(
                                                            displayName = msg.senderName,
                                                            photoUrl = photoUrl,
                                                            size = 24.dp,
                                                            modifier = Modifier.padding(top = 2.dp)
                                                        )
                                                    } else {
                                                        Spacer(modifier = Modifier.width(24.dp))
                                                    }
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Column(horizontalAlignment = Alignment.Start) {
                                                        if (showHeader) {
                                                            Text(
                                                                text = msg.senderName,
                                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                                color = senderAccentColor(msg.senderId),
                                                                maxLines = 1,
                                                                modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)
                                                            )
                                                        }
                                                        Surface(
                                                            color = Color(0xB80D1017),
                                                            shape = RoundedCornerShape(18.dp),
                                                            modifier = Modifier
                                                                .widthIn(max = 260.dp)
                                                                .clip(RoundedCornerShape(18.dp))
                                                                .clickable(onClick = openChatAction)
                                                        ) {
                                                            Text(
                                                                text = msg.text,
                                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                                                color = Color.White,
                                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Sleek left-side floating translucent chat messages (left/right aligned) + pill composer over fullscreen video
                            AnimatedVisibility(
                                visible = showFullscreenChat,
                                enter = fadeIn() + slideInVertically { it / 4 },
                                exit = fadeOut() + slideOutVertically { it / 4 },
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout))
                                    .imePadding()
                                    .padding(
                                        start = 14.dp,
                                        end = 14.dp,
                                        bottom = if (isImeVisible) 8.dp else 74.dp
                                    )
                            ) {
                                FullscreenOverlayChat(
                                    messagesState = messagesState,
                                    currentUserId = viewModel.currentUserId,
                                    memberPhotoByUid = memberPhotoByUid,
                                    isImeVisible = isImeVisible,
                                    isMuted = isMuted,
                                    autoFocusInput = autoFocusFullscreenChat,
                                    onAutoFocusConsumed = { autoFocusFullscreenChat = false },
                                    canDeleteMessage = canDeleteMessage,
                                    onRequestDeleteMessage = { messagePendingDelete = it },
                                    onSendMessage = { viewModel.sendChatMessage(it) },
                                    onReaction = { viewModel.sendReaction(it) },
                                    onClose = { closeFullscreenOverlays() },
                                    modifier = Modifier.widthIn(max = if (isImeVisible) 440.dp else 390.dp)
                                )
                            }
                        }
                    }

                    if (!inPip && showAddVideoSheet) {
                        AddVideoSheet(
                            canPlayImmediately = canControl,
                            isBusy = isBusy,
                            onDismiss = { showAddVideoSheet = false },
                            onPlayNow = { url, title ->
                                viewModel.setFilmSources(FilmSourceCache.sources.toList(), FilmSourceCache.currentUrl, FilmSourceCache.baseTitle)
                                viewModel.setMediaAndPlay(url, title, FilmSourceCache.backdropUrl, FilmSourceCache.posterUrl)
                                showAddVideoSheet = false
                            },
                            onPlayFullscreen = { url, title ->
                                viewModel.setFilmSources(FilmSourceCache.sources.toList(), FilmSourceCache.currentUrl, FilmSourceCache.baseTitle)
                                viewModel.setMediaAndPlay(url, title, FilmSourceCache.backdropUrl, FilmSourceCache.posterUrl, autoFullscreen = true)
                                directFullscreenMode = true
                                isFullscreen = true
                                showAddVideoSheet = false
                            },
                            onPlayYouTube = { videoId, title ->
                                viewModel.playYouTubeVideo(videoId, title)
                                showAddVideoSheet = false
                            },
                            onPlayYouTubeFullscreen = { videoId, title ->
                                viewModel.playYouTubeVideo(videoId, title, autoFullscreen = true)
                                directFullscreenMode = true
                                isFullscreen = true
                                showAddVideoSheet = false
                            },
                            onAddToQueue = { url, title ->
                                viewModel.addVideoToQueue(url, title, FilmSourceCache.backdropUrl, FilmSourceCache.posterUrl)
                                showAddVideoSheet = false
                            },
                            onPlayLiveNow = { url, title, headers ->
                                viewModel.playLiveChannel(url, title, headers)
                                showAddVideoSheet = false
                            },
                            onPlayLiveFullscreen = { url, title, headers ->
                                viewModel.playLiveChannel(url, title, headers, autoFullscreen = true)
                                directFullscreenMode = true
                                isFullscreen = true
                                showAddVideoSheet = false
                            },
                            onAddLiveToQueue = { url, title, headers ->
                                viewModel.queueLiveChannel(url, title, headers)
                                showAddVideoSheet = false
                            }
                        )
                    }

                    if (!inPip && showSourceSheet) {
                        ModalBottomSheet(
                            onDismissRequest = { showSourceSheet = false },
                            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                            containerColor = ObsidianCard,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 20.dp)
                                    .padding(bottom = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Kaynaklar",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Bu başlığın tüm kaynakları. Dokunarak geçiş yap, linke uzun basarak kopyala.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                filmSources.forEach { source ->
                                    val isCurrent = source.url == currentFilmSourceUrl
                                    Surface(
                                        color = if (isCurrent) TealSyncContainer else ObsidianElevated,
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, if (isCurrent) TealSync else BorderSubtle),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable {
                                                viewModel.selectFilmSource(source)
                                                showSourceSheet = false
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = if (filmBaseTitle.isNotBlank()) "${filmBaseTitle} - ${source.languageLabel}" else source.languageLabel,
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(modifier = Modifier.height(4.dp))
                                                Text(
                                                    text = source.url,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.combinedClickable(
                                                        onClick = {},
                                                        onLongClick = {
                                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                            clipboard?.setPrimaryClip(ClipData.newPlainText("Kaynak Linki", source.url))
                                                        }
                                                    )
                                                )
                                            }
                                            if (isCurrent) {
                                                Icon(
                                                    imageVector = Icons.Rounded.PlayArrow,
                                                    contentDescription = "Oynayan kaynak",
                                                    tint = TealSync,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            IconButton(onClick = {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                clipboard?.setPrimaryClip(ClipData.newPlainText("Kaynak Linki", source.url))
                                            }) {
                                                Icon(
                                                    imageVector = Icons.Rounded.ContentCopy,
                                                    contentDescription = "Linki kopyala",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                if (YouTubePlaybackDiagnostics.line.isNotBlank()) {
                                    Text(
                                        text = YouTubePlaybackDiagnostics.line,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (filmSources.isEmpty()) {
                                    Text(
                                        text = "Bu başlık için kaynak bulunamadı.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (!inPip && showSettingsSheet) {
                        RoomSettingsSheet(
                            room = room,
                            isHost = isHost,
                            isBusy = isBusy,
                            onDismiss = { showSettingsSheet = false },
                            onSaveSettings = { title, desc ->
                                viewModel.updateSettings(title, desc)
                                showSettingsSheet = false
                            },
                            onLeaveRoom = {
                                showSettingsSheet = false
                                viewModel.leaveRoom()
                            },
                            onDeleteRoom = {
                                showSettingsSheet = false
                                viewModel.deleteRoom()
                            }
                        )
                    }

                    if (!inPip && showInviteFriendsSheet) {
                        InviteFriendsSheet(
                            currentUserId = viewModel.currentUserId,
                            friends = acceptedFriends,
                            roomMemberUids = room.memberUids,
                            onDismiss = { showInviteFriendsSheet = false },
                            onInviteFriend = { friendship ->
                                viewModel.inviteFriendToRoom(friendship)
                            }
                        )
                    }

                    val targetMember = moderatingMember
                    if (targetMember != null && room.canModerateTarget(viewModel.currentUserId, targetMember.userId)) {
                        MemberModerationSheet(
                            room = room,
                            member = targetMember,
                            isActorHost = isHost,
                            isBusy = isBusy,
                            onDismiss = { moderatingMember = null },
                            onToggleModerator = {
                                moderatingMember = null
                                viewModel.toggleModerator(targetMember)
                            },
                            onToggleMute = {
                                moderatingMember = null
                                viewModel.toggleMuteMember(targetMember)
                            },
                            onKick = {
                                moderatingMember = null
                                viewModel.kickMember(targetMember)
                            }
                        )
                    }

                    val pendingMessage = messagePendingDelete
                    if (pendingMessage != null) {
                        AlertDialog(
                            onDismissRequest = { messagePendingDelete = null },
                            containerColor = ObsidianCard,
                            titleContentColor = MaterialTheme.colorScheme.onSurface,
                            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            title = { Text("Mesajı Sil") },
                            text = {
                                Text(
                                    text = "${pendingMessage.senderName} kullanıcısının mesajını odadan silmek istiyor musun?"
                                )
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        viewModel.deleteMessage(pendingMessage)
                                        messagePendingDelete = null
                                    }
                                ) {
                                    Text("Sil", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { messagePendingDelete = null }) {
                                    Text("Vazgeç")
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RoomTopHeader(
    room: Room,
    onBack: () -> Unit,
    onCopyCode: () -> Unit,
    onAddVideoClick: () -> Unit,
    onSettingsClick: () -> Unit
) {
    Surface(color = ObsidianSurface, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("room_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = room.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onCopyCode)
                            .padding(end = 4.dp)
                    ) {
                        Text(
                            text = room.roomCode,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = TealSync
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = stringResource(R.string.action_copy_code),
                            tint = TealSync,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                    Text(
                        text = "• ${room.memberCount} izleyici",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            IconButton(
                onClick = onSettingsClick,
                modifier = Modifier.testTag("room_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = stringResource(R.string.cd_room_settings),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun RoomVideoViewport(
    room: Room,
    canControl: Boolean,
    isFullscreen: Boolean,
    fullscreenLocked: Boolean = false,
    subtitlesEnabled: Boolean,
    onToggleSubtitles: () -> Unit,
    emojiBursts: List<EmojiBurstEvent>,
    onBurstFinished: (Long) -> Unit,
    onToggleFullscreen: () -> Unit,
    onTogglePlayPause: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onProgress: (Long, Long) -> Unit,
    onAddVideoClick: () -> Unit,
    filmSources: List<com.example.ui.viewmodel.RoomViewModel.FilmSourceOption> = emptyList(),
    currentSourceUrl: String = "",
    sourceStatusMessage: String? = null,
    onOpenSources: (() -> Unit)? = null,
    onTryNextSource: (() -> Unit)? = null,
    onControlsVisibilityChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_player_placeholder)
    } else null

    Box(modifier = modifier.background(ObsidianBg)) {
        if (room.mediaUrl.isBlank()) {
            Box(
                modifier = if (isFullscreen) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                }
            ) {
                AsyncImage(
                    model = R.drawable.img_player_placeholder,
                    contentDescription = stringResource(R.string.cd_player_placeholder),
                    placeholder = previewPainter,
                    error = previewPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color(0x550B0E14), Color(0xBB0B0E14)))),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VideoLibrary,
                            contentDescription = null,
                            tint = TealSync,
                            modifier = Modifier.size(38.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Henüz video seçilmedi",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = onAddVideoClick,
                            colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("empty_player_add_video_button")
                        ) {
                            Icon(Icons.Rounded.AddLink, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_add_link))
                        }
                    }
                }
            }
        } else if (room.sourceTypeEnum == VideoSourceType.YOUTUBE) {
            YouTubeDashPlayer(
                room = room,
                canControl = canControl,
                isFullscreen = isFullscreen,
                subtitlesEnabled = subtitlesEnabled,
                fullscreenLocked = fullscreenLocked,
                onToggleSubtitles = onToggleSubtitles,
                onToggleFullscreen = onToggleFullscreen,
                onTogglePlayPause = onTogglePlayPause,
                onSeekTo = onSeekTo,
                onProgress = onProgress,
                onControlsVisibilityChanged = onControlsVisibilityChanged,
                modifier = if (isFullscreen) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                }
            )
        } else if (WebEmbedHelper.isWebPlayerUrl(room.mediaUrl)) {
            WebVideoSyncPlayer(
                room = room,
                isFullscreen = isFullscreen,
                fullscreenLocked = fullscreenLocked,
                onToggleFullscreen = onToggleFullscreen,
                modifier = if (isFullscreen) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                }
            )
        } else {
            SenkronPlayer(
                room = room,
                canControl = canControl,
                isFullscreen = isFullscreen,
                subtitlesEnabled = subtitlesEnabled,
                fullscreenLocked = fullscreenLocked,
                onToggleSubtitles = onToggleSubtitles,
                onToggleFullscreen = onToggleFullscreen,
                onTogglePlayPause = onTogglePlayPause,
                onSeekTo = onSeekTo,
                onProgress = onProgress,
                onOpenSources = onOpenSources,
                onPlaybackFailed = onTryNextSource,
                onControlsVisibilityChanged = onControlsVisibilityChanged,
                modifier = if (isFullscreen) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                }
            )
        }

        // Full-viewport multi-particle emoji burst effect (non-blocking)
        if (!PipController.inPip.value) {
            EmojiBurstOverlay(
                bursts = emojiBursts,
                onBurstFinished = onBurstFinished,
                modifier = Modifier.matchParentSize()
            )
        }

        sourceStatusMessage?.let { msg ->
            Surface(
                color = Color(0xCC0B0E14),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun ReactionAndMediaStrip(
    room: Room,
    onReaction: (String) -> Unit,
    onCycleSpeed: () -> Unit,
    canControl: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ObsidianBg)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (room.mediaUrl.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = room.mediaTitle.ifBlank { "Video" },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                SourceTypeBadge(room.sourceTypeEnum)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LiveSyncPill(
                isPlaying = room.playing,
                label = if (room.playing) "Senkron" else "Durdu"
            )
            if (room.mediaUrl.isNotBlank()) {
                Surface(
                    color = ObsidianElevated,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(enabled = canControl, onClick = onCycleSpeed)
                ) {
                    Text(
                        text = "${room.playbackRate}x",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (canControl) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RoomSocialPanel(
    room: Room,
    currentTab: RoomTab,
    onTabChange: (RoomTab) -> Unit,
    messagesState: UiState<List<ChatMessage>>,
    queueState: UiState<List<QueueItem>>,
    membersState: UiState<List<RoomMember>>,
    currentUserId: String,
    canControl: Boolean,
    isHost: Boolean,
    isMuted: Boolean,
    canDeleteMessage: (ChatMessage) -> Boolean,
    memberPhotoByUid: Map<String, String>,
    onRequestDeleteMessage: (ChatMessage) -> Unit,
    onSendMessage: (String) -> Unit,
    onReaction: (String) -> Unit,
    onAddVideoClick: () -> Unit,
    onPlayQueueItem: (QueueItem) -> Unit,
    onRemoveQueueItem: (QueueItem) -> Unit,
    onInviteFriendsClick: () -> Unit,
    onCopyCode: () -> Unit,
    onCopyLink: () -> Unit,
    onShareInvite: () -> Unit,
    onModerateMember: (RoomMember) -> Unit,
    modifier: Modifier = Modifier
) {
    val queueCount = (queueState as? UiState.Success)?.data?.size ?: 0
    val membersCount = (membersState as? UiState.Success)?.data?.size ?: room.memberCount.toInt()

    Column(modifier = modifier.background(ObsidianBg)) {
        // Segmented pill tabs + circular "+" button matching reference layout
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = ObsidianCard,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RoomTab.entries.forEach { tab ->
                        val selected = currentTab == tab
                        val label = when (tab) {
                            RoomTab.CHAT -> "Sohbet"
                            RoomTab.QUEUE -> if (queueCount > 0) "Sıra $queueCount" else "Sıra"
                            RoomTab.MEMBERS -> "Üyeler { $membersCount }"
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (selected) Color(0xFF3E424B) else Color.Transparent)
                                .clickable { onTabChange(tab) }
                                .testTag("room_tab_${tab.name.lowercase()}")
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Surface(
                color = CoralPrimary,
                shape = CircleShape,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onAddVideoClick)
                    .testTag("room_tab_add_video_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.cd_add_video),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        when (currentTab) {
            RoomTab.CHAT -> ChatPanel(
                messagesState = messagesState,
                currentUserId = currentUserId,
                isMuted = isMuted,
                canDeleteMessage = canDeleteMessage,
                memberPhotoByUid = memberPhotoByUid,
                onRequestDeleteMessage = onRequestDeleteMessage,
                onSendMessage = onSendMessage,
                onReaction = onReaction,
                modifier = Modifier.weight(1f)
            )
            RoomTab.QUEUE -> QueuePanel(
                queueState = queueState,
                currentUserId = currentUserId,
                canControl = canControl,
                isHost = isHost,
                onAddVideoClick = onAddVideoClick,
                onPlayItem = onPlayQueueItem,
                onRemoveItem = onRemoveQueueItem,
                modifier = Modifier.weight(1f)
            )
            RoomTab.MEMBERS -> MembersPanel(
                room = room,
                membersState = membersState,
                currentUserId = currentUserId,
                onInviteFriendsClick = onInviteFriendsClick,
                onCopyCode = onCopyCode,
                onCopyLink = onCopyLink,
                onShareInvite = onShareInvite,
                onModerateMember = onModerateMember,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FullscreenOverlayChat(
    messagesState: UiState<List<ChatMessage>>,
    currentUserId: String,
    memberPhotoByUid: Map<String, String>,
    isImeVisible: Boolean,
    isMuted: Boolean,
    autoFocusInput: Boolean,
    onAutoFocusConsumed: () -> Unit,
    canDeleteMessage: (ChatMessage) -> Boolean,
    onRequestDeleteMessage: (ChatMessage) -> Unit,
    onSendMessage: (String) -> Unit,
    onReaction: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var draft by remember { mutableStateOf("") }
    var showEmojiBar by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    val chatMessages = (messagesState as? UiState.Success)?.data
        ?.filter { it.kindEnum == MessageKind.CHAT }
        ?.takeLast(25)
        ?: emptyList()

    LaunchedEffect(chatMessages.size, isImeVisible) {
        if (chatMessages.isNotEmpty()) {
            listState.animateScrollToItem(chatMessages.lastIndex)
        }
    }

    LaunchedEffect(autoFocusInput, isMuted) {
        if (autoFocusInput && !isMuted) {
            delay(160L)
            runCatching { focusRequester.requestFocus() }
            keyboardController?.show()
            onAutoFocusConsumed()
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(if (isImeVisible) 6.dp else 8.dp)
    ) {
        if (chatMessages.isNotEmpty()) {
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = if (isImeVisible) 76.dp else 210.dp)
            ) {
                items(
                    count = chatMessages.size,
                    key = { chatMessages[it].id }
                ) { index ->
                    val msg = chatMessages[index]
                    val prev = chatMessages.getOrNull(index - 1)
                    val isMine = msg.senderId == currentUserId
                    val showSenderHeader = prev == null || prev.senderId != msg.senderId
                    val photoUrl = msg.senderPhotoUrl ?: memberPhotoByUid[msg.senderId]
                    val deletable = canDeleteMessage(msg)

                    val bubbleClickModifier = if (deletable) {
                        Modifier.combinedClickable(
                            onClick = {},
                            onLongClick = { onRequestDeleteMessage(msg) }
                        )
                    } else {
                        Modifier
                    }

                    if (isMine) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (showSenderHeader) 4.dp else 0.dp),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.Top
                        ) {
                            Surface(
                                color = Color(0xE6FF6B5B),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .widthIn(max = 260.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .then(bubbleClickModifier)
                            ) {
                                Text(
                                    text = msg.text,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = Color(0xFF111318),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            if (showSenderHeader) {
                                UserAvatar(
                                    displayName = msg.senderName,
                                    photoUrl = photoUrl,
                                    size = 24.dp
                                )
                            } else {
                                Spacer(modifier = Modifier.width(24.dp))
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (showSenderHeader) 4.dp else 0.dp),
                            horizontalArrangement = Arrangement.Start,
                            verticalAlignment = Alignment.Top
                        ) {
                            if (showSenderHeader) {
                                UserAvatar(
                                    displayName = msg.senderName,
                                    photoUrl = photoUrl,
                                    size = 24.dp,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            } else {
                                Spacer(modifier = Modifier.width(24.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Column(horizontalAlignment = Alignment.Start) {
                                if (showSenderHeader) {
                                    Text(
                                        text = msg.senderName,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = senderAccentColor(msg.senderId),
                                        maxLines = 1,
                                        modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)
                                    )
                                }
                                Surface(
                                    color = Color(0xB80D1017),
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier
                                        .widthIn(max = 260.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .then(bubbleClickModifier)
                                ) {
                                    Text(
                                        text = msg.text,
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (!isMuted) {
            AnimatedVisibility(
                visible = showEmojiBar,
                enter = fadeIn() + scaleIn(initialScale = 0.92f),
                exit = fadeOut() + scaleOut(targetScale = 0.92f)
            ) {
                Surface(
                    color = Color(0xBA0D1017),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.14f))
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        FullscreenReactions.forEach { emoji ->
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        onReaction(emoji)
                                        showEmojiBar = false
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(text = emoji, fontSize = 20.sp)
                            }
                        }
                    }
                }
            }

            // Floating pill composer: [🙂] [Mesaj...] [↑] [×]
            Surface(
                color = Color(0xF0151822),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isImeVisible) CoralPrimary.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.16f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp)
                ) {
                    IconButton(
                        onClick = { showEmojiBar = !showEmojiBar },
                        modifier = Modifier.testTag("fullscreen_overlay_emoji_toggle")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mood,
                            contentDescription = "Emoji seç",
                            tint = if (showEmojiBar) CoralPrimary else Color.White.copy(alpha = 0.78f),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 10.dp)
                    ) {
                        if (draft.isEmpty()) {
                            Text(
                                text = "Mesaj yaz...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.55f)
                            )
                        }
                        BasicTextField(
                            value = draft,
                            onValueChange = { if (it.length <= 1000) draft = it },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (draft.isNotBlank()) {
                                        onSendMessage(draft)
                                        draft = ""
                                    }
                                }
                            ),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                            cursorBrush = SolidColor(CoralPrimary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .onPreviewKeyEvent { keyEvent ->
                                    if (keyEvent.type == KeyEventType.KeyDown &&
                                        (keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter)
                                    ) {
                                        if (draft.isNotBlank()) {
                                            onSendMessage(draft)
                                            draft = ""
                                        }
                                        true
                                    } else {
                                        false
                                    }
                                }
                                .testTag("fullscreen_chat_message_input")
                        )
                    }

                    Surface(
                        color = if (draft.isNotBlank()) CoralPrimary else Color.White.copy(alpha = 0.12f),
                        shape = CircleShape,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(enabled = draft.isNotBlank()) {
                                onSendMessage(draft)
                                draft = ""
                            }
                            .testTag("fullscreen_chat_send_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowUpward,
                                contentDescription = stringResource(R.string.cd_send_message),
                                tint = if (draft.isNotBlank()) Color(0xFF111318) else Color.White.copy(alpha = 0.55f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("close_fullscreen_chat_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Sohbeti kapat",
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        } else {
            Surface(
                color = Color(0xE8151822),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, CoralPrimary.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 14.dp, end = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MicOff,
                        contentDescription = null,
                        tint = CoralPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Sohbette susturuldun.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.9f),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("close_fullscreen_chat_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Sohbeti kapat",
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatPanel(
    messagesState: UiState<List<ChatMessage>>,
    currentUserId: String,
    isMuted: Boolean,
    canDeleteMessage: (ChatMessage) -> Boolean,
    memberPhotoByUid: Map<String, String>,
    onRequestDeleteMessage: (ChatMessage) -> Unit,
    onSendMessage: (String) -> Unit,
    onReaction: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var draft by remember { mutableStateOf("") }
    var showEmojiTray by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val chatMessages = (messagesState as? UiState.Success)?.data
        ?.filter { it.kindEnum != MessageKind.REACTION }
        ?: emptyList()

    LaunchedEffect(chatMessages.size) {
        if (chatMessages.isNotEmpty()) {
            listState.animateScrollToItem(chatMessages.lastIndex)
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (messagesState) {
                is UiState.Loading -> {
                    CircularProgressIndicator(
                        color = TealSync,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                is UiState.Error -> {
                    Text(
                        text = messagesState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(16.dp)
                    )
                }
                is UiState.Success -> {
                    if (chatMessages.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Forum,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.empty_chat_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.empty_chat_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(
                                count = chatMessages.size,
                                key = { chatMessages[it].id }
                            ) { index ->
                                val msg = chatMessages[index]
                                val prev = chatMessages.getOrNull(index - 1)
                                val showSenderHeader = prev == null ||
                                    prev.kindEnum == MessageKind.SYSTEM ||
                                    prev.senderId != msg.senderId
                                ChatMessageRow(
                                    message = msg,
                                    photoUrl = msg.senderPhotoUrl ?: memberPhotoByUid[msg.senderId],
                                    isMine = msg.senderId == currentUserId,
                                    showSenderHeader = showSenderHeader,
                                    canDelete = canDeleteMessage(msg),
                                    onLongClickDelete = { onRequestDeleteMessage(msg) }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isMuted) {
            Surface(
                color = ObsidianCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, CoralPrimary.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MicOff,
                        contentDescription = null,
                        tint = CoralPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Bu odada moderatör tarafından susturuldun.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            AnimatedVisibility(
                visible = showEmojiTray,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 }
            ) {
                Surface(
                    color = ObsidianCard,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        QuickReactions.forEach { emoji ->
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        onReaction(emoji)
                                        showEmojiTray = false
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(text = emoji, fontSize = 22.sp)
                            }
                        }
                    }
                }
            }

            // Sleek pill composer matching reference: [🙂]  [Mesaj yaz...]  [↑]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ObsidianBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = if (showEmojiTray) CoralPrimary else ObsidianCard,
                    shape = CircleShape,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { showEmojiTray = !showEmojiTray }
                        .testTag("chat_emoji_picker_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Mood,
                            contentDescription = "Emoji seç",
                            tint = if (showEmojiTray) Color(0xFF111318) else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Surface(
                    color = ObsidianCard,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
                    ) {
                        if (draft.isEmpty()) {
                            Text(
                                text = "Mesaj yaz...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        BasicTextField(
                            value = draft,
                            onValueChange = { if (it.length <= 1000) draft = it },
                            maxLines = 3,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (draft.isNotBlank()) {
                                        onSendMessage(draft)
                                        draft = ""
                                    }
                                }
                            ),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(CoralPrimary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onPreviewKeyEvent { keyEvent ->
                                    if (keyEvent.type == KeyEventType.KeyDown &&
                                        !keyEvent.isShiftPressed &&
                                        (keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter)
                                    ) {
                                        if (draft.isNotBlank()) {
                                            onSendMessage(draft)
                                            draft = ""
                                        }
                                        true
                                    } else {
                                        false
                                    }
                                }
                                .testTag("chat_message_input")
                        )
                    }
                }

                Surface(
                    color = if (draft.isNotBlank()) CoralPrimary else ObsidianCard,
                    shape = CircleShape,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = draft.isNotBlank()) {
                            onSendMessage(draft)
                            draft = ""
                        }
                        .testTag("chat_send_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = stringResource(R.string.cd_send_message),
                            tint = if (draft.isNotBlank()) Color(0xFF111318) else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatMessageRow(
    message: ChatMessage,
    photoUrl: String?,
    isMine: Boolean,
    showSenderHeader: Boolean,
    canDelete: Boolean,
    onLongClickDelete: () -> Unit
) {
    if (message.kindEnum == MessageKind.SYSTEM) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = ObsidianCard,
                shape = RoundedCornerShape(999.dp)
            ) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }
        return
    }

    val bubbleModifier = Modifier
        .widthIn(max = 250.dp)
        .clip(RoundedCornerShape(20.dp))
        .then(
            if (canDelete) {
                Modifier.combinedClickable(
                    onClick = {},
                    onLongClick = onLongClickDelete
                )
            } else {
                Modifier
            }
        )

    if (isMine) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (showSenderHeader) 6.dp else 0.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.Top
        ) {
            Surface(
                color = Color(0xFFFF6B5B),
                shape = RoundedCornerShape(20.dp),
                modifier = bubbleModifier
            ) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium
                    ),
                    color = Color(0xFF111318),
                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (showSenderHeader) {
                UserAvatar(
                    displayName = message.senderName,
                    photoUrl = photoUrl,
                    size = 28.dp
                )
            } else {
                Spacer(modifier = Modifier.width(28.dp))
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (showSenderHeader) 6.dp else 0.dp),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.Top
        ) {
            if (showSenderHeader) {
                UserAvatar(
                    displayName = message.senderName,
                    photoUrl = photoUrl,
                    size = 28.dp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            } else {
                Spacer(modifier = Modifier.width(28.dp))
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.Start) {
                if (showSenderHeader) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = senderAccentColor(message.senderId),
                        maxLines = 1,
                        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
                    )
                }
                Surface(
                    color = Color(0xFF23262E),
                    shape = RoundedCornerShape(20.dp),
                    modifier = bubbleModifier
                ) {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun QueuePanel(
    queueState: UiState<List<QueueItem>>,
    currentUserId: String,
    canControl: Boolean,
    isHost: Boolean,
    onAddVideoClick: () -> Unit,
    onPlayItem: (QueueItem) -> Unit,
    onRemoveItem: (QueueItem) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        when (queueState) {
            is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CoralPrimary)
                }
            }
            is UiState.Error -> {
                Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                    Text(queueState.message, color = MaterialTheme.colorScheme.error)
                }
            }
            is UiState.Success -> {
                if (queueState.data.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlaylistPlay,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.empty_queue_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.empty_queue_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = onAddVideoClick,
                            colors = ButtonDefaults.buttonColors(containerColor = TealSync),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.AddLink, null, Modifier.size(18.dp), tint = ObsidianBg)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_add_link), color = ObsidianBg, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(queueState.data, key = { it.id }) { item ->
                            Surface(
                                color = ObsidianCard,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val qThumb = item.backdropUrl?.takeIf { it.isNotBlank() }
                                        ?: item.posterUrl?.takeIf { it.isNotBlank() }
                                    if (qThumb != null) {
                                        AsyncImage(
                                            model = qThumb,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(56.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        SourceTypeBadge(item.sourceTypeEnum)
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Ekleyen: ${item.addedByName}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    if (canControl) {
                                        IconButton(onClick = { onPlayItem(item) }) {
                                            Icon(
                                                imageVector = Icons.Rounded.PlayArrow,
                                                contentDescription = stringResource(R.string.action_play_now),
                                                tint = TealSync
                                            )
                                        }
                                    }
                                    if (isHost || canControl || item.addedByUid == currentUserId) {
                                        IconButton(onClick = { onRemoveItem(item) }) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = stringResource(R.string.cd_remove_queue),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MembersPanel(
    room: Room,
    membersState: UiState<List<RoomMember>>,
    currentUserId: String,
    onInviteFriendsClick: () -> Unit,
    onCopyCode: () -> Unit,
    onCopyLink: () -> Unit,
    onShareInvite: () -> Unit,
    onModerateMember: (RoomMember) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        when (membersState) {
            is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = VioletRoom)
                }
            }
            is UiState.Error -> {
                Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                    Text(membersState.message, color = MaterialTheme.colorScheme.error)
                }
            }
            is UiState.Success -> {
                val members = membersState.data
                LazyColumn(
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                color = ObsidianCard,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable(onClick = onInviteFriendsClick)
                                    .testTag("room_invite_friends_button")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        color = CoralPrimaryContainer,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.PersonAdd,
                                                contentDescription = null,
                                                tint = CoralPrimary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = stringResource(R.string.action_invite_friend),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = CoralPrimary
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    color = ObsidianCard,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, BorderSubtle),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable(onClick = onCopyLink)
                                        .testTag("members_copy_link_button")
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Link,
                                            contentDescription = null,
                                            tint = TealSync,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = "Link",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            color = TealSync,
                                            maxLines = 1
                                        )
                                    }
                                }

                                Surface(
                                    color = ObsidianCard,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, BorderSubtle),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable(onClick = onCopyCode)
                                        .testTag("members_copy_code_button")
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = room.roomCode,
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1
                                        )
                                    }
                                }

                                Surface(
                                    color = TealSyncContainer,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable(onClick = onShareInvite)
                                        .testTag("members_share_invite_button")
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Share,
                                            contentDescription = null,
                                            tint = TealSync,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = "Paylaş",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = TealSync,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            text = "ODADAKİLER, ${members.size}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }

                    item {
                        Surface(
                            color = ObsidianCard,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                members.forEachIndexed { idx, member ->
                                    val role = room.roleOf(member.userId)
                                    val isMutedMember = room.isUserMuted(member.userId)
                                    val canModerateThis = room.canModerateTarget(currentUserId, member.userId)
                                    val isMe = member.userId == currentUserId
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(
                                                if (canModerateThis) {
                                                    Modifier.clickable { onModerateMember(member) }
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .padding(start = 14.dp, end = if (canModerateThis) 4.dp else 14.dp, top = 10.dp, bottom = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box {
                                            UserAvatar(
                                                displayName = member.displayName,
                                                photoUrl = member.photoUrl,
                                                size = 40.dp
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .size(11.dp)
                                                    .clip(CircleShape)
                                                    .background(ObsidianCard)
                                                    .padding(2.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xFF22C55E))
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = buildAnnotatedString {
                                                    withStyle(
                                                        SpanStyle(
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            fontWeight = FontWeight.Medium
                                                        )
                                                    ) {
                                                        append(member.displayName)
                                                    }
                                                    if (isMe) {
                                                        withStyle(
                                                            SpanStyle(
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        ) {
                                                            append(" (Sen)")
                                                        }
                                                    }
                                                },
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (isMutedMember) {
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.MicOff,
                                                        contentDescription = null,
                                                        tint = CoralPrimary,
                                                        modifier = Modifier.size(12.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(
                                                        text = "Susturuldu",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = CoralPrimary
                                                    )
                                                }
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        val roleContainer = when (role) {
                                            MemberRole.HOST -> CoralPrimaryContainer
                                            MemberRole.MODERATOR -> VioletRoom.copy(alpha = 0.2f)
                                            MemberRole.MEMBER -> TealSyncContainer
                                        }
                                        val roleTint = when (role) {
                                            MemberRole.HOST -> CoralPrimary
                                            MemberRole.MODERATOR -> VioletRoom
                                            MemberRole.MEMBER -> TealSync
                                        }
                                        Surface(
                                            color = roleContainer,
                                            shape = RoundedCornerShape(999.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            ) {
                                                if (role == MemberRole.MODERATOR) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Shield,
                                                        contentDescription = null,
                                                        tint = roleTint,
                                                        modifier = Modifier.size(12.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                }
                                                Text(
                                                    text = role.labelTr,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = roleTint
                                                )
                                            }
                                        }
                                        if (canModerateThis) {
                                            IconButton(
                                                onClick = { onModerateMember(member) },
                                                modifier = Modifier.testTag("member_moderate_${member.userId}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.MoreVert,
                                                    contentDescription = "Üyeyi yönet",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                    if (idx < members.lastIndex) {
                                        HorizontalDivider(
                                            color = BorderSubtle.copy(alpha = 0.6f),
                                            thickness = 0.5.dp,
                                            modifier = Modifier.padding(start = 66.dp, end = 14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
