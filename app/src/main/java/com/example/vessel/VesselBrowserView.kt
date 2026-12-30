package com.example.vessel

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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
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

@Composable
fun VesselBrowserView(
    controller: VesselController,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayNow: (url: String, title: String) -> Unit,
    onAddToQueue: (url: String, title: String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (controller.selectedDetail != null) {
        VesselDetailView(
            controller = controller,
            canPlayImmediately = canPlayImmediately,
            isBusy = isBusy,
            onPlayNow = onPlayNow,
            onAddToQueue = onAddToQueue,
            modifier = modifier
        )
        return
    }

    if (controller.showLogsDialog) {
        VesselLogsDialog(
            logs = controller.engineManager.getLogs(),
            isNativeReady = controller.engineManager.isNativeEngineReady,
            initError = controller.engineManager.engineInitError,
            onDismiss = { controller.showLogsDialog = false }
        )
    }

    controller.selectedPluginForSetting?.let { plugin ->
        VesselPluginSettingsDialog(
            plugin = plugin,
            currentValue = controller.engineManager.repoClient.getPluginSetting(plugin.id, "mirrorUrl"),
            onSave = { key, value -> controller.savePluginSetting(plugin.id, key, value) },
            onDismiss = { controller.selectedPluginForSetting = null }
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Vessel Header & Subtab Bar
        VesselHeaderAndTabs(controller = controller)

        when (controller.subTab) {
            VesselSubTab.CATALOG -> VesselCatalogTab(controller = controller)
            VesselSubTab.SEARCH -> VesselSearchTab(controller = controller)
            VesselSubTab.LIVE_TV -> VesselLiveTvTab(
                controller = controller,
                canPlayImmediately = canPlayImmediately,
                isBusy = isBusy,
                onPlayNow = onPlayNow,
                onAddToQueue = onAddToQueue
            )
            VesselSubTab.PLUGINS -> VesselPluginsTab(controller = controller)
        }
    }
}

@Composable
private fun VesselHeaderAndTabs(controller: VesselController) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Engine status bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (controller.engineManager.isNativeEngineReady) TealSync else WarningAmber)
                )
                Text(
                    text = if (controller.engineManager.isNativeEngineReady) {
                        "Vessel Motoru (Native FFI) • Anthology-Vessel"
                    } else {
                        "Vessel Hybrid Motoru • Anthology-Vessel"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextSecondary
                )
            }
            TextButton(
                onClick = { controller.showLogsDialog = true },
                modifier = Modifier.testTag("vessel_logs_button")
            ) {
                Text("Kayıtlar", color = TealSync, style = MaterialTheme.typography.labelSmall)
            }
        }

        // Subtabs
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VesselSubTabButton(
                title = "Katalog",
                icon = Icons.Rounded.Movie,
                isSelected = controller.subTab == VesselSubTab.CATALOG,
                onClick = { controller.subTab = VesselSubTab.CATALOG },
                testTag = "vessel_subtab_catalog"
            )
            VesselSubTabButton(
                title = "Arama",
                icon = Icons.Rounded.Search,
                isSelected = controller.subTab == VesselSubTab.SEARCH,
                onClick = { controller.subTab = VesselSubTab.SEARCH },
                testTag = "vessel_subtab_search"
            )
            VesselSubTabButton(
                title = "Canlı TV",
                icon = Icons.Rounded.LiveTv,
                isSelected = controller.subTab == VesselSubTab.LIVE_TV,
                onClick = { controller.subTab = VesselSubTab.LIVE_TV },
                testTag = "vessel_subtab_livetv"
            )
            VesselSubTabButton(
                title = "Eklentiler",
                icon = Icons.Rounded.Extension,
                isSelected = controller.subTab == VesselSubTab.PLUGINS,
                onClick = { controller.subTab = VesselSubTab.PLUGINS },
                testTag = "vessel_subtab_plugins"
            )
        }
    }
}

@Composable
private fun VesselSubTabButton(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        color = if (isSelected) TealSyncContainer else ObsidianElevated,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (isSelected) TealSync else BorderSubtle),
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isSelected) TealSync else TextSecondary,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium),
                color = if (isSelected) TealSync else TextPrimary
            )
        }
    }
}

