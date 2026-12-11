package com.example.games

import kotlin.random.Random

/**
 * Reversi / Othello 8x8 engine.
 * Board values: 0 = empty, 1 = player (Cyan), 2 = JARVIS (Violet).
 */
object ReversiEngine {
    const val SIZE = 8
    private val DIRS = listOf(
        -1 to -1, -1 to 0, -1 to 1,
        0 to -1, 0 to 1,
        1 to -1, 1 to 0, 1 to 1
    )

    private val WEIGHTS = intArrayOf(
        100, -25, 10, 5, 5, 10, -25, 100,
        -25, -45, -2, -2, -2, -2, -45, -25,
        10, -2, 4, 2, 2, 4, -2, 10,
        5, -2, 2, 1, 1, 2, -2, 5,
        5, -2, 2, 1, 1, 2, -2, 5,
        10, -2, 4, 2, 2, 4, -2, 10,
        -25, -45, -2, -2, -2, -2, -45, -25,
        100, -25, 10, 5, 5, 10, -25, 100
    )

    fun initialBoard(): List<Int> {
        val b = MutableList(SIZE * SIZE) { 0 }
        b[3 * SIZE + 3] = 2
        b[3 * SIZE + 4] = 1
        b[4 * SIZE + 3] = 1
        b[4 * SIZE + 4] = 2
        return b
    }

    fun getFlipsForMove(board: List<Int>, row: Int, col: Int, player: Int): List<Int> {
        if (row !in 0 until SIZE || col !in 0 until SIZE) return emptyList()
        if (board[row * SIZE + col] != 0) return emptyList()
        val opponent = if (player == 1) 2 else 1
        val flips = mutableListOf<Int>()

        for ((dr, dc) in DIRS) {
            val line = mutableListOf<Int>()
            var r = row + dr
            var c = col + dc
            while (r in 0 until SIZE && c in 0 until SIZE && board[r * SIZE + c] == opponent) {
                line.add(r * SIZE + c)
                r += dr
                c += dc
            }
            if (line.isNotEmpty() && r in 0 until SIZE && c in 0 until SIZE && board[r * SIZE + c] == player) {
                flips.addAll(line)
            }
        }
        return flips
    }

    fun legalMoves(board: List<Int>, player: Int): List<Pair<Int, Int>> {
        val result = mutableListOf<Pair<Int, Int>>()
        for (r in 0 until SIZE) {
            for (c in 0 until SIZE) {
                if (getFlipsForMove(board, r, c, player).isNotEmpty()) {
                    result.add(r to c)
                }
            }
        }
        return result
    }

    fun applyMove(board: List<Int>, row: Int, col: Int, player: Int): List<Int> {
        val flips = getFlipsForMove(board, row, col, player)
        if (flips.isEmpty()) return board
        val next = board.toMutableList()
        next[row * SIZE + col] = player
        for (idx in flips) {
            next[idx] = player
        }
        return next
    }

    fun chooseAiMove(board: List<Int>, difficulty: String): Pair<Int, Int>? {
        val moves = legalMoves(board, 2)
        if (moves.isEmpty()) return null
        if (difficulty == "easy") {
            return moves.random()
        }
        var bestMove = moves.first()
        var bestScore = Int.MIN_VALUE
        for ((r, c) in moves) {
            val next = applyMove(board, r, c, 2)
            val flipBonus = getFlipsForMove(board, r, c, 2).size * 3
            val posScore = WEIGHTS[r * SIZE + c] + flipBonus
            val score = if (difficulty == "grandmaster") {
                val oppMoves = legalMoves(next, 1)
                val oppBest = oppMoves.maxOfOrNull { (or, oc) -> WEIGHTS[or * SIZE + oc] } ?: 0
                posScore - (oppBest / 2) - oppMoves.size * 4
            } else {
                posScore
            }
            if (score > bestScore) {
                bestScore = score
                bestMove = r to c
            }
        }
        return bestMove
    }
}

/**
 * 2048 Cyber Merge engine on a 4x4 grid.
 */
enum class SlideDir { UP, DOWN, LEFT, RIGHT }

data class Game2048MoveResult(
    val board: List<Int>,
    val scoreGained: Int,
    val moved: Boolean
)

