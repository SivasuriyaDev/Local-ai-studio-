package com.devx.videostudio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.devx.videostudio.model.TimelineState

@Composable
fun EditorScreen(
    state: TimelineState,
    onSplit: () -> Unit,
    onExport: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().background(Color(0xFF0B0E14)).padding(16.dp)) {
        Text("DEVX Video Studio", style = MaterialTheme.typography.titleLarge, color = Color.White)
        Spacer(Modifier.height(12.dp))
        Box(modifier = Modifier.fillMaxWidth().weight(1f).background(Color(0xFF141923)))
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onSplit) { Text("Split Clip") }
            Button(onClick = onExport, enabled = !state.isExporting) { Text("Export MP4") }
        }
    }
}
