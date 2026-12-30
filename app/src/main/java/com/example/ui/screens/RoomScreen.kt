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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.example.ui.audio.WaterDropSoundPlayer
import com.example.ui.components.EmojiBurstEvent
import com.example.ui.components.EmojiBurstOverlay
import com.example.ui.components.LiveSyncPill
import com.example.ui.components.SourceTypeBadge
import com.example.ui.components.UserAvatar
import com.example.ui.player.DirectVideoPlayer
import com.example.ui.player.YouTubeSyncPlayer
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

private enum class RoomTab(val label: String) {
    CHAT("Sohbet"),
    QUEUE("Sıra"),
    MEMBERS("Üyeler")
}

private val QuickReactions = listOf("🔥", "😂", "❤️", "😮", "👏")
private val FullscreenReactions = listOf("🔥", "😂", "❤️", "😮", "👏", "🎉", "😍")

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

    var currentTab by remember { mutableStateOf(RoomTab.CHAT) }
    var isFullscreen by remember { mutableStateOf(false) }
    var subtitlesEnabled by remember { mutableStateOf(false) }
    var showFullscreenChat by remember { mutableStateOf(false) }
    var showFullscreenEmojiPicker by remember { mutableStateOf(false) }
    var autoFocusFullscreenChat by remember { mutableStateOf(false) }
    var incomingBubble by remember { mutableStateOf<Pair<ChatMessage, Long>?>(null) }
    var showAddVideoSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showInviteFriendsSheet by remember { mutableStateOf(false) }
    var activeEmojiBursts by remember { mutableStateOf<List<EmojiBurstEvent>>(emptyList()) }

    val waterDropPlayer = remember(context) { WaterDropSoundPlayer(context.applicationContext) }
    val latestIsFullscreen by rememberUpdatedState(isFullscreen)
    val latestShowFullscreenChat by rememberUpdatedState(showFullscreenChat)

    val view = LocalView.current
    val activity = remember(context) { context.findActivity() }

    fun setFullscreen(target: Boolean) {
        if (isFullscreen == target) return
        isFullscreen = target
        if (!target) {
            showFullscreenChat = false
            showFullscreenEmojiPicker = false
            autoFocusFullscreenChat = false
            incomingBubble = null
        }
        applyFullscreenOrientation(activity, view, target)
    }

    // Keep system bars hidden and promote landscape lock to sensorLandscape so tilting flips left/right
    LaunchedEffect(isFullscreen) {
        if (!isFullscreen) {
            showFullscreenChat = false
            showFullscreenEmojiPicker = false
            autoFocusFullscreenChat = false
            incomingBubble = null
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
            showFullscreenChat -> showFullscreenChat = false
            isFullscreen -> setFullscreen(false)
            else -> onBack()
        }
    }

    LaunchedEffect(incomingBubble?.second) {
        if (incomingBubble != null) {
            delay(5500L)
            incomingBubble = null
        }
    }

    // Temporary test helper (remove when user confirms notification sound & bubble)
    fun triggerTestNotification() {
        viewModel.sendChatMessage("Test")
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is RoomEvent.CloseRoom -> onBack()
                is RoomEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is RoomEvent.FloatingReaction -> {
                    activeEmojiBursts = (activeEmojiBursts + EmojiBurstEvent(event.id, event.emoji)).takeLast(6)
                }
                is RoomEvent.NewChatMessage -> {
                    scope.launch { waterDropPlayer.play() }
                    if (latestIsFullscreen && !latestShowFullscreenChat) {
                        incomingBubble = event.message to event.eventId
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

    fun shareInvite(room: Room) {
        val shareText = "Senkron'da '${room.title}' odasına katıl! Oda kodu: ${room.roomCode}"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "Oda davetini paylaş"))
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) { _ ->
        when (val state = roomState) {
            is UiState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = CoralPrimary)
                }
            }
            is UiState.Error -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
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
                            .windowInsetsPadding(WindowInsets.safeDrawing)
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
                    val isHost = room.hostId == viewModel.currentUserId
                    val canControl = room.canControl(viewModel.currentUserId)

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(ObsidianBg)
                    ) {
                        // Single persistent player tree — never destroyed/recreated on fullscreen toggle
                        BoxWithConstraints(
                            modifier = if (isFullscreen) {
                                Modifier.fillMaxSize()
                            } else {
                                Modifier
                                    .fillMaxSize()
                                    .windowInsetsPadding(WindowInsets.statusBars)
                                    .windowInsetsPadding(WindowInsets.navigationBars)
                            }
                        ) {
                            val isWide = !isFullscreen && maxWidth >= 760.dp

                            Row(modifier = Modifier.fillMaxSize()) {
                                Column(
                                    modifier = Modifier
                                        .weight(if (isWide) 1.35f else 1f)
                                        .fillMaxHeight()
                                ) {
                                    if (!isFullscreen) {
                                        RoomTopHeader(
                                            room = room,
                                            onBack = onBack,
                                            onCopyCode = { copyRoomCode(room.roomCode) },
                                            onAddVideoClick = { showAddVideoSheet = true },
                                            onTestNotificationClick = { triggerTestNotification() },
                                            onSettingsClick = { showSettingsSheet = true }
                                        )
                                    }

                                    key("room_video_viewport") {
                                        RoomVideoViewport(
                                            room = room,
                                            canControl = canControl,
                                            isFullscreen = isFullscreen,
                                            subtitlesEnabled = subtitlesEnabled,
                                            onToggleSubtitles = { subtitlesEnabled = !subtitlesEnabled },
                                            emojiBursts = activeEmojiBursts,
                                            onBurstFinished = { id ->
                                                activeEmojiBursts = activeEmojiBursts.filterNot { it.id == id }
                                            },
                                            onToggleFullscreen = { setFullscreen(!isFullscreen) },
                                            onTogglePlayPause = { viewModel.togglePlayPause(it) },
                                            onSeekTo = { viewModel.seekTo(it) },
                                            onProgress = { pos, dur -> viewModel.updateLocalProgress(pos, dur) },
                                            onAddVideoClick = { showAddVideoSheet = true },
                                            modifier = if (isFullscreen || isWide) {
                                                Modifier
                                                    .fillMaxWidth()
                                                    .weight(1f)
                                            } else {
                                                Modifier.fillMaxWidth()
                                            }
                                        )
                                    }

                                    if (!isFullscreen) {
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

                                    if (!isFullscreen && !isWide) {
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
                                            onSendMessage = { viewModel.sendChatMessage(it) },
                                            onAddVideoClick = { showAddVideoSheet = true },
                                            onPlayQueueItem = { viewModel.playFromQueue(it) },
                                            onRemoveQueueItem = { viewModel.removeFromQueue(it) },
                                            onInviteFriendsClick = { showInviteFriendsSheet = true },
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
                                        onSendMessage = { viewModel.sendChatMessage(it) },
                                        onAddVideoClick = { showAddVideoSheet = true },
                                        onPlayQueueItem = { viewModel.playFromQueue(it) },
                                        onRemoveQueueItem = { viewModel.removeFromQueue(it) },
                                        onInviteFriendsClick = { showInviteFriendsSheet = true },
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                    )
                                }
                            }
                        }

                        if (isFullscreen) {
                            // Fullscreen top-left minimal speech bubble for incoming chat messages
                            val bubbleMessage = incomingBubble?.first
                            AnimatedVisibility(
                                visible = bubbleMessage != null && !showFullscreenChat,
                                enter = fadeIn() + scaleIn(initialScale = 0.88f),
                                exit = fadeOut() + scaleOut(targetScale = 0.92f),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .windowInsetsPadding(WindowInsets.safeDrawing)
                                    .padding(top = 12.dp, start = 14.dp, end = 14.dp)
                            ) {
                                if (bubbleMessage != null) {
                                    val bubbleShape = RoundedCornerShape(
                                        topStart = 18.dp,
                                        topEnd = 18.dp,
                                        bottomEnd = 18.dp,
                                        bottomStart = 4.dp
                                    )
                                    Surface(
                                        color = Color(0xDD11151E),
                                        shape = bubbleShape,
                                        shadowElevation = 6.dp,
                                        border = BorderStroke(1.dp, TealSync.copy(alpha = 0.6f)),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .widthIn(min = 64.dp, max = 270.dp)
                                            .clip(bubbleShape)
                                            .clickable {
                                                incomingBubble = null
                                                showFullscreenEmojiPicker = false
                                                showFullscreenChat = true
                                                autoFocusFullscreenChat = true
                                            }
                                            .testTag("fullscreen_message_bubble")
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.CenterStart,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                                        ) {
                                            Text(
                                                text = bubbleMessage.text,
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontWeight = FontWeight.Medium
                                                ),
                                                color = Color.White,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }

                            // Fullscreen floating Emoji & Chat buttons (top-right, clear of bottom controls)
                            if (!showFullscreenChat) {
                                Column(
                                    horizontalAlignment = Alignment.End,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .windowInsetsPadding(WindowInsets.safeDrawing)
                                        .padding(top = 12.dp, end = 14.dp)
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        // Temporary test button (remove when user confirms notification & bubble)
                                        Surface(
                                            color = Color(0xBB161B26),
                                            shape = RoundedCornerShape(999.dp),
                                            border = BorderStroke(1.dp, TealSync.copy(alpha = 0.7f)),
                                            modifier = Modifier
                                                .height(48.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .clickable { triggerTestNotification() }
                                                .testTag("fullscreen_test_notification_button")
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 12.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.NotificationsActive,
                                                    contentDescription = "Test bildirimi gönder",
                                                    tint = TealSync,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(5.dp))
                                                Text(
                                                    text = "Test",
                                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                    color = TealSync
                                                )
                                            }
                                        }

                                        Surface(
                                            color = if (showFullscreenEmojiPicker) CoralPrimary else Color(0xBB161B26),
                                            shape = RoundedCornerShape(999.dp),
                                            border = BorderStroke(
                                                1.dp,
                                                if (showFullscreenEmojiPicker) CoralPrimary else BorderSubtle
                                            ),
                                            modifier = Modifier
                                                .height(48.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .clickable {
                                                    showFullscreenEmojiPicker = !showFullscreenEmojiPicker
                                                    if (showFullscreenEmojiPicker) showFullscreenChat = false
                                                }
                                                .testTag("fullscreen_emoji_button")
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 14.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Mood,
                                                    contentDescription = "Emoji gönder",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "Emoji",
                                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                    color = Color.White
                                                )
                                            }
                                        }

                                        Surface(
                                            color = if (showFullscreenChat) TealSync else Color(0xBB161B26),
                                            shape = RoundedCornerShape(999.dp),
                                            border = BorderStroke(
                                                1.dp,
                                                if (showFullscreenChat) TealSync else BorderSubtle
                                            ),
                                            modifier = Modifier
                                                .height(48.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .clickable {
                                                    showFullscreenChat = !showFullscreenChat
                                                    if (showFullscreenChat) showFullscreenEmojiPicker = false
                                                }
                                                .testTag("fullscreen_chat_button")
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 14.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Forum,
                                                    contentDescription = "Sohbeti aç",
                                                    tint = if (showFullscreenChat) ObsidianBg else Color.White,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "Sohbet",
                                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                    color = if (showFullscreenChat) ObsidianBg else Color.White
                                                )
                                            }
                                        }
                                    }

                                    AnimatedVisibility(
                                        visible = showFullscreenEmojiPicker,
                                        enter = fadeIn() + scaleIn(initialScale = 0.9f),
                                        exit = fadeOut() + scaleOut(targetScale = 0.9f),
                                        modifier = Modifier.padding(top = 8.dp)
                                    ) {
                                        Surface(
                                            color = Color(0xDD11151E),
                                            shape = RoundedCornerShape(20.dp),
                                            border = BorderStroke(1.dp, CoralPrimary.copy(alpha = 0.45f))
                                        ) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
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

                            // Slide-in translucent chat overlay in fullscreen
                            AnimatedVisibility(
                                visible = showFullscreenChat,
                                enter = fadeIn() + slideInHorizontally { it },
                                exit = fadeOut() + slideOutHorizontally { it },
                                modifier = Modifier.align(Alignment.CenterEnd)
                            ) {
                                Surface(
                                    color = Color(0xE60E121A),
                                    border = BorderStroke(1.dp, BorderSubtle),
                                    modifier = Modifier
                                        .width(330.dp)
                                        .fillMaxHeight()
                                        .windowInsetsPadding(WindowInsets.safeDrawing)
                                ) {
                                    Column(modifier = Modifier.fillMaxSize()) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(ObsidianSurface.copy(alpha = 0.9f))
                                                .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Forum,
                                                    contentDescription = null,
                                                    tint = TealSync,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = "Canlı Sohbet",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = Color.White
                                                )
                                            }
                                            IconButton(
                                                onClick = { showFullscreenChat = false },
                                                modifier = Modifier.testTag("close_fullscreen_chat_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = "Sohbeti kapat",
                                                    tint = Color.White
                                                )
                                            }
                                        }

                                        ChatPanel(
                                            messagesState = messagesState,
                                            currentUserId = viewModel.currentUserId,
                                            onSendMessage = { viewModel.sendChatMessage(it) },
                                            autoFocusInput = autoFocusFullscreenChat,
                                            onAutoFocusConsumed = { autoFocusFullscreenChat = false },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (showAddVideoSheet) {
                        AddVideoSheet(
                            canPlayImmediately = canControl,
                            isBusy = isBusy,
                            onDismiss = { showAddVideoSheet = false },
                            onPlayNow = { url, title ->
                                viewModel.setMediaAndPlay(url, title)
                                showAddVideoSheet = false
                            },
                            onAddToQueue = { url, title ->
                                viewModel.addVideoToQueue(url, title)
                                showAddVideoSheet = false
                            }
                        )
                    }

                    if (showSettingsSheet) {
                        RoomSettingsSheet(
                            room = room,
                            isHost = isHost,
                            isBusy = isBusy,
                            onDismiss = { showSettingsSheet = false },
                            onCopyCode = { copyRoomCode(room.roomCode) },
                            onShareInvite = { shareInvite(room) },
                            onSaveSettings = { title, desc, mode ->
                                viewModel.updateSettings(title, desc, mode)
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

                    if (showInviteFriendsSheet) {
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
    onTestNotificationClick: () -> Unit,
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

            // Temporary test button (remove when user confirms notification sound)
            IconButton(
                onClick = onTestNotificationClick,
                modifier = Modifier.testTag("room_test_notification_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = "Bildirim sesini test et",
                    tint = TealSync
                )
            }

            IconButton(
                onClick = onAddVideoClick,
                modifier = Modifier.testTag("room_add_video_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddLink,
                    contentDescription = stringResource(R.string.cd_add_video),
                    tint = CoralPrimary
                )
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
    subtitlesEnabled: Boolean,
    onToggleSubtitles: () -> Unit,
    emojiBursts: List<EmojiBurstEvent>,
    onBurstFinished: (Long) -> Unit,
    onToggleFullscreen: () -> Unit,
    onTogglePlayPause: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onProgress: (Long, Long) -> Unit,
    onAddVideoClick: () -> Unit,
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
            YouTubeSyncPlayer(
                room = room,
                canControl = canControl,
                isFullscreen = isFullscreen,
                subtitlesEnabled = subtitlesEnabled,
                onToggleSubtitles = onToggleSubtitles,
                onToggleFullscreen = onToggleFullscreen,
                onTogglePlayPause = onTogglePlayPause,
                onSeekTo = onSeekTo,
                onProgress = onProgress,
                modifier = if (isFullscreen) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                }
            )
        } else {
            DirectVideoPlayer(
                room = room,
                canControl = canControl,
                isFullscreen = isFullscreen,
                subtitlesEnabled = subtitlesEnabled,
                onToggleSubtitles = onToggleSubtitles,
                onToggleFullscreen = onToggleFullscreen,
                onTogglePlayPause = onTogglePlayPause,
                onSeekTo = onSeekTo,
                onProgress = onProgress,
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
        EmojiBurstOverlay(
            bursts = emojiBursts,
            onBurstFinished = onBurstFinished,
            modifier = Modifier.matchParentSize()
        )
    }
}

@Composable
private fun ReactionAndMediaStrip(
    room: Room,
    onReaction: (String) -> Unit,
    onCycleSpeed: () -> Unit,
    canControl: Boolean
) {
    Surface(
        color = ObsidianCard,
        border = BorderStroke(0.5.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                LiveSyncPill(
                    isPlaying = room.playing,
                    label = if (room.playing) "SENKRON" else "DURDU"
                )
                if (room.mediaUrl.isNotBlank()) {
                    Surface(
                        color = ObsidianElevated,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = canControl, onClick = onCycleSpeed)
                    ) {
                        Text(
                            text = "${room.playbackRate}x",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (canControl) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                QuickReactions.forEach { emoji ->
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable { onReaction(emoji) }
                            .testTag("reaction_button_$emoji"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(text = emoji, fontSize = 18.sp)
                    }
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
    onSendMessage: (String) -> Unit,
    onAddVideoClick: () -> Unit,
    onPlayQueueItem: (QueueItem) -> Unit,
    onRemoveQueueItem: (QueueItem) -> Unit,
    onInviteFriendsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val queueCount = (queueState as? UiState.Success)?.data?.size ?: 0
    val membersCount = (membersState as? UiState.Success)?.data?.size ?: room.memberCount.toInt()

    Column(modifier = modifier.background(ObsidianBg)) {
        // Sleek segmented tab strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ObsidianSurface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RoomTab.entries.forEach { tab ->
                val selected = currentTab == tab
                val label = when (tab) {
                    RoomTab.CHAT -> "Sohbet"
                    RoomTab.QUEUE -> if (queueCount > 0) "Sıra ($queueCount)" else "Sıra"
                    RoomTab.MEMBERS -> "Üyeler ($membersCount)"
                }
                val icon = when (tab) {
                    RoomTab.CHAT -> Icons.Rounded.Forum
                    RoomTab.QUEUE -> Icons.Rounded.PlaylistPlay
                    RoomTab.MEMBERS -> Icons.Rounded.Group
                }
                Surface(
                    color = if (selected) CoralPrimaryContainer else ObsidianCard,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (selected) CoralPrimary.copy(alpha = 0.5f) else BorderSubtle),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onTabChange(tab) }
                        .testTag("room_tab_${tab.name.lowercase()}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (selected) CoralPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (selected) CoralPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        when (currentTab) {
            RoomTab.CHAT -> ChatPanel(
                messagesState = messagesState,
                currentUserId = currentUserId,
                onSendMessage = onSendMessage,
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
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ChatPanel(
    messagesState: UiState<List<ChatMessage>>,
    currentUserId: String,
    onSendMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    autoFocusInput: Boolean = false,
    onAutoFocusConsumed: () -> Unit = {}
) {
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    val chatMessages = (messagesState as? UiState.Success)?.data
        ?.filter { it.kindEnum != MessageKind.REACTION }
        ?: emptyList()

    LaunchedEffect(chatMessages.size) {
        if (chatMessages.isNotEmpty()) {
            listState.animateScrollToItem(chatMessages.lastIndex)
        }
    }

    LaunchedEffect(autoFocusInput) {
        if (autoFocusInput) {
            delay(180L)
            runCatching { focusRequester.requestFocus() }
            keyboardController?.show()
            onAutoFocusConsumed()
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
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(chatMessages, key = { it.id }) { msg ->
                                ChatMessageRow(
                                    message = msg,
                                    isMine = msg.senderId == currentUserId
                                )
                            }
                        }
                    }
                }
            }
        }

        // Sticky message composer
        Surface(
            color = ObsidianSurface,
            border = BorderStroke(0.5.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { if (it.length <= 1000) draft = it },
                    placeholder = { Text("Mesaj yaz...") },
                    maxLines = 3,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ObsidianCard,
                        unfocusedContainerColor = ObsidianCard,
                        focusedBorderColor = TealSync,
                        unfocusedBorderColor = BorderSubtle
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester)
                        .testTag("chat_message_input")
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = if (draft.isNotBlank()) CoralPrimary else ObsidianElevated,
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
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = stringResource(R.string.cd_send_message),
                            tint = if (draft.isNotBlank()) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMessageRow(
    message: ChatMessage,
    isMine: Boolean
) {
    if (message.kindEnum == MessageKind.SYSTEM) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = ObsidianElevated,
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

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        if (!isMine) {
            UserAvatar(
                displayName = message.senderName,
                photoUrl = message.senderPhotoUrl,
                size = 30.dp
            )
            Spacer(modifier = Modifier.width(8.dp))
        }

        Surface(
            color = if (isMine) CoralPrimaryContainer else ObsidianCard,
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isMine) 16.dp else 4.dp,
                bottomEnd = if (isMine) 4.dp else 16.dp
            ),
            border = BorderStroke(
                1.dp,
                if (isMine) CoralPrimary.copy(alpha = 0.35f) else BorderSubtle
            ),
            modifier = Modifier.fillMaxWidth(0.8f)
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (isMine) "Sen" else message.senderName,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (isMine) CoralPrimary else TealSync,
                        maxLines = 1
                    )
                    message.videoTimeMs?.takeIf { it > 0L }?.let { vt ->
                        Text(
                            text = MediaUrlParser.formatDuration(vt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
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
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(queueState.data, key = { it.id }) { item ->
                            Surface(
                                color = ObsidianCard,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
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
                LazyColumn(
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        Button(
                            onClick = onInviteFriendsClick,
                            colors = ButtonDefaults.buttonColors(containerColor = TealSync),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("room_invite_friends_button")
                        ) {
                            Icon(Icons.Rounded.Group, null, Modifier.size(18.dp), tint = ObsidianBg)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.action_invite_friend),
                                color = ObsidianBg,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    items(membersState.data, key = { it.id }) { member ->
                        val isHostMember = member.roleEnum == MemberRole.HOST || member.userId == room.hostId
                        Surface(
                            color = ObsidianCard,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isHostMember) CoralPrimary.copy(alpha = 0.35f) else BorderSubtle
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                UserAvatar(
                                    displayName = member.displayName,
                                    photoUrl = member.photoUrl,
                                    size = 40.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (member.userId == currentUserId) {
                                            "${member.displayName} (Sen)"
                                        } else {
                                            member.displayName
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (isHostMember) "Oda Kurucusu" else "İzleyici",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isHostMember) CoralPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Surface(
                                    color = TealSyncContainer,
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        text = "Çevrimiçi",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TealSync,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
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
