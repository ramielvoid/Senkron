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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.DeletedPluginRecord
import com.example.data.FullHdFilmizleseneDirectClient
import com.example.data.HdFilmCehennemiDirectClient
import com.example.data.StremioAddonClient
import com.example.data.WatchBuddyCategory
import com.example.data.WatchBuddyClient
import com.example.data.WatchBuddyCookieJar
import com.example.data.WatchBuddyMediaItem
import com.example.data.WatchBuddyPlugin
import com.example.data.WatchBuddyStreamResolver
import com.example.ui.theme.WarningAmber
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
    val context = LocalContext.current
    LaunchedEffect(controller, context) {
        controller.ensureContext(context)
        controller.ensureLoaded()
    }

    if (controller.showVerificationDialog) {
        WatchBuddyVerificationDialog(
            baseUrl = controller.verificationUrl,
            onDismiss = { controller.dismissVerificationDialog() },
            onVerified = { controller.onVerificationCompleted() }
        )
    }

    if (controller.useVesselMode) {
        Column(modifier = modifier.fillMaxSize()) {
            SourceModeChipsRow(controller = controller)
            val vc = controller.vesselController
            if (vc != null) {
                com.example.vessel.VesselBrowserView(
                    controller = vc,
                    canPlayImmediately = canPlayImmediately,
                    isBusy = isBusy,
                    onPlayNow = onPlayNow,
                    onAddToQueue = onAddToQueue,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CoralPrimary)
                }
            }
        }
        return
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
fun SourceModeChipsRow(controller: DiziFilmController) {
    val inStremio = controller.useStremioMode
    val inFullHd = controller.useFullHdMode
    val inVessel = controller.useVesselMode
    val inHdFilm = controller.sourceMode == DiziFilmSourceMode.DIRECT

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = inFullHd,
            onClick = { controller.selectSourceMode(DiziFilmSourceMode.FULLHD) },
            label = {
                Text(
                    text = "FullHD",
                    maxLines = 1,
                    fontWeight = if (inFullHd) FontWeight.Bold else FontWeight.Medium
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = CoralPrimaryContainer,
                selectedLabelColor = CoralPrimary,
                containerColor = ObsidianElevated,
                labelColor = TextSecondary
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = inFullHd,
                borderColor = BorderSubtle,
                selectedBorderColor = CoralPrimary.copy(alpha = 0.6f)
            ),
            modifier = Modifier.testTag("source_mode_fullhd_chip")
        )
        FilterChip(
            selected = inVessel,
            onClick = { controller.selectSourceMode(DiziFilmSourceMode.VESSEL) },
            label = {
                Text(
                    text = "Vessel",
                    maxLines = 1,
                    fontWeight = if (inVessel) FontWeight.Bold else FontWeight.Medium
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = TealSyncContainer,
                selectedLabelColor = TealSync,
                containerColor = ObsidianElevated,
                labelColor = TextSecondary
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = inVessel,
                borderColor = BorderSubtle,
                selectedBorderColor = TealSync.copy(alpha = 0.6f)
            ),
            modifier = Modifier.testTag("source_mode_vessel_chip")
        )
        FilterChip(
            selected = inHdFilm,
            onClick = { controller.selectSourceMode(DiziFilmSourceMode.DIRECT) },
            label = {
                Text(
                    text = "HDFilm",
                    maxLines = 1,
                    fontWeight = if (inHdFilm) FontWeight.Bold else FontWeight.Medium
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = CoralPrimaryContainer,
                selectedLabelColor = CoralPrimary,
                containerColor = ObsidianElevated,
                labelColor = TextSecondary
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = inHdFilm,
                borderColor = BorderSubtle,
                selectedBorderColor = CoralPrimary.copy(alpha = 0.6f)
            ),
            modifier = Modifier.testTag("source_mode_direct_chip")
        )
        FilterChip(
            selected = inStremio,
            onClick = { controller.selectSourceMode(DiziFilmSourceMode.STREMIO) },
            label = {
                Text(
                    text = "Stremio",
                    maxLines = 1,
                    fontWeight = if (inStremio) FontWeight.Bold else FontWeight.Medium
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = TealSyncContainer,
                selectedLabelColor = TealSync,
                containerColor = ObsidianElevated,
                labelColor = TextSecondary
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = inStremio,
                borderColor = BorderSubtle,
                selectedBorderColor = TealSync.copy(alpha = 0.6f)
            ),
            modifier = Modifier.testTag("source_mode_stremio_chip")
        )
    }
}

@Composable
private fun ProvidersHomeView(controller: DiziFilmController) {
    val activeQuery = controller.activeGlobalQuery
    val inStremio = controller.useStremioMode
    val inFullHd = controller.useFullHdMode
    val activePlugin = when (controller.sourceMode) {
        DiziFilmSourceMode.STREMIO -> controller.stremioPlugin
        DiziFilmSourceMode.DIRECT -> controller.directPlugin
        DiziFilmSourceMode.FULLHD -> controller.fullHdPlugin
        DiziFilmSourceMode.VESSEL -> controller.fullHdPlugin
    }
    val usesAccentTeal = inStremio
    val siteLabel = controller.currentDirectDomainLabel()

    Column(modifier = Modifier.fillMaxSize()) {
        // Source mode switch: FullHD, Vessel, HDFilm, Stremio
        SourceModeChipsRow(controller = controller)

        if (inStremio) {
            StremioAddonConnectionCard(controller = controller)
        } else {
            DirectSiteDomainCard(controller = controller)
        }

        // Search Bar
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
                placeholder = {
                    Text(
                        if (inStremio) "Film veya dizi ara (Stremio)..." else "$siteLabel'de ara...",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = if (usesAccentTeal) TealSync else CoralPrimary)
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
                    focusedBorderColor = if (usesAccentTeal) TealSync else CoralPrimary,
                    unfocusedBorderColor = BorderSubtle,
                    focusedContainerColor = ObsidianBg,
                    unfocusedContainerColor = ObsidianBg,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedPlaceholderColor = TextMuted,
                    unfocusedPlaceholderColor = TextMuted
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("watchbuddy_global_search_input")
            )

            Button(
                onClick = { controller.runGlobalSearch() },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = if (usesAccentTeal) TealSync else CoralPrimary),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                modifier = Modifier
                    .height(52.dp)
                    .testTag("watchbuddy_global_search_button")
            ) {
                Text("Ara", fontWeight = FontWeight.Bold, color = if (usesAccentTeal) ObsidianBg else Color.White)
            }
        }

        // Compact header badge + Refresh / Verify
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                PluginFavicon(favicon = activePlugin.favicon, size = 26.dp)
                Text(
                    text = when {
                        activeQuery != null -> "Arama Sonuçları"
                        inStremio -> controller.connectedStremioManifest?.name ?: "Stremio Eklentisi"
                        inFullHd -> "FullHDFilmizlesene"
                        else -> "HDFilmCehennemi"
                    },
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Surface(
                    color = TealSyncContainer,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = when {
                            activeQuery != null -> "${controller.filteredGlobalResults.size}"
                            inStremio -> if (controller.connectedStremioManifest != null) "Bağlı" else "Manifest"
                            else -> "Direkt"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = TealSync,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!usesAccentTeal && controller.pluginsNeedsVerification) {
                    TextButton(
                        onClick = { controller.openVerificationDialog() },
                        modifier = Modifier.testTag("watchbuddy_header_verify_button")
                    ) {
                        Text("Doğrula", color = CoralPrimary, fontWeight = FontWeight.Bold)
                    }
                }
                if (activeQuery != null) {
                    IconButton(
                        onClick = { controller.refreshDirectHome() },
                        enabled = !controller.isGlobalSearching,
                        modifier = Modifier.testTag("watchbuddy_refresh_plugins_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Yenile",
                            tint = TextSecondary
                        )
                    }
                }
            }
        }

        if (activeQuery != null) {
            GlobalSearchResultsSection(controller = controller)
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 28.dp, vertical = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = ObsidianElevated,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = if (usesAccentTeal) TealSync else CoralPrimary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                    Text(
                        text = "Film veya dizi ara",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        text = if (inStremio) {
                            "Yukarıya Stremio eklenti manifest.json adresini bağla; aradığın içerik açıldığında eklenti akışları doğrudan oynatıcıya aktarılır."
                        } else {
                            "Yukarıdan arama yaptığında yalnızca o sonuçlar, içerik seçtiğinde ise yalnızca o içeriğin kaynakları çekilir."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun DirectSiteDomainCard(controller: DiziFilmController) {
    val label = controller.currentDirectDomainLabel()
    Surface(
        color = ObsidianCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        if (!controller.showDirectDomainEditor) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "Adres: $label",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { controller.showDirectDomainEditor = true },
                    modifier = Modifier.testTag("direct_site_edit_domain_button")
                ) {
                    Text("Alan Adı", color = CoralPrimary, style = MaterialTheme.typography.labelMedium)
                }
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(12.dp)
            ) {
                Text(
                    text = if (controller.useFullHdMode) {
                        "FullHDFilmizlesene Güncel Alan Adı"
                    } else {
                        "HDFilmCehennemi Güncel Alan Adı"
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = controller.currentDirectDomainInput(),
                        onValueChange = { controller.updateCurrentDirectDomainInput(it) },
                        placeholder = {
                            Text(
                                if (controller.useFullHdMode) {
                                    FullHdFilmizleseneDirectClient.BASE_URL
                                } else {
                                    HdFilmCehennemiDirectClient.BASE_URL
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { controller.saveCurrentDirectDomain() }),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CoralPrimary,
                            unfocusedBorderColor = BorderSubtle,
                            focusedContainerColor = ObsidianBg,
                            unfocusedContainerColor = ObsidianBg,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedPlaceholderColor = TextMuted,
                            unfocusedPlaceholderColor = TextMuted
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("direct_site_domain_input")
                    )
                    Button(
                        onClick = { controller.saveCurrentDirectDomain() },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("direct_site_save_domain_button")
                    ) {
                        Text("Kaydet", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
                controller.directDomainError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelSmall,
                        color = ErrorRed
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { controller.showDirectDomainEditor = false }) {
                        Text("Vazgeç", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(onClick = { controller.resetCurrentDirectDomain() }) {
                        Text("Varsayılan", color = TealSync, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun StremioAddonConnectionCard(controller: DiziFilmController) {
    val manifest = controller.connectedStremioManifest
    Surface(
        color = ObsidianCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (manifest != null) TealSync.copy(alpha = 0.45f) else BorderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        if (!controller.showStremioUrlEditor && manifest != null) {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (manifest.supportsStreams && !manifest.configurationRequired) TealSync else WarningAmber)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${manifest.name} v${manifest.version}",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val prefixSummary = manifest.streamIdPrefixes().takeIf { it.isNotEmpty() }
                            ?.joinToString(", ")
                            ?.let { " • ID: $it" }
                            .orEmpty()
                        Text(
                            text = when {
                                manifest.configurationRequired ->
                                    "Uyarı: Yapılandırma (/configure) bağlantısı gerekiyor."
                                manifest.supportsStreams ->
                                    "${manifest.types.joinToString(", ")}$prefixSummary"
                                else ->
                                    "Uyarı: Bu eklenti yalnızca katalog/altyazı döndürüyor (stream yok)."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (manifest.supportsStreams && !manifest.configurationRequired) TextMuted else WarningAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = { controller.showStremioUrlEditor = true },
                        modifier = Modifier.testTag("stremio_edit_url_button")
                    ) {
                        Text("Değiştir", color = TealSync, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(12.dp)
            ) {
                Text(
                    text = "Stremio Eklentisi (manifest.json)",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = controller.stremioUrlInput,
                        onValueChange = { controller.stremioUrlInput = it },
                        placeholder = {
                            Text(
                                "https://.../manifest.json veya stremio://...",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { controller.connectStremioAddon() }),
                        shape = RoundedCornerShape(12.dp),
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
                        modifier = Modifier
                            .weight(1f)
                            .testTag("stremio_manifest_url_input")
                    )
                    Button(
                        onClick = { controller.connectStremioAddon() },
                        enabled = !controller.isConnectingStremio,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TealSync),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("stremio_connect_button")
                    ) {
                        if (controller.isConnectingStremio) {
                            CircularProgressIndicator(color = ObsidianBg, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        } else {
                            Text("Bağlan", color = ObsidianBg, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                controller.stremioConnectionError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelSmall,
                        color = ErrorRed
                    )
                }
                if (controller.savedStremioUrl.isNotBlank()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { controller.showStremioUrlEditor = false }) {
                            Text("Vazgeç", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(onClick = { controller.clearStremioAddon() }) {
                            Text("Temizle", color = ErrorRed, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivePluginsSection(controller: DiziFilmController) {
    Column(modifier = Modifier.fillMaxSize()) {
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
                            text = "Tüm sağlayıcılar silinmiş",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = "Silinenler kısmından istediğin sağlayıcıları geri yükleyebilirsin.",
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

        if (controller.deletedPlugins.isNotEmpty()) {
            OutlinedTextField(
                value = controller.deletedSearchQuery,
                onValueChange = { controller.deletedSearchQuery = it },
                placeholder = { Text("Sağlayıcı adına göre ara...") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = {
                    if (controller.deletedSearchQuery.isNotEmpty()) {
                        IconButton(onClick = { controller.deletedSearchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Aramayı temizle")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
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
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("watchbuddy_deleted_search_input")
            )
        }

        val visibleDeleted = controller.filteredDeletedPlugins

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
        } else if (visibleDeleted.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(36.dp))
                    Text("Eşleşen silinen sağlayıcı yok", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(
                        "Farklı bir sağlayıcı adı deneyebilirsin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(visibleDeleted, key = { it.name }) { rec ->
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
    val usesAccentTeal = controller.useStremioMode
    Column(modifier = Modifier.fillMaxSize()) {
        if (controller.isGlobalSearching) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(color = if (usesAccentTeal) TealSync else CoralPrimary)
                    Text(
                        text = if (controller.useStremioMode) {
                            "Stremio kataloğunda aranıyor..."
                        } else {
                            "${controller.currentDirectDomainLabel()} üzerinde aranıyor..."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
            return
        }

        controller.globalSearchError?.let { err ->
            ErrorRetryCard(
                message = err,
                onRetry = {
                    controller.activeGlobalQuery?.let { controller.runGlobalSearch(it) }
                },
                onVerify = if (controller.pluginsNeedsVerification) {
                    { controller.openVerificationDialog() }
                } else null
            )
            return
        }

        val results = controller.filteredGlobalResults
        if (results.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(36.dp))
                    Text("Sonuç bulunamadı.", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(
                        text = if (usesAccentTeal) {
                            "Farklı bir film veya dizi adı deneyebilirsin (İngilizce veya orijinal ad daha iyi eşleşebilir)."
                        } else {
                            "Farklı bir film/dizi adı deneyebilir veya erişim engeli varsa Doğrula ile siteyi açabilirsin."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!usesAccentTeal) {
                            OutlinedButton(
                                onClick = { controller.openVerificationDialog() },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, TealSync.copy(alpha = 0.7f)),
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text("Siteyi Doğrula", color = TealSync, fontWeight = FontWeight.Bold)
                            }
                        }
                        Button(
                            onClick = { controller.activeGlobalQuery?.let { controller.runGlobalSearch(it) } },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = if (usesAccentTeal) TealSync else CoralPrimary),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Tekrar Ara", fontWeight = FontWeight.Bold, color = if (usesAccentTeal) ObsidianBg else Color.White)
                        }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(results, key = { it.url }) { item ->
                    MediaPosterCard(
                        item = item,
                        showPluginBadge = false,
                        onClick = {
                            val targetPlugin = when {
                                StremioAddonClient.isStremioPlugin(item.pluginName) || StremioAddonClient.isStremioUri(item.url) ->
                                    controller.stremioPlugin
                                FullHdFilmizleseneDirectClient.isFullHdPlugin(item.pluginName) ->
                                    controller.fullHdPlugin
                                else ->
                                    controller.directPlugin
                            }
                            controller.openContent(targetPlugin, item)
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
                HdPosterImage(
                    url = item.poster,
                    contentDescription = item.title,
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
internal fun HdPosterImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier
) {
    val candidates = remember(url) { HdFilmCehennemiDirectClient.buildPosterCandidates(url) }
    var candidateIdx by remember(url) { mutableIntStateOf(0) }
    val activeUrl = candidates.getOrNull(candidateIdx) ?: url
    if (!activeUrl.isNullOrBlank()) {
        AsyncImage(
            model = rememberWatchBuddyImageRequest(activeUrl),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            onError = {
                if (candidateIdx < candidates.lastIndex) {
                    candidateIdx++
                }
            },
            modifier = modifier
        )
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
                                    val scheme = request?.url?.scheme?.lowercase().orEmpty()
                                    if (scheme != "http" && scheme != "https") return true
                                    val host = request?.url?.host?.lowercase().orEmpty()
                                    val isMirror = host.contains("hdfilmcehennemi") ||
                                        host.contains("fullhdfilmizlesene")
                                    return allowedHost.isNotEmpty() &&
                                        !isMirror &&
                                        host != allowedHost &&
                                        !host.endsWith(".cloudflare.com") &&
                                        !host.endsWith(".challenges.cloudflare.com")
                                }

                                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                                    handler?.cancel()
                                }
                            }
                            val target = if (baseUrl.contains("?") || baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
                            loadUrl(target)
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
