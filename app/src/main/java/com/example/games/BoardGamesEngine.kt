package com.example.games

import kotlin.random.Random

// --- TIC-TAC-TOE ENGINE ---
object TicTacToeEngine {
    // 0 = empty, 1 = Player (X), 2 = JARVIS (O)
    fun checkWinner(board: List<Int>): Int? {
        val lines = listOf(
            listOf(0, 1, 2), listOf(3, 4, 5), listOf(6, 7, 8),
            listOf(0, 3, 6), listOf(1, 4, 7), listOf(2, 5, 8),
            listOf(0, 4, 8), listOf(2, 4, 6)
        )
        for (line in lines) {
            val a = board[line[0]]
            if (a != 0 && a == board[line[1]] && a == board[line[2]]) return a
        }
        return if (board.none { it == 0 }) 0 else null // 0 = Draw
    }

    fun chooseMove(board: List<Int>, difficulty: String): Int {
        val empty = board.indices.filter { board[it] == 0 }
        if (empty.isEmpty()) return -1
        if (difficulty == "easy" && Random.nextFloat() < 0.6f) return empty.random()
        if (difficulty == "tactical" && Random.nextFloat() < 0.25f) return empty.random()

        var bestScore = Int.MIN_VALUE
        var bestIdx = empty.first()
        for (idx in empty) {
            val copy = board.toMutableList().apply { this[idx] = 2 }
            val score = minimax(copy, isAiTurn = false, depth = 0)
            if (score > bestScore) {
                bestScore = score
                bestIdx = idx
            }
        }
        return bestIdx
    }

    private fun minimax(board: MutableList<Int>, isAiTurn: Boolean, depth: Int): Int {
        val result = checkWinner(board)
        if (result == 2) return 10 - depth
        if (result == 1) return depth - 10
        if (result == 0) return 0

        val empty = board.indices.filter { board[it] == 0 }
        return if (isAiTurn) {
            var best = Int.MIN_VALUE
            for (idx in empty) {
                board[idx] = 2
                best = maxOf(best, minimax(board, false, depth + 1))
                board[idx] = 0
            }
            best
        } else {
            var best = Int.MAX_VALUE
            for (idx in empty) {
                board[idx] = 1
                best = minOf(best, minimax(board, true, depth + 1))
                board[idx] = 0
            }
            best
        }
    }
}

// --- CONNECT FOUR ENGINE (6 rows x 7 cols) ---
object ConnectFourEngine {
    const val ROWS = 6
    const val COLS = 7

    fun dropRow(board: List<Int>, col: Int): Int {
        for (r in ROWS - 1 downTo 0) {
            if (board[r * COLS + col] == 0) return r
        }
        return -1
    }

    fun checkWinner(board: List<Int>): Int? {
        for (r in 0 until ROWS) {
            for (c in 0 until COLS) {
                val p = board[r * COLS + c]
                if (p == 0) continue
                if (c + 3 < COLS && p == board[r * COLS + c + 1] && p == board[r * COLS + c + 2] && p == board[r * COLS + c + 3]) return p
                if (r + 3 < ROWS && p == board[(r + 1) * COLS + c] && p == board[(r + 2) * COLS + c] && p == board[(r + 3) * COLS + c]) return p
                if (r + 3 < ROWS && c + 3 < COLS && p == board[(r + 1) * COLS + c + 1] && p == board[(r + 2) * COLS + c + 2] && p == board[(r + 3) * COLS + c + 3]) return p
                if (r + 3 < ROWS && c - 3 >= 0 && p == board[(r + 1) * COLS + c - 1] && p == board[(r + 2) * COLS + c - 2] && p == board[(r + 3) * COLS + c - 3]) return p
            }
        }
        return if (board.none { it == 0 }) 0 else null
    }

