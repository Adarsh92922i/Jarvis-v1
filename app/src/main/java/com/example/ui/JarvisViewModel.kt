package com.example.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.JarvisAiEngine
import com.example.ai.StreamChunkEvent
import com.example.ai.WebToolsService
import com.example.data.model.AiModelMode
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.GameRecord
import com.example.data.model.ImageArtStyle
import com.example.data.model.JarvisTab
import com.example.data.model.LanguageMode
import com.example.data.model.OrbState
import com.example.data.model.UiState
import com.example.data.model.UserMemory
import com.example.data.model.UserProfile
import com.example.data.repository.JarvisFirestoreRepository
import com.example.device.CapturedPhotoBus
import com.example.device.CapturedPhotoEvent
import com.example.device.DeviceActionController
import com.example.device.DeviceActionResult
import com.example.device.JarvisAccessibilityService
import com.example.util.DocumentAttachmentHelper
import com.example.util.ImageStorageHelper
import com.example.voice.JarvisTtsManager
import com.example.voice.JarvisVoiceService
import com.example.voice.VoiceEvent
import com.example.voice.VoiceListeningMode
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private const val TAG = "JarvisViewModel"

enum class AiToolMode(val label: String) {
    STANDARD("Standard"),
    DEEP_RESEARCH("Deep Research"),
    CANVAS("Canvas")
}

data class PendingAttachment(
    val id: String = UUID.randomUUID().toString(),
    val bitmap: Bitmap? = null,
    val extractedText: String? = null,
    val label: String,
    val mimeType: String = "image/*"
)

data class LiveTurnMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String
)

