package com.newoether.agora.data.local

import androidx.room.Embedded
import androidx.room.Query
import androidx.room.Transaction
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private const val INLINE_MESSAGE_FIELD_BYTES = 16 * 1024
private const val MESSAGE_CHUNK_BYTES = 64 * 1024

// Preserve ordinary fields exactly; oversized fields never enter the metadata cursor.
internal const val MESSAGE_READ_COLUMNS = """
    id, conversationId, parentId, tokenCount, inputTokenCount, cachedInputTokenCount,
    cacheWriteInputTokenCount, uncachedInputTokenCount, outputTokenCount, reasoningTokenCount,
    generationDurationMs, status, participant, timestamp, thoughtTimeMs, runId, runSequence,
    consumedAtPass,
    CASE WHEN length(CAST(text AS BLOB)) <= $INLINE_MESSAGE_FIELD_BYTES THEN text ELSE '' END AS text,
    CASE WHEN length(CAST(images AS BLOB)) <= $INLINE_MESSAGE_FIELD_BYTES THEN images ELSE '' END AS images,
    CASE WHEN length(CAST(thoughts AS BLOB)) <= $INLINE_MESSAGE_FIELD_BYTES THEN thoughts ELSE NULL END AS thoughts,
    CASE WHEN length(CAST(thoughtTitle AS BLOB)) <= $INLINE_MESSAGE_FIELD_BYTES THEN thoughtTitle ELSE NULL END AS thoughtTitle,
    CASE WHEN length(CAST(modelName AS BLOB)) <= $INLINE_MESSAGE_FIELD_BYTES THEN modelName ELSE NULL END AS modelName,
    CASE WHEN length(CAST(responseDetailsJson AS BLOB)) <= $INLINE_MESSAGE_FIELD_BYTES THEN responseDetailsJson ELSE NULL END AS responseDetailsJson,
    CASE WHEN length(CAST(toolCallJson AS BLOB)) <= $INLINE_MESSAGE_FIELD_BYTES THEN toolCallJson ELSE NULL END AS toolCallJson,
    CASE WHEN length(CAST(attachmentMeta AS BLOB)) <= $INLINE_MESSAGE_FIELD_BYTES THEN attachmentMeta ELSE NULL END AS attachmentMeta,
    CASE WHEN length(CAST(sourceJson AS BLOB)) <= $INLINE_MESSAGE_FIELD_BYTES THEN sourceJson ELSE NULL END AS sourceJson,
    CASE WHEN length(CAST(planSnapshotJson AS BLOB)) <= $INLINE_MESSAGE_FIELD_BYTES THEN planSnapshotJson ELSE NULL END AS planSnapshotJson,
    (CASE WHEN length(CAST(text AS BLOB)) > $INLINE_MESSAGE_FIELD_BYTES THEN 1 ELSE 0 END +
     CASE WHEN length(CAST(images AS BLOB)) > $INLINE_MESSAGE_FIELD_BYTES THEN 2 ELSE 0 END +
     CASE WHEN length(CAST(thoughts AS BLOB)) > $INLINE_MESSAGE_FIELD_BYTES THEN 4 ELSE 0 END +
     CASE WHEN length(CAST(thoughtTitle AS BLOB)) > $INLINE_MESSAGE_FIELD_BYTES THEN 8 ELSE 0 END +
     CASE WHEN length(CAST(modelName AS BLOB)) > $INLINE_MESSAGE_FIELD_BYTES THEN 16 ELSE 0 END +
     CASE WHEN length(CAST(responseDetailsJson AS BLOB)) > $INLINE_MESSAGE_FIELD_BYTES THEN 32 ELSE 0 END +
     CASE WHEN length(CAST(toolCallJson AS BLOB)) > $INLINE_MESSAGE_FIELD_BYTES THEN 64 ELSE 0 END +
     CASE WHEN length(CAST(attachmentMeta AS BLOB)) > $INLINE_MESSAGE_FIELD_BYTES THEN 128 ELSE 0 END +
     CASE WHEN length(CAST(sourceJson AS BLOB)) > $INLINE_MESSAGE_FIELD_BYTES THEN 256 ELSE 0 END +
     CASE WHEN length(CAST(planSnapshotJson AS BLOB)) > $INLINE_MESSAGE_FIELD_BYTES THEN 512 ELSE 0 END) AS oversizedFields
"""

/** Internal read projection; only a fully hydrated MessageEntity leaves the read boundary. */
data class MessageReadRow(@Embedded val message: MessageEntity, val oversizedFields: Int)

/**
 * Lossless message reads inherited by the sole ChatDao. Each transaction keeps metadata and
 * byte slices in one snapshot, including inside an existing Provider read transaction.
 */
interface ChatMessageReadDao {
    @Query("SELECT $MESSAGE_READ_COLUMNS FROM messages WHERE id = :messageId")
    suspend fun getMessageReadRow(messageId: String): MessageReadRow?

    @Query("""
        SELECT substr(CAST(CASE :column
            WHEN 'text' THEN text WHEN 'images' THEN images WHEN 'thoughts' THEN thoughts
            WHEN 'thoughtTitle' THEN thoughtTitle WHEN 'modelName' THEN modelName
            WHEN 'responseDetailsJson' THEN responseDetailsJson WHEN 'toolCallJson' THEN toolCallJson
            WHEN 'attachmentMeta' THEN attachmentMeta WHEN 'sourceJson' THEN sourceJson
            WHEN 'planSnapshotJson' THEN planSnapshotJson ELSE NULL END AS BLOB), :position, $MESSAGE_CHUNK_BYTES)
        FROM messages WHERE id = :messageId
    """)
    suspend fun getMessagePayloadChunk(messageId: String, column: String, position: Long): ByteArray?

