package com.example.games

import kotlin.math.abs
import kotlin.random.Random

enum class PieceColor { WHITE, BLACK; fun opposite() = if (this == WHITE) BLACK else WHITE }

enum class PieceType(val symbolWhite: String, val symbolBlack: String, val value: Int) {
    PAWN("♙", "♟", 100),
    KNIGHT("♘", "♞", 320),
    BISHOP("♗", "♝", 330),
    ROOK("♖", "♜", 500),
    QUEEN("♕", "♛", 900),
    KING("♔", "♚", 20000)
}

data class ChessPiece(val type: PieceType, val color: PieceColor, val hasMoved: Boolean = false) {
    fun symbol(): String = if (color == PieceColor.WHITE) type.symbolWhite else type.symbolBlack
}

data class ChessMove(
    val fromRow: Int,
    val fromCol: Int,
    val toRow: Int,
    val toCol: Int,
    val isCapture: Boolean = false,
    val isCastle: Boolean = false
) {
    fun toAlgebraic(): String {
        val files = "abcdefgh"
        val r1 = 8 - fromRow
        val r2 = 8 - toRow
        return "${files[fromCol]}$r1${if (isCapture) "x" else "-"}${files[toCol]}$r2"
    }
}

data class ChessBoardState(
    val board: List<List<ChessPiece?>>,
    val turn: PieceColor = PieceColor.WHITE,
    val statusText: String = "Your move (White)",
    val gameOver: Boolean = false,
    val winner: PieceColor? = null,
    val isDraw: Boolean = false,
    val lastMove: ChessMove? = null,
    val moveHistory: List<String> = emptyList()
)

object ChessEngine {

    fun createInitialState(): ChessBoardState {
        val grid = MutableList(8) { MutableList<ChessPiece?>(8) { null } }
        val backRow = listOf(
            PieceType.ROOK, PieceType.KNIGHT, PieceType.BISHOP, PieceType.QUEEN,
            PieceType.KING, PieceType.BISHOP, PieceType.KNIGHT, PieceType.ROOK
        )
        for (c in 0 until 8) {
            grid[0][c] = ChessPiece(backRow[c], PieceColor.BLACK)
            grid[1][c] = ChessPiece(PieceType.PAWN, PieceColor.BLACK)
            grid[6][c] = ChessPiece(PieceType.PAWN, PieceColor.WHITE)
            grid[7][c] = ChessPiece(backRow[c], PieceColor.WHITE)
        }
        return ChessBoardState(board = grid.map { it.toList() })
    }

    fun getLegalMovesForSquare(state: ChessBoardState, row: Int, col: Int): List<ChessMove> {
        val piece = state.board[row][col] ?: return emptyList()
        if (piece.color != state.turn || state.gameOver) return emptyList()
        return generateLegalMoves(state.board, state.turn).filter { it.fromRow == row && it.fromCol == col }
    }

    fun applyMove(state: ChessBoardState, move: ChessMove): ChessBoardState {
        val nextBoard = applyMoveToBoard(state.board, move)
        val nextTurn = state.turn.opposite()
        val legalNext = generateLegalMoves(nextBoard, nextTurn)
        val inCheck = isKingInCheck(nextBoard, nextTurn)

        val moveNotation = move.toAlgebraic() + when {
            legalNext.isEmpty() && inCheck -> "#"
            inCheck -> "+"
            else -> ""
        }
        val history = state.moveHistory + moveNotation

        return when {
            legalNext.isEmpty() && inCheck -> ChessBoardState(
                board = nextBoard,
                turn = nextTurn,
                statusText = if (state.turn == PieceColor.WHITE) "Checkmate! You defeated JARVIS." else "Checkmate! JARVIS wins.",
                gameOver = true,
                winner = state.turn,
                lastMove = move,
                moveHistory = history
            )
            legalNext.isEmpty() -> ChessBoardState(
                board = nextBoard,
                turn = nextTurn,
                statusText = "Stalemate! Draw.",
                gameOver = true,
                isDraw = true,
                lastMove = move,
                moveHistory = history
            )
            else -> ChessBoardState(
                board = nextBoard,
                turn = nextTurn,
                statusText = buildString {
                    append(if (nextTurn == PieceColor.WHITE) "Your move (White)" else "JARVIS calculating...")
                    if (inCheck) append(" • CHECK!")
                },
                lastMove = move,
                moveHistory = history
            )
        }
    }

