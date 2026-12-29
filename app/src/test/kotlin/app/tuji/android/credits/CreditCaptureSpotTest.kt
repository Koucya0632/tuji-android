package app.tuji.android.credits

import app.tuji.android.core.community.CaptureSecondField
import app.tuji.android.core.model.AtlasCard
import app.tuji.android.core.model.AtlasItemSpotState
import app.tuji.android.core.model.AtlasPublishResult
import app.tuji.android.core.model.CreditBenefits
import app.tuji.android.core.model.CreditCandidate
import app.tuji.android.core.model.CreditCatalog
import app.tuji.android.core.model.CreditConfirmRequest
import app.tuji.android.core.model.CreditOperation
import app.tuji.android.core.model.CreditPolicy
import app.tuji.android.core.model.CreditQuote
import app.tuji.android.core.model.CreditQuoteInput
import app.tuji.android.core.model.CreditResult
import app.tuji.android.core.model.CreditWallet
import app.tuji.android.core.network.AccessTokenProvider
import app.tuji.android.core.network.AtlasAuthoring
import app.tuji.android.core.network.CreditRepository
import app.tuji.android.core.network.TujiApiClient
import app.tuji.android.core.network.TujiJson
import app.tuji.android.reminders.MemoryPrefs
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 去拍照 on a 景點's page: which cards that spot goes on, and which it must not. */
class CreditCaptureSpotTest {

    private val mine = CreditCaptureModel.EntrySpot("asakusa", "淺草", "ja", publish = false)
    private val others = mine.copy(publish = true)
    private val candidate = CreditCandidate("c1", "提灯", "燈籠")
    private val queued = mutableListOf<CreditConfirmRequest>()

    private fun run(id: String, image: String, language: String) = CreditOperation(
        id = id, state = "committed", feature = "atlas.recognize.primary", targetLanguage = language, imageId = image,
        points = 1, fulfillmentState = "unclaimed", result = CreditResult(listOf(candidate)),
    )

    /** 拍照新增, opened. [waiting] is a result an earlier visit paid for and never picked from. */
    private suspend fun TestScope.open(
        spot: CreditCaptureModel.EntrySpot?,
        language: String = "ja",
        canPublish: Boolean = true,
        waiting: CreditOperation? = null,
    ): CreditCaptureModel {
        val wallet = CreditWallet(100, 0, 0, 100, "1", "sandbox", false, CreditBenefits(false, false, 0, true))
        val engine = MockEngine { request ->
            val body = when (request.url.encodedPath) {
                "/api/credits/catalog" -> TujiJson.encodeToString(
                    CreditCatalog("credits", "sandbox", false, false, true, false, false, emptyList(), CreditPolicy(recognition = 1)),
                )
                "/api/credits/wallet" -> TujiJson.encodeToString(wallet)
                "/api/ai/images" -> """{"image":{"id":"new"}}"""
                "/api/ai/quotes" ->
                    TujiJson.encodeToString(CreditQuote("q1", 1, "2026-12-29T00:00:00Z", CreditQuoteInput(language, "atlas.recognize.primary")))
                "/api/ai/operations" ->
                    if (request.method == HttpMethod.Post) TujiJson.encodeToString(run("op-new", "new", language))
                    else """{"operations":${TujiJson.encodeToString(listOfNotNull(waiting))}}"""
                else -> """{"image":{"id":"${request.url.encodedPath.substringAfterLast('/')}"}}"""
            }
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val model = CreditCaptureModel(
            CreditRepository(TujiApiClient("https://example.test", Tokens, engine)), NoAtlas, "me", { "me" }, MemoryPrefs(), this,
            enqueue = { request, _, _ -> queued += request }, entrySpot = spot, canPublish = { canPublish },
        )
        model.load()
        model.state.first { it.wallet != null && !it.busy }
        return model
    }

    private suspend fun CreditCaptureModel.shoot() {
        setPhoto(byteArrayOf(1))
        start("ja", "zh-Hant")
        state.first { it.operation != null && !it.busy }
    }

    private fun CreditCaptureModel.confirmed(): CreditConfirmRequest {
        select(candidate)
        assertTrue(confirm(CaptureSecondField.ChineseName))
        return queued.last()
    }

    @Test fun `a photo taken from a spot's page is made at that spot`() = runTest {
        val model = open(mine)
        model.shoot()
        assertEquals("淺草", model.state.value.suggestedSpot?.name)
        assertEquals("asakusa", model.confirmed().spotId)
    }

    @Test fun `a card in another language is not`() = runTest {
        val model = open(others, language = "en")
        model.shoot()
        assertNull(model.state.value.suggestedSpot)
        val request = model.confirmed()
        assertNull(request.spotId)
        assertFalse(request.publishToSpot)
    }

    @Test fun `a result reopened from an earlier visit was not taken here`() = runTest {
        val model = open(others, waiting = run("op-old", "old", "ja"))
        assertEquals("op-old", model.state.value.operation?.id)
        assertNull(model.state.value.suggestedSpot)
        val request = model.confirmed()
        assertNull(request.spotId)
        assertFalse(request.publishToSpot)
    }

    @Test fun `換一張 from that result, and the new photo is`() = runTest {
        val model = open(mine, waiting = run("op-old", "old", "ja"))
        model.retake()
        model.shoot()
        assertEquals("asakusa", model.confirmed().spotId)
    }

    @Test fun `移除 is about one photo`() = runTest {
        val model = open(others)
        model.shoot()
        model.removeSpot()
        assertNull(model.state.value.suggestedSpot)
        val request = model.confirmed()
        assertNull(request.spotId)
        assertFalse(request.publishToSpot)

        model.shoot()
        assertEquals("asakusa", model.confirmed().spotId)
    }

    @Test fun `公開景點圖鑑 starts where the shelf says, for each photo`() = runTest {
        val fromMine = open(mine)
        fromMine.shoot()
        assertFalse(fromMine.confirmed().publishToSpot)

        val fromOthers = open(others)
        fromOthers.shoot()
        fromOthers.setPublishToSpot(false)
        assertFalse(fromOthers.confirmed().publishToSpot)
        fromOthers.shoot()
        assertTrue(fromOthers.confirmed().publishToSpot)
    }

    @Test fun `an account 物見 takes nothing from is not offered it`() = runTest {
        val model = open(others, canPublish = false)
        model.shoot()
        assertFalse(model.offersSpotPublishing)
        val request = model.confirmed()
        assertEquals("asakusa", request.spotId)
        assertFalse(request.publishToSpot)
    }

    private object Tokens : AccessTokenProvider {
        override suspend fun validAccessToken() = "token"
        override suspend fun refreshedAccessToken(rejected: String?) = "token"
        override val isSignedIn = true
    }

    private object NoAtlas : AtlasAuthoring {
        override suspend fun createCards(itemId: String, cardTypes: List<String>): List<AtlasCard> = error("not used")
        override suspend fun publish(itemId: String): AtlasPublishResult = error("not used")
        override suspend fun setSpot(itemId: String, spotId: String, shared: Boolean): AtlasItemSpotState = error("not used")
    }
}
