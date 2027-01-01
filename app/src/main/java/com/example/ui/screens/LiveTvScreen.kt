package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import com.example.live.LiveChannel
import com.example.live.LiveTvCategories
import com.example.live.LiveTvCategory
import com.example.ui.theme.CoralPrimary
import com.example.live.LiveTvStream

@Composable
fun LiveTvTabContent(
    controller: LiveTvController,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayNow: (url: String, title: String, headers: Map<String, String>) -> Unit,
    onPlayFullscreen: (url: String, title: String, headers: Map<String, String>) -> Unit,
    onAddToQueue: (url: String, title: String, headers: Map<String, String>) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = controller.selectedChannel != null || controller.selectedCategory != null) {
        if (controller.selectedChannel != null) controller.backToList() else controller.backToCategories()
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (controller.isLoading && controller.channels.isEmpty()) {
            AddVideoLoadingBox("Canlı TV kanalları yükleniyor...")
            return@Column
        }
        controller.loadError?.let { error ->
            if (controller.channels.isEmpty()) {
                LiveTvErrorBox(error) { controller.load(true) }
                return@Column
            }
        }

        val selectedChannel = controller.selectedChannel
        val selectedCategory = controller.selectedCategory
        when {
            selectedChannel != null -> LiveChannelDetail(
                controller = controller,
                channel = selectedChannel,
                canPlayImmediately = canPlayImmediately,
                isBusy = isBusy,
                onPlayNow = onPlayNow,
                onPlayFullscreen = onPlayFullscreen,
                onAddToQueue = onAddToQueue
            )

            selectedCategory == null -> LiveTvCategoryScreen(
                controller = controller,
                isBusy = isBusy
            )

            else -> LiveTvChannelListScreen(
                controller = controller,
                category = selectedCategory
            )
        }
    }
}

@Composable
private fun LiveTvErrorBox(message: String, onRetry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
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
            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = colors.error, modifier = Modifier.size(36.dp))
            Text(
                text = message,
                color = colors.error,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
            Surface(color = colors.secondaryContainer, shape = AddVideoPillShape) {
                TextButton(onClick = onRetry) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = colors.secondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Tekrar Dene", color = colors.secondary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun LiveTvCategoryScreen(
    controller: LiveTvController,
    isBusy: Boolean
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxSize()) {
        AddVideoSearchRow(
            value = controller.query,
            onValueChange = { controller.query = it },
            onClear = { controller.clearSearch() },
            placeholder = "Kanal ara...",
            testTagInput = "live_search_input",
            testTagButton = "live_search_button",
            searchEnabled = !isBusy,
            onSearch = { controller.search() }
        )

        if (controller.submittedQuery.isNotBlank()) {
            val results = controller.allSearchResults()
            AddVideoResultsHeader(
                title = "Arama Sonuçları",
                count = results.size,
                onRefresh = { controller.clearSearch() },
                refreshEnabled = true
            )
            if (results.isEmpty()) {
                LiveTvEmptyMessage("Aranan kanal bulunamadı.")
            } else {
                LiveChannelGrid(
                    channels = results,
                    onChannelClick = { channel ->
                        controller.select(channel)
                    }
                )
            }
            return@Column
        }

        Text(
            text = "Kategoriler",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
        )
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(LiveTvCategory.ordered, key = { it.name }) { category ->
                LiveCategoryCard(
                    category = category,
                    count = controller.countFor(category),
                    onClick = { controller.openCategory(category) }
                )
            }
        }
    }
}

@Composable
private fun LiveCategoryCard(
    category: LiveTvCategory,
    count: Int,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surfaceContainerHigh,
        shape = AddVideoCardShape,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(AddVideoCardShape)
            .clickable(onClick = onClick)
            .testTag("live_category_${category.slug}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = colors.secondaryContainer,
                shape = AddVideoPillShape
            ) {
                Icon(
                    Icons.Rounded.Category,
                    contentDescription = null,
                    tint = CoralPrimary,
                    modifier = Modifier
                        .padding(8.dp)
                        .size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = category.label,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface
                )
                Text(
                    text = "$count kanal",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun LiveTvChannelListScreen(
    controller: LiveTvController,
    category: LiveTvCategory
) {
    val colors = MaterialTheme.colorScheme
    val visible = remember(controller.selectedCategory, controller.submittedQuery) { controller.visibleChannels() }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { controller.backToCategories() },
                modifier = Modifier.testTag("live_back_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Geri", tint = colors.onSurface)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = category.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${visible.size} kanal",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }
        }

        AddVideoSearchRow(
            value = controller.query,
            onValueChange = { controller.query = it },
            onClear = { controller.clearSearch() },
            placeholder = "Kanal ara...",
            testTagInput = "live_search_input",
            testTagButton = "live_search_button",
            searchEnabled = true,
            onSearch = { controller.search() }
        )

        if (controller.submittedQuery.isNotBlank()) {
            AddVideoResultsHeader(
                title = "Arama Sonuçları",
                count = visible.size,
                onRefresh = { controller.search() },
                refreshEnabled = true
            )
        }

        if (visible.isEmpty()) {
            LiveTvEmptyMessage(
                if (controller.submittedQuery.isNotBlank()) "Aranan kanal bulunamadı."
                else "Bu kategoride kanal yok."
            )
        } else {
            LiveChannelGrid(
                channels = visible,
                onChannelClick = { channel -> controller.select(channel) }
            )
        }
    }
}

@Composable
private fun LiveChannelGrid(
    channels: List<LiveChannel>,
    onChannelClick: (LiveChannel) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(channels, key = { it.id }, contentType = { "live_card" }) { channel ->
            LiveChannelCard(
                channel = channel,
                onClick = { onChannelClick(channel) }
            )
        }
    }
}

