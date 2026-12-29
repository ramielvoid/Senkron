package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import com.example.R
import com.example.data.ControlMode
import com.example.data.MediaUrlParser
import com.example.data.RoomVisibility
import com.example.data.VideoSourceType
import com.example.ui.components.SourceTypeBadge
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.TealSync

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateRoomSheet(
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onCreate: (
        title: String,
        description: String,
        visibility: RoomVisibility,
        controlMode: ControlMode,
        initialVideoUrl: String
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var visibility by remember { mutableStateOf(RoomVisibility.PUBLIC) }
    var controlMode by remember { mutableStateOf(ControlMode.EVERYONE) }
    var videoUrl by remember { mutableStateOf("") }

    val detectedMedia = remember(videoUrl) {
        if (videoUrl.isBlank()) null else MediaUrlParser.parse(videoUrl).getOrNull()
    }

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
                text = "Yeni İzleme Odası",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Arkadaşlarını 6 haneli kodla davet edip birlikte izlemeye başla.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(18.dp))

            OutlinedTextField(
                value = title,
                onValueChange = { if (it.length <= 80) title = it },
                label = { Text("Oda adı") },
                placeholder = { Text("Örn. Cuma Film Gecesi") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("create_room_title_input")
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = description,
                onValueChange = { if (it.length <= 280) description = it },
                label = { Text("Açıklama (isteğe bağlı)") },
                placeholder = { Text("Ne izliyoruz?") },
                maxLines = 2,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("create_room_desc_input")
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = videoUrl,
                onValueChange = { videoUrl = it },
                label = { Text("Başlangıç video bağlantısı (isteğe bağlı)") },
                placeholder = { Text("YouTube, .mp4 veya .m3u8") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("create_room_video_input")
            )

            if (detectedMedia != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SourceTypeBadge(detectedMedia.sourceType)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (detectedMedia.sourceType == VideoSourceType.YOUTUBE) {
                            "YouTube videosu algılandı"
                        } else {
                            "Direkt video bağlantısı algılandı"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TealSync
                    )
                }
            } else if (videoUrl.isBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Hızlı örnek ekle:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MediaUrlParser.quickSamples.take(2).forEach { sample ->
                        FilterChip(
                            selected = false,
                            onClick = { videoUrl = sample.url },
                            label = { Text(sample.badge) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (sample.sourceType == VideoSourceType.YOUTUBE) {
                                        Icons.Rounded.PlayCircle
                                    } else {
                                        Icons.Rounded.Movie
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Oda görünürlüğü",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoomVisibility.entries.forEach { option ->
                    val selected = visibility == option
                    FilterChip(
                        selected = selected,
                        onClick = { visibility = option },
                        label = { Text(option.labelTr) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (option == RoomVisibility.PUBLIC) {
                                    Icons.Rounded.Public
                                } else {
                                    Icons.Rounded.Lock
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TealSync.copy(alpha = 0.2f),
                            selectedLabelColor = TealSync,
                            selectedLeadingIconColor = TealSync
                        ),
                        modifier = Modifier.testTag("visibility_${option.name.lowercase()}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Oynatma kontrolü",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ControlMode.entries.forEach { option ->
                    val selected = controlMode == option
                    FilterChip(
                        selected = selected,
                        onClick = { controlMode = option },
                        label = { Text(option.labelTr) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (option == ControlMode.EVERYONE) {
                                    Icons.Rounded.Group
                                } else {
                                    Icons.Rounded.Shield
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CoralPrimary.copy(alpha = 0.2f),
                            selectedLabelColor = CoralPrimary,
                            selectedLeadingIconColor = CoralPrimary
                        ),
                        modifier = Modifier.testTag("control_${option.name.lowercase()}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                Button(
                    onClick = {
                        onCreate(title, description, visibility, controlMode, videoUrl)
                    },
                    enabled = !isBusy && title.trim().length >= 2,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary),
                    modifier = Modifier
                        .weight(1.4f)
                        .height(50.dp)
                        .testTag("confirm_create_room_button")
                ) {
                    Text(
                        text = if (isBusy) "Oluşturuluyor..." else stringResource(R.string.action_create_room),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JoinByCodeSheet(
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onJoin: (code: String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var code by remember { mutableStateOf("") }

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
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "Oda Kodu ile Katıl",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Arkadaşının paylaştığı 6 karakterli oda kodunu gir.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(18.dp))

            Surface(
                color = ObsidianElevated,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { raw ->
                        val cleaned = raw.uppercase().filter { it.isLetterOrDigit() }.take(6)
                        code = cleaned
                    },
                    label = { Text("Oda Kodu") },
                    placeholder = { Text("SNK482") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold
                    ),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(6.dp)
                        .testTag("join_room_code_input")
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                Button(
                    onClick = { onJoin(code) },
                    enabled = !isBusy && code.length == 6,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TealSync),
                    modifier = Modifier
                        .weight(1.4f)
                        .height(50.dp)
                        .testTag("confirm_join_code_button")
                ) {
                    Text(
                        text = if (isBusy) "Katılınıyor..." else "Odaya Katıl",
                        color = MaterialTheme.colorScheme.onSecondary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
