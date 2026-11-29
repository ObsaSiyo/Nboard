package com.nboard.ime

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class GifFeatureTest {
    private val item = GifItem("id1", "Dancing", "https://media1.giphy.com/a.gif", "https://media1.giphy.com/b.gif")

    @Test fun changingCredentialsDiscardsOldResultsAndRemovalClearsTheStoredKey() = runBlocking {
        val fetching = reduceGif(GifState(configured = true, query = "cats"), GifAction.Search).state
        val changing = reduceGif(fetching, GifAction.ChangeKey).state
        assertFalse(changing.configured)
        assertEquals(changing, reduceGif(changing,
            GifAction.PageLoaded(fetching.requestId, 0, GifPage(listOf(item), null))).state)
        var saved = "old-key"
        val ports = GifPorts({ saved }, { saved = it }, { _, _, _ -> error("Unexpected search") },
            { null }, { _, _ -> error("Unexpected insertion") })
        val removing = reduceGif(changing, GifAction.RemoveKey)
        val result = reduceGif(removing.state, runGifEffect(removing.effects.single(), ports)).state
        assertEquals("", saved)
        assertFalse(result.configured)
        assertNull(result.error)
    }

    @Test fun explicitSearchAndStaleResponse() {
        val configured = GifState(configured = true, query = "funny cats")
        val first = reduceGif(configured, GifAction.Search)
        assertEquals("funny cats", (first.effects.single() as GifEffect.Fetch).query)
        val second = reduceGif(first.state.copy(query = "dogs"), GifAction.Search)
        assertEquals(second.state, reduceGif(second.state, GifAction.PageLoaded(first.state.requestId, 0, GifPage(listOf(item), null))).state)
        val shown = reduceGif(second.state, GifAction.PageLoaded(second.state.requestId, 0, GifPage(listOf(item), 20)))
        assertEquals(listOf(item), shown.state.items)
        assertEquals(20, shown.state.nextOffset)
        assertEquals(20, (reduceGif(shown.state, GifAction.More).effects.single() as GifEffect.Fetch).offset)
    }

    @Test fun noAutomaticSearchOrEditorTextLeakAndInsertionGuard() = runBlocking {
        val editor = FeatureEditorSnapshot(12, "private text", "", "")
        var inserted: FeatureEditorSnapshot? = null
        val ports = GifPorts({ "key" }, {}, { _, _, _ -> GifPage(emptyList(), null) },
            { editor }, { snapshot, _ -> inserted = snapshot; false })
        assertTrue(reduceGif(GifState(), GifAction.QueryChanged("cats")).effects.isEmpty())
        val picked = reduceGif(GifState(items = listOf(item)), GifAction.Choose(item.id))
        val result = runGifEffect(picked.effects.single(), ports) as GifAction.Inserted
        assertEquals(editor, inserted)
        assertTrue(result.error!!.contains("cannot accept GIFs"))
        assertEquals(picked.state, reduceGif(picked.state, GifAction.Inserted(result.insertId - 1, null)).state)
    }

    @Test fun parsesGiphyPaginationAndPreservesReturnedOrder() {
        val json = """{"data":[{"id":"a","title":"First","images":{"fixed_width":{"url":"https://media1.giphy.com/a.gif"},"downsized":{"url":"https://media.giphy.com/b.gif"}}},{"id":"b","title":"Second","images":{"fixed_width":{"url":"https://media.giphy.com/c.gif"},"downsized":{"url":"https://media2.giphy.com/d.gif"}}}],"pagination":{"offset":0,"count":2,"total_count":30}}"""
        val page = parseGiphyPage(json, 0, 4999)
        assertEquals(listOf("a", "b"), page.items.map { it.id })
        assertEquals(2, page.nextOffset)
        assertFalse(isGiphyMediaUrl("http://media.giphy.com/x.gif"))
        assertFalse(isGiphyMediaUrl("https://media.giphy.com.evil.test/x.gif"))
    }

    @Test fun mockWebServerReceivesOnlyExplicitQueryAndKey() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"data":[],"pagination":{"offset":0,"count":0}}"""))
            server.start()
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().url(chain.request().url.newBuilder()
                    .scheme("http").host(server.hostName).port(server.port).build()).build())
            }.build()
            assertEquals(emptyList<GifItem>(), fetchGiphyPage("user-key", "a & b", 0, client).items)
            val request = server.takeRequest()
            assertEquals("/v1/gifs/search", request.requestUrl!!.encodedPath)
            assertEquals("a & b", request.requestUrl!!.queryParameter("q"))
            assertEquals("user-key", request.requestUrl!!.queryParameter("api_key"))
            assertNull(request.requestUrl!!.queryParameter("editor"))
        }
    }

    @Test fun streamsValidatedGifWithoutPersistingIt() {
        MockWebServer().use { server ->
            server.start()
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().url(chain.request().url.newBuilder()
                    .scheme("http").host(server.hostName).port(server.port).build()).build())
            }.build()
            val output = ByteArrayOutputStream()
            server.enqueue(MockResponse().addHeader("Content-Type", "image/gif").setBody("GIF89a-body"))
            streamGiphyGif(item.mediaUrl, output, client)
            assertEquals("GIF89a-body", output.toString("UTF-8"))
            assertEquals("/b.gif", server.takeRequest().path)
            server.enqueue(MockResponse().addHeader("Content-Type", "text/html").setBody("GIF89a"))
            assertFailsStream(client)
            server.enqueue(MockResponse().addHeader("Content-Type", "image/gif").setBody("not a gif"))
            assertFailsStream(client)
            server.enqueue(MockResponse().addHeader("Content-Type", "image/gif")
                .setBody("GIF89a" + "x".repeat(5 * 1024 * 1024)))
            assertFailsStream(client)
        }
    }

    @Test fun rejectsUnsafeMediaBeforeNetworkRequest() {
        try { streamGiphyGif("https://media.giphy.com.evil.test/steal", ByteArrayOutputStream()); fail("Accepted unsafe host") }
        catch (_: IOException) { }
    }

    private fun assertFailsStream(client: OkHttpClient) {
        try { streamGiphyGif(item.mediaUrl, ByteArrayOutputStream(), client); fail("Unsafe GIF accepted") }
        catch (_: IOException) { }
    }
}
