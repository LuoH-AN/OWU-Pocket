package com.newoether.agora.owu


import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class OwuApiTest {
    @Test fun modelDiscoveryUsesSelectedMachineChatAndDirectory() = runBlocking {
        MockWebServer().use { server ->
            repeat(2) { server.enqueue(MockResponse().setBody("""{"data":[]}""")) }
            server.start()
            val api = OwuApi(OwuEndpoint.parse(server.url("/owu/").toString()), "t")
            api.models("telegram", "chat1", "/work/my project")
            val request = server.takeRequest()
            assertEquals("/owu/api/models", request.requestUrl!!.encodedPath)
            assertEquals("telegram", request.requestUrl!!.queryParameter("machine_id"))
            assertEquals("chat1", request.requestUrl!!.queryParameter("chat_id"))
            assertEquals("/work/my project", request.requestUrl!!.queryParameter("cwd"))
            api.models("", "chat1", "/old")
            assertEquals("/owu/api/models", server.takeRequest().path)
        }
    }

    @Test fun changingDirectoryPostsToTheSelectedChatSession() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"cwd":"/work/app","root":"/work"}"""))
            server.start()
            val api = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "t")
            assertEquals("/work/app", api.setMachineDirectory("template:work", "/work/app", "chat1").cwd)
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/v1/machines/template%3Awork/chats/chat1/files/cwd", request.path)
            assertEquals("/work/app", wireJson.parseToJsonElement(request.body.readUtf8()).jsonObject.string("path"))
        }
    }

    @Test fun folderChatEndpointDoesNotNeedFolderIdsInTitleRows() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""[{"id":"inside","title":"Inside"}]"""))
            server.enqueue(MockResponse().setBody("""[{"id":"next","title":"Next"}]"""))
            server.start()
            val api = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "t")
            assertEquals("inside", api.folderChats("f").single().id)
            assertEquals("next", api.folderChats("f", page = 2).single().id)
            assertEquals("/api/v1/chats/folder/f/list?page=1&sort_by=updated_at", server.takeRequest().path)
            assertEquals("/api/v1/chats/folder/f/list?page=2&sort_by=updated_at", server.takeRequest().path)
        }
    }

    @Test fun sharedFolderChatsReadChatsEnvelope() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"chats":[{"id":"shared","title":"Shared","updated_at":1}],"folder_permission":"read","total":1,"has_more":false}"""))
            server.start()
            val api = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "t")
            assertEquals("shared", api.folderChats("f", shared = true).single().id)
            assertEquals("/api/v1/folders/f/shared/chats?page=1&sort_by=updated_at", server.takeRequest().path)
        }
    }

    @Test fun pinnedChatsUseDedicatedEndpoint() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""[{"id":"pinned","title":"Pinned","updated_at":1}]"""))
            server.start()
            val api = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "t")
            assertEquals("pinned", api.pinnedChats().single().id)
            assertEquals("/api/v1/chats/pinned", server.takeRequest().path)
        }
    }

    @Test fun machineDirectoryAndListingUseTerminalProxyRoutes() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"cwd":"/work/project","home":"/home/u","root":"/work"}"""))
            server.enqueue(MockResponse().setBody("""{"entries":[{"name":"src","type":"directory"},{"name":"a.txt","type":"file"}],"writable":true}"""))
            server.start()
            val api = OwuApi(OwuEndpoint.parse(server.url("/owu/").toString()), "t")
            val cwd = api.machineDirectory("m1", "chat1")
            assertEquals("/work/project", cwd.cwd)
            assertEquals("/home/u", cwd.home)
            assertEquals("/work", cwd.root)
            val listing = api.machineDirectories("m1", "/work/project", "chat1")
            assertEquals(listOf("src"), listing.directories)
            assertEquals(true, listing.writable)
            val requests = (1..2).map { server.takeRequest() }
            assertEquals("/owu/api/v1/machines/m1/chats/chat1/files/cwd", requests[0].path)
            assertEquals("/owu/api/v1/machines/m1/chats/chat1/files/list", requests[1].requestUrl?.encodedPath)
            assertEquals("/work/project", requests[1].requestUrl?.queryParameter("directory"))
        }
    }

    @Test fun foldersUseNativeFormsAndMovingOutSendsJsonNull() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"id":"f","name":"Work","parent_id":"parent"}"""))
            server.enqueue(MockResponse().setBody("{}"))
            server.enqueue(MockResponse().setBody("{}"))
            server.enqueue(MockResponse().setBody("""{"id":"c","folder_id":null,"chat":{}}"""))
            server.start()
            val api = OwuApi(OwuEndpoint.parse(server.url("/owu/").toString()), "token")
            assertEquals("parent", api.createFolder("Work", "parent").parentId)
            api.renameFolder("f", "Renamed")
            api.expandFolder("f", true)
            assertNull(api.moveChat("c", null).raw["folder_id"]?.takeUnless { it == JsonNull })
            val requests = (1..4).map { server.takeRequest() }
            assertEquals(listOf("/owu/api/v1/folders/", "/owu/api/v1/folders/f/update", "/owu/api/v1/folders/f/update/expanded",
                "/owu/api/v1/chats/c/folder"), requests.map { it.path })
            assertEquals(listOf("POST", "POST", "POST", "POST"), requests.map { it.method })
            assertTrue(requests.all { it.getHeader("Authorization") == "Bearer token" })
            assertEquals(JsonNull, wireJson.parseToJsonElement(requests.last().body.readUtf8()).jsonObject["folder_id"])
        }
    }
    @Test fun chatPaginationIncludesFoldersBeyondTheOldTwentyPageLimit() = runBlocking {
        MockWebServer().use { server ->
            (1..21).forEach { server.enqueue(MockResponse().setBody("""[{"id":"c$it","title":"Chat","folder_id":"f"}]""")) }
            server.enqueue(MockResponse().setBody("[]"))
            server.start()
            val rows = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "t").allChats()
            assertEquals(21, rows.size)
            assertEquals("f", rows.last().raw.string("folder_id"))
            assertTrue((1..22).map { server.takeRequest().path!! }.all { it.contains("include_folders=true") })
        }
    }
    @Test fun serverIgnoringPaginationDoesNotLoopForever() = runBlocking {
        MockWebServer().use { server ->
            repeat(2) { server.enqueue(MockResponse().setBody("""[{"id":"same","title":"Chat"}]""")) }
            server.start()
            assertEquals(1, OwuApi(OwuEndpoint.parse(server.url("/").toString()), "t").allChats().size)
            assertEquals(2, server.requestCount)
        }
    }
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