@Composable
private fun VesselCatalogTab(controller: VesselController) {
    if (controller.isLoadingHome && controller.homeShelves.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(color = CoralPrimary)
                Text("Vessel kataloğu yükleniyor...", color = TextSecondary)
            }
        }
        return
    }

    if (controller.homeShelves.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(36.dp))
                Text(
                    text = controller.homeError ?: controller.engineManager.engineInitError ?: "Katalog boş. Etkin bir Vessel eklentisi bulunamadı.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ErrorRed,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                OutlinedButton(onClick = { controller.loadHomeFeed() }) {
                    Text("Tekrar Dene", color = TealSync, fontWeight = FontWeight.Bold)
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Shelf lists
        items(controller.homeShelves, key = { it.id }) { shelf ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = shelf.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Surface(color = ObsidianElevated, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = shelf.pluginName,
                            style = MaterialTheme.typography.labelSmall,
                            color = TealSync,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(shelf.items, key = { "${it.pluginId}_${it.id}" }) { item ->
                        VesselMediaCard(
                            item = item,
                            onClick = { controller.openDetail(item) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VesselSearchTab(controller: VesselController) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Search Input
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = controller.searchInput,
                onValueChange = { controller.searchInput = it },
                placeholder = { Text("Vessel'da ara (Film, Dizi, Anime)...", maxLines = 1) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TealSync) },
                trailingIcon = {
                    if (controller.searchInput.isNotEmpty()) {
                        IconButton(onClick = { controller.clearSearch() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Temizle")
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { controller.runSearch() }),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = TealSync,
                    unfocusedBorderColor = BorderSubtle,
                    focusedContainerColor = ObsidianBg,
                    unfocusedContainerColor = ObsidianBg,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedPlaceholderColor = TextMuted,
                    unfocusedPlaceholderColor = TextMuted
                ),
                modifier = Modifier.weight(1f).testTag("vessel_search_input")
            )
            Button(
                onClick = { controller.runSearch() },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TealSync),
                modifier = Modifier.height(52.dp).testTag("vessel_search_button")
            ) {
                Text("Ara", color = ObsidianBg, fontWeight = FontWeight.Bold)
            }
        }

        // Category Filter Chips
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("all" to "Tümü", "movie" to "Filmler", "series" to "Diziler", "anime" to "Animeler").forEach { (type, label) ->
                FilterChip(
                    selected = controller.selectedCategoryFilter == type,
                    onClick = {
                        controller.selectedCategoryFilter = type
                        if (controller.searchInput.length >= 2) controller.runSearch()
                    },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = TealSyncContainer,
                        selectedLabelColor = TealSync
                    )
                )
            }
        }

        if (controller.isSearching) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(color = TealSync)
                    Text("Aranıyor: \"${controller.lastSearchQuery}\"", color = TextSecondary)
                    Text("Vessel eklentileri taranıyor...", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }
        } else if (controller.searchError != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(36.dp))
                    Text(
                        text = controller.searchError ?: "Arama hatası",
                        color = ErrorRed,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Surface(color = TealSyncContainer, shape = RoundedCornerShape(12.dp)) {
                        TextButton(onClick = { controller.runSearch(controller.lastSearchQuery) }) {
                            Text("Tekrar Dene", color = TealSync, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        } else if (controller.searchResults.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (controller.searchHasRun) {
                        "Sonuç bulunamadı: \"${controller.lastSearchQuery}\""
                    } else {
                        "Film, dizi veya anime aramak için yazın."
                    },
                    color = TextSecondary,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(controller.searchResults, key = { "${it.pluginId}_${it.id}" }) { item ->
                    VesselMediaCard(
                        item = item,
                        onClick = { controller.openDetail(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun VesselLiveTvTab(
    controller: VesselController,
    canPlayImmediately: Boolean,
    isBusy: Boolean,
    onPlayNow: (url: String, title: String) -> Unit,
    onAddToQueue: (url: String, title: String) -> Unit
) {
    if (controller.isLoadingLiveTv && controller.liveCategories.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = TealSync)
        }
        return
    }

    val categories = controller.liveCategories
    if (categories.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(controller.liveTvError ?: "Canlı TV kanalları bulunamadı", color = TextSecondary)
        }
        return
    }

    val safeIndex = controller.selectedLiveCategoryIndex.coerceIn(0, categories.size - 1)
    val currentCategory = categories[safeIndex]

    Column(modifier = Modifier.fillMaxSize()) {
        // Group Categories Tabs
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(categories.indices.toList()) { idx ->
                val cat = categories[idx]
                FilterChip(
                    selected = idx == safeIndex,
                    onClick = { controller.selectedLiveCategoryIndex = idx },
                    label = { Text("${cat.title} (${cat.count})") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = TealSyncContainer,
                        selectedLabelColor = TealSync
                    )
                )
            }
        }

        // Channels Grid
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(currentCategory.channels, key = { it.id }) { ch ->
                Surface(
                    color = ObsidianCard,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            controller.selectLiveChannel(ch)
                            if (canPlayImmediately) {
                                onPlayNow(ch.streamUrl, "Canlı TV: ${ch.name}")
                            } else {
                                onAddToQueue(ch.streamUrl, "Canlı TV: ${ch.name}")
                            }
                        }
                        .testTag("vessel_channel_${ch.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = ObsidianElevated,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.size(44.dp)
                        ) {
                            if (!ch.logo.isNullOrBlank()) {
                                AsyncImage(
                                    model = ch.logo,
                                    contentDescription = ch.name,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().padding(4.dp)
                                )
                            } else {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.LiveTv, contentDescription = null, tint = TealSync, modifier = Modifier.size(24.dp))
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ch.name,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "HLS Canlı Akış",
                                style = MaterialTheme.typography.labelSmall,
                                color = TealSync
                            )
                        }

                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = "Oynat",
                            tint = TealSync,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VesselPluginsTab(controller: VesselController) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Repo info banner
        item {
            Surface(
                color = ObsidianCard,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, TealSync.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = controller.repoTitle,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = controller.repoDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    IconButton(
                        onClick = { controller.loadPlugins() },
                        modifier = Modifier.testTag("vessel_refresh_repo_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Yenile", tint = TealSync)
                    }
                }
            }
        }

        items(controller.allRepoPlugins, key = { it.id }) { p ->
            Surface(
                color = ObsidianElevated,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth().testTag("vessel_plugin_card_${p.id}")
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = ObsidianBg,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.size(38.dp)
                        ) {
                            if (!p.iconUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = p.iconUrl,
                                    contentDescription = p.name,
                                    modifier = Modifier.fillMaxSize().padding(4.dp)
                                )
                            } else {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Extension, contentDescription = null, tint = CoralPrimary, modifier = Modifier.size(20.dp))
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${p.name} v${p.version}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Text(
                                text = p.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (p.isInstalled) {
                            Switch(
                                checked = p.isEnabled,
                                onCheckedChange = { controller.togglePlugin(p.id, p.isEnabled) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = TealSync,
                                    checkedTrackColor = TealSyncContainer
                                ),
                                modifier = Modifier.testTag("vessel_plugin_switch_${p.id}")
                            )
                        } else {
                            Button(
                                onClick = { controller.installPlugin(p.id) },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = TealSync),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.height(36.dp).testTag("vessel_plugin_install_${p.id}")
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, tint = ObsidianBg, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Yükle", color = ObsidianBg, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                            }
                        }
                    }

                    // Capabilities tags & actions row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            p.capabilities.forEach { cap ->
                                Surface(color = ObsidianBg, shape = RoundedCornerShape(4.dp)) {
                                    Text(
                                        text = cap,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        if (p.isInstalled) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                IconButton(
                                    onClick = { controller.selectedPluginForSetting = p },
                                    modifier = Modifier.size(32.dp).testTag("vessel_plugin_settings_${p.id}")
                                ) {
                                    Icon(Icons.Rounded.Settings, contentDescription = "Ayarlar", tint = TextSecondary, modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    onClick = { controller.uninstallPlugin(p.id) },
                                    modifier = Modifier.size(32.dp).testTag("vessel_plugin_delete_${p.id}")
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Kaldır", tint = ErrorRed, modifier = Modifier.size(16.dp))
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
private fun VesselMediaCard(
    item: VesselMediaItem,
    onClick: () -> Unit
) {
    Surface(
        color = ObsidianElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier
            .width(112.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("vessel_media_card_${item.id}")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.67f)
                    .background(ObsidianCard)
            ) {
                if (!item.poster.isNullOrBlank()) {
                    AsyncImage(
                        model = item.poster,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(Icons.Rounded.Movie, contentDescription = null, tint = TextMuted)
                    }
                }

                item.rating?.let { r ->
                    Surface(
                        color = Color.Black.copy(alpha = 0.75f),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.padding(4.dp).align(Alignment.TopEnd)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(Icons.Rounded.Star, contentDescription = null, tint = WarningAmber, modifier = Modifier.size(10.dp))
                            Text("%.1f".format(r), style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                        }
                    }
                }
            }

            Column(modifier = Modifier.padding(6.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.year?.toString() ?: item.pluginName,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun VesselLogsDialog(
    logs: List<String>,
    isNativeReady: Boolean,
    initError: String?,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = ObsidianElevated,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth().height(420.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Vessel Motoru Kayıtları",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Kapat", tint = TextSecondary)
                    }
                }

                Surface(
                    color = if (isNativeReady) TealSyncContainer else ObsidianCard,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                ) {
                    Text(
                        text = if (isNativeReady) "Durum: Native QuickJS/Rust Motoru Hazır" else "Durum: Hybrid Mod (${initError ?: "Native başlatılıyor"})",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isNativeReady) TealSync else WarningAmber,
                        modifier = Modifier.padding(8.dp)
                    )
                }

                HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(vertical = 6.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(logs.reversed()) { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VesselPluginSettingsDialog(
    plugin: VesselPluginItem,
    currentValue: String,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var mirrorInput by remember { mutableStateOf(currentValue) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = ObsidianElevated,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth().padding(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${plugin.name} Ayarları",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = "Özel Site / Ayna Adresi (Mirror URL):",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                OutlinedTextField(
                    value = mirrorInput,
                    onValueChange = { mirrorInput = it },
                    placeholder = { Text("https://...") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TealSync,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Vazgeç", color = TextSecondary)
                    }
                    Button(
                        onClick = { onSave("mirrorUrl", mirrorInput.trim()) },
                        colors = ButtonDefaults.buttonColors(containerColor = TealSync)
                    ) {
                        Text("Kaydet", color = ObsidianBg, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
