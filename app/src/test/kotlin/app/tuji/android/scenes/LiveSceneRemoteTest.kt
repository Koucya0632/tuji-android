package app.tuji.android.scenes

import app.tuji.android.core.network.ApiError
import app.tuji.android.core.network.TujiJson
import app.tuji.android.core.scenes.RemoteSceneIndex
import app.tuji.android.core.scenes.SceneId
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSceneRemoteTest {
    private val sha = "a".repeat(64)

    /** What `GET /api/scenes` sends (tuji-web lib/scenes/http.ts), with a field this app does not know. */
    private val wire = """
        {"channel":"draft","catalogRevision":12,"code":"1a2b3c4d",
         "filesBase":"https://cdn.example.com/storage/v1/object/public/scene-media/files",
         "updatedAt":"2026-12-15T00:00:00Z",
         "groups":[{"id":"money","title":{"zh-Hant":"錢","zh-Hans":"钱","en":"Money"},"scenes":["bank"]}],
         "scenes":[{"id":"bank","revision":2,"schemaVersion":3,"destination":"japan","package":"$sha.json","draft":true,"pushedBy":"x"}]}
    """

    private val published = RemoteSceneIndex("published", 3, null, "https://cdn.example.com/p", emptyList(), emptyList())
    private val draft = RemoteSceneIndex("draft", 9, "1a2b3c4d", "https://cdn.example.com/d", emptyList(), emptyList())

    private var server: HttpServer? = null

    @After fun stop() {
        server?.stop(0)
    }

    @Test fun `the server's catalogue decodes, extra fields and all`() {
        val index = TujiJson.decodeFromString(RemoteSceneIndex.serializer(), wire)
        assertEquals(listOf(SceneId("bank")), index.groups.single().scenes)
        val bank = index.entry(SceneId("bank"))!!
        assertEquals("$sha.json", bank.packageFile)
        assertTrue(bank.draft)
        assertEquals("draft", index.channel)
        assertEquals(12, index.catalogRevision)
        assertEquals("1a2b3c4d", index.code)
        val empty = TujiJson.decodeFromString(
            RemoteSceneIndex.serializer(),
            """{"channel":"published","catalogRevision":0,"filesBase":"https://x","groups":[],"scenes":[]}""",
        )
        assertTrue(empty.scenes.isEmpty())
    }

    @Test fun `a refused draft catalogue falls back to the published one`() = runTest {
        var asked = 0
        // Signed out (nothing is sent), and an account the server turns away.
        for (refusal in listOf(ApiError.NotAuthenticated, ApiError.Http(401, null), ApiError.Http(403, null))) {
            val remote = LiveSceneRemote(index = { asked++; published }, drafts = { throw refusal })
            assertEquals(published, remote.index())
        }
        assertEquals(3, asked)
        assertEquals(draft, LiveSceneRemote(index = { error("not asked") }, drafts = { draft }).index())
    }

    @Test fun `a draft catalogue that fails for the network is not swapped for the published one`() = runTest {
        val failures = listOf(IOException("offline"), ApiError.Http(503, null), ApiError.Http(404, null))
        for (failure in failures) {
            val remote = LiveSceneRemote(index = { error("not asked") }, drafts = { throw failure })
            val thrown = runCatching { remote.index() }.exceptionOrNull()
            assertTrue("got $thrown for $failure", thrown === failure)
        }
    }

    @Test fun `without drafts only the published catalogue is asked`() = runTest {
        assertEquals(published, LiveSceneRemote(index = { published }, drafts = null).index())
    }

    @Test fun `a file comes from the files base, and anything but 200 fails`() = runTest {
        val clip = "clip".toByteArray()
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { server = it }
        http.createContext("/files/$sha.mp3") { exchange ->
            exchange.sendResponseHeaders(200, clip.size.toLong())
            exchange.responseBody.use { it.write(clip) }
        }
        http.createContext("/files/") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        http.start()
        val base = "http://127.0.0.1:${http.address.port}/files"
        val remote = LiveSceneRemote(index = { published }, drafts = null)
        assertArrayEquals(clip, remote.file("$sha.mp3", base))
        val missing = runCatching { remote.file("${"b".repeat(64)}.mp3", base) }.exceptionOrNull()
        assertTrue("got $missing", missing is IOException)
        val outside = runCatching { remote.file("../x.mp3", base) }.exceptionOrNull()
        assertTrue("got $outside", outside is IllegalArgumentException)
    }
}
