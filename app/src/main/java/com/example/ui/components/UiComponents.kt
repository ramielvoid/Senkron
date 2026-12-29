package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.VideoSourceType
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.CoralPrimaryContainer
import com.example.ui.theme.TealOnContainer
import com.example.ui.theme.TealSync
import com.example.ui.theme.TealSyncContainer
import com.example.ui.theme.VioletContainer
import com.example.ui.theme.VioletRoom

@Composable
fun UserAvatar(
    displayName: String,
    photoUrl: String?,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    val initials = displayName.trim()
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifBlank { "S" }

    if (!photoUrl.isNullOrBlank()) {
        AsyncImage(
            model = photoUrl,
            contentDescription = stringResource(R.string.cd_user_avatar),
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(VioletContainer)
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(listOf(CoralPrimary, VioletRoom))
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White
            )
        }
    }
}

@Composable
fun LiveSyncPill(
    isPlaying: Boolean,
    label: String? = null,
    modifier: Modifier = Modifier
) {
    val bgColor = if (isPlaying) TealSyncContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    val fgColor = if (isPlaying) TealOnContainer else MaterialTheme.colorScheme.onSurfaceVariant
    val dotColor = if (isPlaying) TealSync else MaterialTheme.colorScheme.outline

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label ?: if (isPlaying) "OYNATILIYOR" else "DURAKLATILDI",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = fgColor,
                maxLines = 1
            )
        }
    }
}

@Composable
fun SourceTypeBadge(
    sourceType: VideoSourceType,
    modifier: Modifier = Modifier
) {
    val isYt = sourceType == VideoSourceType.YOUTUBE
    val bgColor = if (isYt) CoralPrimaryContainer else VioletContainer
    val fgColor = if (isYt) CoralPrimary else Color(0xFFB8B0FF)
    val icon = if (isYt) Icons.Rounded.PlayCircle else Icons.Rounded.Movie

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = if (isYt) "YouTube" else "Direkt",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = fgColor,
                maxLines = 1
            )
        }
    }
}