    @Transaction
    suspend fun getMessage(messageId: String): MessageEntity? =
        getMessageReadRow(messageId)?.let { hydrateMessage(it) }

    @Query("SELECT $MESSAGE_READ_COLUMNS FROM messages WHERE id IN (:ids)")
    suspend fun getMessageReadRowsByIds(ids: List<String>): List<MessageReadRow>

    @Transaction
    suspend fun getMessagesByIds(ids: List<String>): List<MessageEntity> =
        getMessageReadRowsByIds(ids).map { hydrateMessage(it) }

    @Query("SELECT $MESSAGE_READ_COLUMNS FROM messages WHERE conversationId = :conversationId AND id IN (:ids)")
    suspend fun getMessageReadRowsForConversation(conversationId: String, ids: List<String>): List<MessageReadRow>

    @Transaction
    suspend fun getMessagesForConversation(conversationId: String, ids: List<String>): List<MessageEntity> =
        getMessageReadRowsForConversation(conversationId, ids).map { hydrateMessage(it) }

    @Query("SELECT $MESSAGE_READ_COLUMNS FROM messages WHERE runId IN (:runIds) ORDER BY runSequence, timestamp, id")
    suspend fun getMessageReadRowsForRuns(runIds: List<String>): List<MessageReadRow>

    @Transaction
    suspend fun getMessagesForRuns(runIds: List<String>): List<MessageEntity> =
        getMessageReadRowsForRuns(runIds).map { hydrateMessage(it) }

    @Query("SELECT $MESSAGE_READ_COLUMNS FROM messages WHERE conversationId = :conversationId ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLastMessageReadRow(conversationId: String): MessageReadRow?

    @Transaction
    suspend fun getLastMessageForConversation(conversationId: String): MessageEntity? =
        getLastMessageReadRow(conversationId)?.let { hydrateMessage(it) }

    @Query("SELECT $MESSAGE_READ_COLUMNS FROM messages WHERE conversationId = :conversationId ORDER BY id LIMIT :limit")
    suspend fun getConversationMessageReadFirstPage(conversationId: String, limit: Int): List<MessageReadRow>

    @Transaction
    suspend fun getConversationMessagesFirstPage(conversationId: String, limit: Int): List<MessageEntity> =
        getConversationMessageReadFirstPage(conversationId, limit).map { hydrateMessage(it) }

    @Query("SELECT $MESSAGE_READ_COLUMNS FROM messages WHERE conversationId = :conversationId AND id > :afterId ORDER BY id LIMIT :limit")
    suspend fun getConversationMessageReadNextPage(conversationId: String, afterId: String, limit: Int): List<MessageReadRow>

    @Transaction
    suspend fun getConversationMessagesNextPage(conversationId: String, afterId: String, limit: Int): List<MessageEntity> =
        getConversationMessageReadNextPage(conversationId, afterId, limit).map { hydrateMessage(it) }

    @Query("SELECT id FROM messages WHERE id = :messageId")
    fun observeMessageReadId(messageId: String): Flow<String?>

    fun observeMessage(messageId: String): Flow<MessageEntity?> =
        observeMessageReadId(messageId).map { getMessage(messageId) }

    @Query("SELECT id FROM messages WHERE conversationId = :conversationId AND id IN (:ids)")
    fun observeMessageReadIds(conversationId: String, ids: List<String>): Flow<List<String>>

    fun observeMessagesByIds(conversationId: String, ids: List<String>): Flow<List<MessageEntity>> =
        observeMessageReadIds(conversationId, ids).map { getMessagesForConversation(conversationId, it) }
}

private suspend fun ChatMessageReadDao.hydrateMessage(row: MessageReadRow): MessageEntity {
    if (row.oversizedFields == 0) return row.message
    val columns = listOf("text", "images", "thoughts", "thoughtTitle", "modelName",
        "responseDetailsJson", "toolCallJson", "attachmentMeta", "sourceJson", "planSnapshotJson")
    val restored = mutableMapOf<String, String>()
    columns.forEachIndexed { index, column ->
        if (row.oversizedFields and (1 shl index) != 0) {
            val bytes = ByteArrayOutputStream()
            var position = 1L
            while (true) {
                currentCoroutineContext().ensureActive()
                val chunk = checkNotNull(getMessagePayloadChunk(row.message.id, column, position)) {
                    "Message ${row.message.id} changed during its read snapshot"
                }
                bytes.write(chunk)
                position += chunk.size
                if (chunk.size < MESSAGE_CHUNK_BYTES) break
            }
            // Decode once after all byte slices are joined: UTF-8, emoji and NULs stay exact.
            restored[column] = bytes.toString(Charsets.UTF_8.name())
        }
    }
    return row.message.copy(
        text = restored["text"] ?: row.message.text,
        images = restored["images"]?.let { MessageConverters().toStringList(it) } ?: row.message.images,
        thoughts = restored["thoughts"] ?: row.message.thoughts,
        thoughtTitle = restored["thoughtTitle"] ?: row.message.thoughtTitle,
        modelName = restored["modelName"] ?: row.message.modelName,
        responseDetailsJson = restored["responseDetailsJson"] ?: row.message.responseDetailsJson,
        toolCallJson = restored["toolCallJson"] ?: row.message.toolCallJson,
        attachmentMeta = restored["attachmentMeta"] ?: row.message.attachmentMeta,
        sourceJson = restored["sourceJson"] ?: row.message.sourceJson,
        planSnapshotJson = restored["planSnapshotJson"] ?: row.message.planSnapshotJson,
    )
}
