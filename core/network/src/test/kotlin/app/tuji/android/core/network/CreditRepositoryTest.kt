package app.tuji.android.core.network

import app.tuji.android.core.model.CreditConfirmRequest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** The confirm's body. The route's schema is strict: a field it does not name fails a paid-for card. */
class CreditRepositoryTest {

    private object Tokens : AccessTokenProvider {
        override suspend fun validAccessToken() = "token"
        override suspend fun refreshedAccessToken(rejected: String?) = "token"
        override val isSignedIn = true
    }

    private suspend fun bodyOf(request: CreditConfirmRequest): Map<String, String> {
        var body = ""
        val engine = MockEngine {
            body = it.body.toByteArray().decodeToString()
            respond(
                """{"item":{"id":"i1"},"operation":{"id":"op1","state":"committed","feature":"atlas.recognize.primary",
                    "targetLanguage":"ja","imageId":"img1","points":1,"fulfillmentState":"pending"}}""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        assertEquals("i1", CreditRepository(TujiApiClient("https://example.test", Tokens, engine)).confirm(request).item.id)
        return Json.parseToJsonElement(body).jsonObject.mapValues { it.value.jsonPrimitive.content }
    }

    private val request = CreditConfirmRequest("op1", "c1", "提灯", "燈籠")

    @Test fun `the confirm carries the spot, and never whether to publish there`() = runTest {
        assertEquals(
            mapOf("candidateId" to "c1", "lemma" to "提灯", "displayZhHant" to "燈籠", "spotId" to "asakusa"),
            bodyOf(request.copy(spotId = "asakusa", publishToSpot = true)),
        )
    }

    @Test fun `a card taken nowhere in particular names no spot`() = runTest {
        assertEquals(setOf("candidateId", "lemma", "displayZhHant"), bodyOf(request).keys)
    }
}
