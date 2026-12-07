package app.tuji.android.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same fixture as iOS `SceneWalkWireTests`; the server's `WalkState` plus `charged`. */
class SceneWalkWireTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

    private val replyJson = """
    {
      "walk": {"id": "w1", "sceneId": "konbini-checkout", "sceneTitle": "便利商店結帳",
               "routeId": "r1", "routeTitle": "買便當", "status": "active",
               "createdAt": "2026-12-07T01:00:00.000Z", "updatedAt": "2026-12-07T01:02:00.000Z",
               "answers": 1, "spent": 12},
      "partner": "clerk",
      "intent": "買便當",
      "messages": [
        {"id": "m1", "kind": "ai", "createdAt": "2026-12-07T01:00:00.000Z",
         "ai": {"line": {"text": "温めますか？", "reading": "あたためますか", "translation": "要加熱嗎？"},
                "options": [{"label": "はい", "answer": {"text": "はい、お願いします。"}}],
                "closing": false}},
        {"id": "m2", "kind": "user", "createdAt": "2026-12-07T01:01:00.000Z",
         "user": {"text": "はい", "support": ["subtitles", "again"]}}
      ],
      "needsOpening": false,
      "assistsLeft": 2,
      "offer": {"minPoints": 5, "maxPoints": 20, "available": 300},
      "recap": {"listening": [{"questionId": "q1", "asked": true, "understood": true}],
                "screen": [{"questionId": "q2", "asked": false}]},
      "charged": 12
    }
    """.trimIndent()

    private fun decode(text: String) = json.decodeFromString(SceneWalkState.serializer(), text)

    @Test fun `decodes a reply state with recap and charged`() {
        val state = decode(replyJson)
        assertEquals("konbini-checkout", state.walk.sceneId)
        assertTrue(state.walk.isActive)
        assertEquals(12, state.walk.spent)
        assertEquals(WalkPartner.Clerk, state.partner)
        assertEquals(12, state.charged)
        assertNull(state.express)
        assertNull(state.openingError)
        assertNull(state.pending)
        assertEquals(2, state.messages.size)
        assertEquals("はい", state.messages[0].ai?.options?.first()?.label)
        assertNull(state.messages[0].ai?.example)
        assertEquals(false, state.messages[0].ai?.closing)
        assertEquals("あたためますか", state.messages[0].ai?.line?.reading)
        assertEquals(listOf(WalkSupport.Subtitles, WalkSupport.Again), state.messages[1].user?.support)
        assertEquals(listOf(SceneWalkRecap.Listening("q1", asked = true, understood = true)), state.recap.listening)
        assertEquals(listOf(SceneWalkRecap.Screen("q2", asked = false)), state.recap.screen)
        assertEquals(300, state.offer.available)
    }

    @Test fun `an unknown partner reads as the clerk, a known one as itself`() {
        assertEquals(WalkPartner.Clerk, decode(replyJson.replace("\"partner\": \"clerk\"", "\"partner\": \"pilot\"")).partner)
        assertEquals(WalkPartner.Manager, decode(replyJson.replace("\"partner\": \"clerk\"", "\"partner\": \"manager\"")).partner)
    }

    @Test fun `an unknown partner reads as the clerk even under a strict decoder`() {
        val strict = Json { ignoreUnknownKeys = true }
        val state = strict.decodeFromString(
            SceneWalkState.serializer(),
            replyJson.replace("\"partner\": \"clerk\"", "\"partner\": \"pilot\""),
        )
        assertEquals(WalkPartner.Clerk, state.partner)
    }

    @Test fun `an unknown support value is dropped, not fatal`() {
        val state = decode(replyJson.replace("\"subtitles\", \"again\"", "\"subtitles\", \"telepathy\", \"again\""))
        assertEquals(listOf(WalkSupport.Subtitles, WalkSupport.Again), state.messages[1].user?.support)
    }

    @Test fun `an express suggestion and a pending request decode`() {
        val state = decode(
            replyJson.replace(
                "\"charged\": 12",
                "\"express\": {\"text\": \"袋は要りません\", \"translation\": \"不用袋子\"}, " +
                    "\"pending\": {\"requestId\": \"r9\", \"kind\": \"reply\"}",
            ),
        )
        assertEquals("袋は要りません", state.express?.text)
        assertEquals("不用袋子", state.express?.translation)
        assertEquals("r9", state.pending?.requestId)
    }

    @Test fun `an opening that failed carries its error and asks for the opening`() {
        val state = decode(
            replyJson
                .replace("\"needsOpening\": false", "\"needsOpening\": true")
                .replace("\"charged\": 12", "\"openingError\": \"generation_failed\""),
        )
        assertTrue(state.needsOpening)
        assertEquals("generation_failed", state.openingError)
        assertNull(state.charged)
    }

    @Test fun `an ended walk is not active`() {
        val state = decode(replyJson.replace("\"status\": \"active\"", "\"status\": \"ended\""))
        assertEquals("ended", state.walk.status)
        assertFalse(state.walk.isActive)
    }

    @Test fun `a list decodes its walks and the offer`() {
        val list = json.decodeFromString(
            SceneWalkList.serializer(),
            """{"walks":[{"id":"w1","sceneId":"s","sceneTitle":"T","routeId":"r","routeTitle":"R","status":"ended",
                "createdAt":"a","updatedAt":"b","answers":3,"spent":9}],
                "offer":{"minPoints":1,"maxPoints":5,"available":7}}""",
        )
        assertEquals(1, list.walks.size)
        assertFalse(list.walks[0].isActive)
        assertEquals(5, list.offer.maxPoints)
    }

    @Test fun `reply body encodes the server's keys`() {
        val body = SceneWalkReplyBody("r1", "zh-Hant", "はい", "m1", listOf(WalkSupport.Subtitles, WalkSupport.Again))
        val obj = json.encodeToJsonElement(SceneWalkReplyBody.serializer(), body).jsonObject
        assertEquals(setOf("requestId", "uiLanguage", "text", "replyTo", "support"), obj.keys)
        assertEquals(listOf("subtitles", "again"), obj["support"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("はい", obj["text"]!!.jsonPrimitive.content)
        assertEquals("m1", obj["replyTo"]!!.jsonPrimitive.content)
    }

    @Test fun `start body encodes the scene and entry`() {
        val body = SceneWalkStartBody("r1", "en", "konbini-checkout", 2, SceneWalkEntry.Detail, fresh = true)
        val obj = json.encodeToJsonElement(SceneWalkStartBody.serializer(), body).jsonObject
        assertEquals(setOf("requestId", "uiLanguage", "sceneId", "sceneRevision", "entry", "fresh"), obj.keys)
        assertEquals("konbini-checkout", obj["sceneId"]!!.jsonPrimitive.content)
        assertEquals(2, obj["sceneRevision"]!!.jsonPrimitive.int)
        assertEquals("detail", obj["entry"]!!.jsonPrimitive.content)
        assertTrue(obj["fresh"]!!.jsonPrimitive.boolean)
    }

    @Test fun `express body names the idea`() {
        val obj = json.encodeToJsonElement(SceneWalkExpressBody.serializer(), SceneWalkExpressBody("r1", "en", "袋は要りません")).jsonObject
        assertEquals("袋は要りません", obj["idea"]!!.jsonPrimitive.content)
        assertEquals(setOf("requestId", "uiLanguage", "idea"), obj.keys)
    }

}
