package com.devx.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.devx.ai.engine.LlamaBridge

private val DevxStudioDarkScheme = darkColorScheme(
    primary = Color(0xFF8AB4F8),
    background = Color(0xFF131314),
    surface = Color(0xFF1E1F20),
    onBackground = Color(0xFFE3E3E3),
    onSurface = Color(0xFFE3E3E3)
)

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val llamaBridge = LlamaBridge(applicationContext)
        val (availMb, totalMb) = llamaBridge.getMemorySnapshotMb()

        setContent {
            MaterialTheme(colorScheme = DevxStudioDarkScheme) {
                val tabs = listOf("Studio", "Chat", "GitHub", "Models")
                var activeTab by remember { mutableStateOf("Studio") }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        TopAppBar(
                            title = { Text("DEVX AI · $activeTab") },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = Color(0xFF18191B),
                                titleContentColor = Color(0xFFE3E3E3)
                            )
                        )
                    },
                    bottomBar = {
                        NavigationBar(containerColor = Color(0xFF18191B)) {
                            tabs.forEach { tab ->
                                NavigationBarItem(
                                    selected = activeTab == tab,
                                    onClick = { activeTab = tab },
                                    icon = { Text(tab.take(1)) },
                                    label = { Text(tab) }
                                )
                            }
                        }
                    }
                ) { padding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1F20))
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "On-Device llama.cpp Runtime",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White
                                )
                                Text(
                                    text = "Device RAM: ${availMb}MB available / ${totalMb}MB total. Load a quantized GGUF model (Q4_K_M) for offline inference.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF9AA0A6)
                                )
                            }
                        }

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1F20))
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Active Module: $activeTab",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color(0xFF8AB4F8)
                                )
                                Text(
                                    text = "Includes Eclipse JGit engine, GitHub OAuth2 PKCE Keystore storage, Room SQLite RAG memory, and 6GB RAM safety guards.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFC4C7C5)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
