package io.github.luohan.owu

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource

class OwuSocketJourneyTest {
    @get:Rule(order = 0) val reset = object : ExternalResource() {
        override fun before() {
            InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("owu", 0).edit().clear().commit()
            OkHttpClient().newCall(Request.Builder().url("http://127.0.0.1:8089/test/reset").build()).execute().close()
        }
    }
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Test fun socketRunAndNativeQuestionCompleteWithoutLocalToolExecution() {
        compose.onNodeWithTag("server").performTextReplacement("http://127.0.0.1:8089")
        compose.onNodeWithTag("email").performTextInput("fixture@example.org")
        compose.onNodeWithTag("password").performTextInput("fixture")
        compose.onNodeWithTag("login").performScrollTo().performClick()
        compose.waitUntil(15000) { compose.onAllNodesWithText("Open WebUI · 已连接").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("对话列表").performClick()
        compose.onNodeWithText("Socket.IO 网页对话").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText("之前的回答").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("composer").performTextInput("继续")
        compose.onNodeWithTag("send").performClick()
        compose.waitUntil(15000) { compose.onAllNodesWithText("这次希望怎样回答？").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("简洁回答").performClick()
        compose.onNodeWithText("提交回答").performClick()
        compose.waitUntil(15000) { compose.onAllNodesWithText("Socket.IO 原生续聊成功").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("停止回复").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Socket.IO 原生续聊成功").assertIsDisplayed()
    }
}
