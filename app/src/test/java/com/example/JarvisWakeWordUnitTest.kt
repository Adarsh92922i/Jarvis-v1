package com.example

import com.example.voice.VoskWakeWordManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class JarvisWakeWordUnitTest {

    @Test
    fun matchWakePhraseText_detectsNoisyAndCleanVariants() {
        assertNotNull(VoskWakeWordManager.matchWakePhraseText("hey jarvis"))
        assertNotNull(VoskWakeWordManager.matchWakePhraseText("some reel audio a jar vis"))
        assertNotNull(VoskWakeWordManager.matchWakePhraseText("music playing hey jar us"))
        assertNotNull(VoskWakeWordManager.matchWakePhraseText("hey jar voice scroll"))
        assertNotNull(VoskWakeWordManager.matchWakePhraseText("okay gemini"))
        assertNull(VoskWakeWordManager.matchWakePhraseText("customer service is busy"))
        assertNull(VoskWakeWordManager.matchWakePhraseText("open blank canvas"))
    }

    @Test
    fun evaluateBargeInText_handlesWakeInterruptStopAndDirectCommand() {
        val ttsText = "quantum computing uses qubits to perform parallel calculations rapidly"

        val wakeInterrupt = VoskWakeWordManager.evaluateBargeInText(
            rawText = "hey jarvis",
            spokenReplyLower = ttsText,
            isFinal = false,
            hasAecOrHeadset = true,
            speechEnergyRms = 900.0
        )
        assertNotNull(wakeInterrupt)
        assertEquals(VoskWakeWordManager.BargeInAction.WAKE_AND_LISTEN, wakeInterrupt?.action)

        val hindiInterrupt = VoskWakeWordManager.evaluateBargeInText(
            rawText = "ruko",
            spokenReplyLower = ttsText,
            isFinal = false,
            hasAecOrHeadset = false,
            speechEnergyRms = 1100.0
        )
        assertNotNull(hindiInterrupt)
        assertEquals(VoskWakeWordManager.BargeInAction.WAKE_AND_LISTEN, hindiInterrupt?.action)

        val stopOnly = VoskWakeWordManager.evaluateBargeInText(
            rawText = "band karo",
            spokenReplyLower = ttsText,
            isFinal = false,
            hasAecOrHeadset = false,
            speechEnergyRms = 900.0
        )
        assertNotNull(stopOnly)
        assertEquals(VoskWakeWordManager.BargeInAction.STOP_SPEECH_ONLY, stopOnly?.action)

        val newDirectCommand = VoskWakeWordManager.evaluateBargeInText(
            rawText = "tell me in hindi",
            spokenReplyLower = ttsText,
            isFinal = true,
            hasAecOrHeadset = true,
            speechEnergyRms = 950.0
        )
        assertNotNull(newDirectCommand)
        assertEquals(VoskWakeWordManager.BargeInAction.NEW_COMMAND_BARGE_IN, newDirectCommand?.action)

        val ttsEchoIgnored = VoskWakeWordManager.evaluateBargeInText(
            rawText = "quantum computing uses qubits to perform",
            spokenReplyLower = ttsText,
            isFinal = true,
            hasAecOrHeadset = true,
            speechEnergyRms = 1100.0
        )
        assertNull(ttsEchoIgnored)
    }

    @Test
    fun preprocessPcmForWake_attenuatesLowSpeakerBassMoreThanVocalFreq() {
        val sampleRate = 16000
        val count = 1600
        val bassInput = ShortArray(count) { i ->
            (3000.0 * sin(2.0 * PI * 80.0 * i / sampleRate)).toInt().toShort()
        }
        val vocalInput = ShortArray(count) { i ->
            (3000.0 * sin(2.0 * PI * 1200.0 * i / sampleRate)).toInt().toShort()
        }
        val bassOut = ShortArray(count)
        val vocalOut = ShortArray(count)

        val bassRms = VoskWakeWordManager.preprocessPcmForWake(
            source = bassInput,
            dest = bassOut,
            length = count,
            suppressSpeakerBass = true,
            state = VoskWakeWordManager.AudioPreprocessState()
        )
        val vocalRms = VoskWakeWordManager.preprocessPcmForWake(
            source = vocalInput,
            dest = vocalOut,
            length = count,
            suppressSpeakerBass = true,
            state = VoskWakeWordManager.AudioPreprocessState()
        )

        val rawRms = sqrt(bassInput.map { it.toDouble() * it.toDouble() }.average())
        assertTrue("Expected 80Hz bass RMS ($bassRms) to be heavily attenuated below raw ($rawRms)", bassRms < rawRms * 0.45)
        assertTrue("Expected 1200Hz vocal RMS ($vocalRms) to remain strong compared to 80Hz ($bassRms)", vocalRms > bassRms * 2.5)
    }
}
