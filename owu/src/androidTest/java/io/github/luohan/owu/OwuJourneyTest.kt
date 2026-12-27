package io.github.luohan.owu

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import io.github.luohan.owu.data.*
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import java.io.File

class OwuJourneyTest {
    @get:Rule(order = 0) val reset = object : ExternalResource() {
        override fun before() { InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("owu", 0).edit().clear().commit() }
    }
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    private var chat = wireJson.parseToJsonElement("""{"id":"c","title":"网页端已有对话","write_access":true,"run_ids":[],"chat":{"models":["test-model"],"history":{"currentId":"a","messages":{"u":{"id":"u","parentId":null,"role":"user","content":"网页端的问题"},"a":{"id":"a","parentId":"u","role":"assistant","content":"网页端的回复","done":true}}}}}""").jsonObject
    private fun response(value: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(value)
    @Test fun loginOpenWebHistoryAndContinueChat() {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = synchronized(this) {
                    val path = request.path.orEmpty()
                    when {
                        path == "/api/v1/auths/signin" -> response("""{"token":"fixture-session","id":"test","name":"测试用户"}""")
                        path == "/api/v1/auths/" -> response("""{"id":"test","name":"测试用户","email":"test@example.org"}""")
                        path == "/api/version" -> response("""{"version":"0.14.3"}""")
                        path.startsWith("/api/models") -> response("""{"data":[{"id":"test-model","name":"测试模型"}]}""")
                        path.startsWith("/api/v1/machines") || path.startsWith("/api/v1/tools") -> response("[]")
                        path.startsWith("/api/v1/chats/?") -> response("""[{"id":"c","title":"网页端已有对话"}]""")
                        path == "/api/v1/chats/c" && request.method == "GET" -> response(chat.toString())
                        path == "/api/v1/chats/c" && request.method == "POST" -> {
                            val patch = wireJson.parseToJsonElement(request.body.readUtf8()).jsonObject.obj("chat")
                            chat = JsonObject(chat + ("chat" to JsonObject(chat.obj("chat") + patch)))
                            response(chat.toString())
                        }
                        path == "/api/chat/completions" -> MockResponse().setHeader("Content-Type", "text/event-stream")
                            .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"来自 OWU 的新回复\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n")
                        else -> MockResponse().setResponseCode(404).setBody("{}")
                    }
                }
            }
            server.start()
            screenshot("01-login")
            compose.onNodeWithTag("server").performTextReplacement(server.url("/").toString())
            compose.onNodeWithTag("email").performTextInput("test@example.org")
            compose.onNodeWithTag("password").performTextInput("fixture-password")
            compose.onNodeWithTag("login").performScrollTo().performClick()
            compose.waitUntil(15000) { compose.onAllNodesWithContentDescription("对话列表").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("对话列表").performClick()
            compose.onNodeWithText("网页端已有对话").performClick()
            compose.waitUntil(15000) { compose.onAllNodesWithText("网页端的回复").fetchSemanticsNodes().isNotEmpty() }
            screenshot("02-history")
            compose.onNodeWithTag("composer").performTextInput("继续")
            compose.onNodeWithTag("send").performClick()
            compose.waitUntil(25000) { compose.onAllNodesWithText("来自 OWU 的新回复").fetchSemanticsNodes().isNotEmpty() }
            compose.waitUntil(15000) { compose.onAllNodesWithContentDescription("停止回复").fetchSemanticsNodes().isEmpty() }
            screenshot("03-chat")
            org.junit.Assert.assertEquals("来自 OWU 的新回复", OwuChat.parse(chat).branch().last().let(::messageAnswer))
        }
    }
    private fun screenshot(name: String) {
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val file = File(instrumentation.targetContext.getExternalFilesDir(null), "screenshots/$name.png")
        file.parentFile!!.mkdirs()
        instrumentation.uiAutomation.takeScreenshot().let { bitmap -> file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle() }
    }
}
