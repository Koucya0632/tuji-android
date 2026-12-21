package app.tuji.android.core.scenes

import java.security.MessageDigest
import kotlinx.serialization.MissingFieldException
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TutorialFixtureTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun `fixed tutorial bytes fail for missing words and test scaffold permits real session`() {
        val bytes = requireNotNull(javaClass.getResourceAsStream("/fixtures/au-tutorial-action-schema4.json")).readBytes()
        assertEquals("8ea87f98dd950a44001d2a407c0132a8146ec451a7ce69e34c6fe02b602efc53", MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        val raw = bytes.toString(Charsets.UTF_8)
        val error = assertThrows(MissingFieldException::class.java) { SceneCatalog.decode(SceneId("au-tutorial")) { raw } }
        assertTrue(error.message.orEmpty().contains("wordIds"))
        val root = Json.parseToJsonElement(raw).jsonObject
        val original = root.getValue("questions").jsonArray
        val missing = original.filter { "wordIds" !in it.jsonObject }
        assertEquals(5, missing.size)
        val scaffold = JsonObject(root + ("questions" to JsonArray(original.map { element ->
            val q = element.jsonObject
            if ("wordIds" in q) q else JsonObject(q + ("wordIds" to JsonArray(emptyList())))
        })))
        val patched = scaffold.getValue("questions").jsonArray
        original.zip(patched).forEach { (before, after) ->
            val restored = if ("wordIds" in before.jsonObject) after.jsonObject else JsonObject(after.jsonObject - "wordIds")
            assertEquals(before, restored)
        }
        assertEquals(original[2], patched[2])
        assertEquals("student-portal", patched[2].jsonObject.getValue("wordIds").jsonArray.single().jsonPrimitive.content)
        val scene = SceneCatalog.decode(SceneId("au-tutorial")) { scaffold.toString() }
        assertEquals(4, scene.schemaVersion)
        assertEquals(6, scene.questions.size)
        assertEquals(4, scene.questions.count { it.response.action != null })
        val actions = mapOf(
            "au-tutorial.tutorial-01" to ("與另外兩人組隊" to "与另外两人组队"),
            "au-tutorial.tutorial-02" to ("看第 4 張" to "看第 4 张"),
            "au-tutorial.tutorial-03" to ("上傳至 student portal" to "上传至 student portal"),
            "au-tutorial.tutorial-05" to ("透過 portal 申請延期" to "通过 portal 申请延期"),
        )
        for ((id, translations) in actions) {
            val response = scene.questions.single { it.id.raw == id }.response
            assertEquals(translations.first, response.action?.zhHant)
            assertEquals(translations.second, response.action?.zhHans)
            assertEquals("", response.text)
            assertNull(response.clip)
        }
        for ((id, spoken) in mapOf("04" to "Friday, five p.m.", "06" to "Here.")) {
            val response = scene.questions.single { it.id.raw == "au-tutorial.tutorial-$id" }.response
            assertNull(response.action)
            assertEquals(spoken, response.text)
            assertEquals("en-AU-Chirp3-HD-Orus", response.clip?.voice)
            assertEquals("au-tutorial.tutorial-$id.response.mp3", response.clip?.audio)
        }
        assertTrue(scene.questions.flatMap { it.phrasings }.all { it.speaker == Phrasing.Speaker.Tutor })
        val store = SceneProgressStore(temp.root).apply { use("tutorial-test") }
        val session = ScenePracticeSession(scene, store)
        for (i in 0 until 6) {
            val q = requireNotNull(session.currentQuestion)
            val attempt = session.currentAttempt
            assertTrue(session.phase.value is ScenePracticeSession.Phase.Practising)
            if (q.response.action != null) {
                assertTrue((session.phase.value as ScenePracticeSession.Phase.Practising).question is ScenePracticeSession.QuestionPhase.Presenting)
                session.answer(attempt, q.choices.first { !it.correct }.id)
                assertTrue((session.phase.value as ScenePracticeSession.Phase.Practising).question is ScenePracticeSession.QuestionPhase.AnsweredWrong)
            }
            session.answer(attempt, requireNotNull(q.correctChoice).id)
            assertTrue((session.phase.value as ScenePracticeSession.Phase.Practising).question is ScenePracticeSession.QuestionPhase.Revealed)
            if (q.response.action != null) assertNull(q.response.clip)
            session.next(attempt)
        }
        assertTrue(session.phase.value is ScenePracticeSession.Phase.Finished)
    }
}
