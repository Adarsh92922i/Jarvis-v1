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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.AiModelMode
import com.example.data.model.ImageArtStyle
import com.example.data.model.JarvisTab
import com.example.data.model.LanguageMode
import com.example.data.model.OrbState
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.device.InstalledAppInfo
import com.example.ui.AiToolMode
import com.example.ui.JarvisViewModel
import com.example.ui.components.JarvisOrb
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.BorderCyan
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SuccessEmerald
import com.example.ui.theme.SurfaceNavy
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import com.example.util.ImageStorageHelper
import com.example.voice.VoiceListeningMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JarvisHomeScreen(
    viewModel: JarvisViewModel,
    onOpenHistoryDrawer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val profileState by viewModel.userProfileState.collectAsStateWithLifecycle()
    val profile = (profileState as? UiState.Success)?.data ?: UserProfile()
    val orbState by viewModel.orbState.collectAsStateWithLifecycle()
    val listeningMode by viewModel.listeningMode.collectAsStateWithLifecycle()
    val micRms by viewModel.micRmsLevel.collectAsStateWithLifecycle()
    val speakingEnergy by viewModel.speakingEnergy.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()
    val isGeneratingImage by viewModel.isGeneratingImage.collectAsStateWithLifecycle()
    val partialTranscript by viewModel.partialTranscript.collectAsStateWithLifecycle()
    val wakeWordSetupStatus by viewModel.wakeWordSetupStatus.collectAsStateWithLifecycle()
    val attachments by viewModel.pendingAttachments.collectAsStateWithLifecycle()
    val activeToolMode by viewModel.activeToolMode.collectAsStateWithLifecycle()
    val errorBanner by viewModel.errorBanner.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    var inputText by remember { mutableStateOf("") }
    var showModelMenu by remember { mutableStateOf(false) }
    var showAvatarMenu by remember { mutableStateOf(false) }
    var showToolsMenu by remember { mutableStateOf(false) }
    var showImageStudio by remember { mutableStateOf(false) }
    var showVideoStudio by remember { mutableStateOf(false) }
    var showAppsSheet by remember { mutableStateOf(false) }
    var cameraCaptureUri by remember { mutableStateOf<android.net.Uri?>(null) }

    val inputFocusRequester = remember { FocusRequester() }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 4)
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.attachFilesFromUris(uris)
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.attachFilesFromUris(uris)
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = cameraCaptureUri
        if (success && uri != null) viewModel.attachImagesFromUris(listOf(uri))
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.startSingleVoiceListen()
        else Toast.makeText(context, "Microphone permission is required for voice commands.", Toast.LENGTH_LONG).show()
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.toggleWakeWordService(true)
    }

    val cameraAttachPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = ImageStorageHelper.createCameraCaptureUri(context)
            cameraCaptureUri = uri
            cameraLauncher.launch(uri)
        } else {
            Toast.makeText(context, "Camera permission required.", Toast.LENGTH_LONG).show()
        }
    }

    fun triggerVoiceCommand() {
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (hasMic) viewModel.startSingleVoiceListen()
        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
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
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        viewModel.toggleWakeWordService(true)
    }

    val firstName = profile.displayName.trim().substringBefore(' ').ifBlank { "Sir" }
    val avatarInitial = firstName.firstOrNull()?.uppercaseChar()?.toString() ?: "J"

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. TOP BAR: Minimal Hamburger | Tracked "J A R V I S" | Circular Initial Avatar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onOpenHistoryDrawer,
                modifier = Modifier.testTag("history_drawer_button")
            ) {
                Icon(
                    Icons.Filled.Menu,
                    contentDescription = "Open JARVIS Menu",
                    tint = TextPrimary,
                    modifier = Modifier.size(26.dp)
                )
            }

            Box(contentAlignment = Alignment.Center) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { showModelMenu = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "J A R V I S",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 5.sp,
                            fontSize = 19.sp
                        ),
                        color = TextPrimary
                    )
                    if (profile.wakeWordEnabled) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(CyanGlow)
                        )
                    }
                }

                val currentModelMode = AiModelMode.fromId(profile.aiModelMode)
                DropdownMenu(
                    expanded = showModelMenu,
                    onDismissRequest = { showModelMenu = false },
                    containerColor = DeepNavy
                ) {
                    AiModelMode.entries.forEach { mode ->
                        val selected = currentModelMode == mode
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = mode.label,
                                        color = if (selected) CyanGlow else TextPrimary,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                    Text(mode.description, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    tint = if (selected) CyanGlow else TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showModelMenu = false
                                viewModel.updateProfileSettings(aiModelMode = mode.id)
                            }
                        )
                    }
                    HorizontalDivider(color = BorderSubtle)
                    DropdownMenuItem(
                        text = { Text("Language: ${profile.preferredLanguage} (Tap to switch)", color = CyanGlow) },
                        onClick = {
                            showModelMenu = false
                            val entries = LanguageMode.entries
                            val idx = entries.indexOfFirst {
                                it.displayName.equals(profile.preferredLanguage, ignoreCase = true)
                            }.coerceAtLeast(0)
                            viewModel.updateProfileSettings(preferredLanguage = entries[(idx + 1) % entries.size].displayName)
                        }
                    )
                }
            }

            Box {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0xAA070E1F))
                        .border(
                            width = 1.25.dp,
                            brush = Brush.linearGradient(listOf(ElectricBlue, CyanGlow)),
                            shape = CircleShape
                        )
                        .clickable { showAvatarMenu = true }
                        .testTag("home_avatar_button")
                ) {
                    Text(
                        text = avatarInitial,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                }

                DropdownMenu(
                    expanded = showAvatarMenu,
                    onDismissRequest = { showAvatarMenu = false },
                    containerColor = DeepNavy
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (profile.wakeWordEnabled) "Hey JARVIS: ON (Tap to pause)" else "Enable \"Hey JARVIS\"",
                                color = if (profile.wakeWordEnabled) SuccessEmerald else CyanGlow
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = CyanGlow)
                        },
                        onClick = {
                            showAvatarMenu = false
                            toggleHandsFreeWakeWord()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("JARVIS Live (Voice Call)", color = TextPrimary) },
                        leadingIcon = { Icon(Icons.Filled.Mic, contentDescription = null, tint = CyanGlow) },
                        onClick = {
                            showAvatarMenu = false
                            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                PackageManager.PERMISSION_GRANTED
                            if (hasMic) viewModel.startLiveSession()
                            else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Voice & Notification Settings", color = TextPrimary) },
                        onClick = {
                            showAvatarMenu = false
                            viewModel.selectTab(JarvisTab.SETTINGS)
                        }
                    )
                }
            }
        }

        // Subtle status / error toast strip if active
        AnimatedVisibility(visible = errorBanner != null || statusBanner != null || !wakeWordSetupStatus.isNullOrBlank()) {
            val msg = errorBanner ?: wakeWordSetupStatus ?: statusBanner.orEmpty()
            val isErr = errorBanner != null
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                shape = RoundedCornerShape(14.dp),
                color = if (isErr) AlertCrimson.copy(alpha = 0.16f) else SurfaceNavy.copy(alpha = 0.85f),
                border = BorderStroke(0.8.dp, if (isErr) AlertCrimson else BorderCyan)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isErr) TextPrimary else CyanGlow,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            if (isErr) viewModel.dismissError() else viewModel.dismissStatus()
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Dismiss", tint = TextSecondary, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 2. HERO HOLLOW SAPPHIRE PLASMA ORB
        JarvisOrb(
            orbState = orbState,
            audioLevel = micRms,
            speakingEnergy = speakingEnergy,
            onClick = {
                if (isSpeaking) viewModel.stopSpeaking() else triggerVoiceCommand()
            },
            orbSize = 178.dp
        )

        Spacer(modifier = Modifier.height(8.dp))

        // 3. GREETING: "Hello, Adarsh ✦" + "How can I help you today?"
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = TextPrimary, fontWeight = FontWeight.Medium)) {
                        append("Hello, ")
                    }
                    withStyle(SpanStyle(color = CyanGlow, fontWeight = FontWeight.SemiBold)) {
                        append(firstName)
                    }
                },
                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 27.sp),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = CyanGlow,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "How can I help you today?",
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
            color = TextSecondary,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(22.dp))

        // Active Tool / Attachment chip row if selected
        AnimatedVisibility(visible = attachments.isNotEmpty() || activeToolMode != AiToolMode.STANDARD) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (activeToolMode != AiToolMode.STANDARD) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = ElectricBlue.copy(alpha = 0.22f),
                        border = BorderStroke(1.dp, CyanGlow)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(activeToolMode.label, style = MaterialTheme.typography.labelSmall, color = CyanGlow)
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Clear mode",
                                tint = CyanGlow,
                                modifier = Modifier
                                    .size(14.dp)
                                    .clickable { viewModel.setActiveToolMode(AiToolMode.STANDARD) }
                            )
                        }
                    }
                }
                attachments.forEach { att ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = SurfaceNavy,
                        border = BorderStroke(1.dp, BorderCyan)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Filled.Description, contentDescription = null, tint = CyanGlow, modifier = Modifier.size(14.dp))
                            Text(att.label, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1)
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Remove",
                                tint = TextSecondary,
                                modifier = Modifier
                                    .size(14.dp)
                                    .clickable { viewModel.removePendingAttachment(att.id) }
                            )
                        }
                    }
                }
            }
        }

        // 4. GLOWING GLASS PILL INPUT BAR ("✦  Ask anything...  [Send]")
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(32.dp),
            color = Color(0xB8030814),
            border = BorderStroke(
                width = 1.2.dp,
                brush = Brush.horizontalGradient(
                    listOf(
                        ElectricBlue.copy(alpha = 0.85f),
                        CyanGlow.copy(alpha = 0.90f),
                        ElectricBlue.copy(alpha = 0.65f)
                    )
                )
            ),
            tonalElevation = 8.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    IconButton(
                        onClick = { showToolsMenu = true },
                        modifier = Modifier.testTag("home_tools_menu_button")
                    ) {
                        Icon(
                            Icons.Filled.AutoAwesome,
                            contentDescription = "Tools and attach files",
                            tint = CyanGlow,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = showToolsMenu,
                        onDismissRequest = { showToolsMenu = false },
                        containerColor = DeepNavy
                    ) {
                        DropdownMenuItem(
                            text = { Text("JARVIS Live (Voice Call)", color = CyanGlow) },
                            leadingIcon = { Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = CyanGlow) },
                            onClick = {
                                showToolsMenu = false
                                val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                    PackageManager.PERMISSION_GRANTED
                                if (hasMic) viewModel.startLiveSession()
                                else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Photo Gallery", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = CyanGlow) },
                            onClick = {
                                showToolsMenu = false
                                photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Camera", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Filled.CameraAlt, contentDescription = null, tint = CyanGlow) },
                            onClick = {
                                showToolsMenu = false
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
                            text = { Text("Files, PDFs & Code", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = CyanGlow) },
                            onClick = {
                                showToolsMenu = false
                                filePickerLauncher.launch(arrayOf("image/*", "application/pdf", "text/*", "application/json"))
                            }
                        )
                        HorizontalDivider(color = BorderSubtle)
                        DropdownMenuItem(
                            text = { Text("Canvas (Write / Code)", color = CyanGlow) },
                            leadingIcon = { Icon(Icons.Filled.EditNote, contentDescription = null, tint = CyanGlow) },
                            onClick = {
                                showToolsMenu = false
                                viewModel.setActiveToolMode(AiToolMode.CANVAS)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Deep Research", color = CyanGlow) },
                            leadingIcon = { Icon(Icons.Filled.Public, contentDescription = null, tint = CyanGlow) },
                            onClick = {
                                showToolsMenu = false
                                viewModel.setActiveToolMode(AiToolMode.DEEP_RESEARCH)
                            }
                        )
                    }
                }

                TextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(inputFocusRequester)
                        .testTag("home_message_input"),
                    placeholder = {
                        Text(
                            text = when (activeToolMode) {
                                AiToolMode.DEEP_RESEARCH -> "Search topic or question..."
                                AiToolMode.CANVAS -> "Draft or code for Canvas..."
                                AiToolMode.STANDARD -> "Ask anything..."
                            },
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
                    singleLine = true,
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

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(ElectricBlue, Color(0xFF0A4BFF))
                            )
                        )
                        .clickable {
                            if (inputText.isNotBlank() || attachments.isNotEmpty()) {
                                viewModel.sendMessage(inputText)
                                inputText = ""
                            } else {
                                inputFocusRequester.requestFocus()
                            }
                        }
                        .testTag("home_send_button")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send prompt",
                        tint = TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // 5. 2x2 DARK GLASS QUICK-ACTION GRID
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HomeQuickTile(
                    title = "Generate\nImage",
                    icon = Icons.Filled.Image,
                    onClick = { showImageStudio = true },
                    modifier = Modifier.weight(1f),
                    testTag = "home_tile_generate_image"
                )
                HomeQuickTile(
                    title = "Generate\nVideo",
                    icon = Icons.Filled.PlayArrow,
                    onClick = { showVideoStudio = true },
                    modifier = Modifier.weight(1f),
                    testTag = "home_tile_generate_video"
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HomeQuickTile(
                    title = "Search\nthe Web",
                    icon = Icons.Filled.Search,
                    onClick = {
                        viewModel.setActiveToolMode(AiToolMode.DEEP_RESEARCH)
                        inputFocusRequester.requestFocus()
                    },
                    modifier = Modifier.weight(1f),
                    testTag = "home_tile_search_web"
                )
                HomeQuickTile(
                    title = "Open\nApps",
                    icon = Icons.Filled.GridView,
                    onClick = { showAppsSheet = true },
                    modifier = Modifier.weight(1f),
                    testTag = "home_tile_open_apps"
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f, fill = true))
        Spacer(modifier = Modifier.height(16.dp))

        // 6. BOTTOM GLOWING ACOUSTIC MIC ORB ("Tap to speak")
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(bottom = 6.dp)
        ) {
            val isActiveVoice = listeningMode == VoiceListeningMode.ACTIVE_COMMAND
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(116.dp)
                    .drawBehind {
                        drawCircle(
                            color = ElectricBlue.copy(alpha = if (isActiveVoice) 0.24f else 0.14f),
                            radius = size.minDimension * 0.48f,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    ElectricBlue.copy(alpha = if (isActiveVoice) 0.36f else 0.22f),
                                    Color.Transparent
                                )
                            ),
                            radius = size.minDimension * 0.44f
                        )
                    }
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    Color(0xFF0A1B3D),
                                    Color(0xFF040B1A)
                                )
                            )
                        )
                        .border(
                            width = 2.dp,
                            brush = Brush.linearGradient(
                                if (isActiveVoice) listOf(CyanGlow, AlertCrimson)
                                else listOf(CyanGlow, ElectricBlue, CyanGlow)
                            ),
                            shape = CircleShape
                        )
                        .clickable {
                            if (isSpeaking) viewModel.stopSpeaking() else triggerVoiceCommand()
                        }
                        .testTag("home_tap_to_speak_button")
                ) {
                    Icon(
                        imageVector = if (isSpeaking) Icons.Filled.Stop else Icons.Filled.Mic,
                        contentDescription = if (isSpeaking) "Stop speaking" else "Tap to speak",
                        tint = if (isSpeaking) AlertCrimson else TextPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            Text(
                text = when {
                    isActiveVoice && partialTranscript.isNotBlank() -> "\"$partialTranscript\""
                    isActiveVoice -> "Listening..."
                    isSpeaking -> "Speaking... Tap to stop"
                    else -> "Tap to speak"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (isActiveVoice) CyanGlow else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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

    if (showAppsSheet) {
        AppsAndActionsSheet(
            viewModel = viewModel,
            onDismiss = { showAppsSheet = false }
        )
    }
}

@Composable
private fun HomeQuickTile(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = ""
) {
    Surface(
        modifier = modifier
            .height(66.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(24.dp),
        color = Color(0xB8050B18),
        border = BorderStroke(
            width = 0.9.dp,
            brush = Brush.linearGradient(
                listOf(
                    ElectricBlue.copy(alpha = 0.42f),
                    BorderSubtle
                )
            )
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = CyanGlow,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, lineHeight = 18.sp),
                color = TextPrimary,
                maxLines = 2
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppsAndActionsSheet(
    viewModel: JarvisViewModel,
    onDismiss: () -> Unit
) {
    val installedApps by produceState(initialValue = emptyList<InstalledAppInfo>()) {
        value = withContext(Dispatchers.IO) { viewModel.deviceController.listInstalledApps() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DeepNavy
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("JARVIS Apps & Quick Actions", style = MaterialTheme.typography.titleLarge, color = TextPrimary)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "Scroll Reels" to { viewModel.sendMessage("Scroll Instagram Reels") },
                    "Scroll Shorts" to { viewModel.sendMessage("Scroll YouTube Shorts") },
                    "Click Photo" to { viewModel.sendMessage("Click a photo") },
                    "JARVIS Live" to { viewModel.startLiveSession() },
                    "8 Games" to { viewModel.setToolsOpenGames(true) }
                ).forEach { (label, action) ->
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            action()
                        },
                        border = BorderStroke(1.dp, BorderCyan),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(label, style = MaterialTheme.typography.labelLarge, color = CyanGlow)
                    }
                }
            }

            Text("INSTALLED APPS (${installedApps.size})", style = MaterialTheme.typography.labelSmall, color = CyanGlow)

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(installedApps, key = { it.packageName }) { app ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = SurfaceNavy,
                        border = BorderStroke(0.8.dp, BorderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                viewModel.deviceController.openAppByName(app.label)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Filled.Apps, contentDescription = null, tint = CyanGlow, modifier = Modifier.size(18.dp))
                                Text(app.label, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                            }
                            Text("Open", style = MaterialTheme.typography.labelSmall, color = CyanGlow)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
