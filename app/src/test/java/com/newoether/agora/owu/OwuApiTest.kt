package com.newoether.agora.owu


import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class OwuApiTest {
    @Test fun humanSessionRequirementIsNotMisreportedAsApiScopeRestriction() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(403).setBody("""{"detail":"A human session is required."}"""))
            server.start()
            try { OwuApi(OwuEndpoint.parse(server.url("/").toString()), "sk-test").user(); fail("must require human session") }
            catch (error: OwuHttpException) {
                assertTrue(error.requiresHumanSession)
                assertTrue(error.message!!.contains("网页登录授权"))
                assertTrue(error.message!!.contains("/api/v1/auths/"))
            }
        }
    }
    @Test fun compactFetchesServerCheckpointWithoutStartingAnotherChatTurn() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"ok":true,"compacted":true,"summary_chars":4}"""))
            server.enqueue(MockResponse().setBody("""{"id":"c","chat":{"history":{"currentId":"a","messages":{"u":{"role":"user","content":"question"},"a":{"role":"assistant","parentId":"u","contextSummary":"真实摘要"}}}}}"""))
            server.start()
            val api = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "test-token")
            assertEquals("真实摘要", api.compactSummary("c", "model"))
            val compact = server.takeRequest()
            assertEquals("POST", compact.method)
            assertEquals("/api/v1/chats/c/compact", compact.path)
            assertEquals("Bearer test-token", compact.getHeader("Authorization"))
            assertEquals("model", wireJson.parseToJsonElement(compact.body.readUtf8()).jsonObject.string("model"))
            assertEquals("/api/v1/chats/c", server.takeRequest().path)
            assertEquals(2, server.requestCount)
        }
    }
    @Test fun disabledCompactionDoesNotFabricateASummary() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"ok":true,"compacted":false,"reason":"disabled"}"""))
            server.start()
            try {
                OwuApi(OwuEndpoint.parse(server.url("/").toString()), "t").compactSummary("c", "m")
                fail("must reject disabled compaction")
            } catch (error: IllegalStateException) {
                assertTrue(error.message!!.contains("服务端启用"))
                assertEquals(1, server.requestCount)
            }
        }
    }
    @Test fun authenticatedModelDiscoveryIncludesMachineAndIgnoresMetadata() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"data":[{"id":"agent:host:codex:model","name":"Codex","info":{}}]}"""))
            server.start()
            val api = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "test-token")
            assertEquals("Codex", api.models("host").single().name)
            val request = server.takeRequest()
            assertEquals("/api/models?machine_id=host", request.path)
            assertEquals("Bearer test-token", request.getHeader("Authorization"))
        }
    }
    @Test fun fragmentedUtf8AndMultilineSseAreDecodedUntilDone() = runBlocking {
        MockWebServer().use { server ->
            val body = "data:{\"choices\":[{\"delta\":{\"content\":\"你好\"}}]}\n\n" +
                "data: {\"choices\":\n" + "data: [{\"delta\":{\"content\":\" 🌏\"}}]}\n\n" + "data: [DONE]\n\n"
            server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(body).throttleBody(5, 1, java.util.concurrent.TimeUnit.MILLISECONDS))
            server.start()
            val api = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "test-token")
            val frames = api.completion(jsonObject("model" to "m".j())).toList()
            assertEquals("你好 🌏", frames.joinToString("") { parseStreamDelta(it).content })
            assertTrue(frames.last().flag("done"))
        }
    }
    @Test fun asyncRunReceiptIsNotTreatedAsAnswerText() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("""{"status":true,"chat_id":"c","run_ids":["r"]}""")); server.start()
            val frames = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "t").completion(JsonObject(emptyMap())).toList()
            assertEquals("r", frames.single().array("run_ids").single().jsonPrimitive.content)
            assertEquals("", parseStreamDelta(frames.single()).content)
        }
    }
    @Test fun terminalSseWithoutTrailingNewlineStillCompletes() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody("data: [DONE]")); server.start()
            val frames = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "t").completion(JsonObject(emptyMap())).toList()
            assertTrue(frames.single().flag("done"))
        }
    }
    @Test fun rejectedApiKeyProducesActionablePermissionError() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(403).setBody("""{"detail":"Access prohibited"}""")); server.start()
            try { OwuApi(OwuEndpoint.parse(server.url("/").toString()), "t").user(); fail("must reject") }
            catch (error: OwuHttpException) { assertEquals(403, error.status); assertTrue(error.message!!.contains("API Key")) }
        }
    }
}
