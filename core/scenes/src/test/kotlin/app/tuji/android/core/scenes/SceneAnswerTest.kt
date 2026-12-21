package app.tuji.android.core.scenes

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class SceneAnswerTest {
    private val json = SceneCatalog.json
    private fun root(): JsonObject {
        val raw = requireNotNull(javaClass.getResourceAsStream("/fixtures/ic-topup05-answer.json")).bufferedReader().readText()
        val root = Json.parseToJsonElement(raw).jsonObject
        val q = root.getValue("questions").jsonArray.single { it.jsonObject.getValue("id").jsonPrimitive.content.endsWith("topup-05") }.jsonObject
        return JsonObject(root + ("questions" to JsonArray(listOf(JsonObject(q + ("wordIds" to JsonArray(emptyList())))))))
    }
    private fun question(root: JsonObject, change: (JsonObject) -> JsonObject): JsonObject =
        JsonObject(root + ("questions" to JsonArray(listOf(change(root.getValue("questions").jsonArray.single().jsonObject)))))
    private fun decode(root: JsonObject) = json.decodeFromString(PracticeScene.serializer(), root.toString())
    private fun rejects(root: JsonObject) { assertThrows(Exception::class.java) { decode(root) } }

    @Test fun `fixed answer matches choice and remains protected`() {
        val q = decode(root()).questions.single()
        assertEquals(q.choices.single { it.correct }.text, q.response.answer)
        assertTrue(q.hasProtectedWords)
        assertNull(q.response.action)
        assertNull(q.response.clip)
    }
    @Test fun `invalid answer contracts are rejected`() {
        val base = root()
        rejects(JsonObject(base + ("schemaVersion" to JsonPrimitive(3))))
        rejects(question(base) { JsonObject(it - "wordReveal") })
        rejects(question(base) { JsonObject(it - "beforeQuestion") })
        rejects(question(base) { JsonObject(it + ("kind" to JsonPrimitive("listening"))) })
        rejects(question(base) { JsonObject(it + ("phrasings" to JsonArray(emptyList()))) })
        rejects(question(base) { q -> JsonObject(q + ("response" to JsonObject(q.getValue("response").jsonObject + ("text" to JsonPrimitive("extra"))))) })
        rejects(question(base) { q -> JsonObject(q + ("response" to JsonObject(q.getValue("response").jsonObject + ("action" to q.getValue("response").jsonObject.getValue("answer"))))) })
        rejects(question(base) { q -> JsonObject(q + ("response" to JsonObject(q.getValue("response").jsonObject + ("audio" to JsonPrimitive("extra.mp3")) + ("voice" to JsonPrimitive("voice"))))) })
        rejects(question(base) { q ->
            val response = q.getValue("response").jsonObject
            val answer = response.getValue("answer").jsonObject
            JsonObject(q + ("response" to JsonObject(response + ("answer" to JsonObject(answer + ("en" to JsonPrimitive("wrong")))))))
        })
    }
}