    fun chooseAiMove(state: ChessBoardState, difficulty: String): ChessMove? {
        val legalMoves = generateLegalMoves(state.board, state.turn)
        if (legalMoves.isEmpty()) return null

        val depth = when (difficulty.lowercase()) {
            "easy" -> 1
            "grandmaster" -> 3
            else -> 2
        }

        if (difficulty.lowercase() == "easy" && Random.nextFloat() < 0.35f) {
            return legalMoves.random()
        }

        val maximizing = state.turn == PieceColor.WHITE
        var bestMove = legalMoves.first()
        var bestScore = if (maximizing) Int.MIN_VALUE else Int.MAX_VALUE

        val ordered = legalMoves.sortedByDescending { if (it.isCapture) 1 else 0 }
        for (move in ordered) {
            val nextBoard = applyMoveToBoard(state.board, move)
            val score = alphaBeta(
                board = nextBoard,
                depth = depth - 1,
                alpha = Int.MIN_VALUE / 2,
                beta = Int.MAX_VALUE / 2,
                maximizingWhite = !maximizing
            )
            if (maximizing) {
                if (score > bestScore) {
                    bestScore = score
                    bestMove = move
                }
            } else {
                if (score < bestScore) {
                    bestScore = score
                    bestMove = move
                }
            }
        }
        return bestMove
    }

    private fun alphaBeta(
        board: List<List<ChessPiece?>>,
        depth: Int,
        alpha: Int,
        beta: Int,
        maximizingWhite: Boolean
    ): Int {
        val turn = if (maximizingWhite) PieceColor.WHITE else PieceColor.BLACK
        val legal = generateLegalMoves(board, turn)
        if (legal.isEmpty()) {
            return if (isKingInCheck(board, turn)) {
                if (maximizingWhite) -100_000 - depth else 100_000 + depth
            } else 0
        }
        if (depth <= 0) return evaluateBoard(board)

        var a = alpha
        var b = beta
        val ordered = legal.sortedByDescending { if (it.isCapture) 1 else 0 }

        if (maximizingWhite) {
            var maxEval = Int.MIN_VALUE
            for (move in ordered) {
                val score = alphaBeta(applyMoveToBoard(board, move), depth - 1, a, b, false)
                if (score > maxEval) maxEval = score
                if (score > a) a = score
                if (b <= a) break
            }
            return maxEval
        } else {
            var minEval = Int.MAX_VALUE
            for (move in ordered) {
                val score = alphaBeta(applyMoveToBoard(board, move), depth - 1, a, b, true)
                if (score < minEval) minEval = score
                if (score < b) b = score
                if (b <= a) break
            }
            return minEval
        }
    }

    private fun evaluateBoard(board: List<List<ChessPiece?>>): Int {
        var score = 0
        for (r in 0 until 8) {
            for (c in 0 until 8) {
                val p = board[r][c] ?: continue
                val centerBonus = (3.5 - abs(c - 3.5)).toInt() * 6 + (3.5 - abs(r - 3.5)).toInt() * 4
                val pieceScore = p.type.value + if (p.type != PieceType.KING) centerBonus else 0
                score += if (p.color == PieceColor.WHITE) pieceScore else -pieceScore
            }
        }
        return score
    }

    private fun applyMoveToBoard(board: List<List<ChessPiece?>>, move: ChessMove): List<List<ChessPiece?>> {
        val grid = board.map { it.toMutableList() }.toMutableList()
        val moving = grid[move.fromRow][move.fromCol] ?: return board
        grid[move.fromRow][move.fromCol] = null

        val promoted = if (moving.type == PieceType.PAWN && (move.toRow == 0 || move.toRow == 7)) {
            moving.copy(type = PieceType.QUEEN, hasMoved = true)
        } else {
            moving.copy(hasMoved = true)
        }
        grid[move.toRow][move.toCol] = promoted

        if (move.isCastle) {
            if (move.toCol == 6) {
                val rook = grid[move.fromRow][7]
                grid[move.fromRow][7] = null
                grid[move.fromRow][5] = rook?.copy(hasMoved = true)
            } else if (move.toCol == 2) {
                val rook = grid[move.fromRow][0]
                grid[move.fromRow][0] = null
                grid[move.fromRow][3] = rook?.copy(hasMoved = true)
            }
        }
        return grid.map { it.toList() }
    }

    private fun generateLegalMoves(board: List<List<ChessPiece?>>, color: PieceColor): List<ChessMove> {
        val pseudo = generatePseudoMoves(board, color)
        return pseudo.filter { move ->
            val next = applyMoveToBoard(board, move)
            !isKingInCheck(next, color)
        }
    }

    private fun isKingInCheck(board: List<List<ChessPiece?>>, color: PieceColor): Boolean {
        var kr = -1
        var kc = -1
        for (r in 0 until 8) {
            for (c in 0 until 8) {
                val p = board[r][c]
                if (p?.type == PieceType.KING && p.color == color) {
                    kr = r
                    kc = c
                    break
                }
            }
        }
        if (kr == -1) return true
        return isSquareAttacked(board, kr, kc, byColor = color.opposite())
    }

    private fun isSquareAttacked(
        board: List<List<ChessPiece?>>,
        targetRow: Int,
        targetCol: Int,
        byColor: PieceColor
    ): Boolean {
        val enemyMoves = generatePseudoMoves(board, byColor, includeCastling = false)
        return enemyMoves.any { it.toRow == targetRow && it.toCol == targetCol }
    }