object Game2048Engine {
    const val SIZE = 4

    fun initialBoard(random: Random = Random.Default): List<Int> {
        var b = List(SIZE * SIZE) { 0 }
        b = spawnTile(b, random)
        b = spawnTile(b, random)
        return b
    }

    fun slide(board: List<Int>, dir: SlideDir, random: Random = Random.Default): Game2048MoveResult {
        val next = board.toMutableList()
        var totalGain = 0
        var anyMoved = false

        for (i in 0 until SIZE) {
            val indices = when (dir) {
                SlideDir.LEFT -> (0 until SIZE).map { c -> i * SIZE + c }
                SlideDir.RIGHT -> (SIZE - 1 downTo 0).map { c -> i * SIZE + c }
                SlideDir.UP -> (0 until SIZE).map { r -> r * SIZE + i }
                SlideDir.DOWN -> (SIZE - 1 downTo 0).map { r -> r * SIZE + i }
            }
            val originalLine = indices.map { next[it] }
            val (mergedLine, gain) = mergeLine(originalLine)
            totalGain += gain
            if (mergedLine != originalLine) {
                anyMoved = true
                indices.forEachIndexed { pos, idx -> next[idx] = mergedLine[pos] }
            }
        }

        if (!anyMoved) {
            return Game2048MoveResult(board, 0, false)
        }
        val withSpawn = spawnTile(next, random)
        return Game2048MoveResult(withSpawn, totalGain, true)
    }

    private fun mergeLine(line: List<Int>): Pair<List<Int>, Int> {
        val nonZero = line.filter { it != 0 }
        val merged = mutableListOf<Int>()
        var scoreGain = 0
        var idx = 0
        while (idx < nonZero.size) {
            if (idx + 1 < nonZero.size && nonZero[idx] == nonZero[idx + 1]) {
                val combined = nonZero[idx] * 2
                merged.add(combined)
                scoreGain += combined
                idx += 2
            } else {
                merged.add(nonZero[idx])
                idx += 1
            }
        }
        while (merged.size < SIZE) merged.add(0)
        return merged to scoreGain
    }

    private fun spawnTile(board: List<Int>, random: Random): List<Int> {
        val empty = board.indices.filter { board[it] == 0 }
        if (empty.isEmpty()) return board
        val pick = empty[random.nextInt(empty.size)]
        val value = if (random.nextFloat() < 0.9f) 2 else 4
        return board.toMutableList().apply { this[pick] = value }
    }

    fun hasMoves(board: List<Int>): Boolean {
        if (board.any { it == 0 }) return true
        for (r in 0 until SIZE) {
            for (c in 0 until SIZE) {
                val v = board[r * SIZE + c]
                if (c + 1 < SIZE && board[r * SIZE + c + 1] == v) return true
                if (r + 1 < SIZE && board[(r + 1) * SIZE + c] == v) return true
            }
        }
        return false
    }

    fun hasReached2048(board: List<Int>): Boolean = board.any { it >= 2048 }
}

/**
 * Minesweeper Core 8x8 engine with safe first-tap generation and flood-fill reveal.
 */
data class MineCell(
    val isMine: Boolean = false,
    val isRevealed: Boolean = false,
    val isFlagged: Boolean = false,
    val adjacentMines: Int = 0
)

data class MinesweeperState(
    val size: Int = 8,
    val mineCount: Int = 10,
    val cells: List<MineCell> = List(64) { MineCell() },
    val initialized: Boolean = false,
    val exploded: Boolean = false,
    val won: Boolean = false,
    val moves: Int = 0
)

object MinesweeperEngine {
    fun createInitial(difficulty: String): MinesweeperState {
        val mines = when (difficulty) {
            "easy" -> 7
            "grandmaster" -> 14
            else -> 10
        }
        return MinesweeperState(
            size = 8,
            mineCount = mines,
            cells = List(64) { MineCell() }
        )
    }