    fun chooseMove(board: List<Int>, difficulty: String): Int {
        val validCols = (0 until COLS).filter { dropRow(board, it) >= 0 }
        if (validCols.isEmpty()) return -1
        if (difficulty == "easy" && Random.nextFloat() < 0.45f) return validCols.random()

        val maxDepth = when (difficulty) {
            "easy" -> 2
            "grandmaster" -> 5
            else -> 3
        }

        val orderedCols = validCols.sortedBy { kotlin.math.abs(it - 3) }
        var bestCol = orderedCols.first()
        var bestScore = Int.MIN_VALUE

        for (col in orderedCols) {
            val row = dropRow(board, col)
            val next = board.toMutableList().apply { this[row * COLS + col] = 2 }
            val score = alphaBeta(next, maxDepth - 1, Int.MIN_VALUE / 2, Int.MAX_VALUE / 2, false)
            if (score > bestScore) {
                bestScore = score
                bestCol = col
            }
        }
        return bestCol
    }

    private fun alphaBeta(board: List<Int>, depth: Int, alpha: Int, beta: Int, maximizingAi: Boolean): Int {
        val winner = checkWinner(board)
        if (winner == 2) return 10_000 + depth
        if (winner == 1) return -10_000 - depth
        if (winner == 0) return 0
        if (depth <= 0) return evaluateConnectFour(board)

        var a = alpha
        var b = beta
        val validCols = (0 until COLS).filter { dropRow(board, it) >= 0 }.sortedBy { kotlin.math.abs(it - 3) }

        if (maximizingAi) {
            var best = Int.MIN_VALUE
            for (col in validCols) {
                val r = dropRow(board, col)
                val next = board.toMutableList().apply { this[r * COLS + col] = 2 }
                best = maxOf(best, alphaBeta(next, depth - 1, a, b, false))
                a = maxOf(a, best)
                if (b <= a) break
            }
            return best
        } else {
            var best = Int.MAX_VALUE
            for (col in validCols) {
                val r = dropRow(board, col)
                val next = board.toMutableList().apply { this[r * COLS + col] = 1 }
                best = minOf(best, alphaBeta(next, depth - 1, a, b, true))
                b = minOf(b, best)
                if (b <= a) break
            }
            return best
        }
    }

    private fun evaluateConnectFour(board: List<Int>): Int {
        var score = 0
        for (r in 0 until ROWS) {
            if (board[r * COLS + 3] == 2) score += 12
            if (board[r * COLS + 3] == 1) score -= 12
        }
        return score
    }
}

// --- CYBER GRID STRATEGY DUEL (5x5 Territory Capture) ---
// Claiming a cell claims it for you and flips orthogonally adjacent opponent nodes!
object CyberGridEngine {
    const val SIZE = 5

    fun applyMove(board: List<Int>, idx: Int, player: Int): List<Int> {
        val next = board.toMutableList()
        if (next[idx] != 0) return board
        next[idx] = player
        val r = idx / SIZE
        val c = idx % SIZE
        val neighbors = listOf(r - 1 to c, r + 1 to c, r to c - 1, r to c + 1)
        for ((nr, nc) in neighbors) {
            if (nr in 0 until SIZE && nc in 0 until SIZE) {
                val nIdx = nr * SIZE + nc
                if (next[nIdx] == (if (player == 1) 2 else 1)) {
                    next[nIdx] = player
                }
            }
        }
        return next
    }

    fun chooseMove(board: List<Int>, difficulty: String): Int {
        val empty = board.indices.filter { board[it] == 0 }
        if (empty.isEmpty()) return -1
        if (difficulty == "easy" && Random.nextFloat() < 0.5f) return empty.random()

        var bestIdx = empty.first()
        var bestScore = Int.MIN_VALUE
        for (idx in empty) {
            val next = applyMove(board, idx, 2)
            val aiCount = next.count { it == 2 }
            val userCount = next.count { it == 1 }
            val centerBonus = if (idx == 12) 2 else 0
            val score = (aiCount - userCount) * 10 + centerBonus
            if (score > bestScore) {
                bestScore = score
                bestIdx = idx
            }
        }
        return bestIdx
    }
}