class JarvisViewModel(
    private val repository: JarvisFirestoreRepository,
    private val currentUserId: String,
    private val defaultDisplayName: String,
    appContext: Context
) : ViewModel() {

    private val context = appContext.applicationContext
    private val aiEngine by lazy { JarvisAiEngine() }
    private val webTools by lazy { WebToolsService() }
    val deviceController = DeviceActionController(context)
    val ttsManager = JarvisTtsManager(context)

    private val _selectedTab = MutableStateFlow(JarvisTab.HOME)
    val selectedTab: StateFlow<JarvisTab> = _selectedTab.asStateFlow()

    private val _toolsOpenGames = MutableStateFlow(false)
    val toolsOpenGames: StateFlow<Boolean> = _toolsOpenGames.asStateFlow()

    private val _selectedGameType = MutableStateFlow("chess")
    val selectedGameType: StateFlow<String> = _selectedGameType.asStateFlow()

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _streamingReply = MutableStateFlow<String?>(null)
    val streamingReply: StateFlow<String?> = _streamingReply.asStateFlow()

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking.asStateFlow()

    private val _isGeneratingImage = MutableStateFlow(false)
    val isGeneratingImage: StateFlow<Boolean> = _isGeneratingImage.asStateFlow()

    private val _errorBanner = MutableStateFlow<String?>(null)
    val errorBanner: StateFlow<String?> = _errorBanner.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _accessibilityPromptNeeded = MutableStateFlow(false)
    val accessibilityPromptNeeded: StateFlow<Boolean> = _accessibilityPromptNeeded.asStateFlow()

    private val _overlayPermissionNeeded = MutableStateFlow(false)
    val overlayPermissionNeeded: StateFlow<Boolean> = _overlayPermissionNeeded.asStateFlow()

    private val _cameraPermissionNeeded = MutableStateFlow(false)
    val cameraPermissionNeeded: StateFlow<Boolean> = _cameraPermissionNeeded.asStateFlow()

    private val _pendingAttachments = MutableStateFlow<List<PendingAttachment>>(emptyList())
    val pendingAttachments: StateFlow<List<PendingAttachment>> = _pendingAttachments.asStateFlow()

    private val _activeToolMode = MutableStateFlow(AiToolMode.STANDARD)
    val activeToolMode: StateFlow<AiToolMode> = _activeToolMode.asStateFlow()

    // Interactive Canvas workspace state
    private val _canvasContent = MutableStateFlow<String?>(null)
    val canvasContent: StateFlow<String?> = _canvasContent.asStateFlow()

    private val _isRefiningCanvas = MutableStateFlow(false)
    val isRefiningCanvas: StateFlow<Boolean> = _isRefiningCanvas.asStateFlow()

    // JARVIS Live continuous two-way voice conversation state
    private val _isLiveSessionActive = MutableStateFlow(false)
    val isLiveSessionActive: StateFlow<Boolean> = _isLiveSessionActive.asStateFlow()

    private val _liveTurns = MutableStateFlow<List<LiveTurnMessage>>(emptyList())
    val liveTurns: StateFlow<List<LiveTurnMessage>> = _liveTurns.asStateFlow()

    private val _liveStreamingReply = MutableStateFlow("")
    val liveStreamingReply: StateFlow<String> = _liveStreamingReply.asStateFlow()

    private val _isLiveThinking = MutableStateFlow(false)
    val isLiveThinking: StateFlow<Boolean> = _isLiveThinking.asStateFlow()

    // Maps messageId (or pending key) -> local file path for generated/uploaded images
    private val imagePrefs by lazy {
        context.getSharedPreferences("jarvis_img_paths_$currentUserId", Context.MODE_PRIVATE)
    }
    private val _localImagePaths = MutableStateFlow<Map<String, String>>(emptyMap())
    val localImagePaths: StateFlow<Map<String, String>> = _localImagePaths.asStateFlow()

    val isAccessibilityConnected: StateFlow<Boolean> = JarvisAccessibilityService.isConnected
    val listeningMode: StateFlow<VoiceListeningMode> = JarvisVoiceService.listeningMode
    val micRmsLevel: StateFlow<Float> = JarvisVoiceService.rmsLevel
    val partialTranscript: StateFlow<String> = JarvisVoiceService.partialTranscript
    val wakeWordSetupStatus: StateFlow<String?> = JarvisVoiceService.wakeWordSetupStatus
    val isSpeaking: StateFlow<Boolean> = ttsManager.isSpeaking
    val speakingEnergy: StateFlow<Float> = ttsManager.speakingEnergy

    val userProfileState: StateFlow<UiState<UserProfile>> = repository.observeUserProfile(currentUserId)
        .map<UserProfile?, UiState<UserProfile>> { profile ->
            UiState.Success(profile ?: UserProfile(userId = currentUserId, displayName = defaultDisplayName))
        }
        .catch { error ->
            val fsErr = unwrapFirestoreError(error) ?: throw error
            emit(UiState.Error(fsErr))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val memoriesState: StateFlow<UiState<List<UserMemory>>> = repository.observeMemories(currentUserId)
        .map<List<UserMemory>, UiState<List<UserMemory>>> { UiState.Success(it) }
        .catch { error ->
            val fsErr = unwrapFirestoreError(error) ?: throw error
            emit(UiState.Error(fsErr))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val conversationsState: StateFlow<UiState<List<Conversation>>> = repository.observeConversations(currentUserId)
        .map<List<Conversation>, UiState<List<Conversation>>> { list ->
            if (_activeConversationId.value == null && list.isNotEmpty()) {
                _activeConversationId.value = list.first().id
            }
            UiState.Success(list)
        }
        .catch { error ->
            val fsErr = unwrapFirestoreError(error) ?: throw error
            emit(UiState.Error(fsErr))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    @Suppress("OPT_IN_USAGE")
    val activeMessagesState: StateFlow<UiState<List<ChatMessage>>> = _activeConversationId
        .flatMapLatest { convId ->
            if (convId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                repository.observeMessages(currentUserId, convId)
                    .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
                    .catch { error ->
                        val fsErr = unwrapFirestoreError(error) ?: throw error
                        emit(UiState.Error(fsErr))
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Success(emptyList()))

    val gameRecordsState: StateFlow<UiState<List<GameRecord>>> = repository.observeGameRecords(currentUserId)
        .map<List<GameRecord>, UiState<List<GameRecord>>> { UiState.Success(it) }
        .catch { error ->
            val fsErr = unwrapFirestoreError(error) ?: throw error
            emit(UiState.Error(fsErr))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val orbState: StateFlow<OrbState> = combine(
        listeningMode,
        _isThinking,
        _isGeneratingImage,
        isSpeaking,
        _errorBanner
    ) { listen, thinking, imgGen, speaking, err ->
        when {
            err != null -> OrbState.ERROR
            speaking -> OrbState.SPEAKING
            thinking || imgGen -> OrbState.THINKING
            listen == VoiceListeningMode.ACTIVE_COMMAND -> OrbState.LISTENING
            else -> OrbState.IDLE
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), OrbState.IDLE)

    private var activeInferenceJob: Job? = null
    private var hasSyncedInitialWakeWord = false
    private var lastVoiceQuery: String = ""
    private var lastOverlayReply: String? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            _localImagePaths.value = loadSavedImagePaths()
            repository.ensureUserProfile(currentUserId, defaultDisplayName)
        }
        ttsManager.onSpeechFinished = {
            if (!JarvisVoiceService.isAppInForeground && lastOverlayReply != null) {
                JarvisVoiceService.updateOverlay(
                    context = context,
                    status = "DONE",
                    query = lastVoiceQuery.takeIf { it.isNotBlank() },
                    reply = lastOverlayReply,
                    accentHex = "#00E676",
                    autoCollapseMs = 5500L
                )
            }
        }
        viewModelScope.launch {
            userProfileState.collect { state ->
                if (state is UiState.Success) {
                    val p = state.data
                    val langMode = LanguageMode.fromString(p.preferredLanguage)
                    ttsManager.updateSettings(
                        language = langMode,
                        newPitch = p.ttsPitch.toFloat(),
                        newRate = p.ttsSpeed.toFloat()
                    )
                    if (!hasSyncedInitialWakeWord) {
                        hasSyncedInitialWakeWord = true
                        if (p.wakeWordEnabled) {
                            val hasMic = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasMic && JarvisVoiceService.listeningMode.value == VoiceListeningMode.OFF) {
                                JarvisVoiceService.startWakeWordMode(context, langMode.localeTag)
                            }
                            if (!canDrawOverlays()) {
                                _overlayPermissionNeeded.value = true
                            }
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            JarvisVoiceService.events.collect { event ->
                when (event) {
                    is VoiceEvent.WakeWordTriggered -> {
                        lastOverlayReply = null
                        cancelActiveGeneration()
                        stopSpeaking()
                        _statusBanner.value = "Hey JARVIS activated — listening..."
                    }
                    is VoiceEvent.CommandRecognized -> {
                        _statusBanner.value = null
                        lastVoiceQuery = event.text
                        sendMessage(event.text, fromVoice = true)
                    }
                    is VoiceEvent.StopSpeechRequested -> {
                        lastOverlayReply = null
                        cancelActiveGeneration()
                        stopSpeaking()
                        _statusBanner.value = "Speech stopped."
                    }
                    is VoiceEvent.Error -> {
                        _errorBanner.value = event.message
                        if (!JarvisVoiceService.keepWakeWordActive && currentProfile().wakeWordEnabled) {
                            viewModelScope.launch {
                                repository.updateUserProfile(currentUserId, wakeWordEnabled = false)
                            }
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            CapturedPhotoBus.events.collect { photoEvent ->
                when (photoEvent) {
                    is CapturedPhotoEvent.Success -> {
                        val profile = currentProfile()
                        val convId = ensureActiveConversationId(profile.preferredLanguage)
                        val bmp = withContext(Dispatchers.IO) {
                            ImageStorageHelper.decodeScaledBitmap(context, photoEvent.uri)
                        }
                        val msgText = if (photoEvent.isSelfie) {
                            "Selfie clicked and saved to Pictures/JARVIS."
                        } else {
                            "Photo clicked and saved to Pictures/JARVIS."
                        }
                        if (convId != null) {
                            val msgId = repository.appendMessage(
                                userId = currentUserId,
                                conversationId = convId,
                                message = ChatMessage(
                                    userId = currentUserId,
                                    conversationId = convId,
                                    role = "model",
                                    content = msgText,
                                    messageType = "image_gen",
                                    actionTag = "PHOTO_CAPTURED"
                                ),
                                languageMode = profile.preferredLanguage
                            ).getOrNull()
                            if (msgId != null && bmp != null) {
                                val savedPath = withContext(Dispatchers.IO) {
                                    ImageStorageHelper.saveBitmapToPrivateCache(context, msgId, bmp)
                                }
                                if (savedPath != null) recordLocalImagePath(msgId, savedPath)
                            }
                        }
                        _statusBanner.value = msgText
                        if (!JarvisVoiceService.isAppInForeground) {
                            JarvisVoiceService.updateOverlay(
                                context = context,
                                status = "PHOTO SAVED",
                                query = lastVoiceQuery.takeIf { it.isNotBlank() },
                                reply = msgText,
                                accentHex = "#00E676",
                                autoCollapseMs = 4500L
                            )
                        }
                        if (profile.voiceEnabled) {
                            ttsManager.speak(msgText)
                        }
                    }
                    is CapturedPhotoEvent.Failure -> {
                        _statusBanner.value = photoEvent.reason
                    }
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        ttsManager.shutdown()
    }

    fun selectTab(tab: JarvisTab) {
        if (tab != JarvisTab.TOOLS) {
            _toolsOpenGames.value = false
        }
        _selectedTab.value = tab
    }

    fun setToolsOpenGames(open: Boolean) {
        _toolsOpenGames.value = open
        if (open) _selectedTab.value = JarvisTab.TOOLS
    }

    fun selectGame(gameType: String) {
        _selectedGameType.value = gameType
    }

    fun dismissError() {
        _errorBanner.value = null
    }

    fun dismissStatus() {
        _statusBanner.value = null
    }

    fun dismissAccessibilityPrompt() {
        _accessibilityPromptNeeded.value = false
    }

    fun dismissOverlayPrompt() {
        _overlayPermissionNeeded.value = false
    }

    fun dismissCameraPrompt() {
        _cameraPermissionNeeded.value = false
    }

    fun onCameraPermissionGranted() {
        _cameraPermissionNeeded.value = false
        _statusBanner.value = "Camera optics ready! Say \"Click a photo\" or \"Take a selfie\" anytime."
    }

    fun canDrawOverlays(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(context) else true

    fun refreshOverlayPermissionState() {
        if (canDrawOverlays()) {
            _overlayPermissionNeeded.value = false
            val profile = currentProfile()
            if (profile.wakeWordEnabled && JarvisVoiceService.listeningMode.value != VoiceListeningMode.OFF) {
                JarvisVoiceService.setAppInForeground(context, true)
            }
        }
    }

    fun openOverlayPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
        }
    }

    fun stopSpeaking() {
        ttsManager.stop()
    }

    fun cancelActiveGeneration() {
        activeInferenceJob?.cancel()
        activeInferenceJob = null
        _isThinking.value = false
        _isGeneratingImage.value = false
        _streamingReply.value = null
    }

    fun startNewConversation() {
        cancelActiveGeneration()
        stopSpeaking()
        val lang = currentProfile().preferredLanguage
        viewModelScope.launch {
            val res = repository.createConversation(currentUserId, "New Session", lang)
            res.onSuccess { newId ->
                _activeConversationId.value = newId
                _selectedTab.value = JarvisTab.HOME
            }.onFailure { err ->
                _errorBanner.value = err.localizedMessage ?: "Failed to create conversation."
            }
        }
    }

    fun selectConversation(conversationId: String) {
        cancelActiveGeneration()
        _activeConversationId.value = conversationId
        _selectedTab.value = JarvisTab.CHAT
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            if (_activeConversationId.value == conversationId) {
                _activeConversationId.value = null
            }
            repository.deleteConversation(currentUserId, conversationId).onFailure {
                _errorBanner.value = it.localizedMessage ?: "Could not delete conversation."
            }
        }
    }

    fun clearAllConversations() {
        viewModelScope.launch {
            _activeConversationId.value = null
            repository.clearAllConversations(currentUserId).onSuccess {
                _statusBanner.value = "All conversation history cleared."
            }.onFailure {
                _errorBanner.value = it.localizedMessage ?: "Failed to clear history."
            }
        }
    }

    // --- ATTACHMENTS FOR VISION & DOCUMENTS (PDF / CODE / TEXT) ---

    fun attachImagesFromUris(uris: List<Uri>) {
        attachFilesFromUris(uris)
    }

    fun attachFilesFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val added = mutableListOf<PendingAttachment>()
            for (uri in uris.take(4)) {
                val decoded = DocumentAttachmentHelper.decodeUri(context, uri)
                if (decoded != null) {
                    if (decoded.bitmaps.isNotEmpty()) {
                        decoded.bitmaps.forEachIndexed { idx, bmp ->
                            val pageTag = if (decoded.bitmaps.size > 1) "${decoded.displayName} (p.${idx + 1})" else decoded.displayName
                            added.add(
                                PendingAttachment(
                                    bitmap = bmp,
                                    label = pageTag,
                                    mimeType = decoded.mimeType
                                )
                            )
                        }
                    } else if (!decoded.extractedText.isNullOrBlank()) {
                        added.add(
                            PendingAttachment(
                                extractedText = decoded.extractedText,
                                label = decoded.displayName,
                                mimeType = decoded.mimeType
                            )
                        )
                    }
                }
            }
            if (added.isNotEmpty()) {
                _pendingAttachments.value = (_pendingAttachments.value + added).take(6)
            } else {
                _errorBanner.value = "Could not read the selected file or image."
            }
        }
    }

    fun removePendingAttachment(id: String) {
        _pendingAttachments.value = _pendingAttachments.value.filterNot { it.id == id }
    }

    fun setActiveToolMode(mode: AiToolMode) {
        _activeToolMode.value = mode
    }

    fun openCanvas(initialText: String) {
        _canvasContent.value = initialText
    }

    fun closeCanvas() {
        _canvasContent.value = null
        _isRefiningCanvas.value = false
    }

    fun updateCanvasDraft(updated: String) {
        _canvasContent.value = updated
    }

    fun refineCanvas(instruction: String) {
        val currentDoc = _canvasContent.value ?: return
        val cleanInst = instruction.trim()
        if (cleanInst.isBlank()) return
        _isRefiningCanvas.value = true
        viewModelScope.launch {
            try {
                val profile = currentProfile()
                var latest = currentDoc
                aiEngine.streamCanvasRefinement(
                    currentDocument = currentDoc,
                    instruction = cleanInst,
                    userName = profile.displayName,
                    languageMode = LanguageMode.fromString(profile.preferredLanguage)
                ).collect { ev ->
                    when (ev) {
                        is StreamChunkEvent.Delta -> _canvasContent.value = ev.accumulatedText
                        is StreamChunkEvent.Completed -> latest = ev.fullText
                    }
                }
                _canvasContent.value = latest
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _errorBanner.value = e.localizedMessage ?: "Canvas update failed."
            } finally {
                _isRefiningCanvas.value = false
            }
        }
    }

    // --- JARVIS LIVE TWO-WAY VOICE SESSION ---

    fun startLiveSession() {
        stopSpeaking()
        cancelActiveGeneration()
        _liveTurns.value = emptyList()
        _liveStreamingReply.value = ""
        _isLiveThinking.value = false
        _isLiveSessionActive.value = true
        JarvisVoiceService.pauseForAssistSheet(context)
    }

    fun endLiveSession() {
        activeInferenceJob?.cancel()
        stopSpeaking()
        _isLiveSessionActive.value = false
        _isLiveThinking.value = false
        _liveStreamingReply.value = ""
        JarvisVoiceService.resumeWakeWordAfterAssistSheet(context)
    }

    fun sendLiveTurn(spokenText: String, onReadyForNextListen: () -> Unit = {}) {
        val clean = spokenText.trim()
        if (clean.isBlank()) {
            onReadyForNextListen()
            return
        }
        stopSpeaking()
        activeInferenceJob?.cancel()
        _liveTurns.value = _liveTurns.value + LiveTurnMessage(isUser = true, text = clean)
        _liveStreamingReply.value = ""
        _isLiveThinking.value = true

        activeInferenceJob = viewModelScope.launch {
            val profile = currentProfile()
            val historySnapshot = _liveTurns.value.dropLast(1).map {
                ChatMessage(
                    role = if (it.isUser) "user" else "model",
                    content = it.text
                )
            }
            var finalReply = ""
            try {
                val decision = aiEngine.classifyIntent(clean)
                if (decision.intent == "stop_speaking") {
                    _isLiveThinking.value = false
                    stopSpeaking()
                    onReadyForNextListen()
                    return@launch
                }
                if (decision.intent == "media_next" || decision.intent == "media_previous" ||
                    decision.intent == "take_photo" || decision.intent == "open_app" ||
                    decision.intent == "system_datetime"
                ) {
                    val reply = when (decision.intent) {
                        "system_datetime" -> aiEngine.formatCurrentSystemClockContext()
                        "media_next" -> {
                            deviceController.performMediaGesture("next")
                            "Scrolled to the next one."
                        }
                        "media_previous" -> {
                            deviceController.performMediaGesture("previous")
                            "Scrolled to the previous one."
                        }
                        "take_photo" -> {
                            deviceController.takePhotoWithCamera(decision.target == "front")
                            "Clicking your photo now."
                        }
                        else -> {
                            deviceController.openAppByName(decision.target.ifBlank { clean })
                            "Opening ${decision.target}."
                        }
                    }
                    finalReply = reply
                } else {
                    aiEngine.streamLiveConversationTurn(
                        userPrompt = clean,
                        history = historySnapshot,
                        memories = currentMemories(),
                        userName = profile.displayName,
                        languageMode = LanguageMode.fromString(profile.preferredLanguage)
                    ).collect { ev ->
                        when (ev) {
                            is StreamChunkEvent.Delta -> {
                                _isLiveThinking.value = false
                                _liveStreamingReply.value = ev.accumulatedText
                            }
                            is StreamChunkEvent.Completed -> finalReply = ev.fullText
                        }
                    }
                }
                _isLiveThinking.value = false
                _liveStreamingReply.value = ""
                if (finalReply.isNotBlank()) {
                    _liveTurns.value = _liveTurns.value + LiveTurnMessage(isUser = false, text = finalReply)
                    ttsManager.speak(finalReply)
                } else {
                    onReadyForNextListen()
                }
            } catch (e: CancellationException) {
                _isLiveThinking.value = false
                _liveStreamingReply.value = ""
                throw e
            } catch (e: Exception) {
                _isLiveThinking.value = false
                _liveStreamingReply.value = ""
                val msg = e.localizedMessage ?: "Live link interrupted."
                _liveTurns.value = _liveTurns.value + LiveTurnMessage(isUser = false, text = msg)
                onReadyForNextListen()
            }
        }
    }

    fun speakMessageText(text: String) {
        stopSpeaking()
        ttsManager.speak(text)
    }

    fun regenerateLastAssistantMessage(userPromptText: String) {
        if (userPromptText.isNotBlank()) {
            sendMessage(userPromptText, fromVoice = false)
        }
    }

    // --- MAIN MESSAGE & UNIVERSAL COMMAND PIPELINE ---

    fun sendMessage(rawText: String, fromVoice: Boolean = false) {
        val text = rawText.trim()
        val attachments = _pendingAttachments.value
        if (text.isBlank() && attachments.isEmpty()) return

        _errorBanner.value = null
        stopSpeaking()
        activeInferenceJob?.cancel()
        if (_selectedTab.value == JarvisTab.HOME || _selectedTab.value == JarvisTab.TOOLS || _selectedTab.value == JarvisTab.HISTORY) {
            _selectedTab.value = JarvisTab.CHAT
        }

        activeInferenceJob = viewModelScope.launch {
            val profile = currentProfile()
            val convId = ensureActiveConversationId(profile.preferredLanguage) ?: return@launch
            val userDisplayPrompt = if (text.isNotBlank()) text else "Analyze the attached image(s)."

            // Save user message
            val attachmentSuffix = if (attachments.any { it.extractedText != null }) {
                " [Attached: ${attachments.joinToString(", ") { it.label }}]"
            } else ""
            val userMsgRes = repository.appendMessage(
                userId = currentUserId,
                conversationId = convId,
                message = ChatMessage(
                    userId = currentUserId,
                    conversationId = convId,
                    role = "user",
                    content = userDisplayPrompt + attachmentSuffix,
                    messageType = if (attachments.any { it.bitmap != null }) "vision" else "text"
                ),
                updatedTitle = if (currentMessages().isEmpty()) userDisplayPrompt.take(44) else null,
                languageMode = profile.preferredLanguage
            )
            val userMsgId = userMsgRes.getOrNull()
            val firstBitmap = attachments.firstNotNullOfOrNull { it.bitmap }
            if (userMsgId != null && firstBitmap != null) {
                val savedPath = ImageStorageHelper.saveBitmapToPrivateCache(
                    context,
                    userMsgId,
                    firstBitmap
                )
                if (savedPath != null) recordLocalImagePath(userMsgId, savedPath)
            }
            _pendingAttachments.value = emptyList()

            val selectedTool = _activeToolMode.value
            try {
                // Handle Vision (images/PDF pages) & Document Text attachments
                val imageBitmaps = attachments.mapNotNull { it.bitmap }
                val docTexts = attachments.mapNotNull { att ->
                    att.extractedText?.let { "=== FILE: ${att.label} (${att.mimeType}) ===\n$it" }
                }
                if (imageBitmaps.isNotEmpty()) {
                    val docContextPrompt = if (docTexts.isNotEmpty()) {
                        "$userDisplayPrompt\n\n${docTexts.joinToString("\n\n")}"
                    } else userDisplayPrompt
                    runVisionTurn(
                        convId = convId,
                        prompt = docContextPrompt,
                        bitmaps = imageBitmaps,
                        profile = profile
                    )
                    return@launch
                } else if (docTexts.isNotEmpty()) {
                    _isThinking.value = true
                    runStreamingChatTurn(
                        convId = convId,
                        prompt = userDisplayPrompt,
                        profile = profile,
                        liveContext = docTexts.joinToString("\n\n"),
                        sources = emptyList(),
                        messageType = "text",
                        actionTag = "DOCUMENT_ANALYSIS"
                    )
                    return@launch
                }

                // Handle Active Tool Mode pills (Deep Research / Canvas)
                if (selectedTool == AiToolMode.DEEP_RESEARCH && text.isNotBlank()) {
                    _activeToolMode.value = AiToolMode.STANDARD
                    _isThinking.value = true
                    runDeepResearchTurn(convId, text, text, profile, fromVoice)
                    return@launch
                } else if (selectedTool == AiToolMode.CANVAS && text.isNotBlank()) {
                    _activeToolMode.value = AiToolMode.STANDARD
                    _isThinking.value = true
                    runStreamingChatTurn(
                        convId = convId,
                        prompt = text,
                        profile = profile,
                        liveContext = "CANVAS MODE REQUESTED: Produce a polished, cleanly structured document or code draft ready for interactive editing in JARVIS Canvas.",
                        sources = emptyList(),
                        messageType = "canvas",
                        actionTag = "CANVAS_DRAFT",
                        openInCanvasOnComplete = true
                    )
                    return@launch
                }

                _isThinking.value = true
                if (fromVoice && !JarvisVoiceService.isAppInForeground) {
                    lastVoiceQuery = text
                    lastOverlayReply = null
                    JarvisVoiceService.updateOverlay(
                        context = context,
                        status = "THINKING",
                        query = text,
                        reply = "Processing...",
                        accentHex = "#7C4DFF"
                    )
                }
                val decision = aiEngine.classifyIntent(text)
                Log.d(TAG, "Classified intent: $decision")

                when (decision.intent) {
                    "stop_speaking" -> {
                        stopSpeaking()
                        _isThinking.value = false
                        appendAssistantReply(convId, "Standing by, ${profile.displayName}.", "action", "TTS_STOPPED", emptyList(), speak = false)
                    }

                    "open_instagram_reels" -> {
                        val res = deviceController.openInstagramReels()
                        handleDeviceActionReply(convId, res, profile)
                    }

                    "open_youtube_shorts" -> {
                        val res = deviceController.openYouTubeShorts()
                        handleDeviceActionReply(convId, res, profile)
                    }

                    "open_app" -> {
                        val target = decision.target.ifBlank { text }
                        val res = deviceController.openAppByName(target)
                        handleDeviceActionReply(convId, res, profile)
                    }

                    "open_camera" -> {
                        handleDeviceActionReply(convId, deviceController.openCamera(), profile)
                    }

                    "take_photo" -> {
                        val useFront = decision.target.equals("front", ignoreCase = true)
                        val res = deviceController.takePhotoWithCamera(useFrontCamera = useFront)
                        handleDeviceActionReply(convId, res, profile)
                    }

                    "open_dialer" -> {
                        handleDeviceActionReply(convId, deviceController.openDialer(decision.target), profile)
                    }

                    "open_settings" -> {
                        handleDeviceActionReply(convId, deviceController.openSystemSettings(), profile)
                    }

                    "media_next" -> {
                        if (!JarvisVoiceService.isAppInForeground) {
                            JarvisVoiceService.collapseOverlayNow(context)
                            delay(140L)
                        }
                        val res = deviceController.performMediaGesture("next")
                        handleDeviceActionReply(convId, res, profile, suppressOverlayOnSuccess = !JarvisVoiceService.isAppInForeground)
                    }

                    "media_previous" -> {
                        if (!JarvisVoiceService.isAppInForeground) {
                            JarvisVoiceService.collapseOverlayNow(context)
                            delay(140L)
                        }
                        val res = deviceController.performMediaGesture("previous")
                        handleDeviceActionReply(convId, res, profile, suppressOverlayOnSuccess = !JarvisVoiceService.isAppInForeground)
                    }

                    "media_pause_resume" -> {
                        if (!JarvisVoiceService.isAppInForeground) {
                            JarvisVoiceService.collapseOverlayNow(context)
                            delay(140L)
                        }
                        val res = deviceController.performMediaGesture("pause_resume")
                        handleDeviceActionReply(convId, res, profile, suppressOverlayOnSuccess = !JarvisVoiceService.isAppInForeground)
                    }

                    "media_like" -> {
                        if (!JarvisVoiceService.isAppInForeground) {
                            JarvisVoiceService.collapseOverlayNow(context)
                            delay(140L)
                        }
                        val res = deviceController.performMediaGesture("like")
                        handleDeviceActionReply(convId, res, profile, suppressOverlayOnSuccess = !JarvisVoiceService.isAppInForeground)
                    }

                    "switch_language" -> {
                        val lang = LanguageMode.fromString(decision.target)
                        repository.updateUserProfile(currentUserId, preferredLanguage = lang.displayName)
                        _isThinking.value = false
                        val reply = when (lang) {
                            LanguageMode.HINDI -> "बिल्कुल, मैं अब हिंदी में बात करूँगा।"
                            LanguageMode.HINGLISH -> "Done! Ab se hum Hinglish mein baat karenge."
                            LanguageMode.ENGLISH -> "Understood. Switching primary communication to English."
                        }
                        appendAssistantReply(convId, reply, "action", "LANG_${lang.name}", emptyList(), speak = profile.voiceEnabled)
                    }

                    "save_memory" -> {
                        val key = decision.target.ifBlank { "Preference" }
                        val value = decision.detail.ifBlank { text }
                        repository.addMemory(currentUserId, key, value, "preference")
                        _isThinking.value = false
                        appendAssistantReply(
                            convId,
                            "Saved to your personal memory bank: **$key** → $value",
                            "action",
                            "MEMORY_SAVED",
                            emptyList(),
                            speak = profile.voiceEnabled
                        )
                    }

                    "open_game" -> {
                        val t = decision.target.lowercase()
                        val game = when {
                            "chess" in t -> "chess"
                            "connect" in t -> "connect4"
                            "tic" in t -> "tictactoe"
                            "cyber" in t || "grid" in t -> "cybergrid"
                            "reversi" in t || "othello" in t -> "reversi"
                            "2048" in t -> "game2048"
                            "mine" in t -> "minesweeper"
                            "memory" in t -> "memory"
                            else -> "chess"
                        }
                        _selectedGameType.value = game
                        _toolsOpenGames.value = true
                        _selectedTab.value = JarvisTab.TOOLS
                        _isThinking.value = false
                        appendAssistantReply(
                            convId,
                            "Launching AI Tactical Arena (${game.uppercase()}). Ready for your opening move.",
                            "game",
                            "ARENA_${game.uppercase()}",
                            emptyList(),
                            speak = profile.voiceEnabled
                        )
                    }

                    "generate_image" -> {
                        _isThinking.value = false
                        generateAiImage(
                            prompt = decision.target.ifBlank { text },
                            style = ImageArtStyle.REALISTIC,
                            widescreen = false
                        )
                    }

                    "generate_video" -> {
                        _isThinking.value = false
                        val prompt = decision.target.ifBlank { text }
                        val msg = buildString {
                            appendLine("True text-to-video synthesis (e.g., Google Veo MP4 generation) requires a separate server-side Vertex AI / Veo long-running video API endpoint, which is not yet exposed on the client-side Firebase AI Logic Android SDK.")
                            appendLine()
                            appendLine("I will never fake a video render. However, if you'd like, open the **Video Studio** button below to inspect the Veo integration requirements or generate an **AI Concept Keyframe** for \"$prompt\" using Gemini Nano Banana 2.1.")
                        }
                        appendAssistantReply(convId, msg, "video_info", "VEO_API_REQUIRED", emptyList(), speak = profile.voiceEnabled)
                    }

                    "system_datetime" -> {
                        _isThinking.value = false
                        val clockSummary = aiEngine.formatCurrentSystemClockContext()
                        val lang = LanguageMode.fromString(profile.preferredLanguage)
                        val reply = when (lang) {
                            LanguageMode.HINDI -> "अभी का समय और तारीख: $clockSummary"
                            LanguageMode.HINGLISH -> "Abhi ka system clock hai: $clockSummary"
                            LanguageMode.ENGLISH -> "Current system date and time: $clockSummary"
                        }
                        appendAssistantReply(
                            convId,
                            reply,
                            "action",
                            "SYSTEM_CLOCK",
                            emptyList(),
                            speak = profile.voiceEnabled
                        )
                    }

                    "live_weather" -> {
                        if (fromVoice && !JarvisVoiceService.isAppInForeground) {
                            JarvisVoiceService.updateOverlay(
                                context = context,
                                status = "WEATHER",
                                query = text,
                                reply = "Fetching live weather...",
                                accentHex = "#00E5FF"
                            )
                        }
                        val weatherRes = webTools.fetchLiveWeather(decision.target)
                        weatherRes.onSuccess { live ->
                            runStreamingChatTurn(convId, text, profile, live.summaryContext, live.sourceLinks, "search", "LIVE_WEATHER")
                        }.onFailure { err ->
                            _isThinking.value = false
                            appendAssistantReply(
                                convId,
                                "Live weather lookup failed: ${err.localizedMessage ?: "Network unavailable"}. Please check your connection and try again.",
                                "search",
                                "WEATHER_ERROR",
                                emptyList(),
                                speak = profile.voiceEnabled
                            )
                        }
                    }

                    "live_search" -> {
                        val searchQuery = decision.target.ifBlank { text }
                        if (fromVoice && !JarvisVoiceService.isAppInForeground) {
                            JarvisVoiceService.updateOverlay(
                                context = context,
                                status = "SEARCHING WEB",
                                query = text,
                                reply = "Searching live internet...",
                                accentHex = "#00E5FF"
                            )
                        }
                        val searchRes = webTools.searchWeb(searchQuery)
                        searchRes.onSuccess { live ->
                            runStreamingChatTurn(convId, text, profile, live.summaryContext, live.sourceLinks, "search", "LIVE_WEB")
                        }.onFailure {
                            // Fall back to Gemini general knowledge while explicitly noting live search returned no snippets
                            runStreamingChatTurn(
                                convId,
                                text,
                                profile,
                                "Note: Live web search returned no snippets for '$searchQuery'. Answer from general knowledge and explicitly clarify that this is not live real-time data.",
                                emptyList(),
                                "text",
                                null
                            )
                        }
                    }

                    "deep_research" -> {
                        val topic = decision.target.ifBlank { text }
                        runDeepResearchTurn(convId, topic, text, profile, fromVoice)
                    }

                    "start_live" -> {
                        _isThinking.value = false
                        startLiveSession()
                    }

                    else -> {
                        runStreamingChatTurn(convId, text, profile, null, emptyList(), "text", null)
                    }
                }
            } catch (e: TimeoutCancellationException) {
                _isThinking.value = false
                _streamingReply.value = null
                _errorBanner.value = "JARVIS neural link timed out. Please try again."
                if (fromVoice && !JarvisVoiceService.isAppInForeground) {
                    JarvisVoiceService.updateOverlay(
                        context = context,
                        status = "ERROR",
                        query = text,
                        reply = "Neural link timed out. Please try again.",
                        accentHex = "#FF5252",
                        autoCollapseMs = 5500L
                    )
                }
            } catch (e: CancellationException) {
                _isThinking.value = false
                _streamingReply.value = null
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "JARVIS inference failed", e)
                _isThinking.value = false
                _streamingReply.value = null
                val msg = e.localizedMessage ?: "An unexpected error occurred."
                _errorBanner.value = msg
                if (fromVoice && !JarvisVoiceService.isAppInForeground) {
                    JarvisVoiceService.updateOverlay(
                        context = context,
                        status = "ERROR",
                        query = text,
                        reply = msg,
                        accentHex = "#FF5252",
                        autoCollapseMs = 5500L
                    )
                }
            }
        }
    }

    private suspend fun runDeepResearchTurn(
        convId: String,
        topic: String,
        originalPrompt: String,
        profile: UserProfile,
        fromVoice: Boolean
    ) {
        if (fromVoice && !JarvisVoiceService.isAppInForeground) {
            JarvisVoiceService.updateOverlay(
                context = context,
                status = "DEEP RESEARCH",
                query = originalPrompt,
                reply = "Researching multiple live sources...",
                accentHex = "#00E5FF"
            )
        }
        val researchRes = webTools.deepResearch(topic)
        val liveCtx = researchRes.getOrNull()?.summaryContext
            ?: "Deep Research web lookup could not fetch live sources; synthesize a comprehensive analytical report from general knowledge and explicitly clarify which sections are general knowledge."
        val sources = researchRes.getOrNull()?.sourceLinks.orEmpty()
        runStreamingChatTurn(
            convId = convId,
            prompt = "$originalPrompt\n\n[Format as a clear Gemini Deep Research brief with Executive Summary, Key Findings, Detailed Breakdown, and Takeaways]",
            profile = profile.copy(aiModelMode = AiModelMode.DEEP.id),
            liveContext = liveCtx,
            sources = sources,
            messageType = "search",
            actionTag = "DEEP_RESEARCH"
        )
    }

    private suspend fun runStreamingChatTurn(
        convId: String,
        prompt: String,
        profile: UserProfile,
        liveContext: String?,
        sources: List<String>,
        messageType: String,
        actionTag: String?,
        openInCanvasOnComplete: Boolean = false
    ) {
        val history = currentMessages()
        val memories = currentMemories()
        var finalReply = ""

        aiEngine.streamChatReply(
            userPrompt = prompt,
            history = history,
            memories = memories,
            userName = profile.displayName,
            languageMode = LanguageMode.fromString(profile.preferredLanguage),
            modelMode = AiModelMode.fromId(profile.aiModelMode),
            liveContext = liveContext
        ).collect { event ->
            when (event) {
                is StreamChunkEvent.Delta -> {
                    _isThinking.value = false
                    _streamingReply.value = event.accumulatedText
                    if (!JarvisVoiceService.isAppInForeground) {
                        JarvisVoiceService.updateOverlay(
                            context = context,
                            status = "RESPONDING",
                            query = prompt,
                            reply = event.accumulatedText,
                            accentHex = "#00E5FF"
                        )
                    }
                }
                is StreamChunkEvent.Completed -> {
                    finalReply = event.fullText
                }
            }
        }

        _isThinking.value = false
        _streamingReply.value = null
        if (finalReply.isNotBlank()) {
            appendAssistantReply(convId, finalReply, messageType, actionTag, sources, speak = profile.voiceEnabled && !openInCanvasOnComplete)
            if (openInCanvasOnComplete) {
                _canvasContent.value = finalReply
            }
        }
    }

    private suspend fun runVisionTurn(
        convId: String,
        prompt: String,
        bitmaps: List<Bitmap>,
        profile: UserProfile
    ) {
        _isThinking.value = true
        var finalReply = ""
        aiEngine.streamVisionAnalysis(
            bitmaps = bitmaps,
            userPrompt = prompt,
            userName = profile.displayName,
            languageMode = LanguageMode.fromString(profile.preferredLanguage),
            memories = currentMemories()
        ).collect { event ->
            when (event) {
                is StreamChunkEvent.Delta -> {
                    _isThinking.value = false
                    _streamingReply.value = event.accumulatedText
                }
                is StreamChunkEvent.Completed -> {
                    finalReply = event.fullText
                }
            }
        }
        _isThinking.value = false
        _streamingReply.value = null
        if (finalReply.isNotBlank()) {
            appendAssistantReply(convId, finalReply, "vision", "VISION_ANALYSIS", emptyList(), speak = profile.voiceEnabled)
        }
    }

    fun generateAiImage(
        prompt: String,
        style: ImageArtStyle,
        widescreen: Boolean = false,
        referenceBitmap: Bitmap? = null
    ) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isBlank()) return
        _errorBanner.value = null
        stopSpeaking()
        if (_selectedTab.value == JarvisTab.HOME || _selectedTab.value == JarvisTab.TOOLS) {
            _selectedTab.value = JarvisTab.CHAT
        }

        viewModelScope.launch {
            val profile = currentProfile()
            val convId = ensureActiveConversationId(profile.preferredLanguage) ?: return@launch
            _isGeneratingImage.value = true
            try {
                val bitmap = aiEngine.generateImage(cleanPrompt, style, widescreen, referenceBitmap)
                val replyText = "Generated ${style.label} artwork for: \"$cleanPrompt\""
                val msgId = repository.appendMessage(
                    userId = currentUserId,
                    conversationId = convId,
                    message = ChatMessage(
                        userId = currentUserId,
                        conversationId = convId,
                        role = "model",
                        content = replyText,
                        messageType = "image_gen",
                        actionTag = "NANO_BANANA_${style.name}"
                    ),
                    languageMode = profile.preferredLanguage
                ).getOrNull()

                if (msgId != null) {
                    val savedPath = ImageStorageHelper.saveBitmapToPrivateCache(context, msgId, bitmap)
                    if (savedPath != null) recordLocalImagePath(msgId, savedPath)
                }
                if (profile.voiceEnabled) {
                    ttsManager.speak("Image synthesis complete, ${profile.displayName}.")
                }
            } catch (e: TimeoutCancellationException) {
                _errorBanner.value = "Image generation timed out after 60 seconds. Please try again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Image generation failed", e)
                _errorBanner.value = e.localizedMessage ?: "Image generation failed."
            } finally {
                _isGeneratingImage.value = false
            }
        }
    }

    // --- VOICE CONTROLS ---

    fun toggleWakeWordService(enable: Boolean) {
        val profile = currentProfile()
        val lang = LanguageMode.fromString(profile.preferredLanguage)
        viewModelScope.launch {
            repository.updateUserProfile(currentUserId, wakeWordEnabled = enable)
        }
        if (enable) {
            JarvisVoiceService.startWakeWordMode(context, lang.localeTag)
            if (!canDrawOverlays()) {
                _overlayPermissionNeeded.value = true
                _statusBanner.value = "Hey JARVIS ON. Allow \"Display over other apps\" for the floating Orb."
            } else {
                _overlayPermissionNeeded.value = false
                _statusBanner.value = "Hey JARVIS & floating Orb active everywhere."
            }
        } else {
            _overlayPermissionNeeded.value = false
            JarvisVoiceService.stopService(context)
            _statusBanner.value = "Background wake-word listening paused."
        }
    }

    fun startSingleVoiceListen() {
        lastOverlayReply = null
        cancelActiveGeneration()
        stopSpeaking()
        val lang = LanguageMode.fromString(currentProfile().preferredLanguage)
        JarvisVoiceService.startActiveCommand(context, lang.localeTag)
    }

    // --- PROFILE & MEMORY ACTIONS ---

    fun updateProfileSettings(
        displayName: String? = null,
        preferredLanguage: String? = null,
        voiceEnabled: Boolean? = null,
        ttsPitch: Double? = null,
        ttsSpeed: Double? = null,
        aiModelMode: String? = null
    ) {
        viewModelScope.launch {
            repository.updateUserProfile(
                userId = currentUserId,
                displayName = displayName,
                preferredLanguage = preferredLanguage,
                voiceEnabled = voiceEnabled,
                ttsPitch = ttsPitch,
                ttsSpeed = ttsSpeed,
                aiModelMode = aiModelMode
            ).onFailure {
                _errorBanner.value = it.localizedMessage ?: "Failed to update settings."
            }
        }
    }

    fun addMemory(key: String, value: String, category: String) {
        viewModelScope.launch {
            repository.addMemory(currentUserId, key, value, category).onFailure {
                _errorBanner.value = it.localizedMessage ?: "Could not save memory."
            }
        }
    }

    fun deleteMemory(memoryId: String) {
        viewModelScope.launch {
            repository.deleteMemory(currentUserId, memoryId).onFailure {
                _errorBanner.value = it.localizedMessage ?: "Could not delete memory."
            }
        }
    }

    fun clearAllMemories() {
        viewModelScope.launch {
            repository.clearAllMemories(currentUserId).onSuccess {
                _statusBanner.value = "All personal memories erased."
            }.onFailure {
                _errorBanner.value = it.localizedMessage ?: "Could not erase memories."
            }
        }
    }

    // --- GAMES ARENA ---

    fun recordGameOutcome(gameType: String, difficulty: String, outcome: String, movesCount: Int, summary: String) {
        viewModelScope.launch {
            repository.saveGameRecord(
                currentUserId,
                GameRecord(
                    userId = currentUserId,
                    gameType = gameType,
                    difficulty = difficulty,
                    outcome = outcome,
                    movesCount = movesCount.toLong(),
                    summary = summary
                )
            )
        }
    }

    suspend fun askGameTacticalAdvice(gameDescription: String): Result<String> {
        return try {
            val profile = currentProfile()
            val buffer = StringBuilder()
            aiEngine.streamChatReply(
                userPrompt = "I'm playing a match right now. Give me a crisp, smart 2-sentence tactical suggestion for this position:\n$gameDescription",
                history = emptyList(),
                memories = emptyList(),
                userName = profile.displayName,
                languageMode = LanguageMode.fromString(profile.preferredLanguage),
                modelMode = AiModelMode.FAST
            ).collect { ev ->
                if (ev is StreamChunkEvent.Completed) buffer.append(ev.fullText)
            }
            Result.success(buffer.toString())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // --- HELPERS ---

    private suspend fun handleDeviceActionReply(
        convId: String,
        result: DeviceActionResult,
        profile: UserProfile,
        suppressOverlayOnSuccess: Boolean = false
    ) {
        _isThinking.value = false
        when (result) {
            is DeviceActionResult.Executed -> {
                appendAssistantReply(
                    convId,
                    result.message,
                    "action",
                    result.actionTag,
                    emptyList(),
                    speak = if (suppressOverlayOnSuccess) false else profile.voiceEnabled,
                    suppressOverlayUpdate = suppressOverlayOnSuccess
                )
            }
            is DeviceActionResult.NeedsPermission -> {
                if (result.actionTag == "CAMERA_PERMISSION_REQUIRED") {
                    _cameraPermissionNeeded.value = true
                } else {
                    _accessibilityPromptNeeded.value = true
                }
                appendAssistantReply(convId, result.message, "action", result.actionTag, emptyList(), speak = profile.voiceEnabled)
            }
            is DeviceActionResult.Unavailable -> {
                appendAssistantReply(convId, result.message, "action", result.actionTag, emptyList(), speak = profile.voiceEnabled)
            }
        }
    }

    private suspend fun appendAssistantReply(
        convId: String,
        content: String,
        messageType: String,
        actionTag: String?,
        sources: List<String>,
        speak: Boolean,
        suppressOverlayUpdate: Boolean = false
    ) {
        repository.appendMessage(
            userId = currentUserId,
            conversationId = convId,
            message = ChatMessage(
                userId = currentUserId,
                conversationId = convId,
                role = "model",
                content = content,
                messageType = messageType,
                actionTag = actionTag,
                sources = sources
            )
        )
        if (suppressOverlayUpdate) {
            lastOverlayReply = null
            JarvisVoiceService.collapseOverlayNow(context)
        } else {
            lastOverlayReply = content
            if (!JarvisVoiceService.isAppInForeground) {
                JarvisVoiceService.updateOverlay(
                    context = context,
                    status = if (speak) "SPEAKING" else "DONE",
                    query = lastVoiceQuery.takeIf { it.isNotBlank() },
                    reply = content,
                    accentHex = "#00E676",
                    autoCollapseMs = if (speak) 0L else 6000L
                )
            }
        }
        if (speak) {
            ttsManager.speak(content)
        }
    }

    private suspend fun ensureActiveConversationId(language: String): String? {
        val current = _activeConversationId.value
        if (!current.isNullOrBlank()) return current
        val created = repository.createConversation(currentUserId, "New Session", language)
        return created.getOrElse {
            _errorBanner.value = it.localizedMessage ?: "Could not start conversation."
            null
        }.also { id ->
            _activeConversationId.value = id
        }
    }

    private fun currentProfile(): UserProfile =
        (userProfileState.value as? UiState.Success)?.data
            ?: UserProfile(userId = currentUserId, displayName = defaultDisplayName)

    private fun currentMemories(): List<UserMemory> =
        (memoriesState.value as? UiState.Success)?.data.orEmpty()

    private fun currentMessages(): List<ChatMessage> =
        (activeMessagesState.value as? UiState.Success)?.data.orEmpty()

    private fun unwrapFirestoreError(error: Throwable): String? {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return null
        return (firestoreError ?: error).message ?: "Database synchronization error."
    }

    private fun recordLocalImagePath(messageId: String, path: String) {
        imagePrefs.edit().putString(messageId, path).apply()
        _localImagePaths.value = _localImagePaths.value + (messageId to path)
    }

    private fun loadSavedImagePaths(): Map<String, String> =
        imagePrefs.all.mapNotNull { (k, v) ->
            val str = v as? String ?: return@mapNotNull null
            k to str
        }.toMap()
}