@Composable
private fun LiveChannelCard(
    channel: LiveChannel,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .clip(AddVideoCardShape)
            .clickable(onClick = onClick)
            .testTag("live_channel_${channel.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(AddVideoCardShape)
                .background(colors.surfaceContainerHigh)
        ) {
            if (!channel.logoUrl.isNullOrBlank()) {
                AsyncImage(
                    model = channel.logoUrl,
                    contentDescription = channel.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp)
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.Tv,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = channel.name,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LiveTvEmptyMessage(message: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveChannelDetail(
    controller: LiveTvController,
    channel: LiveChannel,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayNow: (url: String, title: String, headers: Map<String, String>) -> Unit,
    onPlayFullscreen: (url: String, title: String, headers: Map<String, String>) -> Unit,
    onAddToQueue: (url: String, title: String, headers: Map<String, String>) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { controller.clearSelection() },
                modifier = Modifier.testTag("live_detail_back_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Geri", tint = colors.onSurface)
            }
            Text(
                text = channel.name,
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                Surface(
                    color = colors.surfaceContainerHigh,
                    shape = AddVideoCardShape,
                    border = BorderStroke(1.dp, colors.outlineVariant),
                    modifier = Modifier
                        .width(110.dp)
                        .aspectRatio(1f)
                ) {
                    if (!channel.logoUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = channel.logoUrl,
                            contentDescription = channel.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(8.dp)
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Tv, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(38.dp))
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = channel.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LiveTvCategories.labelsFor(channel).forEach { label ->
                            Surface(
                                color = colors.surfaceContainerHigh,
                                shape = AddVideoPillShape,
                                border = BorderStroke(1.dp, colors.outlineVariant)
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (channel.description.isNotBlank()) {
                    Text(
                        text = channel.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )
                }

                controller.sourceError?.let { message ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant
                        )
                        TextButton(
                            onClick = {
                                controller.retryLastAction { resolvedChannel, stream ->
                                    deliverLiveStream(
                                        action = controller.lastAction,
                                        channel = resolvedChannel,
                                        stream = stream,
                                        onPlayNow = onPlayNow,
                                        onAddToQueue = onAddToQueue
                                    )
                                }
                            },
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Text("Tekrar Dene", color = colors.primary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            controller.playSelected { resolvedChannel, stream ->
                                onPlayNow(stream.url, resolvedChannel.name, stream.headers)
                            }
                        },
                        enabled = !isBusy && canPlayImmediately && !controller.isResolving,
                        shape = AddVideoPillShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("live_play_button")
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
                        onClick = {
                            controller.playSelected { resolvedChannel, stream ->
                                onPlayFullscreen(stream.url, resolvedChannel.name, stream.headers)
                            }
                        },
                        enabled = !isBusy && canPlayImmediately && !controller.isResolving,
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
                        onClick = {
                            controller.queueSelected { resolvedChannel, stream ->
                                onAddToQueue(stream.url, resolvedChannel.name, stream.headers)
                            }
                        },
                        enabled = !isBusy && !controller.isResolving,
                        shape = AddVideoPillShape,
                        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("live_queue_button")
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
                        text = "Not: Bu odada hemen oynatma yetkisi kurucu ve moderatörlere ait. Kanalı sıraya ekleyebilirsin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }

                if (controller.isResolving) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.primary
                        )
                        Text(
                            text = "Kanal yayını hazırlanıyor...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

private fun deliverLiveStream(
    action: LiveTvAction?,
    channel: LiveChannel,
    stream: LiveTvStream,
    onPlayNow: (url: String, title: String, headers: Map<String, String>) -> Unit,
    onAddToQueue: (url: String, title: String, headers: Map<String, String>) -> Unit
) {
    when (action) {
        LiveTvAction.QUEUE -> onAddToQueue(stream.url, channel.name, stream.headers)
        else -> onPlayNow(stream.url, channel.name, stream.headers)
    }
}
