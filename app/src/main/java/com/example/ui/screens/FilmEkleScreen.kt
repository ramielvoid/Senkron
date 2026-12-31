package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.nuvio.NuvioScraper
import com.example.nuvio.NuvioStream
import com.example.nuvio.TmdbSearchItem
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun FilmEkleTabContent(
    controller: FilmEkleController,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayNow: (url: String, title: String) -> Unit,
    onAddToQueue: (url: String, title: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    LaunchedEffect(controller) { /* ensure context already in controller */ }

    Column(modifier = modifier.fillMaxSize()) {
        // manifest status
        if (controller.isLoadingManifest) {
            Text("Manifest yükleniyor...", color = TextSecondary, modifier = Modifier.padding(16.dp))
        }
        controller.manifestError?.let {
            Text("Manifest hatası: $it", color = androidx.compose.ui.graphics.Color.Red, modifier = Modifier.padding(16.dp))
        }

        // filter chips
        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("all" to "Tümü", "movie" to "Film", "tv" to "Dizi").forEach { (k, v) ->
                FilterChip(
                    selected = controller.mediaTypeFilter == k,
                    onClick = { controller.mediaTypeFilter = k },
                    label = { Text(v) }
                )
            }
        }

        // search bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = controller.query,
                onValueChange = { controller.query = it },
                placeholder = { Text("Film veya dizi ara...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = { controller.search() }, enabled = !controller.isSearching) {
                if (controller.isSearching) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text("Ara")
            }
        }

        controller.searchError?.let {
            Text(it, color = TextSecondary, modifier = Modifier.padding(horizontal = 16.dp))
        }

        val selected = controller.selected
        if (selected == null) {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(controller.searchResults) { item ->
                    Surface(
                        color = ObsidianElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clickable { controller.select(item) }
                    ) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (item.posterPath != null) {
                                AsyncImage(
                                    model = "https://image.tmdb.org/t/p/w92${item.posterPath}",
                                    contentDescription = item.title,
                                    modifier = Modifier.size(46.dp)
                                )
                                Spacer(Modifier.size(10.dp))
                            } else {
                                Icon(Icons.Rounded.Movie, contentDescription = null, modifier = Modifier.size(46.dp))
                                Spacer(Modifier.size(10.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, color = TextPrimary, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    (item.releaseDate ?: "") + " • " + if (item.mediaType == "tv") "Dizi" else "Film",
                                    color = TextSecondary,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // streams view
            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(selected.title, color = TextPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Button(onClick = { controller.clearSelection() }) { Text("Geri") }
                }
                if (controller.isLoadingStreams && controller.streams.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = CoralPrimary)
                    }
                } else {
                    controller.streamsError?.let { Text(it, color = TextSecondary) }
                    LazyColumn {
                        items(controller.streams) { (scraper, stream) ->
                            Surface(
                                color = ObsidianCard,
                                shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clickable {
                                        val title = stream.title ?: stream.name ?: selected.title
                                        if (canPlayImmediately) onPlayNow(stream.url, title) else onAddToQueue(stream.url, title)
                                    }
                            ) {
                                Column(Modifier.padding(10.dp)) {
                                    Text(scraper.name, color = TextPrimary, fontWeight = FontWeight.Bold)
                                    stream.title?.let {
                                        Text(it, color = TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text(stream.url, color = TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val tierLabel = com.example.nuvio.NuvioLanguageFilter.classify(stream)?.label
                                    val meta = listOfNotNull(tierLabel, stream.quality, stream.type).distinct().joinToString(" • ")
                                    if (meta.isNotBlank()) Text(meta, color = TextMuted, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        if (controller.isLoadingStreams || controller.isStillSearching) {
                            item {
                                Text(
                                    "Hâlâ aranıyor...",
                                    color = TextSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}