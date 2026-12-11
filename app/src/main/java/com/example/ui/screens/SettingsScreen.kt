package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.auth.signOut
import com.example.data.model.AiModelMode
import com.example.data.model.LanguageMode
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.ui.JarvisViewModel
import com.example.ui.components.GlassCard
import com.example.ui.components.TelemetryBadge
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SuccessEmerald
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import com.example.voice.JarvisVoiceService
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(
    viewModel: JarvisViewModel,
    onSignedOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val profileState by viewModel.userProfileState.collectAsStateWithLifecycle()
    val profile = (profileState as? UiState.Success)?.data ?: UserProfile()
    val isAccessibilityConnected by viewModel.isAccessibilityConnected.collectAsStateWithLifecycle()
    var hasOverlayPermission by remember { mutableStateOf(viewModel.canDrawOverlays()) }
    var showIdleBubble by remember { mutableStateOf(JarvisVoiceService.isIdleBubbleEnabled(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = viewModel.canDrawOverlays()
                showIdleBubble = JarvisVoiceService.isIdleBubbleEnabled(context)
                viewModel.refreshOverlayPermissionState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val installedApps by produceState(initialValue = emptyList<com.example.device.InstalledAppInfo>()) {
        value = withContext(Dispatchers.IO) { viewModel.deviceController.listInstalledApps() }
    }

    var nameDraft by remember(profile.displayName) { mutableStateOf(profile.displayName) }
    var pitchSlider by remember(profile.ttsPitch) { mutableFloatStateOf(profile.ttsPitch.toFloat()) }
    var speedSlider by remember(profile.ttsSpeed) { mutableFloatStateOf(profile.ttsSpeed.toFloat()) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.toggleWakeWordService(true)
        } else {
            Toast.makeText(context, "Microphone permission denied.", Toast.LENGTH_SHORT).show()
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.toggleWakeWordService(true)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("SYSTEMS & VOICE", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)

        // 1. VOICE & WAKE-WORD CONTROLS
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = CyanGlow)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Voice Core & Wake-Word", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("\"Hey JARVIS\" Background Listener", style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                        Text("Uses minimized silent notification on Android (required for background mic); tap Hide below to suppress it from the shade", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                    Switch(
                        checked = profile.wakeWordEnabled,
                        onCheckedChange = { enable ->
                            if (!enable) {
                                viewModel.toggleWakeWordService(false)
                            } else {
                                val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                    PackageManager.PERMISSION_GRANTED
                                if (!hasMic) {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.toggleWakeWordService(true)
                                }
                            }
                        },
                        modifier = Modifier.testTag("settings_wake_word_switch")
                    )
                }

                OutlinedButton(
                    onClick = { JarvisVoiceService.openVoiceNotificationSettings(context) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_hide_standby_notification_button")
                ) {
                    Text("Hide / Minimize Standby Notification", color = CyanGlow)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Spoken Responses (Masculine TTS)", style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                        Text("Speak replies naturally in English, Hindi & Hinglish", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                    Switch(
                        checked = profile.voiceEnabled,
                        onCheckedChange = { viewModel.updateProfileSettings(voiceEnabled = it) },
                        modifier = Modifier.testTag("settings_tts_switch")
                    )
                }

                Text("Voice Pitch (${String.format("%.2f", pitchSlider)})", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                Slider(
                    value = pitchSlider,
                    onValueChange = { pitchSlider = it },
                    onValueChangeFinished = { viewModel.updateProfileSettings(ttsPitch = pitchSlider.toDouble()) },
                    valueRange = 0.70f..1.20f,
                    colors = SliderDefaults.colors(thumbColor = CyanGlow, activeTrackColor = CyanGlow)
                )

                Text("Speech Cadence (${String.format("%.2f", speedSlider)}x)", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                Slider(
                    value = speedSlider,
                    onValueChange = { speedSlider = it },
                    onValueChangeFinished = { viewModel.updateProfileSettings(ttsSpeed = speedSlider.toDouble()) },
                    valueRange = 0.75f..1.45f,
                    colors = SliderDefaults.colors(thumbColor = CyanGlow, activeTrackColor = CyanGlow)
                )

                OutlinedButton(
                    onClick = {
                        viewModel.ttsManager.speak("All systems nominal, ${profile.displayName}. JARVIS standing by.")
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Test JARVIS Voice", color = CyanGlow)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Floating Orb Over Other Apps", style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                        Text("Shows Gemini-style floating JARVIS Orb & HUD over Instagram, YouTube, and other apps", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                    TelemetryBadge(
                        label = if (hasOverlayPermission) "ACTIVE" else "REQUIRED",
                        dotColor = if (hasOverlayPermission) SuccessEmerald else WarningAmber
                    )
                }

                Button(
                    onClick = { viewModel.openOverlayPermissionSettings() },
                    modifier = Modifier.fillMaxWidth().testTag("settings_overlay_permission_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (hasOverlayPermission) ObsidianBlack else CyanGlow,
                        contentColor = if (hasOverlayPermission) CyanGlow else ObsidianBlack
                    )
                ) {
                    Text(
                        text = if (hasOverlayPermission) "Manage Display Over Apps" else "Allow Floating Sheet Over Apps",
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Show Persistent Mini Bubble", style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                        Text("Keep OFF to stay invisible over Reels & Shorts like Gemini until triggered", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                    Switch(
                        checked = showIdleBubble,
                        onCheckedChange = { enabled ->
                            showIdleBubble = enabled
                            JarvisVoiceService.setIdleBubbleEnabled(context, enabled)
                        },
                        modifier = Modifier.testTag("settings_idle_bubble_switch")
                    )
                }

                Button(
                    onClick = { viewModel.deviceController.openDefaultAssistantSettings() },
                    modifier = Modifier.fillMaxWidth().testTag("settings_default_assistant_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = CyanGlow, contentColor = ObsidianBlack)
                ) {
                    Text("Set as Default Assistant (Like Gemini)", fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = { viewModel.deviceController.openBatteryOptimizationSettings() },
                    modifier = Modifier.fillMaxWidth().testTag("settings_battery_optimization_button")
                ) {
                    Text("Set Battery to Unrestricted (Keep Hey JARVIS Active)", color = CyanGlow)
                }
            }
        }

        // 2. PERSONALIZATION & LANGUAGE
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Psychology, contentDescription = null, tint = CyanGlow)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Persona, Language & Gemini Brain", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it },
                        label = { Text("How JARVIS addresses you") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { viewModel.updateProfileSettings(displayName = nameDraft) },
                        colors = ButtonDefaults.buttonColors(containerColor = CyanGlow, contentColor = ObsidianBlack)
                    ) {
                        Text("Save", fontWeight = FontWeight.Bold)
                    }
                }

                Text("Primary Language", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LanguageMode.entries.forEach { lang ->
                        FilterChip(
                            selected = profile.preferredLanguage.equals(lang.displayName, ignoreCase = true),
                            onClick = { viewModel.updateProfileSettings(preferredLanguage = lang.displayName) },
                            label = { Text(lang.displayName) }
                        )
                    }
                }

                Text("Gemini Processing Mode", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                AiModelMode.entries.forEach { mode ->
                    FilterChip(
                        selected = profile.aiModelMode.equals(mode.id, ignoreCase = true),
                        onClick = { viewModel.updateProfileSettings(aiModelMode = mode.id) },
                        label = { Text("${mode.label} — ${mode.description}") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // 3. ANDROID NATIVE AUTOMATION & REELS/SHORTS ACCESSIBILITY
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.AccessibilityNew, contentDescription = null, tint = CyanGlow)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Reels & Shorts Automation", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    TelemetryBadge(
                        label = if (isAccessibilityConnected) "ACTIVE" else "DISABLED",
                        dotColor = if (isAccessibilityConnected) SuccessEmerald else WarningAmber
                    )
                }

                Text(
                    text = "Granting JARVIS Voice Automation in Android Accessibility Settings allows voice commands like \"Scroll Reels\", \"Scroll YouTube\", \"Previous Short\", \"Pause video\", and \"Like Reel\".\nIf Accessibility is grayed out on Android 13+, tap App Info below → tap ⋮ (top-right) → Allow restricted settings.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )

                Button(
                    onClick = { viewModel.deviceController.openAccessibilitySettings() },
                    modifier = Modifier.fillMaxWidth().testTag("open_accessibility_settings_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = CyanGlow, contentColor = ObsidianBlack)
                ) {
                    Text(
                        text = if (isAccessibilityConnected) "Manage Accessibility Permission" else "Enable JARVIS Accessibility",
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = { viewModel.deviceController.openAppDetailsSettings() },
                    modifier = Modifier.fillMaxWidth().testTag("open_app_info_restricted_button")
                ) {
                    Text("App Info (Allow Restricted Settings)", color = CyanGlow)
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Apps, contentDescription = null, tint = CyanGlow)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Discovered Launchable Apps: ${installedApps.size}", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                }
            }
        }

        // 4. ACCOUNT & SIGN OUT
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val userEmail = Firebase.auth.currentUser?.email ?: "Authenticated Google Account"
                Text("Cloud Sync Account", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(userEmail, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)

                OutlinedButton(
                    onClick = {
                        viewModel.toggleWakeWordService(false)
                        viewModel.stopSpeaking()
                        signOut(credentialManager, scope) {
                            onSignedOut()
                        }
                    },
                    border = BorderStroke(1.dp, AlertCrimson),
                    modifier = Modifier.fillMaxWidth().testTag("sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = AlertCrimson)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Sign Out", color = AlertCrimson)
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}
