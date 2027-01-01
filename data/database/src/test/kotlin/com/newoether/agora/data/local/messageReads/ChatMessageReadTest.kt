package com.newoether.agora.data.local

import android.app.Application
import android.database.AbstractWindowedCursor
import android.database.Cursor
import android.database.CursorWindow
import android.database.sqlite.SQLiteBlobTooBigException
import android.os.CancellationSignal
import androidx.room.Room
import androidx.room.Transactor
import androidx.room.useReaderConnection
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.SupportSQLiteQuery
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.newoether.agora.model.Participant
import com.newoether.agora.model.RunEndReason
import com.newoether.agora.model.RunStatus
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.take
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ChatMessageReadTest {
    private lateinit var database: ChatDatabase
    private lateinit var dao: ChatDao
    private val cancelOnChunk = AtomicReference<Job?>()

    @Before fun prepare() = runBlocking<Unit> {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(), ChatDatabase::class.java)
            .allowMainThreadQueries().openHelperFactory { configuration ->
                val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
                object : SupportSQLiteOpenHelper by helper {
                    override val writableDatabase get() = bounded(helper.writableDatabase)
                    override val readableDatabase get() = bounded(helper.readableDatabase)
                }
            }.build()
        dao = database.chatDao()
        for (owner in listOf("a", "b")) {
            dao.upsertConversation(ChatEntity(owner, owner))
            dao.insertRun(RunEntity("run-$owner", owner, parentRunId = null, status = RunStatus.COMPLETED, activeSlot = null,
                startedAt = 1, lastCheckpointAt = 1, endedAt = 1, endReason = RunEndReason.MODEL_COMPLETED))
        }
    }

    @After fun close() { database.close() }

    private fun bounded(delegate: SupportSQLiteDatabase) = object : SupportSQLiteDatabase by delegate {
        override fun query(query: SupportSQLiteQuery): Cursor = window(delegate.query(query), query)
        override fun query(query: SupportSQLiteQuery, cancellationSignal: CancellationSignal?): Cursor =
            window(delegate.query(query, cancellationSignal), query)
    }

    private fun window(cursor: Cursor, query: SupportSQLiteQuery): Cursor {
        (cursor as? AbstractWindowedCursor)?.window = CursorWindow("message-read-regression", 256L * 1024)
        if (query.sql.trimStart().startsWith("SELECT substr(CAST(")) cancelOnChunk.getAndSet(null)?.cancel()
        return cursor
    }

    private fun message(id: String, owner: String = "a", text: String = "small", at: Long = 1) =
        MessageEntity(id, owner, text = text, participant = Participant.MODEL, timestamp = at,
            runId = "run-$owner", runSequence = at)

    @Test fun oversizedFieldsRemainExactThroughASmallNativeWindow() = runBlocking {
        val text = "a".repeat(65_535) + "🙂中\u0000".repeat(120_000)
        val json = Json.encodeToString(mapOf("content" to text))
        val original = message("giant", text = text).copy(images = listOf(text), thoughts = text,
            thoughtTitle = text, modelName = text, responseDetailsJson = json, toolCallJson = json,
            attachmentMeta = json, sourceJson = json, planSnapshotJson = json)
        val small = message("small").copy(images = listOf("one", "two"), thoughts = null,
            sourceJson = "", planSnapshotJson = null)
        dao.upsertMessage(original)
        dao.upsertMessage(small)
        assertThrows(SQLiteBlobTooBigException::class.java) {
            database.openHelper.readableDatabase.query(SimpleSQLiteQuery("SELECT * FROM messages WHERE id = 'giant'"))
                .use { it.moveToFirst() }
        }
        assertEquals(1023, dao.getMessageReadRow("giant")!!.oversizedFields)
        assertEquals(original, dao.getMessage("giant"))
        assertEquals(small, dao.getMessage("small"))
        database.openHelper.readableDatabase.query(SimpleSQLiteQuery("SELECT length(CAST(text AS BLOB)) FROM messages WHERE id = 'giant'"))
            .use { assertTrue(it.moveToFirst()); assertEquals(text.toByteArray(Charsets.UTF_8).size, it.getInt(0)) }
    }

    @Test fun scopedObserversPagesAndPayloadUpdatesStayConsistent() = runBlocking {
        val large = "中🙂".repeat(100_000)
        val first = message("a-first", text = large)
        val last = message("a-last", at = 2)
        val other = message("b-other", "b", large)
        listOf(first, last, other).forEach { dao.upsertMessage(it) }
        assertEquals(listOf(first), dao.getConversationMessagesFirstPage("a", 1))
        assertEquals(listOf(last), dao.getConversationMessagesNextPage("a", first.id, 1))
        assertEquals(last, dao.getLastMessageForConversation("a"))
        assertEquals(listOf(first, last), dao.getMessagesForRuns(listOf("run-a")))
        assertEquals(listOf(first), dao.observeMessagesByIds("a", listOf(first.id, other.id)).first())
        val initial = CompletableDeferred<Unit>()
        // Establish the subscription before changing only payload columns; IDs remain unchanged.
        val values = async(Dispatchers.IO) {
            val result = mutableListOf<MessageEntity?>()
            dao.observeMessage(first.id).distinctUntilChanged().take(2).collect { result += it; initial.complete(Unit) }
            result
        }
        withTimeout(10_000) { initial.await() }
        val replacement = first.copy(text = large + "updated", thoughts = large)
        dao.upsertMessage(replacement)
        val observed = withTimeout(10_000) { values.await() }
        assertEquals(first, observed.first())
        assertEquals(replacement, observed.last())
        dao.deleteMessagesByIds(listOf(first.id))
        assertNull(dao.observeMessage(first.id).first())
        assertTrue(dao.observeMessagesByIds("a", listOf(first.id, other.id)).first().isEmpty())
        assertEquals(other, dao.getMessage(other.id))
    }

    @Test fun largeReadsReuseAnExistingReaderSnapshot() = runBlocking {
        val original = message("snapshot", text = "中".repeat(300_000))
        dao.upsertMessage(original)
        val actual = database.useReaderConnection { connection ->
            connection.withTransaction(Transactor.SQLiteTransactionType.DEFERRED) {
                dao.getMessagesByIds(listOf(original.id)).single()
            }
        }
        assertEquals(original, actual)
    }

    @Test fun cancellationReleasesTheReadWithoutChangingStoredContent() = runBlocking {
        val original = message("cancelled", text = "🙂".repeat(150_000))
        dao.upsertMessage(original)
        val reader = async(Dispatchers.IO, start = CoroutineStart.LAZY) { dao.getMessage(original.id) }
        cancelOnChunk.set(reader)
        reader.start()
        try { reader.await(); fail("Expected cancellation during chunk hydration") }
        catch (_: CancellationException) { }
        assertEquals(original, dao.getMessage(original.id))
    }
}
