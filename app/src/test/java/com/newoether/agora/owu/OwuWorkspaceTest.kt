package com.newoether.agora.owu

import com.newoether.agora.model.ContextBudget
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class OwuWorkspaceTest {
    @Test fun customBudgetAboveOneMillionReachesTheServerWithoutLosingOtherParameters() {
        val stored = jsonObject("temperature" to JsonPrimitive(0.5), "custom_params" to jsonObject("x" to "keep".j()))
        val patch = owuContextPatch(jsonObject("params" to stored), 4_194_304, 90)
        assertEquals(3_774_873, patch.obj("params")["compact_token_threshold"]?.jsonPrimitive?.int)
        assertEquals(stored["custom_params"], patch.obj("params")["custom_params"])
        assertEquals(4_194_304, patch.obj("agora_context")["budget"]?.jsonPrimitive?.int)
    }
    @Test fun followingServerClearsOnlyAnUnchangedClientThreshold() {
        val client = owuContextPatch(JsonObject(emptyMap()), 2_097_152, 90)
        val cleared = owuContextPatch(client, null, 90)
        assertEquals(JsonNull, cleared.obj("params")["compact_token_threshold"])
        val webEdit = JsonObject(client + ("params" to jsonObject("compact_token_threshold" to JsonPrimitive(100_000))))
        assertEquals(100_000, owuContextPatch(webEdit, null, 90).obj("params")["compact_token_threshold"]?.jsonPrimitive?.int)
        assertTrue(owuContextPatch(jsonObject("params" to jsonObject("compact_token_threshold" to JsonPrimitive(200_000))), null, 90).isEmpty())
    }
    @Test fun serverUsageKeepsActualThresholdAndEstimateSource() {
        val usage = OwuContextUsage.parse(jsonObject("tokens" to JsonPrimitive(2_000_000), "threshold" to JsonPrimitive(3_000_000), "source" to "estimated".j()))!!
        assertEquals(2_000_000, usage.tokens); assertEquals(3_000_000, usage.threshold); assertTrue(usage.estimated)
        assertNull(OwuContextUsage.parse(jsonObject("tokens" to JsonPrimitive(-1), "threshold" to JsonPrimitive(100))))
        assertEquals(1_932_735_282, ContextBudget.threshold(Int.MAX_VALUE, 90))
    }
    @Test fun knowledgeSelectionPreservesUploadedFilesAndExplicitEmptyChoice() {
        val upload = jsonObject("type" to "file".j(), "id" to "upload".j(), "name" to "report.pdf".j())
        val old = jsonObject("type" to "collection".j(), "id" to "old".j())
        val files = JsonArray(listOf(upload, old))
        val selected = OwuExecutionSettings(knowledgeIds = listOf("new")).patch(files).array("files")
        assertEquals(upload, selected[0]); assertEquals("new", selected[1].jsonObject.string("id"))
        assertEquals(JsonArray(listOf(upload)), OwuExecutionSettings(knowledgeIds = emptyList()).patch(files)["files"])
        val metadata = JsonObject(old + ("custom" to jsonObject("keep" to JsonPrimitive(true))))
        assertEquals(JsonArray(listOf(upload, metadata)), OwuExecutionSettings(knowledgeIds = listOf("old")).patch(JsonArray(listOf(upload, metadata)))["files"])
    }
    @Test fun modelSourceUsesMetadataAndDoesNotGuessFromOrdinaryIds() {
        assertEquals("my-codex-model", OwuChoice("my-codex-model", "my-codex-model").displayName())
        assertEquals("Model · Codex", OwuChoice("agent:host:codex:model", "Model", jsonObject("agent" to jsonObject("provider" to "codex".j()))).displayName())
        assertEquals("Codex Model", OwuChoice("agent", "Codex Model", jsonObject("agent" to jsonObject("provider" to "codex".j()))).displayName())
    }
    @Test fun serverCheckpointsRetainTheActualBranchAfterCompaction() {
        val raw = wireJson.parseToJsonElement("""{"id":"chat","chat":{"history":{"currentId":"b","messages":{
            "u":{"role":"user","content":"Old"},"a":{"role":"assistant","parentId":"u","content":"Summary","contextSummary":"Checkpoint"},
            "b":{"role":"user","parentId":"a","content":"New"}}}}}""").jsonObject
        assertEquals(setOf("a", "b"), OwuChat.parse(raw).contextMessageIds())
    }
    @Test fun functionManagementIsAdminOnlyAndToolsHonorWriteAccess() {
        val user = OwuAccount("u", "User", "", "", "", "user", permissions = jsonObject("workspace" to jsonObject("tools" to JsonPrimitive(true))))
        assertTrue(user.canCreate(OwuResourceKind.TOOLS)); assertFalse(user.canCreate(OwuResourceKind.FUNCTIONS))
        val shared = OwuResource(OwuResourceKind.TOOLS, jsonObject("id" to "tool".j(), "user_id" to "someone".j(), "write_access" to JsonPrimitive(false)))
        assertFalse(shared.writable(user)); assertFalse(shared.writable(user.copy(role = "admin")))
    }
    @Test fun toolEditsPreservePermissionsAndUnknownMetadata() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"id":"tool","name":"Updated","is_active":true}"""))
            server.start()
            val api = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "fixture")
            val grants = JsonArray(listOf(jsonObject("principal_id" to "team".j(), "permission" to "read".j())))
            val original = OwuResource(OwuResourceKind.TOOLS, jsonObject("id" to "tool".j(), "access_grants" to grants, "meta" to jsonObject("manifest" to jsonObject("keep" to JsonPrimitive(true)))))
            api.saveResource(OwuResourceKind.TOOLS, original, "", "Updated", "Description", "class Tools: pass")
            val request = server.takeRequest(); assertEquals("/api/v1/tools/id/tool/update", request.path)
            val body = wireJson.parseToJsonElement(request.body.readUtf8()).jsonObject
            assertEquals(grants, body["access_grants"]); assertTrue(body.obj("meta").obj("manifest").flag("keep"))
            assertEquals("class Tools: pass", body.string("content"))
        }
    }
    @Test fun permissionFailureDoesNotPretendToSaveOrRetry() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(403).setBody("""{"detail":"Permission denied"}"""))
            server.start()
            val api = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "fixture")
            try { api.saveResource(OwuResourceKind.FUNCTIONS, null, "test", "Test", "", "class Filter: pass"); fail("must report permission failure") }
            catch (error: OwuHttpException) { assertEquals(403, error.status); assertEquals("Permission denied", error.message) }
            assertEquals(1, server.requestCount)
        }
    }
    @Test fun skillsPaginationIncludesLaterPagesAndInactiveResources() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"items":[{"id":"a","name":"A","is_active":true}],"total":2}"""))
            server.enqueue(MockResponse().setBody("""{"items":[{"id":"b","name":"B","is_active":false}],"total":2}"""))
            server.enqueue(MockResponse().setBody("""{"items":[],"total":2}"""))
            server.start()
            val api = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "fixture")
            val rows = api.resources(OwuResourceKind.SKILLS, false)
            assertEquals(listOf("a", "b"), rows.map { it.id }); assertFalse(rows.last().active)
            assertEquals("/api/v1/skills/list?page=1", server.takeRequest().path)
            assertEquals("/api/v1/skills/list?page=2", server.takeRequest().path)
        }
    }
    @Test fun serverConfigUpdatePreservesUnrelatedControls() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"CONTEXT_COMPACTION_TOKEN_CAP":80000,"ENABLE_TOOLS":true}"""))
            server.enqueue(MockResponse().setBody("""{"CONTEXT_COMPACTION_TOKEN_CAP":4000000,"ENABLE_TOOLS":true}"""))
            server.start()
            OwuApi(OwuEndpoint.parse(server.url("/").toString()), "fixture").updateChatConfig(jsonObject("CONTEXT_COMPACTION_TOKEN_CAP" to JsonPrimitive(4_000_000)))
            assertEquals("GET", server.takeRequest().method)
            val request = server.takeRequest(); assertEquals("POST", request.method)
            val body = wireJson.parseToJsonElement(request.body.readUtf8()).jsonObject
            assertEquals(4_000_000, body["CONTEXT_COMPACTION_TOKEN_CAP"]?.jsonPrimitive?.int); assertTrue(body.flag("ENABLE_TOOLS"))
        }
    }
}
