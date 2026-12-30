package com.example.vessel

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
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
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.CoralPrimaryContainer
import com.example.ui.theme.ErrorRed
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
fun VesselDetailView(
    controller: VesselController,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayNow: (url: String, title: String) -> Unit,
    onAddToQueue: (url: String, title: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val detail = controller.selectedDetail

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { controller.closeDetail() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Geri", tint = TextPrimary)
            }
            Text(
                text = detail?.title ?: "İçerik Detayı",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(color = TealSyncContainer, shape = RoundedCornerShape(8.dp)) {
                Text(
                    text = "Vessel: ${detail?.pluginName?.ifBlank { detail.pluginId } ?: "Anthology"}",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = TealSync,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        if (controller.isLoadingDetail) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(color = CoralPrimary)
                    Text("Vessel üzerinden detaylar alınıyor...", color = TextSecondary)
                }
            }
            return
        }

        if (detail == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = controller.detailError ?: "İçerik bulunamadı",
                    color = if (controller.detailError != null) ErrorRed else TextSecondary,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(24.dp)
                )
            }
            return
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp)
        ) {
            // Hero section with backdrop and poster
            Box(modifier = Modifier.fillMaxWidth().background(ObsidianBg)) {
                val backdropUrl = detail.backdrop ?: detail.poster
                if (!backdropUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = backdropUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .alpha(0.25f)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0x770B0E14), ObsidianCard)
                                )
                            )
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Surface(
                        color = ObsidianElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.width(106.dp).aspectRatio(0.67f)
                    ) {
                        if (!detail.poster.isNullOrBlank()) {
                            AsyncImage(
                                model = detail.poster,
                                contentDescription = detail.title,
                                contentScale = ContentScale.Crop,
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
                            detail.year?.let {
                                Surface(color = ObsidianElevated, shape = RoundedCornerShape(6.dp)) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Rounded.CalendarToday, contentDescription = null, tint = TealSync, modifier = Modifier.size(12.dp))
                                        Text("$it", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                                    }
                                }
                            }
                            detail.rating?.let {
                                Surface(color = ObsidianElevated, shape = RoundedCornerShape(6.dp)) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Rounded.Star, contentDescription = null, tint = WarningAmber, modifier = Modifier.size(12.dp))
                                        Text("%.1f".format(it), style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                                    }
                                }
                            }
                            val typeLabel = if (detail.isAnime) "Anime" else if (detail.type == "series") "Dizi" else "Film"
                            Surface(color = CoralPrimaryContainer, shape = RoundedCornerShape(6.dp)) {
                                Text(
                                    text = typeLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = CoralPrimary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }

                        if (detail.genres.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                detail.genres.take(4).forEach { g ->
                                    Surface(color = ObsidianElevated, shape = RoundedCornerShape(999.dp), border = BorderStroke(1.dp, BorderSubtle)) {
                                        Text(text = g, style = MaterialTheme.typography.labelSmall, color = TextSecondary, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                detail.synopsis?.takeIf { it.isNotBlank() }?.let { desc ->
                    Text(text = desc, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }

                HorizontalDivider(color = BorderSubtle)

                // If Series: show season chips and episode list
                if (detail.episodes.isNotEmpty()) {
                    Text(
                        text = "Bölüm Seç:",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )

                    val seasons = detail.episodes.map { it.season }.distinct().sorted()
                    if (seasons.size > 1) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(seasons) { s ->
                                FilterChip(
                                    selected = s == controller.selectedSeason,
                                    onClick = { controller.selectedSeason = s },
                                    label = { Text("$s. Sezon") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = CoralPrimary,
                                        selectedLabelColor = Color.White
                                    )
                                )
                            }
                        }
                    }

                    val seasonEpisodes = detail.episodes.filter { it.season == controller.selectedSeason }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        seasonEpisodes.forEach { ep ->
                            val isSelected = controller.selectedEpisode?.streamId == ep.streamId
                            Surface(
                                color = if (isSelected) CoralPrimaryContainer.copy(alpha = 0.5f) else ObsidianElevated,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, if (isSelected) CoralPrimary else BorderSubtle),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { controller.selectEpisode(ep) }
                                    .testTag("vessel_episode_${ep.season}_${ep.episode}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${ep.episode}",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (isSelected) CoralPrimary else TealSync,
                                        modifier = Modifier.width(32.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = ep.title ?: "${ep.season}. Sezon ${ep.episode}. Bölüm",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        Icons.Rounded.PlayArrow,
                                        contentDescription = "Oynat",
                                        tint = if (isSelected) CoralPrimary else TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }

                // Stream links section
                Text(
                    text = "Vessel Yayın Kaynakları",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )

                if (controller.isLoadingStreams) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(color = CoralPrimary, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Yayın kaynakları taranıyor...", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                } else if (controller.streamsError != null && controller.videoStreams.isEmpty()) {
                    Text(text = controller.streamsError ?: "Kaynak bulunamadı", color = ErrorRed)
                } else if (controller.videoStreams.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(controller.videoStreams.indices.toList()) { idx ->
                            val link = controller.videoStreams[idx]
                            val selected = idx == controller.selectedStreamIndex
                            Surface(
                                color = if (selected) TealSyncContainer else ObsidianBg,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, if (selected) TealSync else BorderSubtle),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { controller.selectedStreamIndex = idx }
                                    .testTag("vessel_stream_link_$idx")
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
                                        text = link.label,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (selected) TealSync else TextPrimary
                                    )
                                    link.quality?.let { q ->
                                        Text(text = "• $q", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                    }
                                    if (link.subtitles.isNotEmpty()) {
                                        Icon(Icons.Rounded.Subtitles, contentDescription = "Altyazı", tint = WarningAmber, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }

                    val payload = controller.buildSelectionPayload()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                payload?.let { (url, title) -> onAddToQueue(url, title) }
                            },
                            enabled = !isBusy && payload != null,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, TealSync.copy(alpha = 0.6f)),
                            modifier = Modifier.weight(1f).height(50.dp).testTag("vessel_add_to_queue_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, tint = TealSync, modifier = Modifier.size(18.dp))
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
                            modifier = Modifier.weight(1f).height(50.dp).testTag("vessel_play_now_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Hemen Oynat", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
