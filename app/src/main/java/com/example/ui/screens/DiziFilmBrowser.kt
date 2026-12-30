package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.annotation.SuppressLint
import android.net.Uri
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.DeletedPluginRecord
import com.example.data.WatchBuddyCategory
import com.example.data.WatchBuddyClient
import com.example.data.WatchBuddyCookieJar
import com.example.data.WatchBuddyMediaItem
import com.example.data.WatchBuddyPlugin
import com.example.data.WatchBuddyStreamResolver
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.CoralPrimaryContainer
import com.example.ui.theme.ErrorContainer
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.TealSync
import com.example.ui.theme.TealSyncContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun DiziFilmTabContent(
    controller: DiziFilmController,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayNow: (url: String, title: String) -> Unit,
    onAddToQueue: (url: String, title: String) -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(controller) {
        controller.ensureLoaded()
    }

    if (controller.showVerificationDialog) {
        WatchBuddyVerificationDialog(
            baseUrl = controller.verificationUrl,
            onDismiss = { controller.dismissVerificationDialog() },
            onVerified = { controller.onVerificationCompleted() }
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        when (val route = controller.currentRoute) {
            DiziFilmRoute.Home -> ProvidersHomeView(controller = controller)
            DiziFilmRoute.Deleted -> DeletedProvidersView(controller = controller)
            is DiziFilmRoute.PluginCatalog -> PluginCatalogView(
                controller = controller,
                plugin = controller.activePluginDetail ?: route.plugin
            )
            is DiziFilmRoute.CategoryGrid -> CategoryGridView(
                controller = controller,
                plugin = route.plugin,
                category = route.category
            )
            is DiziFilmRoute.ContentDetail -> ContentDetailView(
                controller = controller,
                plugin = route.plugin,
                item = route.item,
                canPlayImmediately = canPlayImmediately,
                isBusy = isBusy,
                onPlayNow = onPlayNow,
                onAddToQueue = onAddToQueue
            )
        }
    }
}

@Composable
private fun ProvidersHomeView(controller: DiziFilmController) {
    val activeQuery = controller.activeGlobalQuery

    Column(modifier = Modifier.fillMaxSize()) {
        // Global Search Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = controller.globalSearchInput,
                onValueChange = { controller.globalSearchInput = it },
                placeholder = { Text("Tüm aktif sağlayıcılarda ara...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = CoralPrimary)
                },
                trailingIcon = {
                    if (controller.globalSearchInput.isNotEmpty() || activeQuery != null) {
                        IconButton(onClick = { controller.clearGlobalSearch() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Aramayı temizle")
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { controller.runGlobalSearch() }),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CoralPrimary,
                    unfocusedBorderColor = BorderSubtle,
                    focusedContainerColor = ObsidianElevated,
                    unfocusedContainerColor = ObsidianElevated
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("watchbuddy_global_search_input")
            )

            Button(
                onClick = { controller.runGlobalSearch() },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                modifier = Modifier
                    .height(52.dp)
                    .testTag("watchbuddy_global_search_button")
            ) {
                Text("Ara", fontWeight = FontWeight.Bold)
            }
        }

        // Toolbar: Active count, Refresh, Silinenler
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (activeQuery == null) "Sağlayıcılar" else "Arama Sonuçları",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Surface(
                    color = TealSyncContainer,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = if (activeQuery == null) {
                            "${controller.filteredActivePlugins.size}"
                        } else {
                            "${controller.filteredGlobalResults.size}"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = TealSync,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (activeQuery == null) {
                    IconButton(
                        onClick = { controller.loadPlugins(forceRefresh = true) },
                        enabled = !controller.isLoadingPlugins,
                        modifier = Modifier.testTag("watchbuddy_refresh_plugins_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Sağlayıcıları yenile",
                            tint = TextSecondary
                        )
                    }
                }

                Surface(
                    color = ObsidianElevated,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { controller.openDeletedView() }
                        .testTag("watchbuddy_deleted_tab_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = null,
                            tint = CoralPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Silinenler (${controller.deletedPlugins.size})",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary
                        )
                    }
                }
            }
        }

        // Undo deletion banner
        controller.lastDeletedPlugin?.let { deleted ->
            Surface(
                color = ObsidianElevated,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, CoralPrimary.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${deleted.name} silindi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    TextButton(onClick = { controller.undoLastDelete() }) {
                        Text("Geri Al", color = TealSync, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = { controller.dismissUndoBanner() }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Kapat", tint = TextMuted, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        if (activeQuery != null) {
            GlobalSearchResultsSection(controller = controller)
        } else {
            ActivePluginsSection(controller = controller)
        }
    }
}

@Composable
private fun ActivePluginsSection(controller: DiziFilmController) {
    // Language chips & plugin name filter
    Column(modifier = Modifier.fillMaxSize()) {
        val languages = controller.availableLanguages
        if (languages.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = controller.selectedLanguage == null,
                        onClick = { controller.selectedLanguage = null },
                        label = { Text("Tümü") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CoralPrimary,
                            selectedLabelColor = Color.White,
                            containerColor = ObsidianElevated,
                            labelColor = TextSecondary
                        )
                    )
                }
                items(languages) { lang ->
                    FilterChip(
                        selected = controller.selectedLanguage.equals(lang, ignoreCase = true),
                        onClick = {
                            controller.selectedLanguage =
                                if (controller.selectedLanguage.equals(lang, ignoreCase = true)) null else lang
                        },
                        label = { Text(lang) },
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

        OutlinedTextField(
            value = controller.pluginNameQuery,
            onValueChange = { controller.pluginNameQuery = it },
            placeholder = { Text("Sağlayıcı adına göre filtrele...") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (controller.pluginNameQuery.isNotEmpty()) {
                    IconButton(onClick = { controller.pluginNameQuery = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Filtreyi temizle")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = TealSync,
                unfocusedBorderColor = BorderSubtle,
                focusedContainerColor = ObsidianBg,
                unfocusedContainerColor = ObsidianBg
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .testTag("watchbuddy_plugin_filter_input")
        )

        Spacer(modifier = Modifier.height(6.dp))

        when {
            controller.isLoadingPlugins && controller.activePlugins.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(color = CoralPrimary)
                        Text("Sağlayıcılar yükleniyor...", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                }
            }
            controller.pluginsError != null && controller.activePlugins.isEmpty() -> {
                ErrorRetryCard(
                    message = controller.pluginsError ?: "Bağlantı hatası.",
                    onRetry = { controller.loadPlugins(forceRefresh = true) },
                    onVerify = if (controller.pluginsNeedsVerification) {
                        { controller.openVerificationDialog() }
                    } else null
                )
            }
            controller.filteredActivePlugins.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Movie, contentDescription = null, tint = TextMuted, modifier = Modifier.size(40.dp))
                        Text(
                            text = if (controller.activePlugins.isEmpty()) "Tüm sağlayıcılar silinmiş" else "Eşleşen sağlayıcı yok",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = if (controller.activePlugins.isEmpty()) {
                                "Silinenler kısmından istediğin sağlayıcıları geri yükleyebilirsin."
                            } else {
                                "Farklı bir dil veya isim filtresi deneyebilirsin."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(controller.filteredActivePlugins, key = { it.name }) { plugin ->
                        PluginGridCard(
                            plugin = plugin,
                            onClick = { controller.openPlugin(plugin) },
                            onDelete = { controller.deletePlugin(plugin) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginGridCard(
    plugin: WatchBuddyPlugin,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = ObsidianElevated,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("plugin_card_${plugin.name}")
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                PluginFavicon(favicon = plugin.favicon, size = 34.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = plugin.name,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (plugin.language.isNotBlank()) {
                        Surface(
                            color = CoralPrimaryContainer,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            Text(
                                text = plugin.language,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = CoralPrimary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_plugin_${plugin.name}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "${plugin.name} sağlayıcısını sil",
                        tint = ErrorRed,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (plugin.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = plugin.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DeletedProvidersView(controller: DiziFilmController) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { controller.navigateBack() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Geri", tint = TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Silinenler (${controller.deletedPlugins.size})",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = "Buradaki sağlayıcılar güncelleme gelse bile geri eklenmez.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            if (controller.deletedPlugins.isNotEmpty()) {
                TextButton(
                    onClick = { controller.restoreAllDeleted() },
                    modifier = Modifier.testTag("restore_all_plugins_button")
                ) {
                    Text("Tümünü Aç", color = TealSync, fontWeight = FontWeight.Bold)
                }
            }
        }

        HorizontalDivider(color = BorderSubtle)

        if (controller.deletedPlugins.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = TextMuted, modifier = Modifier.size(40.dp))
                    Text("Silinen sağlayıcı yok", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(
                        "İstemediğin sağlayıcıların çöp kutusu simgesine dokunarak kalıcı olarak buraya taşıyabilirsin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(controller.deletedPlugins, key = { it.name }) { rec ->
                    Surface(
                        color = ObsidianElevated,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PluginFavicon(favicon = rec.favicon, size = 36.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = rec.name,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (rec.language.isNotBlank()) {
                                        Surface(color = CoralPrimaryContainer, shape = RoundedCornerShape(6.dp)) {
                                            Text(
                                                text = rec.language,
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = CoralPrimary,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                if (rec.description.isNotBlank()) {
                                    Text(
                                        text = rec.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = { controller.restorePlugin(rec.name) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, TealSync.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("restore_plugin_${rec.name}")
                            ) {
                                Icon(Icons.Rounded.Restore, contentDescription = null, tint = TealSync, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Geri Yükle", color = TealSync, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalSearchResultsSection(controller: DiziFilmController) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (controller.isGlobalSearching) {
            val progress = if (controller.globalSearchTotal > 0) {
                controller.globalSearchCompleted.toFloat() / controller.globalSearchTotal.toFloat()
            } else {
                0f
            }
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    color = CoralPrimary,
                    trackColor = BorderSubtle,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${controller.globalSearchCompleted} / ${controller.globalSearchTotal} sağlayıcı taranıyor...",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }

        controller.globalSearchError?.let { err ->
            Surface(
                color = ErrorContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = ErrorRed,
                        modifier = Modifier.weight(1f)
                    )
                    if (controller.pluginsNeedsVerification) {
                        TextButton(onClick = { controller.openVerificationDialog() }) {
                            Text("Doğrula", color = TealSync, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        val counts = controller.globalResultPluginCounts
        if (counts.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = controller.globalSelectedPluginFilter == null,
                        onClick = { controller.globalSelectedPluginFilter = null },
                        label = { Text("Tümü (${controller.globalResults.size})") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TealSync,
                            selectedLabelColor = ObsidianBg,
                            containerColor = ObsidianElevated,
                            labelColor = TextSecondary
                        )
                    )
                }
                items(counts) { (pName, count) ->
                    FilterChip(
                        selected = controller.globalSelectedPluginFilter == pName,
                        onClick = {
                            controller.globalSelectedPluginFilter =
                                if (controller.globalSelectedPluginFilter == pName) null else pName
                        },
                        label = { Text("$pName ($count)") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TealSync,
                            selectedLabelColor = ObsidianBg,
                            containerColor = ObsidianElevated,
                            labelColor = TextSecondary
                        )
                    )
                }
            }
        }

        val results = controller.filteredGlobalResults
        if (results.isEmpty() && !controller.isGlobalSearching) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Sonuç bulunamadı.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(results, key = { "${it.pluginName}|${it.url}" }) { item ->
                    MediaPosterCard(
                        item = item,
                        showPluginBadge = true,
                        onClick = {
                            val plugin = controller.activePlugins.firstOrNull { it.name == item.pluginName }
                                ?: WatchBuddyPlugin(item.pluginName, "", "", null, null)
                            controller.openContent(plugin, item)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PluginCatalogView(
    controller: DiziFilmController,
    plugin: WatchBuddyPlugin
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
            PluginFavicon(favicon = plugin.favicon, size = 30.dp)
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = plugin.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (plugin.language.isNotBlank()) {
                    Text(
                        text = plugin.language,
                        style = MaterialTheme.typography.labelSmall,
                        color = TealSync
                    )
                }
            }
        }

        // In-plugin search bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = controller.pluginSearchInput,
                onValueChange = { controller.pluginSearchInput = it },
                placeholder = { Text("${plugin.name} içinde ara...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TealSync) },
                trailingIcon = {
                    if (controller.pluginSearchInput.isNotEmpty() || controller.activePluginSearchQuery != null) {
                        IconButton(onClick = { controller.clearPluginSearch() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Aramayı temizle")
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { controller.runPluginSearch(plugin.name) }),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = TealSync,
                    unfocusedBorderColor = BorderSubtle,
                    focusedContainerColor = ObsidianElevated,
                    unfocusedContainerColor = ObsidianElevated
                ),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { controller.runPluginSearch(plugin.name) },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary),
                modifier = Modifier.height(52.dp)
            ) {
                Text("Ara", fontWeight = FontWeight.Bold)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        when {
            controller.activePluginSearchQuery != null -> {
                when {
                    controller.isPluginSearching -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = CoralPrimary)
                        }
                    }
                    controller.pluginSearchError != null -> {
                        ErrorRetryCard(
                            message = controller.pluginSearchError ?: "Arama hatası",
                            onRetry = { controller.runPluginSearch(plugin.name) },
                            onVerify = if (controller.pluginSearchNeedsVerification) {
                                { controller.openVerificationDialog(controller.pluginSearchVerifyUrl) }
                            } else null
                        )
                    }
                    controller.pluginSearchResults.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Bu eklentide sonuç bulunamadı.", color = TextSecondary)
                        }
                    }
                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            contentPadding = PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(controller.pluginSearchResults, key = { it.url }) { item ->
                                MediaPosterCard(
                                    item = item,
                                    showPluginBadge = false,
                                    onClick = { controller.openContent(plugin, item) }
                                )
                            }
                        }
                    }
                }
            }
            controller.isLoadingPluginDetail && plugin.mainPage.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CoralPrimary)
                }
            }
            plugin.mainPage.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Kategori bulunamadı. Yukarıdan arama yapabilirsin.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(plugin.mainPage, key = { it.encodedUrl }) { category ->
                        CategoryCarouselSection(
                            controller = controller,
                            plugin = plugin,
                            category = category
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryCarouselSection(
    controller: DiziFilmController,
    plugin: WatchBuddyPlugin,
    category: WatchBuddyCategory
) {
    LaunchedEffect(plugin.name, category.encodedUrl) {
        controller.ensureCategoryRowLoaded(plugin.name, category)
    }

    val rowState = controller.categoryRows["${plugin.name}|${category.encodedUrl}"] ?: CategoryRowState.Loading

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = category.displayName,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { controller.openCategoryGrid(plugin, category) }) {
                Text("Tümünü Gör", color = CoralPrimary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = CoralPrimary, modifier = Modifier.size(18.dp))
            }
        }

        when (rowState) {
            CategoryRowState.Idle, CategoryRowState.Loading -> {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(5) {
                        Box(
                            modifier = Modifier
                                .width(112.dp)
                                .aspectRatio(0.67f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(ObsidianElevated)
                        )
                    }
                }
            }
            is CategoryRowState.Error -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = rowState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    if (rowState.verifyUrl != null) {
                        TextButton(onClick = { controller.openVerificationDialog(rowState.verifyUrl) }) {
                            Text("Doğrula", color = CoralPrimary, fontWeight = FontWeight.Bold)
                        }
                    }
                    TextButton(onClick = { controller.retryCategoryRow(plugin.name, category) }) {
                        Text("Yenile", color = TealSync)
                    }
                }
            }
            is CategoryRowState.Ready -> {
                if (rowState.items.isEmpty()) {
                    Text(
                        text = "Bu kategoride içerik yok.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(rowState.items, key = { it.url }) { item ->
                            MediaPosterCard(
                                item = item,
                                showPluginBadge = false,
                                onClick = { controller.openContent(plugin, item) },
                                modifier = Modifier.width(114.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryGridView(
    controller: DiziFilmController,
    plugin: WatchBuddyPlugin,
    category: WatchBuddyCategory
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
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = category.displayName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(text = plugin.name, style = MaterialTheme.typography.labelSmall, color = TealSync)
            }
        }

        if (controller.isGridLoading && controller.gridItems.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = CoralPrimary)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(controller.gridItems, key = { it.url }) { item ->
                    MediaPosterCard(
                        item = item,
                        showPluginBadge = false,
                        onClick = { controller.openContent(plugin, item) }
                    )
                }

                if (controller.gridHasMore) {
                    item(span = { GridItemSpan(3) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (controller.isGridLoading) {
                                CircularProgressIndicator(color = CoralPrimary, modifier = Modifier.size(28.dp))
                            } else {
                                OutlinedButton(
                                    onClick = { controller.loadNextGridPage(plugin.name, category) },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, CoralPrimary.copy(alpha = 0.6f))
                                ) {
                                    Text("Daha Fazla Yükle", color = CoralPrimary, fontWeight = FontWeight.Bold)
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
internal fun MediaPosterCard(
    item: WatchBuddyMediaItem,
    showPluginBadge: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = ObsidianElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(0.67f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (!item.poster.isNullOrBlank()) {
                AsyncImage(
                    model = rememberWatchBuddyImageRequest(item.poster),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ObsidianCard),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Movie, contentDescription = null, tint = TextMuted, modifier = Modifier.size(28.dp))
                }
            }

            // Bottom readability gradient
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xDD0B0E14))
                        )
                    )
                    .padding(horizontal = 7.dp, vertical = 7.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (showPluginBadge && item.pluginName.isNotBlank()) {
                Surface(
                    color = Color(0xCC0B0E14),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                ) {
                    Text(
                        text = item.pluginName,
                        style = MaterialTheme.typography.labelSmall,
                        color = TealSync,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun rememberWatchBuddyImageRequest(url: String?): ImageRequest? {
    val context = LocalContext.current
    return remember(context, url) {
        val clean = WatchBuddyStreamResolver.normalizeAssetUrl(url) ?: return@remember null
        val origin = runCatching {
            val u = Uri.parse(clean)
            if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) "${u.scheme}://${u.host}/" else null
        }.getOrNull() ?: "${WatchBuddyStreamResolver.BASE_URL}/"
        val cookie = WatchBuddyCookieJar.getCookieHeader(clean)
        ImageRequest.Builder(context)
            .data(clean)
            .addHeader("User-Agent", WatchBuddyClient.ANDROID_CHROME_UA)
            .addHeader("Referer", origin)
            .apply {
                if (!cookie.isNullOrBlank()) {
                    addHeader("Cookie", cookie)
                }
            }
            .crossfade(true)
            .build()
    }
}

@Composable
internal fun PluginFavicon(favicon: String?, size: androidx.compose.ui.unit.Dp) {
    Surface(
        color = ObsidianBg,
        shape = CircleShape,
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.size(size)
    ) {
        if (!favicon.isNullOrBlank()) {
            AsyncImage(
                model = rememberWatchBuddyImageRequest(favicon),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
        } else {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(Icons.Rounded.Movie, contentDescription = null, tint = CoralPrimary, modifier = Modifier.size(size * 0.55f))
            }
        }
    }
}

@Composable
internal fun ErrorRetryCard(
    message: String,
    onRetry: () -> Unit,
    onVerify: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = ObsidianElevated,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onVerify != null) {
                        OutlinedButton(
                            onClick = onVerify,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, TealSync.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("watchbuddy_verify_button")
                        ) {
                            Text("Erişimi Doğrula", color = TealSync, fontWeight = FontWeight.Bold)
                        }
                    }
                    Button(
                        onClick = onRetry,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("watchbuddy_retry_button")
                    ) {
                        Text("Tekrar Dene", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WatchBuddyVerificationDialog(
    baseUrl: String,
    onDismiss: () -> Unit,
    onVerified: () -> Unit
) {
    val allowedHost = remember(baseUrl) {
        runCatching { Uri.parse(baseUrl).host?.lowercase() }.getOrNull().orEmpty()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = ObsidianCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.82f)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Erişim Doğrulaması",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = "Sayfa açıldığında aşağıdaki Devam Et butonuna dokun.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Kapat", tint = TextSecondary)
                    }
                }

                HorizontalDivider(color = BorderSubtle)

                AndroidView(
                    factory = { ctx ->
                        val cm = runCatching { CookieManager.getInstance() }.getOrNull()
                        cm?.setAcceptCookie(true)
                        WebView(ctx).apply {
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                databaseEnabled = false
                                allowFileAccess = false
                                allowContentAccess = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            }
                            cm?.setAcceptThirdPartyCookies(this, true)
                            webChromeClient = WebChromeClient()
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val host = request?.url?.host?.lowercase().orEmpty()
                                    return allowedHost.isNotEmpty() &&
                                        host != allowedHost &&
                                        !host.endsWith(".cloudflare.com") &&
                                        !host.endsWith(".challenges.cloudflare.com")
                                }

                                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                                    handler?.cancel()
                                }
                            }
                            loadUrl("${baseUrl.trimEnd('/')}/")
                        }
                    },
                    onRelease = { view ->
                        runCatching { CookieManager.getInstance()?.flush() }
                        view.destroy()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )

                HorizontalDivider(color = BorderSubtle)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Vazgeç", color = TextSecondary)
                    }
                    Button(
                        onClick = {
                            runCatching { CookieManager.getInstance()?.flush() }
                            onVerified()
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("watchbuddy_verification_done_button")
                    ) {
                        Text("Tamamladım, Devam Et", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
