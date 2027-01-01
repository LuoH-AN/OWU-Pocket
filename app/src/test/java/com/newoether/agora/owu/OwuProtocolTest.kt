package com.newoether.agora.owu


import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class OwuProtocolTest {
    @Test fun encryptedContentErrorKeepsTheUpstreamMessageAndCode() {
        val upstream = obj("""{"error":{"message":"Encrypted content could not be decrypted or parsed.","code":"invalid_encrypted_content"}}""")
        assertEquals("Encrypted content could not be decrypted or parsed. [invalid_encrypted_content]", parseStreamDelta(upstream).error)
        assertEquals(parseStreamDelta(upstream).error, owuErrorText(upstream["error"]))
    }

    @Test fun jsonEncodedSocketErrorIsDecodedWithoutChangingItsPayload() {
        val upstream = """{"error":{"message":"Encrypted content could not be verified.","code":"invalid_encrypted_content"}}"""
        val envelope = jsonObject("content" to upstream.j())
        assertEquals("Encrypted content could not be verified. [invalid_encrypted_content]", owuErrorText(envelope))
        assertEquals(upstream, envelope.string("content"))
    }

    private fun obj(text: String) = wireJson.parseToJsonElement(text).jsonObject
    @Test fun endpointKeepsReverseProxyPrefixAndRemovesApiSuffix() {
        assertEquals("http://127.0.0.1:8080", OwuEndpoint.parse(" http://127.0.0.1:8080/api/v1/ ").root)
        val endpoint = OwuEndpoint.parse("https://example.org/owu/api")
        assertEquals("https://example.org/owu/api/models", endpoint.url("api/models"))
        assertEquals("/owu/ws/socket.io/", endpoint.socketPath)
        assertThrows(IllegalArgumentException::class.java) { OwuEndpoint.parse("https://user:password@example.org") }
        assertThrows(IllegalArgumentException::class.java) { OwuEndpoint.parse("https://example.org/?key=secret") }
    }
    @Test fun branchesPreserveUnselectedMessagesAndStopAtCycles() {
        val chat = OwuChat.parse(obj("""{"id":"c","title":"t","chat":{"history":{"currentId":"b","messages":{
            "u":{"role":"user","content":"question","parentId":null},
            "a":{"role":"assistant","content":"first","parentId":"u"},
            "b":{"role":"assistant","content":"second","parentId":"u"}
        }}}}"""))
        assertEquals(listOf("u", "b"), chat.branch().map { it.string("id") })
        assertEquals(listOf("u", "a"), chat.branch("a").map { it.string("id") })
        assertEquals(3, chat.messages.size)
        val cycle = chat.copy(messages = mapOf("x" to obj("""{"id":"x","parentId":"x"}""")), currentId = "x")
        assertEquals(1, cycle.branch().size)
    }
    @Test fun structuredOutputOverridesStaleContentAndProjectsAgoraThoughts() {
        val raw = obj("""{"id":"a","role":"assistant","content":"stale","output":[
            {"type":"reasoning","summary":[{"type":"summary_text","text":"thinking"}]},
            {"type":"message","content":[{"type":"output_text","text":"answer"}]}
        ]}""")
        assertEquals("answer", messageAnswer(raw))
        assertEquals("thinking", messageThought(raw))
        assertEquals("answer", agoraMessage(raw).text)
        assertEquals("thought", agoraMessage(raw).segments!!.first().type)
    }
    @Test fun completedToolResultRemovesApprovalWithoutInventingExecution() {
        val pending = obj("""{"output":[{"type":"function_call","call_id":"one","status":"requires_approval","name":"shell"}]}""")
        assertEquals(1, pendingCalls(pending).size)
        val completed = obj("""{"output":[{"type":"function_call","call_id":"one","status":"requires_approval"},{"type":"function_call_output","call_id":"one"}]}""")
        assertTrue(pendingCalls(completed).isEmpty())
    }
    @Test fun modelAndKnowledgeListShapesAreSupported() {
        assertEquals("My model", OwuApi.choices(obj("""{"data":[{"id":"m","name":"My model","info":{"anything":true}}]}""")).single().name)
        assertEquals("Knowledge", OwuApi.choices(obj("""{"items":[{"id":"k","name":"Knowledge"}],"total":1}""")).single().name)
    }
    @Test fun streamSupportsThoughtsSnapshotsAndErrors() {
        val delta = parseStreamDelta(obj("""{"choices":[{"delta":{"content":"hello","reasoning_content":"think"}}]}"""))
        assertEquals("hello", delta.content); assertEquals("think", delta.thought)
        assertTrue(parseStreamDelta(obj("""{"output":[],"done":true}""")).done)
        assertEquals("upstream failed", parseStreamDelta(obj("""{"error":{"message":"upstream failed"}}""")).error)
    }
}
