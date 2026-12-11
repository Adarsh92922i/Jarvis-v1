package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.GameRecord
import com.example.data.model.LanguageMode
import com.example.data.model.UserMemory
import com.example.data.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class JarvisFirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUid: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing JARVIS cloud memory.")
        if (expectedUid != null && expectedUid != uid) {
            throw IllegalStateException("Signed-in user mismatch.")
        }
        return uid
    }

    private fun newSafeId(): String = UUID.randomUUID().toString().replace("-", "_")

    // --- USER PROFILE & SETTINGS ---

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    handleFlowError(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    suspend fun ensureUserProfile(userId: String, defaultDisplayName: String): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid)
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val initial = UserProfile(
                    userId = uid,
                    displayName = defaultDisplayName.trim().ifBlank { "Sir" }.take(80)
                )
                docRef.set(initial.toCreateMap(uid)).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateUserProfile(
        userId: String,
        displayName: String? = null,
        preferredLanguage: String? = null,
        voiceEnabled: Boolean? = null,
        wakeWordEnabled: Boolean? = null,
        ttsPitch: Double? = null,
        ttsSpeed: Double? = null,
        aiModelMode: String? = null
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId(userId)
            val updates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
            displayName?.let { updates["displayName"] = it.trim().ifBlank { "Sir" }.take(80) }
            preferredLanguage?.let { updates["preferredLanguage"] = LanguageMode.fromString(it).displayName }
            voiceEnabled?.let { updates["voiceEnabled"] = it }
            wakeWordEnabled?.let { updates["wakeWordEnabled"] = it }
            ttsPitch?.let { updates["ttsPitch"] = it.coerceIn(0.5, 1.5) }
            ttsSpeed?.let { updates["ttsSpeed"] = it.coerceIn(0.5, 2.0) }
            aiModelMode?.let { updates["aiModelMode"] = it }

            db.collection("users").document(uid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- USER MEMORIES ---

    fun observeMemories(userId: String): Flow<List<UserMemory>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/memories"
        emitAll(
            db.collection("users").document(uid).collection("memories")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(UserMemory::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    suspend fun addMemory(userId: String, key: String, value: String, category: String): Result<String> {
        val uid = try { requireUserId(userId) } catch (e: Exception) { return Result.failure(e) }
        val memoryId = newSafeId()
        val path = "users/$uid/memories/$memoryId"
        return try {
            require(key.isNotBlank() && value.isNotBlank()) { "Memory key and value cannot be blank." }
            val model = UserMemory(userId = uid, key = key, value = value, category = category)
            db.collection("users").document(uid).collection("memories").document(memoryId)
                .set(model.toCreateMap(uid))
                .await()
            Result.success(memoryId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMemory(userId: String, memoryId: String): Result<Unit> {
        val path = "users/$userId/memories/$memoryId"
        return try {
            val uid = requireUserId(userId)
            require(memoryId.isNotBlank()) { "Memory ID required." }
            db.collection("users").document(uid).collection("memories").document(memoryId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun clearAllMemories(userId: String): Result<Unit> {
        val path = "users/$userId/memories"
        return try {
            val uid = requireUserId(userId)
            val snap = db.collection("users").document(uid).collection("memories").get().await()
            snap.documents.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { doc -> batch.delete(doc.reference) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- CONVERSATIONS & MESSAGES ---

    fun observeConversations(userId: String): Flow<List<Conversation>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/conversations"
        emitAll(
            db.collection("users").document(uid).collection("conversations")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(Conversation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeMessages(userId: String, conversationId: String): Flow<List<ChatMessage>> = flow {
        val uid = requireUserId(userId)
        require(conversationId.isNotBlank()) { "Conversation ID cannot be blank." }
        val path = "users/$uid/conversations/$conversationId/messages"
        emitAll(
            db.collection("users").document(uid).collection("conversations")
                .document(conversationId).collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    suspend fun createConversation(
        userId: String,
        title: String,
        languageMode: String
    ): Result<String> {
        val uid = try { requireUserId(userId) } catch (e: Exception) { return Result.failure(e) }
        val convId = newSafeId()
        val path = "users/$uid/conversations/$convId"
        return try {
            val conv = Conversation(
                userId = uid,
                title = title,
                preview = "",
                languageMode = languageMode,
                messageCount = 0L
            )
            db.collection("users").document(uid).collection("conversations").document(convId)
                .set(conv.toCreateMap(uid))
                .await()
            Result.success(convId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun appendMessage(
        userId: String,
        conversationId: String,
        message: ChatMessage,
        updatedTitle: String? = null,
        languageMode: String? = null
    ): Result<String> {
        val uid = try { requireUserId(userId) } catch (e: Exception) { return Result.failure(e) }
        val msgId = newSafeId()
        val convRef = db.collection("users").document(uid).collection("conversations").document(conversationId)
        val msgRef = convRef.collection("messages").document(msgId)
        return try {
            val convSnap = convRef.get().await()
            val batch = db.batch()
            if (!convSnap.exists()) {
                val conv = Conversation(
                    userId = uid,
                    title = updatedTitle ?: message.content.take(48).ifBlank { "New Session" },
                    preview = message.content.take(140),
                    languageMode = languageMode ?: LanguageMode.ENGLISH.displayName,
                    messageCount = 1L
                )
                batch.set(convRef, conv.toCreateMap(uid))
            } else {
                val updates = mutableMapOf<String, Any>(
                    "preview" to message.content.trim().take(240),
                    "messageCount" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!updatedTitle.isNullOrBlank()) {
                    updates["title"] = updatedTitle.trim().take(120)
                }
                if (!languageMode.isNullOrBlank()) {
                    updates["languageMode"] = LanguageMode.fromString(languageMode).displayName
                }
                batch.update(convRef, updates)
            }
            batch.set(msgRef, message.toCreateMap(uid, conversationId))
            batch.commit().await()
            Result.success(msgId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, msgRef.path)
            Result.failure(e)
        }
    }

    suspend fun deleteConversation(userId: String, conversationId: String): Result<Unit> {
        val path = "users/$userId/conversations/$conversationId"
        return try {
            val uid = requireUserId(userId)
            val convRef = db.collection("users").document(uid).collection("conversations").document(conversationId)
            val msgs = convRef.collection("messages").get().await()
            msgs.documents.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { doc -> batch.delete(doc.reference) }
                batch.commit().await()
            }
            convRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun clearAllConversations(userId: String): Result<Unit> {
        val path = "users/$userId/conversations"
        return try {
            val uid = requireUserId(userId)
            val convs = db.collection("users").document(uid).collection("conversations").get().await()
            for (convDoc in convs.documents) {
                deleteConversation(uid, convDoc.id).getOrThrow()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- GAME RECORDS ---

    fun observeGameRecords(userId: String): Flow<List<GameRecord>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/gameRecords"
        emitAll(
            db.collection("users").document(uid).collection("gameRecords")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(30)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(GameRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    suspend fun saveGameRecord(userId: String, record: GameRecord): Result<String> {
        val uid = try { requireUserId(userId) } catch (e: Exception) { return Result.failure(e) }
        val gameId = newSafeId()
        val path = "users/$uid/gameRecords/$gameId"
        return try {
            db.collection("users").document(uid).collection("gameRecords").document(gameId)
                .set(record.toCreateMap(uid))
                .await()
            Result.success(gameId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    private fun handleFlowError(error: Throwable, op: OperationType, path: String, uid: String) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, op, path)
        }
    }
}
