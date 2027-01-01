package com.example.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.CoralPrimary

@Composable
fun PlayPauseButton(
    isPlaying: Boolean,
    canControl: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 58.dp,
    iconSize: Dp = 40.dp
) {
    val color = if (canControl) CoralPrimary else Color.White.copy(alpha = 0.25f)
    Box(
        modifier = modifier
            .size(size)
            .clickable(enabled = canControl, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(if (isPlaying) R.drawable.ic_pause_custom else R.drawable.ic_play_custom),
            contentDescription = stringResource(R.string.cd_play_pause),
            tint = color,
            modifier = Modifier.size(iconSize)
        )
    }
}