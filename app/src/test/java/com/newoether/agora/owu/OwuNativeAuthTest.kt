package com.newoether.agora.owu

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.newoether.agora.auth.Pkce
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class OwuNativeAuthTest {
    private val sessionId = "1cda771c-a1a5-4de0-95ee-126d8dd3a2a2"
    @Test(timeout = 30_000) fun nativeLoginExchangesPkceCodeThroughServerSessionEndpoints() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"session_id":"$sessionId"}"""))
            server.enqueue(MockResponse().setBody("""{"token":"native-session","refresh_token":"native-refresh","expires_at":${System.currentTimeMillis() / 1000 + 900}}"""))
            server.start()
            val auth = OwuNativeAuth(ApplicationProvider.getApplicationContext<Application>())
            val result = async(Dispatchers.Default) { auth.authorize(OwuApi(OwuEndpoint.parse(server.url("/").toString()), "")) }
            val request = checkNotNull(server.takeRequest(10, TimeUnit.SECONDS))
            assertEquals("/api/v1/auths/sessions/requests", request.path)
            assertNull(request.getHeader("Authorization"))
            val init = wireJson.parseToJsonElement(request.body.readUtf8()).jsonObject
            val callback = init.string("redirect_uri").toHttpUrl().newBuilder()
                .addQueryParameter("state", init.string("state")).addQueryParameter("code", "one-time-code").build()
            withContext(Dispatchers.IO) { OkHttpClient().newCall(Request.Builder().url(callback).build()).execute().use { assertTrue(it.isSuccessful) } }
            assertEquals("native-session", result.await().string("token"))
            val exchange = checkNotNull(server.takeRequest(10, TimeUnit.SECONDS))
            assertEquals("/api/v1/auths/sessions/exchange", exchange.path)
            val body = wireJson.parseToJsonElement(exchange.body.readUtf8()).jsonObject
            assertEquals(sessionId, body.string("session_id"))
            assertEquals(init.string("redirect_uri"), body.string("redirect_uri"))
            assertEquals(init.string("code_challenge"), Pkce.challenge(body.string("code_verifier")))
        }
    }
    @Test(timeout = 30_000) fun mismatchedStateCannotExchangeAnAuthorizationCode() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"session_id":"$sessionId"}""")); server.start()
            val auth = OwuNativeAuth(ApplicationProvider.getApplicationContext<Application>())
            supervisorScope {
                val result = async(Dispatchers.Default) { auth.authorize(OwuApi(OwuEndpoint.parse(server.url("/").toString()), "")) }
                val request = checkNotNull(server.takeRequest(10, TimeUnit.SECONDS))
                val init = wireJson.parseToJsonElement(request.body.readUtf8()).jsonObject
                val callback = init.string("redirect_uri").toHttpUrl().newBuilder().addQueryParameter("state", "wrong-state")
                    .addQueryParameter("code", "one-time-code").build()
                withContext(Dispatchers.IO) { OkHttpClient().newCall(Request.Builder().url(callback).build()).execute().close() }
                try { result.await(); fail("must reject mismatched state") }
                catch (_: IllegalStateException) { assertEquals(1, server.requestCount) }
            }
        }
    }
}
