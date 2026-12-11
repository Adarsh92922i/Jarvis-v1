package com.example.ui.screens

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.UiState
import com.example.games.ChessBoardState
import com.example.games.ChessEngine
import com.example.games.ChessMove
import com.example.games.ConnectFourEngine
import com.example.games.CyberGridEngine
import com.example.games.PieceColor
import com.example.games.TicTacToeEngine
import com.example.ui.JarvisViewModel
import com.example.ui.components.GlassCard
import com.example.ui.components.TelemetryBadge
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.BorderCyan
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SuccessEmerald
import com.example.ui.theme.SurfaceNavy
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletAura
import com.example.ui.theme.WarningAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun GamesArenaScreen(
    viewModel: JarvisViewModel,
    modifier: Modifier = Modifier
) {
    val selectedGame by viewModel.selectedGameType.collectAsStateWithLifecycle()
    val gameRecordsState by viewModel.gameRecordsState.collectAsStateWithLifecycle()
    var difficulty by remember { mutableStateOf("tactical") }
    var tacticalHint by remember { mutableStateOf<String?>(null) }
    var isLoadingHint by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("AI TACTICAL ARENA", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                TelemetryBadge(label = "JARVIS OPPONENT ENGINE", dotColor = CyanGlow)
            }
            Icon(Icons.Filled.SportsEsports, contentDescription = null, tint = CyanGlow, modifier = Modifier.size(30.dp))
        }

        // Game Category Selector
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "chess" to "Chess",
                "connect4" to "Connect 4",
                "tictactoe" to "Tic-Tac-Toe",
                "cybergrid" to "Cyber Grid",
                "reversi" to "Reversi",
                "game2048" to "2048",
                "minesweeper" to "Minesweeper",
                "memory" to "Memory"
            ).forEach { (id, label) ->
                FilterChip(
                    selected = selectedGame == id,
                    onClick = {
                        viewModel.selectGame(id)
                        tacticalHint = null
                    },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CyanGlow.copy(alpha = 0.25f),
                        selectedLabelColor = CyanGlow
                    ),
                    modifier = Modifier.testTag("game_tab_$id")
                )
            }
        }

        // Difficulty Selector
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("easy" to "Easy", "tactical" to "Tactical", "grandmaster" to "Grandmaster").forEach { (id, label) ->
                FilterChip(
                    selected = difficulty == id,
                    onClick = { difficulty = id },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = VioletAura.copy(alpha = 0.35f),
                        selectedLabelColor = TextPrimary
                    )
                )
            }
        }

        var currentBoardSummary by remember { mutableStateOf("") }

        when (selectedGame) {
            "chess" -> ChessArenaBoard(
                difficulty = difficulty,
                onSummaryChanged = { currentBoardSummary = it },
                onMatchComplete = { outcome, moves, summary ->
                    viewModel.recordGameOutcome("chess", difficulty, outcome, moves, summary)
                    viewModel.ttsManager.speak(summary)
                }
            )
            "connect4" -> ConnectFourBoard(
                difficulty = difficulty,
                onSummaryChanged = { currentBoardSummary = it },
                onMatchComplete = { outcome, moves, summary ->
                    viewModel.recordGameOutcome("connect4", difficulty, outcome, moves, summary)
                    viewModel.ttsManager.speak(summary)
                }
            )
            "tictactoe" -> TicTacToeBoard(
                difficulty = difficulty,
                onSummaryChanged = { currentBoardSummary = it },
                onMatchComplete = { outcome, moves, summary ->
                    viewModel.recordGameOutcome("tictactoe", difficulty, outcome, moves, summary)
                    viewModel.ttsManager.speak(summary)
                }
            )
            "reversi" -> ReversiBoard(
                difficulty = difficulty,
                onSummaryChanged = { currentBoardSummary = it },
                onMatchComplete = { outcome, moves, summary ->
                    viewModel.recordGameOutcome("reversi", difficulty, outcome, moves, summary)
                    viewModel.ttsManager.speak(summary)
                }
            )
            "game2048" -> Game2048Board(
                difficulty = difficulty,
                onSummaryChanged = { currentBoardSummary = it },
                onMatchComplete = { outcome, moves, summary ->
                    viewModel.recordGameOutcome("2048", difficulty, outcome, moves, summary)
                    viewModel.ttsManager.speak(summary)
                }
            )
            "minesweeper" -> MinesweeperBoard(
                difficulty = difficulty,
                onSummaryChanged = { currentBoardSummary = it },
                onMatchComplete = { outcome, moves, summary ->
                    viewModel.recordGameOutcome("minesweeper", difficulty, outcome, moves, summary)
                    viewModel.ttsManager.speak(summary)
                }
            )
            "memory" -> MemoryMatrixBoard(
                difficulty = difficulty,
                onSummaryChanged = { currentBoardSummary = it },
                onMatchComplete = { outcome, moves, summary ->
                    viewModel.recordGameOutcome("memory", difficulty, outcome, moves, summary)
                    viewModel.ttsManager.speak(summary)
                }
            )
            else -> CyberGridBoard(
                difficulty = difficulty,
                onSummaryChanged = { currentBoardSummary = it },
                onMatchComplete = { outcome, moves, summary ->
                    viewModel.recordGameOutcome("cybergrid", difficulty, outcome, moves, summary)
                    viewModel.ttsManager.speak(summary)
                }
            )
        }

        // Gemini AI Tactical Suggestion Button
        OutlinedButton(
            onClick = {
                isLoadingHint = true
                scope.launch {
                    val res = viewModel.askGameTacticalAdvice(currentBoardSummary)
                    tacticalHint = res.getOrElse { "Tactical analysis error: ${it.localizedMessage}" }
                    isLoadingHint = false
                }
            },
            enabled = !isLoadingHint,
            border = BorderStroke(1.dp, CyanGlow),
            modifier = Modifier.fillMaxWidth().testTag("ask_jarvis_hint_button")
        ) {
            if (isLoadingHint) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = CyanGlow, strokeWidth = 2.dp)
            } else {
                Icon(Icons.Filled.Lightbulb, contentDescription = null, tint = CyanGlow, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Ask JARVIS for Tactical Analysis", color = CyanGlow)
            }
        }

        if (!tacticalHint.isNullOrBlank()) {
            GlassCard(modifier = Modifier.fillMaxWidth(), borderColor = VioletAura) {
                Text(
                    text = tacticalHint.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary
                )
            }
        }

        // External Games Integrity Notice & Vision Coaching
        GlassCard(modifier = Modifier.fillMaxWidth(), borderColor = BorderSubtle) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Filled.Shield, contentDescription = null, tint = ElectricBlue, modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text("External Games & Anti-Cheat Integrity", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "JARVIS plays directly inside 8 built-in game engines (Chess, Connect 4, Tic-Tac-Toe, Cyber Grid, Reversi, 2048, Minesweeper, and Memory Matrix). For third-party racing, arcade, or online multiplayer games without official bot APIs, JARVIS will not bypass anti-cheat—upload a screenshot in the Core tab for real-time Gemini Vision coaching.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        }

        // Recent Match History
        if (gameRecordsState is UiState.Success) {
            val records = (gameRecordsState as UiState.Success).data
            if (records.isNotEmpty()) {
                Text("RECENT MATCH TELEMETRY", style = MaterialTheme.typography.labelSmall, color = CyanGlow)
                records.take(5).forEach { rec ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SurfaceNavy.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${rec.gameType.uppercase()} (${rec.difficulty})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextPrimary
                                )
                                Text(rec.summary, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                            }
                            TelemetryBadge(
                                label = rec.outcome.uppercase(),
                                dotColor = when (rec.outcome) {
                                    "win" -> SuccessEmerald
                                    "loss" -> AlertCrimson
                                    else -> WarningAmber
                                }
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun ChessArenaBoard(
    difficulty: String,
    onSummaryChanged: (String) -> Unit,
    onMatchComplete: (String, Int, String) -> Unit
) {
    var state by remember { mutableStateOf(ChessEngine.createInitialState()) }
    var selectedSquare by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var legalTargets by remember { mutableStateOf<List<ChessMove>>(emptyList()) }
    var recorded by remember { mutableStateOf(false) }

    LaunchedEffect(state) {
        onSummaryChanged(
            "Game: Chess (${difficulty}). Turn: ${state.turn}. Moves so far: ${state.moveHistory.joinToString(", ").ifBlank { "Opening position" }}."
        )
        if (state.gameOver && !recorded) {
            recorded = true
            val outcome = when {
                state.isDraw -> "draw"
                state.winner == PieceColor.WHITE -> "win"
                else -> "loss"
            }
            onMatchComplete(outcome, state.moveHistory.size, state.statusText)
        } else if (!state.gameOver && state.turn == PieceColor.BLACK) {
            delay(280L)
            val aiMove = withContext(Dispatchers.Default) {
                ChessEngine.chooseAiMove(state, difficulty)
            }
            if (aiMove != null) {
                state = ChessEngine.applyMove(state, aiMove)
            }
        }
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(state.statusText, style = MaterialTheme.typography.titleMedium, color = CyanGlow)
                OutlinedButton(
                    onClick = {
                        state = ChessEngine.createInitialState()
                        selectedSquare = null
                        legalTargets = emptyList()
                        recorded = false
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Reset chess", modifier = Modifier.size(16.dp), tint = CyanGlow)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reset", style = MaterialTheme.typography.labelSmall, color = CyanGlow)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .border(1.5.dp, BorderCyan, RoundedCornerShape(8.dp))
                    .clip(RoundedCornerShape(8.dp))
            ) {
                for (r in 0 until 8) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        for (c in 0 until 8) {
                            val isDark = (r + c) % 2 == 1
                            val isSelected = selectedSquare == (r to c)
                            val targetMove = legalTargets.firstOrNull { it.toRow == r && it.toCol == c }
                            val isLastMove = state.lastMove?.let {
                                (it.fromRow == r && it.fromCol == c) || (it.toRow == r && it.toCol == c)
                            } == true

                            val bg = when {
                                isSelected -> CyanGlow.copy(alpha = 0.45f)
                                targetMove != null -> ElectricBlue.copy(alpha = 0.55f)
                                isLastMove -> VioletAura.copy(alpha = 0.35f)
                                isDark -> Color(0xFF101C3A)
                                else -> Color(0xFF1B2E58)
                            }
                            val piece = state.board[r][c]

                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .background(bg)
                                    .clickable(enabled = !state.gameOver && state.turn == PieceColor.WHITE) {
                                        if (targetMove != null) {
                                            state = ChessEngine.applyMove(state, targetMove)
                                            selectedSquare = null
                                            legalTargets = emptyList()
                                        } else if (piece?.color == PieceColor.WHITE) {
                                            selectedSquare = r to c
                                            legalTargets = ChessEngine.getLegalMovesForSquare(state, r, c)
                                        } else {
                                            selectedSquare = null
                                            legalTargets = emptyList()
                                        }
                                    }
                            ) {
                                if (piece != null) {
                                    Text(
                                        text = piece.symbol(),
                                        fontSize = 24.sp,
                                        color = if (piece.color == PieceColor.WHITE) Color(0xFFEAF7FF) else CyanGlow
                                    )
                                } else if (targetMove != null) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .background(CyanGlow, CircleShape)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectFourBoard(
    difficulty: String,
    onSummaryChanged: (String) -> Unit,
    onMatchComplete: (String, Int, String) -> Unit
) {
    var board by remember { mutableStateOf(List(ConnectFourEngine.ROWS * ConnectFourEngine.COLS) { 0 }) }
    var isPlayerTurn by remember { mutableStateOf(true) }
    var moves by remember { mutableIntStateOf(0) }
    var winner by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(board, isPlayerTurn) {
        onSummaryChanged("Game: Connect Four ($difficulty). Moves: $moves. Player=1, JARVIS=2. Board: $board")
        val w = ConnectFourEngine.checkWinner(board)
        if (w != null && winner == null) {
            winner = w
            val (outcome, summary) = when (w) {
                1 -> "win" to "You connected 4 in $moves moves!"
                2 -> "loss" to "JARVIS connected 4 in $moves moves."
                else -> "draw" to "Connect 4 ended in a draw."
            }
            onMatchComplete(outcome, moves, summary)
        } else if (w == null && !isPlayerTurn) {
            delay(250L)
            val col = withContext(Dispatchers.Default) { ConnectFourEngine.chooseMove(board, difficulty) }
            if (col >= 0) {
                val r = ConnectFourEngine.dropRow(board, col)
                if (r >= 0) {
                    board = board.toMutableList().apply { this[r * ConnectFourEngine.COLS + col] = 2 }
                    moves++
                }
            }
            isPlayerTurn = true
        }
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = when (winner) {
                        1 -> "Victory! You connected 4."
                        2 -> "JARVIS wins this round."
                        0 -> "Grid full — Draw."
                        else -> if (isPlayerTurn) "Tap a column to drop Cyan disc" else "JARVIS thinking..."
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = CyanGlow
                )
                OutlinedButton(onClick = {
                    board = List(ConnectFourEngine.ROWS * ConnectFourEngine.COLS) { 0 }
                    isPlayerTurn = true
                    moves = 0
                    winner = null
                }) { Text("Reset", color = CyanGlow) }
            }
            Spacer(modifier = Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .background(Color(0xFF0A1430), RoundedCornerShape(14.dp))
                    .border(1.dp, BorderCyan, RoundedCornerShape(14.dp))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (r in 0 until ConnectFourEngine.ROWS) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        for (c in 0 until ConnectFourEngine.COLS) {
                            val cell = board[r * ConnectFourEngine.COLS + c]
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(CircleShape)
                                    .background(
                                        when (cell) {
                                            1 -> CyanGlow
                                            2 -> VioletAura
                                            else -> ObsidianBlack
                                        }
                                    )
                                    .border(1.dp, BorderSubtle, CircleShape)
                                    .clickable(enabled = winner == null && isPlayerTurn) {
                                        val dropR = ConnectFourEngine.dropRow(board, c)
                                        if (dropR >= 0) {
                                            board = board.toMutableList().apply { this[dropR * ConnectFourEngine.COLS + c] = 1 }
                                            moves++
                                            isPlayerTurn = false
                                        }
                                    }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TicTacToeBoard(
    difficulty: String,
    onSummaryChanged: (String) -> Unit,
    onMatchComplete: (String, Int, String) -> Unit
) {
    var board by remember { mutableStateOf(List(9) { 0 }) }
    var isPlayerTurn by remember { mutableStateOf(true) }
    var moves by remember { mutableIntStateOf(0) }
    var winner by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(board, isPlayerTurn) {
        onSummaryChanged("Game: Tic-Tac-Toe ($difficulty). Board: $board")
        val w = TicTacToeEngine.checkWinner(board)
        if (w != null && winner == null) {
            winner = w
            val (outcome, summary) = when (w) {
                1 -> "win" to "You won Tic-Tac-Toe in $moves moves."
                2 -> "loss" to "JARVIS won Tic-Tac-Toe in $moves moves."
                else -> "draw" to "Tic-Tac-Toe ended in a draw."
            }
            onMatchComplete(outcome, moves, summary)
        } else if (w == null && !isPlayerTurn) {
            delay(220L)
            val move = TicTacToeEngine.chooseMove(board, difficulty)
            if (move in 0..8) {
                board = board.toMutableList().apply { this[move] = 2 }
                moves++
            }
            isPlayerTurn = true
        }
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = when (winner) {
                        1 -> "You win!"
                        2 -> "JARVIS wins!"
                        0 -> "Draw!"
                        else -> "Your turn (X)"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = CyanGlow
                )
                OutlinedButton(onClick = {
                    board = List(9) { 0 }
                    isPlayerTurn = true
                    moves = 0
                    winner = null
                }) { Text("Reset", color = CyanGlow) }
            }
            Spacer(modifier = Modifier.height(10.dp))

            Column(modifier = Modifier.widthIn(max = 260.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (r in 0 until 3) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        for (c in 0 until 3) {
                            val idx = r * 3 + c
                            val cell = board[idx]
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = SurfaceNavy,
                                border = BorderStroke(1.dp, BorderCyan),
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clickable(enabled = winner == null && isPlayerTurn && cell == 0) {
                                        board = board.toMutableList().apply { this[idx] = 1 }
                                        moves++
                                        isPlayerTurn = false
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = when (cell) {
                                            1 -> "X"
                                            2 -> "O"
                                            else -> ""
                                        },
                                        fontSize = 34.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (cell == 1) CyanGlow else VioletAura
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CyberGridBoard(
    difficulty: String,
    onSummaryChanged: (String) -> Unit,
    onMatchComplete: (String, Int, String) -> Unit
) {
    var board by remember { mutableStateOf(List(CyberGridEngine.SIZE * CyberGridEngine.SIZE) { 0 }) }
    var isPlayerTurn by remember { mutableStateOf(true) }
    var moves by remember { mutableIntStateOf(0) }
    var finished by remember { mutableStateOf(false) }

    val userScore = board.count { it == 1 }
    val aiScore = board.count { it == 2 }

    LaunchedEffect(board, isPlayerTurn) {
        onSummaryChanged("Game: Cyber Grid 5x5 Territory Duel ($difficulty). Player=$userScore, JARVIS=$aiScore.")
        if (board.none { it == 0 } && !finished) {
            finished = true
            val (outcome, summary) = when {
                userScore > aiScore -> "win" to "Captured Cyber Grid $userScore to $aiScore!"
                aiScore > userScore -> "loss" to "JARVIS controlled Cyber Grid $aiScore to $userScore."
                else -> "draw" to "Cyber Grid tied at $userScore-$aiScore."
            }
            onMatchComplete(outcome, moves, summary)
        } else if (board.any { it == 0 } && !isPlayerTurn) {
            delay(240L)
            val idx = CyberGridEngine.chooseMove(board, difficulty)
            if (idx >= 0) {
                board = CyberGridEngine.applyMove(board, idx, 2)
                moves++
            }
            isPlayerTurn = true
        }
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "You: $userScore  •  JARVIS: $aiScore",
                    style = MaterialTheme.typography.titleMedium,
                    color = CyanGlow
                )
                OutlinedButton(onClick = {
                    board = List(CyberGridEngine.SIZE * CyberGridEngine.SIZE) { 0 }
                    isPlayerTurn = true
                    moves = 0
                    finished = false
                }) { Text("Reset", color = CyanGlow) }
            }
            Text(
                text = "Tap any empty node to capture it & flip adjacent JARVIS nodes.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(10.dp))

            Column(modifier = Modifier.widthIn(max = 310.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (r in 0 until CyberGridEngine.SIZE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        for (c in 0 until CyberGridEngine.SIZE) {
                            val idx = r * CyberGridEngine.SIZE + c
                            val cell = board[idx]
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = when (cell) {
                                    1 -> CyanGlow.copy(alpha = 0.35f)
                                    2 -> VioletAura.copy(alpha = 0.42f)
                                    else -> SurfaceNavy
                                },
                                border = BorderStroke(1.dp, if (cell == 1) CyanGlow else if (cell == 2) VioletAura else BorderSubtle),
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clickable(enabled = !finished && isPlayerTurn && cell == 0) {
                                        board = CyberGridEngine.applyMove(board, idx, 1)
                                        moves++
                                        isPlayerTurn = false
                                    }
                            ) {}
                        }
                    }
                }
            }
        }
    }
}