    fun reveal(state: MinesweeperState, row: Int, col: Int, random: Random = Random.Default): MinesweeperState {
        if (state.exploded || state.won) return state
        if (row !in 0 until state.size || col !in 0 until state.size) return state
        val idx = row * state.size + col
        val target = state.cells[idx]
        if (target.isRevealed || target.isFlagged) return state

        val working = if (!state.initialized) {
            populateMines(state, safeRow = row, safeCol = col, random = random)
        } else {
            state
        }

        val grid = working.cells.toMutableList()
        if (grid[idx].isMine) {
            for (i in grid.indices) {
                if (grid[i].isMine) grid[i] = grid[i].copy(isRevealed = true)
            }
            return working.copy(cells = grid, exploded = true, moves = working.moves + 1)
        }

        // BFS flood fill for 0-adjacent cells
        val queue = ArrayDeque<Pair<Int, Int>>()
        queue.add(row to col)
        while (queue.isNotEmpty()) {
            val (r, c) = queue.removeFirst()
            val curIdx = r * working.size + c
            val cell = grid[curIdx]
            if (cell.isRevealed || cell.isFlagged || cell.isMine) continue
            grid[curIdx] = cell.copy(isRevealed = true)
            if (cell.adjacentMines == 0) {
                for (dr in -1..1) {
                    for (dc in -1..1) {
                        val nr = r + dr
                        val nc = c + dc
                        if (nr in 0 until working.size && nc in 0 until working.size) {
                            val nCell = grid[nr * working.size + nc]
                            if (!nCell.isRevealed && !nCell.isMine) {
                                queue.add(nr to nc)
                            }
                        }
                    }
                }
            }
        }

        val won = grid.none { !it.isMine && !it.isRevealed }
        return working.copy(cells = grid, won = won, moves = working.moves + 1)
    }

    fun toggleFlag(state: MinesweeperState, row: Int, col: Int): MinesweeperState {
        if (state.exploded || state.won) return state
        val idx = row * state.size + col
        val cell = state.cells.getOrNull(idx) ?: return state
        if (cell.isRevealed) return state
        val next = state.cells.toMutableList()
        next[idx] = cell.copy(isFlagged = !cell.isFlagged)
        return state.copy(cells = next)
    }

    private fun populateMines(
        state: MinesweeperState,
        safeRow: Int,
        safeCol: Int,
        random: Random
    ): MinesweeperState {
        val total = state.size * state.size
        val forbidden = mutableSetOf<Int>()
        for (dr in -1..1) {
            for (dc in -1..1) {
                val nr = safeRow + dr
                val nc = safeCol + dc
                if (nr in 0 until state.size && nc in 0 until state.size) {
                    forbidden.add(nr * state.size + nc)
                }
            }
        }
        val candidates = (0 until total).filterNot { it in forbidden }.shuffled(random)
        val mineSet = candidates.take(state.mineCount).toSet()
        val cells = MutableList(total) { idx ->
            MineCell(isMine = idx in mineSet)
        }
        for (r in 0 until state.size) {
            for (c in 0 until state.size) {
                val idx = r * state.size + c
                if (!cells[idx].isMine) {
                    var count = 0
                    for (dr in -1..1) {
                        for (dc in -1..1) {
                            val nr = r + dr
                            val nc = c + dc
                            if (nr in 0 until state.size && nc in 0 until state.size) {
                                if (cells[nr * state.size + nc].isMine) count++
                            }
                        }
                    }
                    cells[idx] = cells[idx].copy(adjacentMines = count)
                }
            }
        }
        return state.copy(cells = cells, initialized = true)
    }
}

/**
 * Memory Matrix 4x4 neural pattern recall engine.
 */
object MemoryMatrixEngine {
    const val CELL_COUNT = 16

    fun targetLengthForRound(round: Int, difficulty: String): Int {
        val base = when (difficulty) {
            "easy" -> 2
            "grandmaster" -> 4
            else -> 3
        }
        return (base + round).coerceAtMost(12)
    }

    fun generateSequence(length: Int, random: Random = Random.Default): List<Int> {
        val seq = mutableListOf<Int>()
        repeat(length) {
            var pick = random.nextInt(CELL_COUNT)
            if (seq.isNotEmpty() && pick == seq.last()) {
                pick = (pick + 1 + random.nextInt(CELL_COUNT - 1)) % CELL_COUNT
            }
            seq.add(pick)
        }
        return seq
    }
}
