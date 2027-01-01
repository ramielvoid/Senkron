package com.example.ui.screens

import android.content.Context
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.activity.compose.BackHandler
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import coil.compose.AsyncImage
import com.example.R
import com.example.data.Friendship
import com.example.data.MediaUrlParser
import com.example.data.ParsedMedia
import com.example.data.MemberRole
import com.example.data.Room
import com.example.data.RoomMember
import com.example.data.WatchBuddyPrefs
import com.example.data.WatchBuddyProvider
import com.example.ui.components.SourceTypeBadge
import com.example.ui.components.UserAvatar
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.CoralPrimaryContainer
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.TealSync
import com.example.ui.theme.TealSyncContainer
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletRoom
import com.example.youtube.YouTubeClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class AddVideoTab(val label: String) {
    FILM_EKLE("Film & Dizi"),
    LIVE_TV("Canlı TV"),
    YOUTUBE("YouTube"),
    LINK_EKLE("Link Ekle")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddVideoSheet(
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onPlayNow: (url: String, title: String) -> Unit,
    onPlayFullscreen: (url: String, title: String) -> Unit,
    onAddToQueue: (url: String, title: String) -> Unit,
    onPlayLiveNow: (url: String, title: String, headers: Map<String, String>) -> Unit,
    onPlayLiveFullscreen: (url: String, title: String, headers: Map<String, String>) -> Unit,
    onAddLiveToQueue: (url: String, title: String, headers: Map<String, String>) -> Unit,
    onPlayYouTube: (videoId: String, title: String) -> Unit = { _, _ -> },
    onPlayYouTubeFullscreen: (videoId: String, title: String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { AddVideoTab.entries.size })
    var selectedTab by remember { mutableStateOf(AddVideoTab.entries[0]) }
    LaunchedEffect(pagerState.currentPage) {
        selectedTab = AddVideoTab.entries[pagerState.currentPage]
    }
    var url by remember { mutableStateOf("") }

    val filmEkleController = remember(scope, context) {
        FilmEkleController(
            context = context,
            scope = scope
        )
    }

    val youtubeSearchController = remember(scope) {
        YouTubeSearchController(scope = scope)
    }

    val liveTvController = remember(scope) {
        LiveTvController(scope = scope)
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab == AddVideoTab.YOUTUBE) {
            youtubeSearchController.ensureTrendingLoaded()
        } else if (selectedTab == AddVideoTab.LIVE_TV) {
            liveTvController.ensureLoaded()
        }
    }

    val handleBack: () -> Unit = {
        when (selectedTab) {
            AddVideoTab.FILM_EKLE -> if (filmEkleController.selected != null) filmEkleController.clearSelection() else onDismiss()
            AddVideoTab.YOUTUBE -> if (youtubeSearchController.selected != null) youtubeSearchController.clearSelection() else onDismiss()
            else -> onDismiss()
        }
    }
    BackHandler(onBack = handleBack)
    // Full-screen page (no bottom-sheet slide). Keeps the same content and IME padding.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainer)
    ) {
        IconButton(
            onClick = handleBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(4.dp)
                .testTag("add_video_back_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.cd_back),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
        SheetSoftInputFix()
        // Close button top-right
Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Top segmented tab switcher: Link Ekle | Film Ekle
            Surface(
                color = Color.Transparent,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = 8.dp)
                    .padding(top = 8.dp, bottom = 12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AddVideoTab.entries.forEach { tab ->
                        val active = tab == selectedTab
                        val tabIcon = when (tab) {
                            AddVideoTab.LINK_EKLE -> Icons.Rounded.Link
                            AddVideoTab.FILM_EKLE -> Icons.Rounded.Movie
                            AddVideoTab.LIVE_TV -> Icons.Rounded.Tv
                            AddVideoTab.YOUTUBE -> Icons.Rounded.SmartDisplay
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(AddVideoPillShape)
                                .background(if (active) MaterialTheme.colorScheme.primary else Color.Transparent)
                                .clickable { scope.launch { pagerState.animateScrollToPage(AddVideoTab.entries.indexOf(tab)) } }
                                .testTag("add_video_tab_${tab.name.lowercase()}")
                            ,
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = tabIcon,
                                    contentDescription = null,
                                    tint = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) { page ->
                when (AddVideoTab.entries[page]) {
                    AddVideoTab.LINK_EKLE -> LinkEkleTabContent(
                        url = url,
                        onUrlChange = { url = it },
                        canPlayImmediately = canPlayImmediately,
                        isBusy = isBusy,
                        onPlayNow = onPlayNow,
                        onAddToQueue = onAddToQueue,
                        modifier = Modifier.fillMaxSize()
                    )
                    AddVideoTab.FILM_EKLE -> FilmEkleTabContent(
                        controller = filmEkleController,
                        canPlayImmediately = canPlayImmediately,
                        isBusy = isBusy,
                        onPlayNow = onPlayNow,
                        onPlayFullscreen = onPlayFullscreen,
                        onAddToQueue = onAddToQueue,
                        modifier = Modifier.fillMaxSize()
                    )
                    AddVideoTab.LIVE_TV -> LiveTvTabContent(
                        controller = liveTvController,
                        canPlayImmediately = canPlayImmediately,
                        isBusy = isBusy,
                        onPlayNow = onPlayLiveNow,
                        onPlayFullscreen = onPlayLiveFullscreen,
                        onAddToQueue = onAddLiveToQueue,
                        modifier = Modifier.fillMaxSize()
                    )
                    AddVideoTab.YOUTUBE -> YouTubeSearchTabContent(
                        controller = youtubeSearchController,
                        canPlayImmediately = canPlayImmediately,
                        isBusy = isBusy,
                        onPlayYouTube = onPlayYouTube,
                        onPlayYouTubeFullscreen = onPlayYouTubeFullscreen,
                        onAddToQueue = onAddToQueue,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun SheetSoftInputFix() {
    val view = LocalView.current
    DisposableEffect(view) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            var node: android.view.View? = view
            while (node != null) {
                if (node is DialogWindowProvider) {
                    node.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
                    break
                }
                node = node.parent as? android.view.View
            }
        }
        onDispose { }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LinkEkleTabContent(
    url: String,
    onUrlChange: (String) -> Unit,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayNow: (url: String, title: String) -> Unit,
    onAddToQueue: (url: String, title: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<ParsedMedia?>(null) }
    var selectedUrl by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var lookupJob by remember { mutableStateOf<Job?>(null) }
    var lookupToken by remember { mutableIntStateOf(0) }

    fun resetResult() {
        lookupToken += 1
        lookupJob?.cancel()
        lookupJob = null
        isLoading = false
        searchError = null
        result = null
        selectedUrl = null
    }

    fun updateUrl(newUrl: String) {
        if (newUrl != url) resetResult()
        onUrlChange(newUrl)
    }

    fun searchLink(force: Boolean = false) {
        val cleaned = url.trim()
        if (cleaned.isEmpty()) return
        lookupToken += 1
        val token = lookupToken
        lookupJob?.cancel()
        lookupJob = null
        selectedUrl = null
        searchError = null
        val parsedResult = MediaUrlParser.parse(cleaned)
        val parsed = parsedResult.getOrNull()
        if (parsed == null) {
            result = null
            isLoading = false
            searchError = parsedResult.exceptionOrNull()?.message ?: "Geçerli bir video bağlantısı girin."
            return
        }
        result = parsed
        val youtubeId = parsed.youtubeId
        if (youtubeId == null) {
            isLoading = false
            return
        }
        // Resolve real title/channel/duration/description for YouTube links (NewPipe, oEmbed fallback).
        isLoading = true
        lookupJob = scope.launch {
            val metadata = try {
                YouTubeClient.fetchLinkPreview(youtubeId, force = force)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            }
            if (token != lookupToken) return@launch
            metadata.onSuccess { meta ->
                result = parsed.copy(
                    title = meta.title,
                    channel = meta.channel.takeIf { it.isNotBlank() },
                    durationSeconds = meta.durationSeconds,
                    description = meta.description.takeIf { it.isNotBlank() },
                    isLive = meta.isLive
                )
                searchError = null
            }.onFailure { err ->
                // Keep the link usable with its fallback title when metadata cannot be fetched.
                searchError = err.message?.takeIf { it.isNotBlank() }
                    ?: "Video bilgisi alınamadı."
            }
            isLoading = false
            lookupJob = null
        }
    }

    val selected = result?.takeIf { it.canonicalUrl == selectedUrl }

    Column(modifier = modifier.fillMaxSize()) {
        if (selected == null) {
            AddVideoSearchRow(
                value = url,
                onValueChange = { updateUrl(it) },
                onClear = { updateUrl("") },
                placeholder = "Video bağlantısını yapıştır...",
                testTagInput = "video_url_input",
                testTagButton = "link_search_button",
                searchEnabled = !isLoading,
                onSearch = { searchLink() }
            )

            when {
                isLoading -> {
                    AddVideoLoadingBox("Video bilgileri alınıyor...")
                }

                result == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (searchError != null) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = colors.error,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = searchError ?: "Bağlantı okunamadı.",
                                    color = colors.error,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        } else {
                            Text(
                                text = "Video bağlantısını yapıştırıp \"Ara\"ya bas.",
                                color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }

                else -> {
                    val current = result
                    if (current != null) {
                        AddVideoResultsHeader(
                            title = "Arama Sonuçları",
                            count = 1,
                            onRefresh = { searchLink(force = true) },
                            refreshEnabled = !isLoading
                        )
                        if (searchError != null) {
                            Text(
                                text = searchError ?: "",
                                color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                            )
                        }
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(
                                items = listOf(current),
                                key = { it.canonicalUrl }
                            ) { item ->
                                val displayTitle = item.title.trim().ifBlank { "Video" }
                                val channel = item.channel?.takeIf { it.isNotBlank() }
                                val duration = if (item.durationSeconds > 0L) {
                                    linkDurationLabel(item.durationSeconds)
                                } else {
                                    null
                                }
                                val subtitle = listOfNotNull(
                                    channel,
                                    if (item.isLive) "Canlı" else null
                                ).joinToString(" • ")
                                AddVideoVideoCard(
                                    title = displayTitle,
                                    subtitle = subtitle,
                                    thumbnailModel = MediaUrlParser.youtubeThumbnailUrl(item.youtubeId),
                                    durationLabel = duration,
                                    isLive = item.isLive,
                                    onClick = { selectedUrl = item.canonicalUrl },
                                    testTag = "link_result_card"
                                )
                            }
                        }
                    }
                }
            }
        } else {
            LinkDetailView(
                parsed = selected,
                canPlayImmediately = canPlayImmediately,
                isBusy = isBusy,
                onBack = { selectedUrl = null },
                onPlayNow = onPlayNow,
                onAddToQueue = onAddToQueue
            )
        }
    }
}

private fun linkDurationLabel(seconds: Long): String {
    if (seconds <= 0L) return ""
    val h = seconds / 3600L
    val m = (seconds % 3600L) / 60L
    val s = seconds % 60L
    return if (h > 0L) {
        String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(java.util.Locale.ROOT, "%d:%02d", m, s)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LinkDetailView(
    parsed: ParsedMedia,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onBack: () -> Unit,
    onPlayNow: (url: String, title: String) -> Unit,
    onAddToQueue: (url: String, title: String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val thumbnail = MediaUrlParser.youtubeThumbnailUrl(parsed.youtubeId)
    val displayTitle = parsed.title.trim().ifBlank { "Video" }
    val channel = parsed.channel?.takeIf { it.isNotBlank() }
    val hasDuration = parsed.isLive || parsed.durationSeconds > 0L
    val durationLabel = if (parsed.isLive) "Canlı" else linkDurationLabel(parsed.durationSeconds)
    Column(modifier = Modifier.fillMaxSize()) {
        // Top bar: back arrow + title
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Geri", tint = colors.onSurface)
            }
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp)
        ) {
            Surface(
                color = colors.surfaceContainerHigh,
                shape = AddVideoCardShape,
                border = BorderStroke(1.dp, colors.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .aspectRatio(16f / 9f)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Image(
                        painter = painterResource(R.drawable.img_player_placeholder),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (!thumbnail.isNullOrBlank()) {
                        AsyncImage(
                            model = thumbnail,
                            contentDescription = displayTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(AddVideoCardShape)
                        )
                    }
                    if (!parsed.isLive && parsed.durationSeconds > 0L) {
                        ThumbnailDurationBadge(
                            text = linkDurationLabel(parsed.durationSeconds),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onSurface
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (channel != null) {
                        MetaBadge(
                            icon = Icons.Rounded.Person,
                            text = channel,
                            tint = colors.secondary
                        )
                    }
                    if (hasDuration) {
                        MetaBadge(
                            icon = Icons.Rounded.Schedule,
                            text = durationLabel,
                            tint = colors.primary
                        )
                    }
                }

                val description = parsed.description?.takeIf { it.isNotBlank() }
                if (description != null) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )
                }

                SourceTypeBadge(parsed.sourceType)

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onAddToQueue(parsed.canonicalUrl, displayTitle) },
                        enabled = !isBusy,
                        shape = AddVideoPillShape,
                        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("add_to_queue_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlaylistAdd,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Sıraya Ekle",
                            color = colors.primary,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Button(
                        onClick = { onPlayNow(parsed.canonicalUrl, displayTitle) },
                        enabled = !isBusy && canPlayImmediately,
                        shape = AddVideoPillShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("play_now_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Oynat",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (!canPlayImmediately) {
                    Text(
                        text = "Not: Bu odada hemen oynatma yetkisi kurucu ve moderatörlere ait. Bağlantıyı sıraya ekleyebilirsin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomSettingsSheet(
    room: Room,
    isHost: Boolean,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSaveSettings: (title: String, description: String) -> Unit,
    onLeaveRoom: () -> Unit,
    onDeleteRoom: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember(room.title) { mutableStateOf(room.title) }
    var description by remember(room.description) { mutableStateOf(room.description.orEmpty()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianCard,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "Oda Ayarları",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (isHost) {
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = title,
                    onValueChange = { if (it.length <= 80) title = it },
                    label = { Text("Oda adı") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { if (it.length <= 280) description = it },
                    label = { Text("Açıklama") },
                    maxLines = 2,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = { onSaveSettings(title, description) },
                    enabled = !isBusy && title.trim().length >= 2,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Text(stringResource(R.string.action_save), fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(color = BorderSubtle)
            Spacer(modifier = Modifier.height(14.dp))

            if (isHost) {
                OutlinedButton(
                    onClick = onDeleteRoom,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("delete_room_button")
                ) {
                    Icon(Icons.Rounded.Delete, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.action_delete_room),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                OutlinedButton(
                    onClick = onLeaveRoom,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("leave_room_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ExitToApp, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.action_leave_room),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemberModerationSheet(
    room: Room,
    member: RoomMember,
    isActorHost: Boolean,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onToggleModerator: () -> Unit,
    onToggleMute: () -> Unit,
    onKick: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val role = room.roleOf(member.userId)
    val isMod = role == MemberRole.MODERATOR
    val isMuted = room.isUserMuted(member.userId)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianCard,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                UserAvatar(
                    displayName = member.displayName,
                    photoUrl = member.photoUrl,
                    size = 46.dp
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = member.displayName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            color = if (isMod) VioletRoom.copy(alpha = 0.2f) else TealSyncContainer,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = role.labelTr,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (isMod) VioletRoom else TealSync,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        if (isMuted) {
                            Surface(
                                color = CoralPrimaryContainer,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = "Susturuldu",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = CoralPrimary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = BorderSubtle)

            if (isActorHost) {
                Surface(
                    color = ObsidianElevated,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = !isBusy) { onToggleModerator() }
                        .testTag("moderation_toggle_mod_${member.userId}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = VioletRoom,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isMod) "Moderatörlüğü Kaldır" else "Moderatör Yap",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (isMod) {
                                    "Oynatma ve moderasyon yetkilerini geri alır."
                                } else {
                                    "Videoyu kontrol edebilir, üyeleri susturup çıkarabilir."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Surface(
                color = ObsidianElevated,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = !isBusy) { onToggleMute() }
                    .testTag("moderation_toggle_mute_${member.userId}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isMuted) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                        contentDescription = null,
                        tint = TealSync,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isMuted) "Susturmayı Kaldır" else "Sohbette Sustur",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (isMuted) {
                                "Üyenin tekrar sohbet ve emoji göndermesine izin verir."
                            } else {
                                "Üye videoyu izleyebilir ancak sohbete yazamaz."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Surface(
                color = CoralPrimaryContainer.copy(alpha = 0.35f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = !isBusy) { onKick() }
                    .testTag("moderation_kick_${member.userId}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PersonRemove,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Odadan Çıkar",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = "Üyeyi odadan anında çıkarır.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InviteFriendsSheet(
    currentUserId: String,
    friends: List<Friendship>,
    roomMemberUids: List<String>,
    onDismiss: () -> Unit,
    onInviteFriend: (Friendship) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianCard,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = stringResource(R.string.action_invite_friend),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Arkadaşlarını bu izleme odasına anında davet et.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))

            if (friends.isEmpty()) {
                Surface(
                    color = ObsidianElevated,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Henüz arkadaş listen boş. Lobi ekranındaki Arkadaşlar sekmesinden arkadaş ekleyebilirsin.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    friends.forEach { friendship ->
                        val friendUid = friendship.otherUid(currentUserId)
                        val friendName = friendship.otherName(currentUserId)
                        val friendPhoto = friendship.otherPhotoUrl(currentUserId)
                        val alreadyInRoom = friendUid in roomMemberUids
                        Surface(
                            color = ObsidianElevated,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                UserAvatar(
                                    displayName = friendName,
                                    photoUrl = friendPhoto,
                                    size = 40.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = friendName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (alreadyInRoom) {
                                    Text(
                                        text = "Odada",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TealSync
                                    )
                                } else {
                                    Button(
                                        onClick = { onInviteFriend(friendship) },
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary),
                                        modifier = Modifier.testTag("invite_friend_$friendUid")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Mail,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text("Davet Et", fontWeight = FontWeight.Bold)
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
