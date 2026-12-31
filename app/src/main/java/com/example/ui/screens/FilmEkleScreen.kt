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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.nuvio.NuvioEpisode
import com.example.nuvio.NuvioSeason
import com.example.nuvio.TmdbSearchItem

// Shared corner shapes for the Add Video panel: pill for controls/chips, 20dp for cards/posters.
internal val AddVideoPillShape = RoundedCornerShape(percent = 50)
internal val AddVideoCardShape = RoundedCornerShape(20.dp)

@Composable
fun FilmEkleTabContent(
    controller: FilmEkleController,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayNow: (url: String, title: String) -> Unit,
    onAddToQueue: (url: String, title: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxSize()) {
        if (controller.isLoadingManifest) {
            Text(
                "Manifest yükleniyor...",
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )
        }
        controller.manifestError?.let {
            Text(
                "Manifest hatası: $it",
                color = colors.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )
        }

        val selected = controller.selected
        if (selected == null) {
            FilmSearchView(controller)
        } else {
            FilmDetailView(
                controller = controller,
                item = selected,
                canPlayImmediately = canPlayImmediately,
                isBusy = isBusy,
                onPlayNow = onPlayNow,
                onAddToQueue = onAddToQueue
            )
        }
    }
}

@Composable
private fun FilmSearchView(controller: FilmEkleController) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxSize()) {
        // Search input + orange "Ara" button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = controller.query,
                onValueChange = { controller.query = it },
                placeholder = { Text("Film veya dizi ara...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.primary) },
                trailingIcon = {
                    if (controller.query.isNotEmpty()) {
                        IconButton(onClick = { controller.query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Aramayı temizle", tint = colors.onSurfaceVariant)
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { controller.search() }),
                shape = AddVideoPillShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.primary,
                    unfocusedBorderColor = colors.primary,
                    focusedContainerColor = colors.surfaceContainerLowest,
                    unfocusedContainerColor = colors.surfaceContainerLowest,
                    focusedTextColor = colors.onSurface,
                    unfocusedTextColor = colors.onSurface,
                    focusedPlaceholderColor = colors.onSurfaceVariant,
                    unfocusedPlaceholderColor = colors.onSurfaceVariant
                ),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { controller.search() },
                enabled = !controller.isSearching,
                shape = AddVideoPillShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary
                ),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                modifier = Modifier.height(52.dp)
            ) {
                Text("Ara", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }

        when {
            controller.isSearching -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(color = colors.primary)
                        Text("Aranıyor...", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                }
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
                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = colors.error, modifier = Modifier.size(36.dp))
                        Text(
                            text = controller.searchError ?: "Arama hatası",
                            color = colors.error,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                        Surface(color = colors.secondaryContainer, shape = AddVideoPillShape) {
                            TextButton(onClick = { controller.search() }) {
                                Text("Tekrar Dene", color = colors.secondary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            controller.searchResults.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (controller.query.isNotBlank()) {
                            "Film veya dizi aramak için \"Ara\"ya bas."
                        } else {
                            "Film veya dizi aramak için yaz."
                        },
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                }
            }

            else -> {
                // Results header: fire icon, title, count badge, refresh
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocalFireDepartment,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "Arama Sonuçları",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = colors.secondaryContainer,
                        shape = AddVideoPillShape
                    ) {
                        Text(
                            text = "${controller.searchResults.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    IconButton(onClick = { controller.search() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Yenile", tint = colors.onSurfaceVariant)
                    }
                }

                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(
                        items = controller.searchResults,
                        key = { index, item -> "${item.mediaType}_${item.id}_$index" }
                    ) { _, item ->
                        SearchResultCard(item = item, onClick = { controller.select(item) })
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultCard(item: TmdbSearchItem, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surfaceContainerHigh,
        shape = AddVideoCardShape,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.67f)
            .clip(AddVideoCardShape)
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (!item.posterPath.isNullOrBlank()) {
                AsyncImage(
                    model = "https://image.tmdb.org/t/p/w342${item.posterPath}",
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Movie, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(40.dp))
                }
            }

            // Dark gradient at the bottom with title + year/type
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                colors.surfaceContainerLowest.copy(alpha = 0.7f),
                                colors.surfaceContainerLowest.copy(alpha = 0.95f)
                            )
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val year = item.releaseDate?.take(4)?.takeIf { it.length == 4 }
                val meta = listOfNotNull(year, if (item.mediaType == "tv") "Dizi" else "Film")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta.joinToString(" • "),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilmDetailView(
    controller: FilmEkleController,
    item: TmdbSearchItem,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayNow: (url: String, title: String) -> Unit,
    onAddToQueue: (url: String, title: String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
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
                text = item.title,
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
            // Hero: poster left, title + badges + genre chips right
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                Surface(
                    color = colors.surfaceContainerHigh,
                    shape = AddVideoCardShape,
                    border = BorderStroke(1.dp, colors.outlineVariant),
                    modifier = Modifier
                        .width(110.dp)
                        .aspectRatio(0.67f)
                ) {
                    if (!item.posterPath.isNullOrBlank()) {
                        AsyncImage(
                            model = "https://image.tmdb.org/t/p/w342${item.posterPath}",
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(AddVideoCardShape)
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Movie, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(36.dp))
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val year = item.releaseDate?.take(4)?.takeIf { it.length == 4 }
                        if (year != null) {
                            MetaBadge(icon = Icons.Rounded.CalendarToday, text = year, tint = colors.secondary)
                        }
                        if (item.voteAverage > 0.0) {
                            MetaBadge(
                                icon = Icons.Rounded.Star,
                                text = "%.1f".format(item.voteAverage),
                                tint = colors.primary
                            )
                        }
                    }

                    if (controller.selectedGenres.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            controller.selectedGenres.take(5).forEach { genre ->
                                GenreChip(genre)
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!item.overview.isNullOrBlank()) {
                    Text(
                        text = item.overview,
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
                            onClick = { controller.retryPick(onPlayNow, onAddToQueue) },
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Text("Tekrar Dene", color = colors.primary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val canQueueTarget = item.mediaType != "tv" || controller.selectedEpisode != null
                    OutlinedButton(
                        onClick = { controller.pickAndQueue(onAddToQueue) },
                        enabled = !isBusy && canQueueTarget && !controller.isFindingSource,
                        shape = AddVideoPillShape,
                        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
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

                    val hasSeriesEpisode = item.mediaType != "tv" || controller.selectedEpisode != null
                    Button(
                        onClick = { controller.pickAndPlay(onPlayNow) },
                        enabled = !isBusy && canPlayImmediately && hasSeriesEpisode && !controller.isFindingSource,
                        shape = AddVideoPillShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Hemen Oynat",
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

                if (controller.isFindingSource) {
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
                            text = "Kaynaklar aranıyor...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant
                        )
                    }
                }

                if (item.mediaType == "tv") {
                    EpisodesSection(
                        controller = controller,
                        seriesTitle = item.title,
                        canPlayImmediately = canPlayImmediately,
                        isBusy = isBusy,
                        onPlayNow = onPlayNow
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodesSection(
    controller: FilmEkleController,
    seriesTitle: String,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayNow: (url: String, title: String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Bölümler",
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface
        )

        if (controller.seasons.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                controller.seasons.forEach { season ->
                    SeasonChip(
                        season = season,
                        selected = season.seasonNumber == controller.selectedSeason,
                        onClick = { controller.selectSeason(season.seasonNumber) }
                    )
                }
            }
        }

        when {
            controller.isLoadingEpisodes -> {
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
                        text = "Bölümler yükleniyor...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )
                }
            }

            controller.episodes.isEmpty() -> {
                if (!controller.episodesError.isNullOrBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = controller.episodesError ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant
                        )
                        TextButton(
                            onClick = { controller.retryEpisodes() },
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Text("Tekrar Dene", color = colors.primary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    controller.episodes.forEach { episode ->
                        EpisodeRow(
                            episode = episode,
                            seriesTitle = seriesTitle,
                            selected = controller.selectedEpisode == episode,
                            enabled = canPlayImmediately && !isBusy && !controller.isFindingSource,
                            onPlay = {
                                if (canPlayImmediately && !isBusy && !controller.isFindingSource) {
                                    controller.playEpisode(episode, onPlayNow)
                                } else {
                                    controller.selectEpisode(episode)
                                }
                            }
                        )
                    }
                }
            }
        }

        if (!canPlayImmediately) {
            Text(
                text = "Not: Bu odada bölüm oynatma yetkisi kurucu ve moderatörlere ait. Bölümü seçip sıraya ekleyebilirsin.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SeasonChip(
    season: NuvioSeason,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (selected) colors.primary else colors.surfaceContainerHigh,
        shape = AddVideoPillShape,
        border = BorderStroke(1.dp, if (selected) colors.primary else colors.outlineVariant),
        modifier = Modifier
            .clip(AddVideoPillShape)
            .clickable(onClick = onClick)
    ) {
        Text(
            text = "Sezon ${season.seasonNumber}",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = if (selected) colors.onPrimary else colors.onSurface,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun EpisodeRow(
    episode: NuvioEpisode,
    seriesTitle: String,
    selected: Boolean,
    enabled: Boolean,
    onPlay: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (selected) colors.secondaryContainer else colors.surfaceContainerHigh,
        shape = AddVideoCardShape,
        border = BorderStroke(1.dp, if (selected) colors.primary else colors.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(AddVideoCardShape)
            .clickable(onClick = onPlay)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = if (selected) colors.primary else colors.surfaceContainerHighest,
                shape = AddVideoPillShape
            ) {
                Text(
                    text = "${episode.episode}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) colors.onPrimary else colors.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = episode.title ?: "${episode.episode}. Bölüm",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selected) colors.onSecondaryContainer else colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val year = episode.airDate?.take(4)?.takeIf { it.length == 4 }
                if (year != null) {
                    Text(
                        text = year,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
                    )
                }
            }
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "${seriesTitle} ${episode.episode}. bölümü oynat",
                tint = if (enabled) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
internal fun MetaBadge(icon: ImageVector, text: String, tint: Color) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surfaceContainerHigh,
        shape = AddVideoPillShape,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurface
            )
        }
    }
}

@Composable
private fun GenreChip(text: String) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surfaceContainerHigh,
        shape = AddVideoPillShape,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}
