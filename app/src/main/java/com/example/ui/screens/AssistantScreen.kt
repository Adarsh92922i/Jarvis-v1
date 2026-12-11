package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.ImageArtStyle
import com.example.data.model.LanguageMode
import com.example.data.model.OrbState
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.ui.JarvisViewModel
import com.example.ui.components.GlassCard
import com.example.ui.components.JarvisOrb
import com.example.ui.components.TelemetryBadge
import com.example.ui.components.VoiceWaveformStrip
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.BorderCyan
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.GlassSurfaceElevated
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SuccessEmerald
import com.example.ui.theme.SurfaceNavy
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletAura
import com.example.ui.theme.WarningAmber
import com.example.util.ImageStorageHelper
import com.example.voice.VoiceListeningMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantScreen(
    viewModel: JarvisViewModel,
    onOpenHistoryDrawer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val profileState by viewModel.userProfileState.collectAsStateWithLifecycle()
    val profile = (profileState as? UiState.Success)?.data ?: UserProfile()
    val messagesState by viewModel.activeMessagesState.collectAsStateWithLifecycle()
    val orbState by viewModel.orbState.collectAsStateWithLifecycle()
    val listeningMode by viewModel.listeningMode.collectAsStateWithLifecycle()
    val micRms by viewModel.micRmsLevel.collectAsStateWithLifecycle()
    val partialTranscript by viewModel.partialTranscript.collectAsStateWithLifecycle()
    val wakeWordSetupStatus by viewModel.wakeWordSetupStatus.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()
    val speakingEnergy by viewModel.speakingEnergy.collectAsStateWithLifecycle()
    val isThinking by viewModel.isThinking.collectAsStateWithLifecycle()
    val isGeneratingImage by viewModel.isGeneratingImage.collectAsStateWithLifecycle()
    val streamingReply by viewModel.streamingReply.collectAsStateWithLifecycle()
    val errorBanner by viewModel.errorBanner.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val accessibilityPromptNeeded by viewModel.accessibilityPromptNeeded.collectAsStateWithLifecycle()
    val overlayPermissionNeeded by viewModel.overlayPermissionNeeded.collectAsStateWithLifecycle()
    val cameraPermissionNeeded by viewModel.cameraPermissionNeeded.collectAsStateWithLifecycle()
    val attachments by viewModel.pendingAttachments.collectAsStateWithLifecycle()
    val localImagePaths by viewModel.localImagePaths.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshOverlayPermissionState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var inputText by remember { mutableStateOf("") }
    var showMediaMenu by remember { mutableStateOf(false) }
    var showImageStudio by remember { mutableStateOf(false) }
    var showVideoStudio by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var cameraCaptureUri by remember { mutableStateOf<android.net.Uri?>(null) }

    val listState = rememberLazyListState()
    val messages = (messagesState as? UiState.Success)?.data.orEmpty()

    LaunchedEffect(messages.size, streamingReply) {
        val totalItems = messages.size + if (!streamingReply.isNullOrBlank()) 1 else 0
        if (totalItems > 0) {
            listState.animateScrollToItem((totalItems - 1).coerceAtLeast(0))
        }
    }

    // Photo Picker (Zero-permission Play-compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 4)
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.attachImagesFromUris(uris)
    }

    // File Manager Picker (OpenDocument)
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.attachImagesFromUris(uris)
    }

    // Camera Capture (TakePicture via FileProvider)
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = cameraCaptureUri
        if (success && uri != null) {
            viewModel.attachImagesFromUris(listOf(uri))
        }
    }

    // Runtime Microphone Permission
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startSingleVoiceListen()
        } else {
            Toast.makeText(context, "Microphone permission is required for voice commands.", Toast.LENGTH_LONG).show()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.toggleWakeWordService(true)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.onCameraPermissionGranted()
        } else {
            Toast.makeText(context, "Camera permission is needed to click photos hands-free.", Toast.LENGTH_LONG).show()
        }
    }

    val cameraAttachPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = ImageStorageHelper.createCameraCaptureUri(context)
            cameraCaptureUri = uri
            cameraLauncher.launch(uri)
        } else {
            Toast.makeText(context, "Camera permission is required to capture an image.", Toast.LENGTH_LONG).show()
        }
    }

    fun triggerVoiceCommand() {
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            viewModel.startSingleVoiceListen()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun toggleHandsFreeWakeWord() {
        val enabling = !profile.wakeWordEnabled
        if (!enabling) {
            viewModel.toggleWakeWordService(false)
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasNotif = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!hasNotif) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        viewModel.toggleWakeWordService(true)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
    ) {
        // 1. MINIMAL GEMINI-STYLE TOP HEADER
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = onOpenHistoryDrawer,
                    modifier = Modifier.testTag("history_drawer_button")
                ) {
                    Icon(Icons.Filled.History, contentDescription = "Chat history", tint = TextPrimary)
                }
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = CyanGlow,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "JARVIS",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                brush = Brush.horizontalGradient(
                                    listOf(CyanGlow, ElectricBlue, VioletAura)
                                )
                            )
                        )
                    }
                    Text(
                        text = "${profile.preferredLanguage} • Tap to switch",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        modifier = Modifier.clickable {
                            val entries = LanguageMode.entries
                            val idx = entries.indexOfFirst {
                                it.displayName.equals(profile.preferredLanguage, ignoreCase = true)
                            }.coerceAtLeast(0)
                            val next = entries[(idx + 1) % entries.size]
                            viewModel.updateProfileSettings(preferredLanguage = next.displayName)
                        }
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                FilterChip(
                    selected = profile.wakeWordEnabled,
                    onClick = { toggleHandsFreeWakeWord() },
                    label = {
                        Text(
                            text = if (profile.wakeWordEnabled) "Hey JARVIS ON" else "Wake Word",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Filled.GraphicEq,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = SurfaceNavy.copy(alpha = 0.72f),
                        labelColor = TextSecondary,
                        selectedContainerColor = CyanGlow.copy(alpha = 0.18f),
                        selectedLabelColor = CyanGlow,
                        selectedLeadingIconColor = CyanGlow
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = profile.wakeWordEnabled,
                        borderColor = BorderSubtle,
                        selectedBorderColor = CyanGlow.copy(alpha = 0.65f)
                    ),
                    modifier = Modifier.testTag("wake_word_chip")
                )

                IconButton(
                    onClick = { viewModel.startNewConversation() },
                    modifier = Modifier.testTag("new_conversation_button")
                ) {
                    Icon(Icons.Filled.AddComment, contentDescription = "New conversation", tint = CyanGlow)
                }
                if (messages.isNotEmpty()) {
                    IconButton(
                        onClick = { showClearConfirm = true },
                        modifier = Modifier.testTag("clear_conversation_button")
                    ) {
                        Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear conversations", tint = TextSecondary)
                    }
                }
            }
        }

        // 2. DYNAMIC GEMINI-STYLE LIVE VOICE & PROCESSING BAR (Expands only when active)
        val showLiveVoiceCard = listeningMode == VoiceListeningMode.ACTIVE_COMMAND ||
            isSpeaking ||
            isThinking ||
            isGeneratingImage ||
            !wakeWordSetupStatus.isNullOrBlank() ||
            orbState == OrbState.ERROR

        AnimatedVisibility(visible = showLiveVoiceCard) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                shape = RoundedCornerShape(22.dp),
                color = GlassSurfaceElevated,
                border = BorderStroke(
                    width = 1.dp,
                    brush = Brush.horizontalGradient(
                        if (orbState == OrbState.ERROR) {
                            listOf(AlertCrimson, WarningAmber)
                        } else {
                            listOf(CyanGlow, ElectricBlue, VioletAura)
                        }
                    )
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    JarvisOrb(
                        orbState = orbState,
                        audioLevel = micRms,
                        speakingEnergy = speakingEnergy,
                        onClick = {
                            if (isSpeaking) viewModel.stopSpeaking()
                            else triggerVoiceCommand()
                        },
                        orbSize = 58.dp
                    )

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = when {
                                !wakeWordSetupStatus.isNullOrBlank() -> wakeWordSetupStatus.orEmpty()
                                listeningMode == VoiceListeningMode.ACTIVE_COMMAND ->
                                    if (partialTranscript.isNotBlank()) "\"$partialTranscript\"" else "Listening..."
                                isSpeaking -> "Speaking... Say \"Stop\" anytime"
                                isGeneratingImage -> "Creating your image..."
                                isThinking -> "Thinking..."
                                orbState == OrbState.ERROR -> "Tap orb to retry"
                                else -> "Ready"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        VoiceWaveformStrip(
                            orbState = orbState,
                            audioLevel = micRms,
                            speakingEnergy = speakingEnergy
                        )
                    }

                    if (isSpeaking) {
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { viewModel.stopSpeaking() },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, AlertCrimson),
                            modifier = Modifier.testTag("stop_speaking_button")
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = "Stop speaking", tint = AlertCrimson, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Stop", style = MaterialTheme.typography.labelSmall, color = AlertCrimson)
                        }
                    } else if (isThinking) {
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { viewModel.cancelActiveGeneration() },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, WarningAmber),
                            modifier = Modifier.testTag("cancel_generation_button")
                        ) {
                            Text("Cancel", style = MaterialTheme.typography.labelSmall, color = WarningAmber)
                        }
                    }
                }
            }
        }

        // Banners for status, errors, or accessibility permission prompt
        AnimatedVisibility(visible = errorBanner != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                shape = RoundedCornerShape(12.dp),
                color = AlertCrimson.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, AlertCrimson.copy(alpha = 0.6f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = errorBanner.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { viewModel.dismissError() }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Dismiss error", tint = AlertCrimson)
                    }
                }
            }
        }

        AnimatedVisibility(visible = statusBanner != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                shape = RoundedCornerShape(12.dp),
                color = CyanGlow.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = statusBanner.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = CyanGlow,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { viewModel.dismissStatus() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Dismiss status", tint = CyanGlow)
                    }
                }
            }
        }

        AnimatedVisibility(visible = overlayPermissionNeeded) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                shape = RoundedCornerShape(14.dp),
                color = ElectricBlue.copy(alpha = 0.18f),
                border = BorderStroke(1.dp, CyanGlow)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Allow \"Display over other apps\" so JARVIS floats over Instagram & other apps when you say \"Hey JARVIS\".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { viewModel.openOverlayPermissionSettings() },
                        modifier = Modifier.testTag("grant_overlay_permission_button")
                    ) {
                        Text("Allow", color = CyanGlow)
                    }
                    IconButton(onClick = { viewModel.dismissOverlayPrompt() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Dismiss overlay prompt", tint = TextSecondary)
                    }
                }
            }
        }

        AnimatedVisibility(visible = cameraPermissionNeeded) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                shape = RoundedCornerShape(14.dp),
                color = ElectricBlue.copy(alpha = 0.18f),
                border = BorderStroke(1.dp, CyanGlow)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Allow Camera permission so JARVIS can click photos & selfies hands-free.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                        modifier = Modifier.testTag("grant_camera_permission_button")
                    ) {
                        Text("Allow", color = CyanGlow)
                    }
                    IconButton(onClick = { viewModel.dismissCameraPrompt() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Dismiss camera prompt", tint = TextSecondary)
                    }
                }
            }
        }

        AnimatedVisibility(visible = accessibilityPromptNeeded) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                shape = RoundedCornerShape(14.dp),
                color = ElectricBlue.copy(alpha = 0.18f),
                border = BorderStroke(1.dp, CyanGlow)
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Enable JARVIS Voice Automation in Accessibility to scroll Reels & YouTube.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { viewModel.deviceController.openAppDetailsSettings() }) {
                        Text("App Info", color = TextSecondary)
                    }
                    TextButton(onClick = {
                        viewModel.dismissAccessibilityPrompt()
                        viewModel.deviceController.openAccessibilitySettings()
                    }) {
                        Text("Enable", color = CyanGlow)
                    }
                }
            }
        }

        if (isGeneratingImage) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(8.dp)),
                color = CyanGlow,
                trackColor = SurfaceNavy
            )
        }

        // 3. CHAT MESSAGE LIST OR QUICK SUGGESTIONS
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        ) {
            if (messages.isEmpty() && streamingReply.isNullOrBlank()) {
                EmptyAssistantWelcome(
                    userName = profile.displayName,
                    orbState = orbState,
                    micRms = micRms,
                    speakingEnergy = speakingEnergy,
                    onTapOrb = {
                        if (isSpeaking) viewModel.stopSpeaking()
                        else triggerVoiceCommand()
                    },
                    onQuickPrompt = { prompt -> viewModel.sendMessage(prompt) }
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(messages, key = { it.id.ifBlank { it.createdAt?.nanoseconds?.toString() ?: it.hashCode().toString() } }) { msg ->
                        ChatMessageBubble(
                            message = msg,
                            imagePath = localImagePaths[msg.id],
                            onSaveImage = { bmp ->
                                scope.launch {
                                    ImageStorageHelper.saveImageToGallery(context, bmp, msg.content)
                                        .onSuccess {
                                            Toast.makeText(context, "Saved to Pictures/JARVIS", Toast.LENGTH_SHORT).show()
                                        }
                                        .onFailure {
                                            Toast.makeText(context, "Save failed: ${it.localizedMessage}", Toast.LENGTH_SHORT).show()
                                        }
                                }
                            },
                            onShareImage = { bmp ->
                                ImageStorageHelper.shareBitmap(context, bmp, msg.content)
                            }
                        )
                    }

                    if (!streamingReply.isNullOrBlank()) {
                        item(key = "streaming_bubble") {
                            ChatMessageBubble(
                                message = ChatMessage(
                                    role = "model",
                                    content = streamingReply.orEmpty(),
                                    messageType = "text",
                                    actionTag = "STREAMING"
                                ),
                                imagePath = null,
                                onSaveImage = {},
                                onShareImage = {}
                            )
                        }
                    }
                }
            }
        }

        // 4. ATTACHMENTS PREVIEW + STUDIO SHORTCUTS + INPUT BAR
        AnimatedVisibility(visible = attachments.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                attachments.forEach { att ->
                    Box(modifier = Modifier.size(64.dp)) {
                        Image(
                            bitmap = att.bitmap.asImageBitmap(),
                            contentDescription = att.label,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(22.dp)
                                .clickable { viewModel.removePendingAttachment(att.id) },
                            shape = CircleShape,
                            color = ObsidianBlack.copy(alpha = 0.8f)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Remove attachment", tint = TextPrimary, modifier = Modifier.padding(3.dp))
                        }
                    }
                }
            }
        }

        // Clean Gemini-Style Glowing Floating Pill Composer (Unified + menu keeps bottom clutter-free)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            shape = RoundedCornerShape(30.dp),
            color = Color(0xE60B1124),
            border = BorderStroke(
                width = if (listeningMode == VoiceListeningMode.ACTIVE_COMMAND) 1.5.dp else 1.dp,
                brush = Brush.horizontalGradient(
                    if (listeningMode == VoiceListeningMode.ACTIVE_COMMAND) {
                        listOf(CyanGlow, VioletAura, CyanGlow)
                    } else {
                        listOf(
                            CyanGlow.copy(alpha = 0.55f),
                            ElectricBlue.copy(alpha = 0.45f),
                            VioletAura.copy(alpha = 0.55f)
                        )
                    }
                )
            ),
            tonalElevation = 8.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    IconButton(
                        onClick = { showMediaMenu = true },
                        modifier = Modifier.testTag("attach_image_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Tools and upload", tint = CyanGlow)
                    }
                    DropdownMenu(
                        expanded = showMediaMenu,
                        onDismissRequest = { showMediaMenu = false },
                        containerColor = SurfaceNavy
                    ) {
                        DropdownMenuItem(
                            text = { Text("Photo Gallery", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = CyanGlow) },
                            onClick = {
                                showMediaMenu = false
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Camera", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Filled.CameraAlt, contentDescription = null, tint = CyanGlow) },
                            onClick = {
                                showMediaMenu = false
                                val hasCam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                    PackageManager.PERMISSION_GRANTED
                                if (hasCam) {
                                    val uri = ImageStorageHelper.createCameraCaptureUri(context)
                                    cameraCaptureUri = uri
                                    cameraLauncher.launch(uri)
                                } else {
                                    cameraAttachPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("File Manager", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = CyanGlow) },
                            onClick = {
                                showMediaMenu = false
                                filePickerLauncher.launch(arrayOf("image/*"))
                            }
                        )
                        HorizontalDivider(color = BorderSubtle)
                        DropdownMenuItem(
                            text = { Text("AI Image Studio", color = CyanGlow) },
                            leadingIcon = { Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = CyanGlow) },
                            onClick = {
                                showMediaMenu = false
                                showImageStudio = true
                            },
                            modifier = Modifier.testTag("open_image_studio_chip")
                        )
                        DropdownMenuItem(
                            text = { Text("Video Concept Keyframe", color = VioletAura) },
                            leadingIcon = { Icon(Icons.Filled.Videocam, contentDescription = null, tint = VioletAura) },
                            onClick = {
                                showMediaMenu = false
                                showVideoStudio = true
                            },
                            modifier = Modifier.testTag("open_video_studio_chip")
                        )
                    }
                }

                TextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("chat_message_input"),
                    placeholder = {
                        Text(
                            text = "Ask JARVIS...",
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = CyanGlow
                    ),
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (inputText.isNotBlank() || attachments.isNotEmpty()) {
                                viewModel.sendMessage(inputText)
                                inputText = ""
                            }
                        }
                    )
                )

                Spacer(modifier = Modifier.width(4.dp))

                if (inputText.isNotBlank() || attachments.isNotEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(CyanGlow, ElectricBlue)))
                            .clickable {
                                viewModel.sendMessage(inputText)
                                inputText = ""
                            }
                            .testTag("send_message_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send message",
                            tint = ObsidianBlack,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    if (listeningMode == VoiceListeningMode.ACTIVE_COMMAND) {
                                        listOf(AlertCrimson, VioletAura)
                                    } else {
                                        listOf(ElectricBlue, VioletAura)
                                    }
                                )
                            )
                            .clickable { triggerVoiceCommand() }
                            .testTag("voice_mic_button")
                    ) {
                        Icon(
                            Icons.Filled.Mic,
                            contentDescription = "Speak to JARVIS",
                            tint = TextPrimary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = SurfaceNavy,
            title = { Text("Clear Conversation History?", color = TextPrimary) },
            text = { Text("This deletes all saved chat threads in your cloud account. Memories in the Memory tab remain safe.", color = TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    viewModel.clearAllConversations()
                }) { Text("Clear All", color = AlertCrimson) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancel", color = CyanGlow) }
            }
        )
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyAssistantWelcome(
    userName: String,
    orbState: OrbState,
    micRms: Float,
    speakingEnergy: Float,
    onTapOrb: () -> Unit,
    onQuickPrompt: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            CyanGlow.copy(alpha = 0.24f),
                            VioletAura.copy(alpha = 0.14f),
                            Color.Transparent
                        )
                    ),
                    radius = size.minDimension * 0.85f
                )
            }
        ) {
            JarvisOrb(
                orbState = orbState,
                audioLevel = micRms,
                speakingEnergy = speakingEnergy,
                onClick = onTapOrb,
                orbSize = 104.dp
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Hello, $userName",
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.Bold,
                brush = Brush.horizontalGradient(
                    listOf(CyanGlow, ElectricBlue, VioletAura)
                )
            ),
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "How can I assist you today?",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(22.dp))

        val quickCommands = listOf(
            "Scroll Reels" to "Scroll Instagram Reels",
            "Scroll Shorts" to "Scroll YouTube Shorts",
            "Click Photo" to "Click a photo",
            "Live Weather" to "What's the weather in Mumbai right now?",
            "AI Artwork" to "Generate a futuristic sparrow image",
            "Play 2048" to "Play 2048"
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            quickCommands.forEach { (title, cmd) ->
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color(0xCC0E162B),
                    border = BorderStroke(
                        width = 0.8.dp,
                        brush = Brush.horizontalGradient(
                            listOf(CyanGlow.copy(alpha = 0.42f), VioletAura.copy(alpha = 0.42f))
                        )
                    ),
                    modifier = Modifier.clickable { onQuickPrompt(cmd) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = CyanGlow,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMessageBubble(
    message: ChatMessage,
    imagePath: String?,
    onSaveImage: (android.graphics.Bitmap) -> Unit,
    onShareImage: (android.graphics.Bitmap) -> Unit
) {
    val isUser = message.role == "user"
    val uriHandler = LocalUriHandler.current
    val bitmapState by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = imagePath) {
        value = withContext(Dispatchers.IO) {
            ImageStorageHelper.loadBitmapFromPath(imagePath)
        }
    }
    val bitmap = bitmapState

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        if (isUser) {
            Surface(
                modifier = Modifier.widthIn(max = 310.dp),
                shape = RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp),
                color = Color(0xFF18264A),
                border = BorderStroke(0.75.dp, ElectricBlue.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = message.content,
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextPrimary
                    )
                }
            }
        } else {
            // Clean Gemini-style borderless editorial reply with glowing sparkle header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(bottom = 4.dp)
                ) {
                    Icon(
                        Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = CyanGlow,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "JARVIS",
                        style = MaterialTheme.typography.labelLarge.copy(
                            brush = Brush.horizontalGradient(listOf(CyanGlow, VioletAura))
                        )
                    )
                    if (!message.actionTag.isNullOrBlank()) {
                        TelemetryBadge(
                            label = message.actionTag,
                            dotColor = if ("ERROR" in message.actionTag) AlertCrimson else CyanGlow
                        )
                    }
                }

                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = message.content,
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onSaveImage(bitmap) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = "Save image", modifier = Modifier.size(16.dp), tint = CyanGlow)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Save", style = MaterialTheme.typography.labelSmall, color = CyanGlow)
                        }
                        OutlinedButton(
                            onClick = { onShareImage(bitmap) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = "Share image", modifier = Modifier.size(16.dp), tint = CyanGlow)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Share", style = MaterialTheme.typography.labelSmall, color = CyanGlow)
                        }
                    }
                }

                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextPrimary
                )

                if (message.sources.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "LIVE SOURCES",
                        style = MaterialTheme.typography.labelSmall,
                        color = CyanGlow
                    )
                    message.sources.forEach { link ->
                        Text(
                            text = link,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ElectricBlue,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .clickable { runCatching { uriHandler.openUri(link) } }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImageStudioSheet(
    isGenerating: Boolean,
    onDismiss: () -> Unit,
    onGenerate: (String, ImageArtStyle, Boolean) -> Unit
) {
    var prompt by remember { mutableStateOf("") }
    var selectedStyle by remember { mutableStateOf(ImageArtStyle.CINEMATIC) }
    var widescreen by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DeepNavy
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("JARVIS Image Synthesis", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            Text("Powered by Gemini Nano Banana 2.1", style = MaterialTheme.typography.labelSmall, color = CyanGlow)

            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                label = { Text("Describe the image to generate") },
                placeholder = { Text("A sparrow sitting on a neon tree at twilight") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ImageArtStyle.entries.forEach { style ->
                    FilterChip(
                        selected = selectedStyle == style,
                        onClick = { selectedStyle = style },
                        label = { Text(style.label) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("16:9 Widescreen Aspect Ratio", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                Switch(checked = widescreen, onCheckedChange = { widescreen = it })
            }

            Button(
                onClick = { if (prompt.isNotBlank()) onGenerate(prompt, selectedStyle, widescreen) },
                enabled = prompt.isNotBlank() && !isGenerating,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CyanGlow, contentColor = ObsidianBlack)
            ) {
                if (isGenerating) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = ObsidianBlack)
                } else {
                    Text("Generate Image", fontWeight = FontWeight.Bold)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoStudioSheet(
    onDismiss: () -> Unit,
    onGenerateKeyframe: (String) -> Unit
) {
    var prompt by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DeepNavy
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("AI Video Generation Studio", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            TelemetryBadge(label = "TRANSPARENT CAPABILITY STATUS", dotColor = WarningAmber)

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Direct MP4 video synthesis (Google Veo / Vertex AI predictLongRunning) requires a dedicated server-side Cloud Video API backend with Cloud Billing and GCS storage, which is not included in the client-side Firebase AI Logic Android SDK.\n\nJARVIS never simulates fake video renders. You can generate a 16:9 Cinematic Concept Keyframe below using Gemini Nano Banana 2.1 to visualize your scene.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }

            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                label = { Text("Scene concept for 16:9 keyframe") },
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { if (prompt.isNotBlank()) onGenerateKeyframe(prompt) },
                enabled = prompt.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = VioletAura, contentColor = TextPrimary)
            ) {
                Text("Generate 16:9 Concept Keyframe", fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
fun ConversationDrawerContent(
    conversationsState: UiState<List<Conversation>>,
    activeConversationId: String?,
    onSelectConversation: (String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onNewConversation: () -> Unit
) {
    ModalDrawerSheet(
        drawerContainerColor = DeepNavy,
        drawerContentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("NEURAL ARCHIVES", style = MaterialTheme.typography.titleLarge, color = CyanGlow)
                IconButton(onClick = onNewConversation) {
                    Icon(Icons.Filled.AddComment, contentDescription = "New chat", tint = CyanGlow)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))

            when (conversationsState) {
                is UiState.Loading -> CircularProgressIndicator(color = CyanGlow)
                is UiState.Error -> Text(conversationsState.message, color = AlertCrimson)
                is UiState.Success -> {
                    val list = conversationsState.data
                    if (list.isEmpty()) {
                        Text(
                            text = "No saved sessions yet. Start talking with JARVIS.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(list, key = { it.id }) { conv ->
                                val isActive = conv.id == activeConversationId
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isActive) ElectricBlue.copy(alpha = 0.25f) else GlassSurface,
                                    border = BorderStroke(1.dp, if (isActive) CyanGlow else BorderSubtle),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectConversation(conv.id) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = conv.title,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (conv.preview.isNotBlank()) {
                                                Text(
                                                    text = conv.preview,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = TextSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        IconButton(onClick = { onDeleteConversation(conv.id) }) {
                                            Icon(Icons.Filled.Close, contentDescription = "Delete chat", tint = TextMuted)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
