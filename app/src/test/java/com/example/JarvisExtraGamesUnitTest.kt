package com.example

import com.example.games.Game2048Engine
import com.example.games.MemoryMatrixEngine
import com.example.games.MinesweeperEngine
import com.example.games.ReversiEngine
import com.example.games.SlideDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class JarvisExtraGamesUnitTest {

    @Test
    fun reversiInitialBoardHasFourLegalMovesAndFlipsCorrectly() {
        val board = ReversiEngine.initialBoard()
        val legal = ReversiEngine.legalMoves(board, 1)
        assertEquals(4, legal.size)
        val after = ReversiEngine.applyMove(board, 2, 3, 1)
        assertEquals(1, after[2 * 8 + 3])
        assertEquals(1, after[3 * 8 + 3]) // flipped from 2 -> 1
        assertNotNull(ReversiEngine.chooseAiMove(after, "tactical"))
    }

    @Test
    fun game2048MergesLineAndDetectsGameOver() {
        val board = listOf(
            2, 2, 4, 0,
            0, 0, 0, 0,
            0, 0, 0, 0,
            0, 0, 0, 0
        )
        val res = Game2048Engine.slide(board, SlideDir.LEFT, Random(42))
        assertTrue(res.moved)
        assertEquals(4, res.board[0])
        assertEquals(4, res.board[1])
        assertEquals(4, res.scoreGained)

        val locked = listOf(
            2, 4, 2, 4,
            4, 2, 4, 2,
            2, 4, 2, 4,
            4, 2, 4, 2
        )
        assertFalse(Game2048Engine.hasMoves(locked))
    }

    @Test
    fun minesweeperFirstTapIsSafeAndFlagToggles() {
        val initial = MinesweeperEngine.createInitial("tactical")
        val afterFirst = MinesweeperEngine.reveal(initial, 3, 3, Random(7))
        assertTrue(afterFirst.initialized)
        assertFalse(afterFirst.exploded)
        assertTrue(afterFirst.cells[3 * 8 + 3].isRevealed)

        val flagged = MinesweeperEngine.toggleFlag(afterFirst, 0, 0)
        if (!afterFirst.cells[0].isRevealed) {
            assertTrue(flagged.cells[0].isFlagged)
        }
    }

    @Test
    fun memoryMatrixGeneratesDistinctAdjacentSequence() {
        val seq = MemoryMatrixEngine.generateSequence(8, Random(9))
        assertEquals(8, seq.size)
        for (i in 1 until seq.size) {
            assertTrue(seq[i] != seq[i - 1])
        }
    }
}
