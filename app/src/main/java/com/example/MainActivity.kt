package com.example

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.AuthScreen
import com.example.data.model.JarvisTab
import com.example.data.repository.JarvisFirestoreRepository
import com.example.security.configureAppCheck
import com.example.ui.JarvisViewModel
import com.example.ui.components.JarvisAtmosphericBackground
import com.example.ui.components.JarvisCanvasSheet
import com.example.ui.screens.AssistantScreen
import com.example.ui.screens.ConversationDrawerContent
import com.example.ui.screens.HistoryMemoryScreen
import com.example.ui.screens.JarvisHomeScreen
import com.example.ui.screens.JarvisLiveScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.ToolsHubScreen
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.JarvisTheme
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.voice.JarvisVoiceService
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

private data class FirebaseBootstrap(
    val auth: FirebaseAuth,
    val db: FirebaseFirestore
)

class MainActivity : ComponentActivity() {
    private val _pendingVoiceCommand = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Mandatory Step 1: Configure App Check with launch intent before any UI or Firebase calls
        configureAppCheck(this, intent)
        extractPendingVoiceCommand(intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        setContent {
            JarvisTheme {
                AppNavigation(
                    pendingVoiceCommand = _pendingVoiceCommand.asStateFlow(),
                    onConsumePendingVoiceCommand = { _pendingVoiceCommand.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractPendingVoiceCommand(intent)
    }

    override fun onResume() {
        super.onResume()
        JarvisVoiceService.setAppInForeground(this, true)
    }

    override fun onPause() {
        JarvisVoiceService.setAppInForeground(this, false)
        super.onPause()
    }

    private fun extractPendingVoiceCommand(intent: Intent?) {
        val cmd = intent?.getStringExtra(JarvisVoiceService.EXTRA_PENDING_VOICE_COMMAND)
        if (!cmd.isNullOrBlank()) {
            _pendingVoiceCommand.value = cmd
            intent.removeExtra(JarvisVoiceService.EXTRA_PENDING_VOICE_COMMAND)
        }
    }
}

@Composable
fun AppNavigation(
    pendingVoiceCommand: StateFlow<String?> = MutableStateFlow(null),
    onConsumePendingVoiceCommand: () -> Unit = {}
) {
    val appContext = LocalContext.current.applicationContext
    var bootstrap by remember { mutableStateOf<FirebaseBootstrap?>(null) }

    // Offload FirebaseAuth + named FirebaseFirestore initialization from frame 1 so SurfaceSyncGroup commits cleanly
    LaunchedEffect(Unit) {
        val dbId = appContext.getString(R.string.firestore_database_id)
        bootstrap = withContext(Dispatchers.IO) {
            FirebaseBootstrap(
                auth = Firebase.auth,
                db = FirebaseFirestore.getInstance(dbId)
            )
        }
    }

    val ready = bootstrap
    if (ready == null) {
        JarvisBootSplash()
    } else {
        AppAuthenticatedNavigation(
            auth = ready.auth,
            db = ready.db,
            pendingVoiceCommand = pendingVoiceCommand,
            onConsumePendingVoiceCommand = onConsumePendingVoiceCommand
        )
    }
}

@Composable
private fun JarvisBootSplash() {
    JarvisAtmosphericBackground {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(38.dp),
                    color = CyanGlow,
                    strokeWidth = 3.dp
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "J.A.R.V.I.S.",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary
                )
            }
        }
    }
}

@Composable
private fun AppAuthenticatedNavigation(
    auth: FirebaseAuth,
    db: FirebaseFirestore,
    pendingVoiceCommand: StateFlow<String?>,
    onConsumePendingVoiceCommand: () -> Unit
) {
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            val viewModel: JarvisViewModel = viewModel(
                key = user.uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val repository = JarvisFirestoreRepository(db, auth)
                        val displayName = user.displayName?.takeIf { it.isNotBlank() } ?: "Sir"
                        JarvisViewModel(
                            repository = repository,
                            currentUserId = user.uid,
                            defaultDisplayName = displayName,
                            appContext = app.applicationContext
                        )
                    }
                }
            )
            val pendingCmd by pendingVoiceCommand.collectAsStateWithLifecycle()
            LaunchedEffect(pendingCmd) {
                val cmd = pendingCmd
                if (!cmd.isNullOrBlank()) {
                    onConsumePendingVoiceCommand()
                    viewModel.sendMessage(cmd, fromVoice = true)
                }
            }
            JarvisMainShell(viewModel = viewModel)
        }
    }
}

