package com.example.ui.player

import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CoralPrimary

@Composable
fun SeekTimeIndicator(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        color = CoralPrimary,
        fontSize = 25.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier
    )
}