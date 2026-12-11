package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.SwipeUp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.ImageArtStyle
import com.example.data.model.JarvisTab
import com.example.ui.AiToolMode
import com.example.ui.JarvisViewModel
import com.example.ui.components.GlassCard
import com.example.ui.components.TelemetryBadge
import com.example.ui.theme.BorderCyan
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SurfaceNavy
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun ToolsHubScreen(
    viewModel: JarvisViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val showGames by viewModel.toolsOpenGames.collectAsStateWithLifecycle()
    val isGeneratingImage by viewModel.isGeneratingImage.collectAsStateWithLifecycle()
    var showImageStudio by remember { mutableStateOf(false) }
    var showVideoStudio by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.startLiveSession()
        else Toast.makeText(context, "Microphone permission is needed for JARVIS Live.", Toast.LENGTH_SHORT).show()
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.attachFilesFromUris(uris)
            viewModel.selectTab(JarvisTab.CHAT)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("TOOLS & ARENA", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !showGames,
                    onClick = { viewModel.setToolsOpenGames(false) },
                    label = { Text("AI Tools") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ElectricBlue,
                        selectedLabelColor = TextPrimary
                    )
                )
                FilterChip(
                    selected = showGames,
                    onClick = { viewModel.setToolsOpenGames(true) },
                    label = { Text("8 Games") },
                    leadingIcon = { Icon(Icons.Filled.SportsEsports, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ElectricBlue,
                        selectedLabelColor = TextPrimary,
                        selectedLeadingIconColor = TextPrimary
                    ),
                    modifier = Modifier.testTag("tools_games_chip")
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (showGames) {
            GamesArenaScreen(viewModel = viewModel, modifier = Modifier.weight(1f))
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TelemetryBadge(label = "GEMINI PRO + JARVIS AUTOMATION", dotColor = CyanGlow)

                ToolModuleCard(
                    title = "JARVIS Live Voice Call",
                    subtitle = "Continuous two-way Gemini Live conversation with instant voice interruption.",
                    icon = Icons.Filled.GraphicEq,
                    onClick = {
                        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                        if (hasMic) viewModel.startLiveSession()
                        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                )

                ToolModuleCard(
                    title = "Deep Research",
                    subtitle = "Runs multi-angle parallel web searches and builds a structured cited briefing.",
                    icon = Icons.Filled.Public,
                    onClick = {
                        viewModel.setActiveToolMode(AiToolMode.DEEP_RESEARCH)
                        viewModel.selectTab(JarvisTab.CHAT)
                    }
                )

                ToolModuleCard(
                    title = "JARVIS Canvas (Write & Code)",
                    subtitle = "Draft, edit, refine tone, or debug code side-by-side inside Canvas.",
                    icon = Icons.Filled.EditNote,
                    onClick = {
                        viewModel.openCanvas("")
                    }
                )

                ToolModuleCard(
                    title = "Analyze PDFs, Code & Docs",
                    subtitle = "Upload PDFs, JSON, Kotlin/Python scripts, or images for multimodal breakdown.",
                    icon = Icons.Filled.FolderOpen,
                    onClick = {
                        filePickerLauncher.launch(arrayOf("image/*", "application/pdf", "text/*", "application/json"))
                    }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = SurfaceNavy,
                        border = BorderStroke(1.dp, BorderCyan),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { showImageStudio = true }
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = CyanGlow)
                            Text("Generate Image", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text("Nano Banana 2.1", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = SurfaceNavy,
                        border = BorderStroke(1.dp, BorderCyan),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { showVideoStudio = true }
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = CyanGlow)
                            Text("Video Keyframe", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text("16:9 Storyboard", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                    }
                }

                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Hands-Free Device & Media Controls", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionChipPill("Scroll Reels", Icons.Filled.SwipeUp) { viewModel.sendMessage("Scroll Instagram Reels") }
                            ActionChipPill("Scroll Shorts", Icons.Filled.SwipeUp) { viewModel.sendMessage("Scroll YouTube Shorts") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionChipPill("Click Photo", Icons.Filled.CameraAlt) { viewModel.sendMessage("Click a photo") }
                            ActionChipPill("Accessibility", Icons.Filled.AccessibilityNew) {
                                viewModel.deviceController.openAccessibilitySettings()
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showImageStudio) {
        ImageStudioSheet(
            isGenerating = isGeneratingImage,
            onDismiss = { showImageStudio = false },
            onGenerate = { prompt, style, widescreen ->
                showImageStudio = false
                viewModel.generateAiImage(prompt, style, widescreen)
            }
        )
    }

    if (showVideoStudio) {
        VideoStudioSheet(
            onDismiss = { showVideoStudio = false },
            onGenerateKeyframe = { prompt ->
                showVideoStudio = false
                viewModel.generateAiImage(
                    prompt = "Cinematic storyboard keyframe for video concept: $prompt",
                    style = ImageArtStyle.CINEMATIC,
                    widescreen = true
                )
            }
        )
    }
}

@Composable
private fun ToolModuleCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = SurfaceNavy.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(icon, contentDescription = null, tint = CyanGlow, modifier = Modifier.size(26.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(modifier = Modifier.height(2.dp))
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            }
        }
    }
}

@Composable
private fun ActionChipPill(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ObsidianBlack,
        border = BorderStroke(1.dp, BorderCyan),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = CyanGlow, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
        }
    }
}
