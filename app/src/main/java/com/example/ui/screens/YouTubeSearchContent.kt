package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.MediaUrlParser
import com.example.youtube.YouTubeSearchResult

@Composable
fun YouTubeSearchTabContent(
    controller: YouTubeSearchController,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayYouTube: (videoId: String, title: String) -> Unit,
    onPlayYouTubeFullscreen: (videoId: String, title: String) -> Unit,
    onAddToQueue: (url: String, title: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        com.example.youtube.YouTubeClient.prewarm(context)
    }
    Column(modifier = modifier.fillMaxSize()) {
        val selected = controller.selected
        if (selected == null) {
            YouTubeSearchView(controller = controller, onPlayYouTube = onPlayYouTube)
        } else {
            YouTubeDetailView(
                controller = controller,
                item = selected,
                canPlayImmediately = canPlayImmediately,
                isBusy = isBusy,
                onPlayYouTube = onPlayYouTube,
                onPlayYouTubeFullscreen = onPlayYouTubeFullscreen,
                onAddToQueue = onAddToQueue
            )
        }
    }
}

@Composable
private fun YouTubeSearchView(
    controller: YouTubeSearchController,
    onPlayYouTube: (videoId: String, title: String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxSize()) {
        AddVideoSearchRow(
            value = controller.query,
            onValueChange = { controller.onQueryChanged(it) },
            onClear = { controller.onQueryChanged("") },
            placeholder = "YouTube'da video ara...",
            testTagInput = "youtube_search_input",
            testTagButton = "youtube_search_button",
            searchEnabled = !controller.isSearching,
            onSearch = { controller.search() }
        )

        when {
            controller.isSearching -> {
                AddVideoLoadingBox(
                    if (controller.isTrending) "Trend videolar yükleniyor..." else "Aranıyor..."
                )
            }

            controller.searchError != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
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
                            text = controller.searchError ?: "Arama hatası",
                            color = colors.error,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                        Surface(color = colors.secondaryContainer, shape = AddVideoPillShape) {
                            TextButton(onClick = { controller.refresh() }) {
                                Text(
                                    "Tekrar Dene",
                                    color = colors.secondary,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            controller.results.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (controller.query.isNotBlank()) {
                            "YouTube'da video aramak için \"Ara\"ya bas."
                        } else {
                            "Video veya kanal adı yaz (örn. elraenn)."
                        },
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                }
            }

            else -> {
                AddVideoResultsHeader(
                    title = if (controller.isTrending) "Trend Videolar" else "Arama Sonuçları",
                    count = controller.results.size,
                    onRefresh = { controller.refresh() },
                    refreshEnabled = !controller.isSearching
                )

                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(
                        items = controller.results,
                        key = { _, item -> item.videoId },
                        contentType = { _, _ -> "youtube_card" }
                    ) { _, item ->
                        val title = item.title.trim().ifBlank { "YouTube videosu" }
                        val channel = item.channel.trim()
                        val duration = if (item.durationSeconds > 0L) item.durationLabel else null
                        AddVideoVideoCard(
                            title = title,
                            subtitle = channel,
                            thumbnailModel = item.thumbnailUrl?.takeIf { it.isNotBlank() }
                                ?: MediaUrlParser.youtubeThumbnailUrl(item.videoId),
                            durationLabel = duration,
                            isLive = item.isLive,
                            onClick = {
                                val cleanTitle = title
                                if (controller.isTrending) {
                                    onPlayYouTube(item.videoId, cleanTitle)
                                } else {
                                    controller.select(item)
                                }
                            },
                            testTag = "youtube_result_${item.videoId}"
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun YouTubeDetailView(
    controller: YouTubeSearchController,
    item: YouTubeSearchResult,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayYouTube: (videoId: String, title: String) -> Unit,
    onPlayYouTubeFullscreen: (videoId: String, title: String) -> Unit,
    onAddToQueue: (url: String, title: String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val displayTitle = item.title.trim().ifBlank { "YouTube videosu" }
    Column(modifier = Modifier.fillMaxSize()) {
        // Top bar: back arrow + title
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { controller.clearSelection() }) {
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
                    val thumbnail = item.thumbnailUrl?.takeIf { it.isNotBlank() }
                        ?: MediaUrlParser.youtubeThumbnailUrl(item.videoId)
                    if (!thumbnail.isNullOrBlank()) {
                        AsyncImage(
                            model = thumbnail,
                            contentDescription = displayTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(AddVideoCardShape)
                        )
                    } else {
                        AsyncImage(
                            model = R.drawable.img_player_placeholder,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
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
                    if (item.channel.isNotBlank()) {
                        MetaBadge(
                            icon = Icons.Rounded.Person,
                            text = item.channel,
                            tint = colors.secondary
                        )
                    }
                    if (item.durationSeconds > 0L) {
                        MetaBadge(
                            icon = Icons.Rounded.Schedule,
                            text = item.durationLabel,
                            tint = colors.primary
                        )
                    }
                }

                if (item.description.isNotBlank()) {
                    Text(
                        text = item.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onPlayYouTube(item.videoId, displayTitle) },
                        enabled = canPlayImmediately && !isBusy,
                        shape = AddVideoPillShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("youtube_result_play_${item.videoId}")
                    ) {
                        Text(
                            text = "Senkronize Oynat",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    OutlinedButton(
                        onClick = { onPlayYouTubeFullscreen(item.videoId, displayTitle) },
                        enabled = canPlayImmediately && !isBusy,
                        shape = AddVideoPillShape,
                        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Text(
                            text = "Tam Ekran Oynat",
                            color = colors.primary,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    OutlinedButton(
                        onClick = { onAddToQueue("https://www.youtube.com/watch?v=${item.videoId}", displayTitle) },
                        enabled = !isBusy,
                        shape = AddVideoPillShape,
                        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("youtube_result_queue_${item.videoId}")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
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
                }

                if (!canPlayImmediately) {
                    Text(
                        text = "Not: Bu odada hemen oynatma yetkisi kurucu ve moderatörlere ait. İçeriği sıraya ekleyebilirsin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }
    }
}
