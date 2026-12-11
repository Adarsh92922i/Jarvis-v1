package com.example

import com.example.voice.VoskWakeWordManager
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class JarvisWakeWordUnitTest {

    @Test
    fun matchesHeyJarvisAndIndianPhoneticVariants() {
        assertNotNull(VoskWakeWordManager.matchWakePhraseText("hey jarvis"))
        assertNotNull(VoskWakeWordManager.matchWakePhraseText("Hey JARVIS open YouTube"))
        assertNotNull(VoskWakeWordManager.matchWakePhraseText("hey jar vis"))
        assertNotNull(VoskWakeWordManager.matchWakePhraseText("hey jar was"))
        assertNotNull(VoskWakeWordManager.matchWakePhraseText("hey jar is"))
        assertNotNull(VoskWakeWordManager.matchWakePhraseText("hey javis"))
        assertNotNull(VoskWakeWordManager.matchWakePhraseText("hey jarvish"))
        assertNotNull(VoskWakeWordManager.matchWakePhraseText("jervis"))
        assertNotNull(VoskWakeWordManager.matchWakePhraseText("hey gemini"))
        assertNotNull(VoskWakeWordManager.matchWakePhraseText("jarvis"))
        assertNotNull(VoskWakeWordManager.matchWakePhraseText("ok jarvis scroll reels"))
    }

    @Test
    fun ignoresUnrelatedBackgroundSpeech() {
        assertNull(VoskWakeWordManager.matchWakePhraseText("customer service is open"))
        assertNull(VoskWakeWordManager.matchWakePhraseText("subscribe to my youtube channel"))
        assertNull(VoskWakeWordManager.matchWakePhraseText("good morning everyone"))
        assertNull(VoskWakeWordManager.matchWakePhraseText("nervous about the match"))
    }
}