@Composable
private fun JarvisMainShell(viewModel: JarvisViewModel) {
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val conversationsState by viewModel.conversationsState.collectAsStateWithLifecycle()
    val activeConversationId by viewModel.activeConversationId.collectAsStateWithLifecycle()
    val isLiveSessionActive by viewModel.isLiveSessionActive.collectAsStateWithLifecycle()
    val canvasContent by viewModel.canvasContent.collectAsStateWithLifecycle()
    val isRefiningCanvas by viewModel.isRefiningCanvas.collectAsStateWithLifecycle()

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    if (selectedTab != JarvisTab.HOME) {
        BackHandler {
            viewModel.selectTab(JarvisTab.HOME)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ConversationDrawerContent(
                selectedTab = selectedTab,
                conversationsState = conversationsState,
                activeConversationId = activeConversationId,
                onSelectTab = { tab ->
                    viewModel.selectTab(tab)
                    scope.launch { drawerState.close() }
                },
                onSelectConversation = { id ->
                    viewModel.selectConversation(id)
                    scope.launch { drawerState.close() }
                },
                onDeleteConversation = { id -> viewModel.deleteConversation(id) },
                onNewConversation = {
                    viewModel.startNewConversation()
                    scope.launch { drawerState.close() }
                }
            )
        }
    ) {
        JarvisAtmosphericBackground {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useNavigationRail = maxWidth >= 600.dp

                Scaffold(
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    bottomBar = {
                        if (!useNavigationRail) {
                            JarvisFuturisticBottomBar(
                                selectedTab = selectedTab,
                                onSelectTab = { viewModel.selectTab(it) }
                            )
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (useNavigationRail) {
                            NavigationRail(
                                containerColor = DeepNavy.copy(alpha = 0.94f),
                                contentColor = TextPrimary,
                                modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                            ) {
                                JarvisTab.entries.forEach { tab ->
                                    val selected = selectedTab == tab
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { viewModel.selectTab(tab) },
                                        icon = {
                                            Icon(
                                                imageVector = tabIcon(tab, selected),
                                                contentDescription = tab.title
                                            )
                                        },
                                        label = { Text(tab.title, style = MaterialTheme.typography.labelSmall) },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = CyanGlow,
                                            selectedTextColor = CyanGlow,
                                            indicatorColor = ElectricBlue.copy(alpha = 0.25f),
                                            unselectedIconColor = TextSecondary,
                                            unselectedTextColor = TextSecondary
                                        )
                                    )
                                }
                            }
                        }

                        when (selectedTab) {
                            JarvisTab.HOME -> JarvisHomeScreen(
                                viewModel = viewModel,
                                onOpenHistoryDrawer = { scope.launch { drawerState.open() } },
                                modifier = Modifier.weight(1f)
                            )
                            JarvisTab.CHAT -> AssistantScreen(
                                viewModel = viewModel,
                                onOpenHistoryDrawer = { scope.launch { drawerState.open() } },
                                modifier = Modifier.weight(1f)
                            )
                            JarvisTab.TOOLS -> ToolsHubScreen(
                                viewModel = viewModel,
                                modifier = Modifier.weight(1f)
                            )
                            JarvisTab.HISTORY -> HistoryMemoryScreen(
                                viewModel = viewModel,
                                modifier = Modifier.weight(1f)
                            )
                            JarvisTab.SETTINGS -> SettingsScreen(
                                viewModel = viewModel,
                                onSignedOut = {},
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }

    if (isLiveSessionActive) {
        JarvisLiveScreen(
            viewModel = viewModel,
            onClose = { viewModel.endLiveSession() }
        )
    }

    val activeCanvas = canvasContent
    if (activeCanvas != null) {
        JarvisCanvasSheet(
            content = activeCanvas,
            isRefining = isRefiningCanvas,
            onContentChange = { viewModel.updateCanvasDraft(it) },
            onRefine = { instruction -> viewModel.refineCanvas(instruction) },
            onDismiss = { viewModel.closeCanvas() }
        )
    }
}

@Composable
private fun JarvisFuturisticBottomBar(
    selectedTab: JarvisTab,
    onSelectTab: (JarvisTab) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        color = Color(0xEB040813),
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.horizontalGradient(
                listOf(
                    ElectricBlue.copy(alpha = 0.35f),
                    CyanGlow.copy(alpha = 0.72f),
                    ElectricBlue.copy(alpha = 0.35f)
                )
            )
        ),
        tonalElevation = 10.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            JarvisTab.entries.forEach { tab ->
                val selected = selectedTab == tab
                val tint = if (selected) CyanGlow else TextSecondary
                val interaction = remember { MutableInteractionSource() }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = { onSelectTab(tab) }
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("nav_tab_${tab.name.lowercase()}")
                ) {
                    Icon(
                        imageVector = tabIcon(tab, selected),
                        contentDescription = tab.title,
                        tint = tint,
                        modifier = Modifier.size(23.dp)
                    )
                    Text(
                        text = tab.title,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = tint
                    )
                    Box(
                        modifier = Modifier
                            .width(26.dp)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (selected) CyanGlow else Color.Transparent)
                    )
                }
            }
        }
    }
}

private fun tabIcon(tab: JarvisTab, selected: Boolean) = when (tab) {
    JarvisTab.HOME -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
    JarvisTab.CHAT -> if (selected) Icons.Filled.ChatBubble else Icons.Outlined.ChatBubbleOutline
    JarvisTab.TOOLS -> if (selected) Icons.Filled.AutoAwesome else Icons.Outlined.AutoAwesome
    JarvisTab.HISTORY -> if (selected) Icons.Filled.History else Icons.Outlined.History
    JarvisTab.SETTINGS -> if (selected) Icons.Filled.Settings else Icons.Outlined.Settings
}
