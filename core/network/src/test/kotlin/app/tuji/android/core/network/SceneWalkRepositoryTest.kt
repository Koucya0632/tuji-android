package app.tuji.android.core.network

import app.tuji.android.core.model.SceneWalkEntry
import app.tuji.android.core.model.WalkSupport
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneWalkRepositoryTest {
    private val summary = """{"id":"w1","sceneId":"s","sceneTitle":"T","routeId":"r","routeTitle":"R","status":"active","createdAt":"a","updatedAt":"b","answers":0,"spent":0}"""
    private val state = """{"walk":$summary,"partner":"staff","intent":"i","messages":[],"needsOpening":true,"assistsLeft":2,
        "offer":{"minPoints":1,"maxPoints":5,"available":9},"recap":{"listening":[],"screen":[]}}"""
    private val list = """{"walks":[$summary],"offer":{"minPoints":1,"maxPoints":5,"available":9}}"""
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")

    private object SignedIn : AccessTokenProvider {
        override suspend fun validAccessToken() = "t"
        override suspend fun refreshedAccessToken(rejected: String?) = "t"
        override val isSignedIn = true
    }

    private class Call(val method: String, val path: String, val query: String, val body: String)

    private fun repo(calls: MutableList<Call>, reply: (String, String) -> String): SceneWalkRepository {
        val engine = MockEngine { request ->
            val body = String(request.body.toByteArray())
            calls += Call(request.method.value, request.url.encodedPath, request.url.encodedQuery, body)
            respond(reply(request.method.value, request.url.encodedPath), HttpStatusCode.OK, headers)
        }
        return SceneWalkRepository(TujiApiClient("https://example.test", SignedIn, engine))
    }

    private fun io.ktor.http.content.OutgoingContent.toByteArray(): ByteArray =
        (this as? io.ktor.http.content.OutgoingContent.ByteArrayContent)?.bytes() ?: ByteArray(0)

    @Test fun `each call uses the server's method and path`() = runTest {
        val calls = mutableListOf<Call>()
        val repo = repo(calls) { method, path ->
            when {
                path.endsWith("/stop") -> """{"stopped":true}"""
                method == "DELETE" -> "{}"
                path == "/api/scene-walk" && method == "GET" -> list
                else -> state
            }
        }
        repo.list("zh-Hant")
        repo.start("r1", "en", "konbini", 2, SceneWalkEntry.Done, fresh = false)
        repo.read("w1", "en")
        repo.delete("w1")
        repo.opening("w1", "r2", "en")
        repo.reply("w1", "r3", "en", "はい", "m1", listOf(WalkSupport.Again))
        repo.express("w1", "r4", "en", "idea")
        assertTrue(repo.stop("w1", "r5"))
        repo.end("w1", "r6", "en")

        val seen = calls.map { "${it.method} ${it.path}${if (it.query.isEmpty()) "" else "?" + it.query}" }
        assertEquals(
            listOf(
                "GET /api/scene-walk?uiLanguage=zh-Hant",
                "POST /api/scene-walk",
                "GET /api/scene-walk/w1?uiLanguage=en",
                "DELETE /api/scene-walk/w1",
                "POST /api/scene-walk/w1/opening",
                "POST /api/scene-walk/w1/reply",
                "POST /api/scene-walk/w1/express",
                "POST /api/scene-walk/w1/stop",
                "POST /api/scene-walk/w1/end",
            ),
            seen,
        )
        assertTrue(calls[1].body.contains("\"entry\":\"done\""))
        assertTrue(calls[5].body.contains("\"support\":[\"again\"]"))
        assertTrue(calls[6].body.contains("\"idea\":\"idea\""))
        assertEquals("""{"requestId":"r5"}""", calls[7].body)
    }

    @Test fun `stop says whether the server stopped it`() = runTest {
        val repo = repo(mutableListOf()) { _, _ -> """{"stopped":false}""" }
        assertFalse(repo.stop("w1", "r"))
    }

    @Test fun `generating calls wait longer than reading`() {
        val read = AssistantEndpoint.SceneWalk("w1", "en").descriptor.policy
        assertTrue(AssistantEndpoint.SceneWalkStart.descriptor.policy.timeoutMillis > read.timeoutMillis)
        assertTrue(AssistantEndpoint.SceneWalkAction("w1", "reply").descriptor.policy.timeoutMillis > read.timeoutMillis)
        assertEquals(read.cachePolicy, AssistantEndpoint.SceneWalks("en").descriptor.policy.cachePolicy)
    }
}
