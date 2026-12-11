package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.games.Game2048Engine
import com.example.games.MemoryMatrixEngine
import com.example.games.MinesweeperEngine
import com.example.games.ReversiEngine
import com.example.games.SlideDir
import com.example.ui.components.GlassCard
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
import kotlinx.coroutines.withContext
import kotlin.math.abs

@Composable
fun ReversiBoard(
    difficulty: String,
    onSummaryChanged: (String) -> Unit,
    onMatchComplete: (String, Int, String) -> Unit
) {
    var board by remember { mutableStateOf(ReversiEngine.initialBoard()) }
    var isPlayerTurn by remember { mutableStateOf(true) }
    var moves by remember { mutableIntStateOf(0) }
    var finished by remember { mutableStateOf(false) }
    var statusNote by remember { mutableStateOf("Tap any highlighted dot to flip discs") }

    val playerScore = board.count { it == 1 }
    val aiScore = board.count { it == 2 }
    val playerLegal = remember(board, isPlayerTurn) {
        if (isPlayerTurn) ReversiEngine.legalMoves(board, 1).toSet() else emptySet()
    }

    LaunchedEffect(board, isPlayerTurn) {
        onSummaryChanged("Game: Reversi/Othello ($difficulty). Cyan(You)=$playerScore, Violet(JARVIS)=$aiScore.")
        val pMoves = ReversiEngine.legalMoves(board, 1)
        val aiMoves = ReversiEngine.legalMoves(board, 2)

        if (pMoves.isEmpty() && aiMoves.isEmpty() && !finished) {
            finished = true
            val (outcome, summary) = when {
                playerScore > aiScore -> "win" to "You won Reversi $playerScore to $aiScore!"
                aiScore > playerScore -> "loss" to "JARVIS won Reversi $aiScore to $playerScore."
                else -> "draw" to "Reversi tied at $playerScore-$aiScore."
            }
            statusNote = summary
            onMatchComplete(outcome, moves, summary)
            return@LaunchedEffect
        }

        if (isPlayerTurn && pMoves.isEmpty() && aiMoves.isNotEmpty()) {
            statusNote = "No legal moves for you — passing turn to JARVIS."
            delay(500L)
            isPlayerTurn = false
            return@LaunchedEffect
        }

        if (!isPlayerTurn && !finished) {
            if (aiMoves.isEmpty()) {
                statusNote = "JARVIS has no legal moves — your turn!"
                isPlayerTurn = true
            } else {
                statusNote = "JARVIS calculating flips..."
                delay(280L)
                val pick = withContext(Dispatchers.Default) {
                    ReversiEngine.chooseAiMove(board, difficulty)
                }
                if (pick != null) {
                    board = ReversiEngine.applyMove(board, pick.first, pick.second, 2)
                    moves++
                }
                statusNote = "Your turn (Cyan)"
                isPlayerTurn = true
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
                Text(
                    text = "You: $playerScore  •  JARVIS: $aiScore",
                    style = MaterialTheme.typography.titleMedium,
                    color = CyanGlow
                )
                OutlinedButton(
                    onClick = {
                        board = ReversiEngine.initialBoard()
                        isPlayerTurn = true
                        moves = 0
                        finished = false
                        statusNote = "Tap any highlighted dot to flip discs"
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Reset Reversi", modifier = Modifier.size(16.dp), tint = CyanGlow)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reset", style = MaterialTheme.typography.labelSmall, color = CyanGlow)
                }
            }
            Text(text = statusNote, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            Spacer(modifier = Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .widthIn(max = 350.dp)
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(Color(0xFF0A1430), RoundedCornerShape(10.dp))
                    .border(1.5.dp, BorderCyan, RoundedCornerShape(10.dp))
                    .padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                for (r in 0 until ReversiEngine.SIZE) {
                    Row(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        for (c in 0 until ReversiEngine.SIZE) {
                            val cell = board[r * ReversiEngine.SIZE + c]
                            val isLegal = (r to c) in playerLegal
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .background(
                                        if (isLegal) CyanGlow.copy(alpha = 0.14f) else SurfaceNavy.copy(alpha = 0.85f),
                                        RoundedCornerShape(4.dp)
                                    )
                                    .clickable(enabled = !finished && isPlayerTurn && isLegal) {
                                        board = ReversiEngine.applyMove(board, r, c, 1)
                                        moves++
                                        isPlayerTurn = false
                                    }
                            ) {
                                when (cell) {
                                    1 -> Box(
                                        modifier = Modifier
                                            .fillMaxSize(0.76f)
                                            .clip(CircleShape)
                                            .background(CyanGlow)
                                    )
                                    2 -> Box(
                                        modifier = Modifier
                                            .fillMaxSize(0.76f)
                                            .clip(CircleShape)
                                            .background(VioletAura)
                                    )
                                    else -> if (isLegal) {
                                        Box(
                                            modifier = Modifier
                                                .size(9.dp)
                                                .clip(CircleShape)
                                                .background(CyanGlow.copy(alpha = 0.75f))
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
}

@Composable
fun Game2048Board(
    difficulty: String,
    onSummaryChanged: (String) -> Unit,
    onMatchComplete: (String, Int, String) -> Unit
) {
    var board by remember { mutableStateOf(Game2048Engine.initialBoard()) }
    var score by remember { mutableIntStateOf(0) }
    var bestScore by remember { mutableIntStateOf(0) }
    var moves by remember { mutableIntStateOf(0) }
    var wonReported by remember { mutableStateOf(false) }
    var gameOver by remember { mutableStateOf(false) }

    fun applyDirection(dir: SlideDir) {
        if (gameOver) return
        val res = Game2048Engine.slide(board, dir)
        if (!res.moved) return
        board = res.board
        score += res.scoreGained
        if (score > bestScore) bestScore = score
        moves++
        if (!wonReported && Game2048Engine.hasReached2048(board)) {
            wonReported = true
            onMatchComplete("win", moves, "Reached the 2048 Cyber Core tile with score $score!")
        } else if (!Game2048Engine.hasMoves(board)) {
            gameOver = true
            onMatchComplete("loss", moves, "2048 grid locked at score $score.")
        }
    }

    LaunchedEffect(board, score) {
        val maxTile = board.maxOrNull() ?: 2
        onSummaryChanged("Game: 2048 Cyber Merge ($difficulty). Score=$score, MaxTile=$maxTile, Grid=$board.")
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Score: $score  •  Best: $bestScore", style = MaterialTheme.typography.titleMedium, color = CyanGlow)
                    Text(
                        text = when {
                            gameOver -> "Grid Locked — Game Over"
                            wonReported -> "2048 Unlocked! Keep merging"
                            else -> "Swipe grid or tap arrows to merge"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (gameOver) AlertCrimson else TextSecondary
                    )
                }
                OutlinedButton(
                    onClick = {
                        board = Game2048Engine.initialBoard()
                        score = 0
                        moves = 0
                        wonReported = false
                        gameOver = false
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Reset 2048", modifier = Modifier.size(16.dp), tint = CyanGlow)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reset", style = MaterialTheme.typography.labelSmall, color = CyanGlow)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            var dragTotalX = 0f
            var dragTotalY = 0f

            Column(
                modifier = Modifier
                    .widthIn(max = 310.dp)
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(Color(0xFF0A1430), RoundedCornerShape(14.dp))
                    .border(1.5.dp, BorderCyan, RoundedCornerShape(14.dp))
                    .padding(8.dp)
                    .pointerInput(gameOver) {
                        detectDragGestures(
                            onDragStart = {
                                dragTotalX = 0f
                                dragTotalY = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragTotalX += dragAmount.x
                                dragTotalY += dragAmount.y
                            },
                            onDragEnd = {
                                val threshold = 32f
                                if (abs(dragTotalX) > abs(dragTotalY)) {
                                    if (dragTotalX > threshold) applyDirection(SlideDir.RIGHT)
                                    else if (dragTotalX < -threshold) applyDirection(SlideDir.LEFT)
                                } else {
                                    if (dragTotalY > threshold) applyDirection(SlideDir.DOWN)
                                    else if (dragTotalY < -threshold) applyDirection(SlideDir.UP)
                                }
                            }
                        )
                    },
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (r in 0 until Game2048Engine.SIZE) {
                    Row(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (c in 0 until Game2048Engine.SIZE) {
                            val value = board[r * Game2048Engine.SIZE + c]
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = tileBackgroundColor(value),
                                border = BorderStroke(
                                    1.dp,
                                    if (value >= 128) CyanGlow else BorderSubtle
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (value > 0) {
                                        Text(
                                            text = value.toString(),
                                            fontSize = when {
                                                value >= 1024 -> 18.sp
                                                value >= 128 -> 20.sp
                                                else -> 24.sp
                                            },
                                            fontWeight = FontWeight.Bold,
                                            color = if (value >= 8) ObsidianBlack else TextPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Accessible tactile D-pad controls
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DirectionButton(
                    icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    desc = "Slide Left",
                    tag = "game2048_left"
                ) { applyDirection(SlideDir.LEFT) }
                DirectionButton(
                    icon = Icons.Filled.KeyboardArrowUp,
                    desc = "Slide Up",
                    tag = "game2048_up"
                ) { applyDirection(SlideDir.UP) }
                DirectionButton(
                    icon = Icons.Filled.KeyboardArrowDown,
                    desc = "Slide Down",
                    tag = "game2048_down"
                ) { applyDirection(SlideDir.DOWN) }
                DirectionButton(
                    icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    desc = "Slide Right",
                    tag = "game2048_right"
                ) { applyDirection(SlideDir.RIGHT) }
            }
        }
    }
}

@Composable
private fun DirectionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SurfaceNavy,
        border = BorderStroke(1.dp, BorderCyan),
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = desc, tint = CyanGlow)
        }
    }
}

private fun tileBackgroundColor(value: Int): Color = when (value) {
    0 -> ObsidianBlack.copy(alpha = 0.7f)
    2 -> SurfaceNavy
    4 -> Color(0xFF1A2F5A)
    8 -> Color(0xFF4CD7F6)
    16 -> Color(0xFF00E5FF)
    32 -> Color(0xFF29B6F6)
    64 -> Color(0xFF7C4DFF)
    128 -> Color(0xFF00E676)
    256 -> Color(0xFFFFD54F)
    512 -> Color(0xFFFFAB00)
    1024 -> Color(0xFFFF6E40)
    else -> Color(0xFFFF4081)
}

@Composable
fun MinesweeperBoard(
    difficulty: String,
    onSummaryChanged: (String) -> Unit,
    onMatchComplete: (String, Int, String) -> Unit
) {
    var state by remember(difficulty) { mutableStateOf(MinesweeperEngine.createInitial(difficulty)) }
    var flagMode by remember { mutableStateOf(false) }
    var reported by remember(difficulty) { mutableStateOf(false) }

    val flaggedCount = state.cells.count { it.isFlagged }
    val minesRemaining = (state.mineCount - flaggedCount).coerceAtLeast(0)

    LaunchedEffect(state) {
        onSummaryChanged(
            "Game: Minesweeper ($difficulty). Mines=${state.mineCount}, Flagged=$flaggedCount, Moves=${state.moves}, Exploded=${state.exploded}, Won=${state.won}."
        )
        if (!reported && state.won) {
            reported = true
            onMatchComplete("win", state.moves, "Cleared all ${state.mineCount} mines in ${state.moves} taps!")
        } else if (!reported && state.exploded) {
            reported = true
            onMatchComplete("loss", state.moves, "Triggered a cyber mine on move ${state.moves}.")
        }
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = when {
                            state.won -> "Sector Cleared!"
                            state.exploded -> "Mine Detonated!"
                            else -> "Mines Left: $minesRemaining"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = when {
                            state.won -> SuccessEmerald
                            state.exploded -> AlertCrimson
                            else -> CyanGlow
                        }
                    )
                    Text("First tap is always safe", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = flagMode,
                        onClick = { flagMode = !flagMode },
                        label = { Text(if (flagMode) "Flag ON" else "Flag", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = { Icon(Icons.Filled.Flag, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = WarningAmber.copy(alpha = 0.25f),
                            selectedLabelColor = WarningAmber,
                            selectedLeadingIconColor = WarningAmber
                        )
                    )
                    OutlinedButton(
                        onClick = {
                            state = MinesweeperEngine.createInitial(difficulty)
                            reported = false
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("Reset", style = MaterialTheme.typography.labelSmall, color = CyanGlow)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .widthIn(max = 350.dp)
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(Color(0xFF0A1430), RoundedCornerShape(10.dp))
                    .border(1.5.dp, BorderCyan, RoundedCornerShape(10.dp))
                    .padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                for (r in 0 until state.size) {
                    Row(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        for (c in 0 until state.size) {
                            val cell = state.cells[r * state.size + c]
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = when {
                                    cell.isRevealed && cell.isMine -> AlertCrimson.copy(alpha = 0.45f)
                                    cell.isRevealed -> ObsidianBlack.copy(alpha = 0.85f)
                                    cell.isFlagged -> WarningAmber.copy(alpha = 0.24f)
                                    else -> SurfaceNavy
                                },
                                border = BorderStroke(1.dp, if (cell.isRevealed) BorderSubtle else BorderCyan.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .clickable(enabled = !state.exploded && !state.won) {
                                        state = if (flagMode) {
                                            MinesweeperEngine.toggleFlag(state, r, c)
                                        } else {
                                            MinesweeperEngine.reveal(state, r, c)
                                        }
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    when {
                                        cell.isRevealed && cell.isMine -> Text("✸", fontSize = 16.sp, color = AlertCrimson)
                                        cell.isRevealed && cell.adjacentMines > 0 -> Text(
                                            text = cell.adjacentMines.toString(),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp,
                                            color = when (cell.adjacentMines) {
                                                1 -> CyanGlow
                                                2 -> SuccessEmerald
                                                3 -> WarningAmber
                                                else -> AlertCrimson
                                            }
                                        )
                                        !cell.isRevealed && cell.isFlagged -> Icon(
                                            Icons.Filled.Flag,
                                            contentDescription = "Flagged mine",
                                            tint = WarningAmber,
                                            modifier = Modifier.size(16.dp)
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
}

@Composable
fun MemoryMatrixBoard(
    difficulty: String,
    onSummaryChanged: (String) -> Unit,
    onMatchComplete: (String, Int, String) -> Unit
) {
    var round by remember { mutableIntStateOf(1) }
    var bestRound by remember { mutableIntStateOf(0) }
    var sequence by remember(difficulty) {
        mutableStateOf(MemoryMatrixEngine.generateSequence(MemoryMatrixEngine.targetLengthForRound(1, difficulty)))
    }
    var playbackIndex by remember { mutableIntStateOf(-1) }
    var isPlayingBack by remember { mutableStateOf(true) }
    var userStep by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var lastTapped by remember { mutableIntStateOf(-1) }

    LaunchedEffect(sequence, isPlayingBack) {
        onSummaryChanged("Game: Memory Matrix ($difficulty). Round=$round, SequenceLength=${sequence.size}, BestRound=$bestRound.")
        if (isPlayingBack && !failed) {
            playbackIndex = -1
            delay(380L)
            val flashDuration = when (difficulty) {
                "easy" -> 600L
                "grandmaster" -> 320L
                else -> 440L
            }
            for (tileIdx in sequence) {
                playbackIndex = tileIdx
                delay(flashDuration)
                playbackIndex = -1
                delay(160L)
            }
            isPlayingBack = false
            userStep = 0
        }
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Round $round  •  Best: $bestRound",
                        style = MaterialTheme.typography.titleMedium,
                        color = CyanGlow
                    )
                    Text(
                        text = when {
                            failed -> "Sequence mismatch! Tap Restart."
                            isPlayingBack -> "Watch the neural sequence..."
                            else -> "Repeat pattern (${userStep}/${sequence.size})"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (failed) AlertCrimson else TextSecondary,
                        textAlign = TextAlign.Start
                    )
                }
                Button(
                    onClick = {
                        round = 1
                        failed = false
                        lastTapped = -1
                        sequence = MemoryMatrixEngine.generateSequence(
                            MemoryMatrixEngine.targetLengthForRound(1, difficulty)
                        )
                        isPlayingBack = true
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CyanGlow, contentColor = ObsidianBlack)
                ) {
                    Text(if (failed) "Restart" else "New", fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .widthIn(max = 290.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (r in 0 until 4) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (c in 0 until 4) {
                            val idx = r * 4 + c
                            val isLit = playbackIndex == idx
                            val isHit = lastTapped == idx && !failed
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = when {
                                    isLit -> CyanGlow
                                    failed && lastTapped == idx -> AlertCrimson.copy(alpha = 0.7f)
                                    isHit -> ElectricBlue.copy(alpha = 0.6f)
                                    else -> SurfaceNavy
                                },
                                border = BorderStroke(
                                    1.5.dp,
                                    if (isLit) TextPrimary else BorderCyan.copy(alpha = 0.6f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clickable(enabled = !isPlayingBack && !failed) {
                                        lastTapped = idx
                                        if (sequence.getOrNull(userStep) == idx) {
                                            userStep++
                                            if (userStep >= sequence.size) {
                                                if (round > bestRound) bestRound = round
                                                if (round % 3 == 0) {
                                                    onMatchComplete(
                                                        "win",
                                                        round,
                                                        "Cleared Memory Matrix Round $round!"
                                                    )
                                                }
                                                round++
                                                lastTapped = -1
                                                sequence = MemoryMatrixEngine.generateSequence(
                                                    MemoryMatrixEngine.targetLengthForRound(round, difficulty)
                                                )
                                                isPlayingBack = true
                                            }
                                        } else {
                                            failed = true
                                            onMatchComplete(
                                                if (round > 2) "win" else "loss",
                                                round,
                                                "Memory Matrix reached Round $round."
                                            )
                                        }
                                    }
                            ) {}
                        }
                    }
                }
            }
        }
    }
}
