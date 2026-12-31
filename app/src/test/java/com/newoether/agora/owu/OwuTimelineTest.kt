package com.newoether.agora.owu

import com.newoether.agora.model.*
import com.newoether.agora.ui.chat.message.*
import com.newoether.agora.diagnostics.DiagnosticRedactor
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class OwuTimelineTest {
    private fun raw(source: String) = wireJson.parseToJsonElement(source).jsonObject
    @Test fun nativeTimelineKeepsToolsBetweenIntermediateAndFinalAnswers() {
        val message = agoraMessage(raw("""{"id":"reply","role":"assistant","done":true,"content":"aggregate must not duplicate","output":[
            {"id":"r1","type":"reasoning","content":[{"type":"output_text","text":"plan"}]},
            {"id":"c1","type":"function_call","call_id":"c1","name":"search_chats","arguments":"{}","status":"completed"},
            {"id":"o1","type":"function_call_output","call_id":"c1","output":[{"type":"input_text","text":"found"}],"status":"completed"},
            {"id":"m1","type":"message","content":[{"type":"output_text","text":"intermediate"}]},
            {"id":"c2","type":"function_call","call_id":"c2","name":"ask_user","arguments":"{}","status":"completed"},
            {"id":"o2","type":"function_call_output","call_id":"c2","output":[{"type":"input_text","text":"answered"}],"status":"completed"},
            {"id":"m2","type":"message","content":[{"type":"output_text","text":"final"}]}]}"""))
        assertEquals(listOf("thought", "tool", "answer", "tool", "answer"), message.segments!!.map { it.type })
        assertEquals("intermediate\nfinal", message.text)
        assertEquals(listOf("found", "answered"), message.segments!!.filter { it.type == "tool" }.map { it.toolResult })
        val presentation = assistantContentPresentation(message, false, ToolCallDisplayModes.GROUPED_TIMELINE, ThinkingSegmentDisplayModes.CARD, "Failed")
        assertTrue(presentation.useTimelineSegments)
        val blocks = timelineBlocks(presentation.orderedSegments, false, presentation.groupOrderedInfoBlocks)
        assertEquals(listOf("group", "answer", "group", "answer"), blocks.map { if (it is TimelineBlock.Answer) "answer" else "group" })
    }
    @Test fun partialAndOlderPollSnapshotsDoNotRemoveToolsOrReopenAFinishedMessage() {
        val initial = raw("""{"done":true,"output":[{"id":"c","type":"function_call","call_id":"c","name":"read","status":"completed"},{"id":"m","type":"message","content":[{"type":"output_text","text":"done"}]}]}""")
        val patch = mergeOwuSnapshot(initial, raw("""{"done":false,"content":"partial","output":[{"id":"c","type":"function_call","call_id":"c","name":"read"}]}"""))
        assertTrue(patch.flag("done"))
        assertEquals(2, patch.array("output").size)
        assertEquals(listOf("c", "m"), owuSegments(patch).map { it.providerItemId })
    }
    @Test fun finishedOuterMessageOverridesStaleInnerStatuses() {
        val message = agoraMessage(raw("""{"id":"done","role":"assistant","done":true,"output":[{"id":"r","type":"reasoning","status":"in_progress","content":[{"type":"output_text","text":"old thought"}]},{"id":"c","type":"function_call","call_id":"c","name":"read","status":"in_progress"},{"id":"m","type":"message","status":"in_progress","content":[{"type":"output_text","text":"answer"}]}]}"""))
        assertEquals(MessageStatus.SUCCESS, message.status)
        assertEquals(ToolExecutionStates.STOPPED, message.segments!!.single { it.type == "tool" }.toolState)
        assertTrue(OwuDiagnostics.entries.value.any { it.kind == "STATE CONFLICT" })
    }
    @Test fun fullReportsRedactCredentialsWithoutCuttingTheResponse() {
        val body = "x".repeat(20000)
        val sanitized = DiagnosticRedactor.sanitizeCompleteText("""{"refresh_token":"private-refresh","password":"private-password","content":"$body"}""")
        assertFalse(sanitized.contains("private-refresh"))
        assertFalse(sanitized.contains("private-password"))
        assertTrue(sanitized.contains(body))
        OwuDiagnostics.record("RESPONSE abcdef12", sanitized)
        assertTrue(OwuDiagnostics.entries.value.last().truncated)
    }
}
