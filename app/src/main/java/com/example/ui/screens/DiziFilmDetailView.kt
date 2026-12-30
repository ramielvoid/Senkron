package com.example.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.StremioAddonClient
import com.example.data.WatchBuddyContentDetail
import com.example.data.WatchBuddyEpisode
import com.example.data.WatchBuddyMediaItem
import com.example.data.WatchBuddyPlugin
import com.example.data.WatchBuddyVideoLink
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.CoralPrimaryContainer
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.TealSync
import com.example.ui.theme.TealSyncContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContentDetailView(
    controller: DiziFilmController,
    plugin: WatchBuddyPlugin,
    item: WatchBuddyMediaItem,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayNow: (url: String, title: String) -> Unit,
    onAddToQueue: (url: String, title: String) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { controller.navigateBack() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Geri", tint = TextPrimary)
            }
            Text(
                text = controller.contentDetail?.title ?: item.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(color = TealSyncContainer, shape = RoundedCornerShape(8.dp)) {
                Text(
                    text = plugin.name,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = TealSync,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        when {
            controller.isLoadingContent -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(color = CoralPrimary)
                        Text("Detaylar yükleniyor...", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                }
            }
            controller.contentError != null -> {
                ErrorRetryCard(
                    message = controller.contentError ?: "Detay yüklenemedi.",
                    onRetry = { controller.openContentRetry(plugin, item) },
                    onVerify = if (controller.contentNeedsVerification) {
                        { controller.openVerificationDialog(controller.contentVerifyUrl) }
                    } else null
                )
            }
            controller.contentDetail != null -> {
                val detail = controller.contentDetail!!
                ContentDetailBody(
                    controller = controller,
                    plugin = plugin,
                    detail = detail,
                    fallbackPoster = item.poster,
                    canPlayImmediately = canPlayImmediately,
                    isBusy = isBusy,
                    onPlayNow = onPlayNow,
                    onAddToQueue = onAddToQueue
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContentDetailBody(
    controller: DiziFilmController,
    plugin: WatchBuddyPlugin,
    detail: WatchBuddyContentDetail,
    fallbackPoster: String?,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayNow: (url: String, title: String) -> Unit,
    onAddToQueue: (url: String, title: String) -> Unit
) {
    val posterUrl = detail.poster ?: fallbackPoster
    val backdropUrl = detail.cover ?: posterUrl

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 28.dp)
    ) {
        // Hero Header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(ObsidianBg)
        ) {
            if (!backdropUrl.isNullOrBlank()) {
                HdPosterImage(
                    url = backdropUrl,
                    contentDescription = null,
                    modifier = Modifier
                        .matchParentSize()
                        .alpha(0.24f)
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0x880B0E14), ObsidianCard)
                            )
                        )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                Surface(
                    color = ObsidianElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier
                        .width(106.dp)
                        .aspectRatio(0.67f)
                ) {
                    if (!posterUrl.isNullOrBlank()) {
                        HdPosterImage(
                            url = posterUrl,
                            contentDescription = detail.title,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            Icon(Icons.Rounded.Movie, contentDescription = null, tint = TextMuted)
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = detail.title,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        detail.year?.let { MetaChip(icon = Icons.Rounded.CalendarToday, text = it, tint = TealSync) }
                        detail.rating?.let { MetaChip(icon = Icons.Rounded.Star, text = it, tint = WarningAmber) }
                        detail.duration?.let { rawDuration ->
                            val label = if (rawDuration.any(Char::isLetter)) rawDuration else "$rawDuration dk"
                            MetaChip(icon = Icons.Rounded.Schedule, text = label, tint = TextSecondary)
                        }
                    }

                    if (detail.tags.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            detail.tags.take(5).forEach { tag ->
                                Surface(
                                    color = ObsidianElevated.copy(alpha = 0.9f),
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, BorderSubtle)
                                ) {
                                    Text(
                                        text = tag,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            detail.description?.let { desc ->
                Text(
                    text = desc,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }

            detail.actors?.let { actors ->
                Text(
                    text = "Oyuncular: $actors",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }

            HorizontalDivider(color = BorderSubtle)

            if (detail.episodes.isEmpty()) {
                // Movie: show auto-loaded sources + play/queue actions directly
                SourcePickerAndActions(
                    titleLabel = "Film Kaynakları",
                    controller = controller,
                    pluginName = plugin.name,
                    canPlayImmediately = canPlayImmediately,
                    isBusy = isBusy,
                    onPlayNow = onPlayNow,
                    onAddToQueue = onAddToQueue
                )
            } else {
                // Series: Season selector + Episode list + Selected Episode Sources
                SeriesEpisodesSection(
                    controller = controller,
                    plugin = plugin,
                    episodes = detail.episodes,
                    canPlayImmediately = canPlayImmediately,
                    isBusy = isBusy,
                    onPlayNow = onPlayNow,
                    onAddToQueue = onAddToQueue
                )
            }
        }
    }
}

@Composable
private fun SeriesEpisodesSection(
    controller: DiziFilmController,
    plugin: WatchBuddyPlugin,
    episodes: List<WatchBuddyEpisode>,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayNow: (url: String, title: String) -> Unit,
    onAddToQueue: (url: String, title: String) -> Unit
) {
    val seasons = episodes.map { it.season }.distinct().sorted()
    val currentSeason = controller.selectedSeason.takeIf { it in seasons } ?: seasons.first()
    val seasonEpisodes = episodes.filter { it.season == currentSeason }

    if (controller.selectedEpisode != null) {
        val ep = controller.selectedEpisode!!
        Surface(
            color = ObsidianElevated,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, CoralPrimary.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SourcePickerAndActions(
                    titleLabel = "S${ep.season} B${ep.episode} • ${ep.title}",
                    controller = controller,
                    pluginName = plugin.name,
                    canPlayImmediately = canPlayImmediately,
                    isBusy = isBusy,
                    onPlayNow = onPlayNow,
                    onAddToQueue = onAddToQueue
                )
            }
        }
    } else {
        Text(
            text = "İzlemek veya sıraya eklemek istediğin bölümü seç:",
            style = MaterialTheme.typography.labelMedium,
            color = TealSync
        )
    }

    if (seasons.size > 1) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(seasons) { s ->
                FilterChip(
                    selected = s == currentSeason,
                    onClick = { controller.selectedSeason = s },
                    label = { Text("$s. Sezon") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CoralPrimary,
                        selectedLabelColor = Color.White,
                        containerColor = ObsidianElevated,
                        labelColor = TextSecondary
                    )
                )
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        seasonEpisodes.forEach { ep ->
            val isSelected = controller.selectedEpisode?.url == ep.url
            Surface(
                color = if (isSelected) CoralPrimaryContainer.copy(alpha = 0.5f) else ObsidianElevated,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, if (isSelected) CoralPrimary else BorderSubtle),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { controller.selectEpisodeAndFetchLinks(plugin.name, ep) }
                    .testTag("episode_card_${ep.season}_${ep.episode}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = if (isSelected) CoralPrimary else ObsidianBg,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "${ep.episode}",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = Color.White
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = ep.title,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${ep.season}. Sezon ${ep.episode}. Bölüm",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Bölüm kaynaklarını yükle",
                        tint = if (isSelected) CoralPrimary else TealSync
                    )
                }
            }
        }
    }
}

@Composable
private fun SourcePickerAndActions(
    titleLabel: String,
    controller: DiziFilmController,
    pluginName: String,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayNow: (url: String, title: String) -> Unit,
    onAddToQueue: (url: String, title: String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = titleLabel,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        if (controller.isLoadingLinks) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                CircularProgressIndicator(color = CoralPrimary, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(
                    text = "Video kaynakları hazırlanıyor...",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (!controller.isLoadingLinks && controller.linksError != null && controller.videoLinks.isEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = controller.linksError ?: "Kaynak bulunamadı.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (controller.linksNeedsVerification) {
                        TextButton(onClick = { controller.openVerificationDialog(controller.linksVerifyUrl) }) {
                            Text("Erişimi Doğrula", color = TealSync, fontWeight = FontWeight.Bold)
                        }
                    }
                    TextButton(onClick = { controller.retryFetchLinks(pluginName) }) {
                        Text("Tekrar Dene", color = CoralPrimary, fontWeight = FontWeight.Bold)
                    }
                    if (StremioAddonClient.isStremioPlugin(pluginName)) {
                        TextButton(
                            onClick = {
                                controller.searchInDirectFromDetail(
                                    controller.contentDetail?.title ?: titleLabel,
                                    DiziFilmSourceMode.DIRECT
                                )
                            },
                            modifier = Modifier.testTag("stremio_fallback_direct_search_button")
                        ) {
                            Text("HDFilm'de Ara", color = TealSync, fontWeight = FontWeight.Bold)
                        }
                        TextButton(
                            onClick = {
                                controller.searchInDirectFromDetail(
                                    controller.contentDetail?.title ?: titleLabel,
                                    DiziFilmSourceMode.FULLHD
                                )
                            },
                            modifier = Modifier.testTag("stremio_fallback_fullhd_search_button")
                        ) {
                            Text("FullHD'de Ara", color = CoralPrimary, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (controller.videoLinks.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(controller.videoLinks.indices.toList()) { idx ->
                        val link: WatchBuddyVideoLink = controller.videoLinks[idx]
                        val selected = idx == controller.selectedLinkIndex
                        Surface(
                            color = if (selected) TealSyncContainer else ObsidianBg,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (selected) TealSync else BorderSubtle),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { controller.selectedLinkIndex = idx }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (selected) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = TealSync, modifier = Modifier.size(16.dp))
                                }
                                Text(
                                    text = link.name,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = if (selected) TealSync else TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 220.dp)
                                )
                                if (link.subtitles.isNotEmpty()) {
                                    Icon(Icons.Rounded.Subtitles, contentDescription = "Altyazı mevcut", tint = WarningAmber, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }

                val payload = controller.buildSelectionPayload()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            payload?.let { (url, title) -> onAddToQueue(url, title) }
                        },
                        enabled = !isBusy && payload != null,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, TealSync.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("watchbuddy_add_to_queue_button")
                    ) {
                        Icon(Icons.Rounded.PlaylistAdd, contentDescription = null, tint = TealSync, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Sıraya Ekle", color = TealSync, fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = {
                            payload?.let { (url, title) -> onPlayNow(url, title) }
                        },
                        enabled = !isBusy && payload != null && canPlayImmediately,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("watchbuddy_play_now_button")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Hemen Oynat", fontWeight = FontWeight.Bold)
                    }
                }

                if (!canPlayImmediately) {
                    Text(
                        text = "Not: Bu odada hemen oynatma yetkisi kurucu ve moderatörlere ait. Sıraya ekleyebilirsin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
    }
}

@Composable
private fun MetaChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    tint: Color
) {
    Surface(
        color = ObsidianElevated.copy(alpha = 0.9f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, BorderSubtle)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
            Text(text = text, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = TextPrimary)
        }
    }
}
