package io.github.luohan.owu

import io.github.luohan.owu.data.*
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class OwuApiTest {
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
