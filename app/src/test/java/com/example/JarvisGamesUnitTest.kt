package com.example

import com.example.games.ChessEngine
import com.example.games.ConnectFourEngine
import com.example.games.CyberGridEngine
import com.example.games.PieceColor
import com.example.games.TicTacToeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JarvisGamesUnitTest {

  @Test
  fun `chess initial board has 20 legal white opening moves`() {
    val state = ChessEngine.createInitialState()
    val allMoves =
      (0 until 8).flatMap { r ->
        (0 until 8).flatMap { c -> ChessEngine.getLegalMovesForSquare(state, r, c) }
      }
    assertEquals(20, allMoves.size)
    assertFalse(state.gameOver)
    assertEquals(PieceColor.WHITE, state.turn)
  }

  @Test
  fun `chess fools mate results in checkmate for black`() {
    var state = ChessEngine.createInitialState()
    // 1. f3
    val f3 = ChessEngine.getLegalMovesForSquare(state, 6, 5).first { it.toRow == 5 && it.toCol == 5 }
    state = ChessEngine.applyMove(state, f3)
    // 1... e5
    val e5 = ChessEngine.getLegalMovesForSquare(state, 1, 4).first { it.toRow == 3 && it.toCol == 4 }
    state = ChessEngine.applyMove(state, e5)
    // 2. g4
    val g4 = ChessEngine.getLegalMovesForSquare(state, 6, 6).first { it.toRow == 4 && it.toCol == 6 }
    state = ChessEngine.applyMove(state, g4)
    // 2... Qh4#
    val qh4 = ChessEngine.getLegalMovesForSquare(state, 0, 3).first { it.toRow == 4 && it.toCol == 7 }
    state = ChessEngine.applyMove(state, qh4)

    assertTrue(state.gameOver)
    assertEquals(PieceColor.BLACK, state.winner)
  }

  @Test
  fun `chess ai chooses valid opening response`() {
    var state = ChessEngine.createInitialState()
    val e4 = ChessEngine.getLegalMovesForSquare(state, 6, 4).first { it.toRow == 4 && it.toCol == 4 }
    state = ChessEngine.applyMove(state, e4)
    val aiMove = ChessEngine.chooseAiMove(state, "tactical")
    assertNotNull(aiMove)
  }

  @Test
  fun `tic tac toe grandmaster blocks immediate threat`() {
    // Player X at 0 and 1, AI needs to block at 2
    val board = listOf(
      1, 1, 0,
      0, 2, 0,
      0, 0, 0
    )
    val move = TicTacToeEngine.chooseMove(board, "grandmaster")
    assertEquals(2, move)
  }

  @Test
  fun `connect four detects horizontal win and takes winning drop`() {
    val board = MutableList(ConnectFourEngine.ROWS * ConnectFourEngine.COLS) { 0 }
    val bottomRow = ConnectFourEngine.ROWS - 1
    board[bottomRow * ConnectFourEngine.COLS + 0] = 2
    board[bottomRow * ConnectFourEngine.COLS + 1] = 2
    board[bottomRow * ConnectFourEngine.COLS + 2] = 2
    val move = ConnectFourEngine.chooseMove(board, "grandmaster")
    assertEquals(3, move)
    val dropR = ConnectFourEngine.dropRow(board, 3)
    board[dropR * ConnectFourEngine.COLS + 3] = 2
    assertEquals(2, ConnectFourEngine.checkWinner(board))
  }

  @Test
  fun `cyber grid flips adjacent opponent nodes`() {
    val board = MutableList(25) { 0 }
    board[12] = 1 // Center occupied by player 1
    val next = CyberGridEngine.applyMove(board, 11, 2) // Player 2 claims left neighbor
    assertEquals(2, next[11])
    assertEquals(2, next[12])
  }
}
