package com.newoether.agora.owu

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class OpenWebUiFoldersTest {
    private fun preferences(): SharedPreferences {
        val values = mutableMapOf<String, String>()
        val editor = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { instance, method, args ->
            when (method.name) {
                "putString" -> { values[args[0] as String] = args[1] as String; instance }
                "apply" -> null
                "commit" -> true
                else -> instance
            }
        }
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "edit" -> editor
                "getString" -> values[args[0] as String] ?: args[1]
                else -> null
            }
        } as SharedPreferences
    }

    @Test fun changingAccountOrServerDoesNotReuseMembershipOrExpansion() {
        val prefs = preferences()
        val store = OpenWebUiFolders(prefs)
        store.selectIdentity("server|alice")
        store.recordChat("local", "folder")
        store.selectIdentity("server|bob")
        assertTrue(store.state.value.chatFolders.isEmpty())
        store.selectIdentity("server|alice")
        assertEquals("folder", store.state.value.chatFolders["local"])
        store.reset()
        assertTrue(store.state.value.chatFolders.isEmpty())
    }

    @Test fun stalePollCannotUndoASuccessfulMove() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("[]").setBodyDelay(200, TimeUnit.MILLISECONDS))
            server.start()
            val store = OpenWebUiFolders(preferences()).also { it.selectIdentity("alice") }
            val poll = async(Dispatchers.IO) {
                store.refresh(OwuApi(OwuEndpoint.parse(server.url("/").toString()), "t"), mapOf("c" to "old")) { true }
            }
            assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
            store.recordChat("c", "new")
            poll.await()
            assertEquals("new", store.state.value.chatFolders["c"])
        }
    }

    @Test fun deniedRenameKeepsTheServerNameAndIsReported() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""[{"id":"f","name":"Original","write_access":true}]"""))
            server.enqueue(MockResponse().setResponseCode(403).setBody("""{"detail":"Access denied"}"""))
            server.start()
            val api = OwuApi(OwuEndpoint.parse(server.url("/").toString()), "t")
            val store = OpenWebUiFolders(preferences()).also { it.selectIdentity("alice") }
            store.refresh(api, emptyMap()) { true }
            try { store.rename(api, "f", "Changed") { true }; fail("must report rejection") }
            catch (error: OwuHttpException) { assertEquals(403, error.status) }
            assertEquals("Original", store.state.value.folders.single().name)
        }
    }

    @Test fun expansionIsSavedOnlyAfterTheServerAcceptsIt() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("{}"))
            server.start()
            val prefs = preferences()
            val store = OpenWebUiFolders(prefs).also { it.selectIdentity("alice") }
            store.expand(OwuApi(OwuEndpoint.parse(server.url("/").toString()), "t"), "f", true) { true }
            assertTrue(OpenWebUiFolders(prefs).also { it.selectIdentity("alice") }.state.value.isExpanded("f"))
        }
    }

    @Test fun expansionAppliesLocallyBeforeTheServerResponds() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("{}").setBodyDelay(300, TimeUnit.MILLISECONDS))
            server.start()
            val store = OpenWebUiFolders(preferences()).also { it.selectIdentity("alice") }
            store.setExpanded("f", true)
            assertTrue(store.state.value.isExpanded("f"))
            store.persistExpanded(OwuApi(OwuEndpoint.parse(server.url("/").toString()), "t"), "f", true) { true }
            assertTrue(store.state.value.isExpanded("f"))
        }
    }
}
