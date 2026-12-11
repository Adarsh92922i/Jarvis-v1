package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Sir",
    val preferredLanguage: String = LanguageMode.ENGLISH.displayName,
    val voiceEnabled: Boolean = true,
    val wakeWordEnabled: Boolean = false,
    val ttsPitch: Double = 0.90,
    val ttsSpeed: Double = 1.02,
    val aiModelMode: String = AiModelMode.BALANCED.id,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "displayName" to displayName.trim().ifBlank { "Sir" }.take(80),
        "preferredLanguage" to (LanguageMode.fromString(preferredLanguage).displayName),
        "voiceEnabled" to voiceEnabled,
        "wakeWordEnabled" to wakeWordEnabled,
        "ttsPitch" to ttsPitch.coerceIn(0.5, 1.5),
        "ttsSpeed" to ttsSpeed.coerceIn(0.5, 2.0),
        "aiModelMode" to AiModelMode.fromId(aiModelMode).id,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class UserMemory(
    @DocumentId val id: String = "",
    val userId: String = "",
    val key: String = "",
    val value: String = "",
    val category: String = "preference",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "key" to key.trim().take(60),
        "value" to value.trim().take(400),
        "category" to if (category in listOf("preference", "personal", "routine")) category else "preference",
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "New Session",
    val preview: String = "",
    val languageMode: String = LanguageMode.ENGLISH.displayName,
    val messageCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "title" to title.trim().ifBlank { "New Session" }.take(120),
        "preview" to preview.trim().take(240),
        "languageMode" to LanguageMode.fromString(languageMode).displayName,
        "messageCount" to messageCount.coerceIn(0L, 10000L),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val conversationId: String = "",
    val role: String = "user",
    val content: String = "",
    val messageType: String = "text",
    val actionTag: String? = null,
    val sources: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun toCreateMap(uid: String, convId: String): Map<String, Any> {
        val safeRole = if (role in listOf("user", "model", "system")) role else "user"
        val safeType = if (messageType in listOf("text", "image_gen", "vision", "action", "search", "game", "video_info")) {
            messageType
        } else {
            "text"
        }
        val cleanSources = sources.map { it.trim().take(500) }.filter { it.isNotBlank() }.take(8)
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "conversationId" to convId,
            "role" to safeRole,
            "content" to content.trim().ifBlank { " " }.take(20000),
            "messageType" to safeType,
            "actionTag" to actionTag?.trim()?.takeIf { it.isNotBlank() }?.take(120),
            "sources" to cleanSources.takeIf { it.isNotEmpty() },
            "createdAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }
}

@Keep
@IgnoreExtraProperties
data class GameRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val gameType: String = "chess",
    val difficulty: String = "tactical",
    val outcome: String = "draw",
    val movesCount: Long = 0L,
    val summary: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "gameType" to if (gameType in listOf("chess", "connect4", "tictactoe", "cybergrid")) gameType else "chess",
        "difficulty" to if (difficulty in listOf("easy", "tactical", "grandmaster")) difficulty else "tactical",
        "outcome" to if (outcome in listOf("win", "loss", "draw")) outcome else "draw",
        "movesCount" to movesCount.coerceIn(0L, 500L),
        "summary" to summary.trim().ifBlank { "Match completed" }.take(300),
        "createdAt" to FieldValue.serverTimestamp()
    )
}