    private fun generatePseudoMoves(
        board: List<List<ChessPiece?>>,
        color: PieceColor,
        includeCastling: Boolean = true
    ): List<ChessMove> {
        val moves = mutableListOf<ChessMove>()
        for (r in 0 until 8) {
            for (c in 0 until 8) {
                val p = board[r][c] ?: continue
                if (p.color != color) continue
                when (p.type) {
                    PieceType.PAWN -> addPawnMoves(board, r, c, color, moves)
                    PieceType.KNIGHT -> addJumpMoves(board, r, c, color, KNIGHT_OFFSETS, moves)
                    PieceType.BISHOP -> addSlidingMoves(board, r, c, color, DIAGONALS, moves)
                    PieceType.ROOK -> addSlidingMoves(board, r, c, color, ORTHOGONALS, moves)
                    PieceType.QUEEN -> addSlidingMoves(board, r, c, color, DIAGONALS + ORTHOGONALS, moves)
                    PieceType.KING -> {
                        addJumpMoves(board, r, c, color, DIAGONALS + ORTHOGONALS, moves)
                        if (includeCastling && !p.hasMoved && !isSquareAttacked(board, r, c, color.opposite())) {
                            // Kingside
                            val kr = board[r][7]
                            if (kr?.type == PieceType.ROOK && kr.color == color && !kr.hasMoved &&
                                board[r][5] == null && board[r][6] == null &&
                                !isSquareAttacked(board, r, 5, color.opposite()) &&
                                !isSquareAttacked(board, r, 6, color.opposite())
                            ) {
                                moves.add(ChessMove(r, c, r, 6, isCastle = true))
                            }
                            // Queenside
                            val qr = board[r][0]
                            if (qr?.type == PieceType.ROOK && qr.color == color && !qr.hasMoved &&
                                board[r][1] == null && board[r][2] == null && board[r][3] == null &&
                                !isSquareAttacked(board, r, 3, color.opposite()) &&
                                !isSquareAttacked(board, r, 2, color.opposite())
                            ) {
                                moves.add(ChessMove(r, c, r, 2, isCastle = true))
                            }
                        }
                    }
                }
            }
        }
        return moves
    }

    private fun addPawnMoves(
        board: List<List<ChessPiece?>>,
        r: Int,
        c: Int,
        color: PieceColor,
        out: MutableList<ChessMove>
    ) {
        val dir = if (color == PieceColor.WHITE) -1 else 1
        val startRow = if (color == PieceColor.WHITE) 6 else 1
        val nextR = r + dir
        if (nextR in 0..7 && board[nextR][c] == null) {
            out.add(ChessMove(r, c, nextR, c))
            val doubleR = r + 2 * dir
            if (r == startRow && doubleR in 0..7 && board[doubleR][c] == null) {
                out.add(ChessMove(r, c, doubleR, c))
            }
        }
        for (dc in listOf(-1, 1)) {
            val nc = c + dc
            if (nextR in 0..7 && nc in 0..7) {
                val target = board[nextR][nc]
                if (target != null && target.color != color) {
                    out.add(ChessMove(r, c, nextR, nc, isCapture = true))
                }
            }
        }
    }

    private fun addJumpMoves(
        board: List<List<ChessPiece?>>,
        r: Int,
        c: Int,
        color: PieceColor,
        offsets: List<Pair<Int, Int>>,
        out: MutableList<ChessMove>
    ) {
        for ((dr, dc) in offsets) {
            val nr = r + dr
            val nc = c + dc
            if (nr in 0..7 && nc in 0..7) {
                val target = board[nr][nc]
                if (target == null) out.add(ChessMove(r, c, nr, nc))
                else if (target.color != color) out.add(ChessMove(r, c, nr, nc, isCapture = true))
            }
        }
    }

    private fun addSlidingMoves(
        board: List<List<ChessPiece?>>,
        r: Int,
        c: Int,
        color: PieceColor,
        dirs: List<Pair<Int, Int>>,
        out: MutableList<ChessMove>
    ) {
        for ((dr, dc) in dirs) {
            var nr = r + dr
            var nc = c + dc
            while (nr in 0..7 && nc in 0..7) {
                val target = board[nr][nc]
                if (target == null) {
                    out.add(ChessMove(r, c, nr, nc))
                } else {
                    if (target.color != color) out.add(ChessMove(r, c, nr, nc, isCapture = true))
                    break
                }
                nr += dr
                nc += dc
            }
        }
    }

    private val KNIGHT_OFFSETS = listOf(-2 to -1, -2 to 1, -1 to -2, -1 to 2, 1 to -2, 1 to 2, 2 to -1, 2 to 1)
    private val DIAGONALS = listOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
    private val ORTHOGONALS = listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
}
