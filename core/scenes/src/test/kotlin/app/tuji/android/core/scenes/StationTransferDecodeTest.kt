package app.tuji.android.core.scenes

import java.security.MessageDigest
import java.nio.file.Files
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StationTransferDecodeTest {
    @Test fun `the proposed reveal flag protects preview links for the fixed draft`() {
        fun diagnostic(name: String, expectedSha: String): PracticeScene {
            val bytes = requireNotNull(javaClass.getResourceAsStream("/station-transfer/$name")).use { it.readBytes() }
            assertEquals(expectedSha, MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
            val root = SceneCatalog.json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
            var patched = 0
            val questions = root.getValue("questions").jsonArray.map { element ->
                val q = element.jsonObject
                if (q.getValue("id").jsonPrimitive.content != "station-transfer.transfer-station") q
                else buildJsonObject {
                    check("wordIds" !in q)
                    q.forEach { (key, value) -> put(key, value) }
                    put("wordIds", JsonArray(listOf(JsonPrimitive("test-transfer-word"))))
                    patched++
                }
            }
            assertEquals(1, patched)
            return SceneFixture.scene(buildJsonObject {
                root.forEach { (key, value) -> put(key, value) }
                put("questions", JsonArray(questions))
            }.toString())
        }
        val old = diagnostic("scene-working.json", "3707a14e1716dc175d0f8df3207c77fc71473549a7e7d2cbe1b131f0e8cfdfe6")
        val proposed = diagnostic("scene-reveal-candidate.json", "d1551457f9a71478274a4836491318fd38a28b35ab4b424f891f277c484d6418")
        val word = "test-transfer-word" // A fake ID, not an atlas decision.
        val oldQuestion = old.questions.single { it.id.raw == "station-transfer.transfer-station" }
        val protected = proposed.questions.single { it.id.raw == "station-transfer.transfer-station" }
        assertTrue(oldQuestion.showInLookAhead)
        assertTrue(SceneLinks.mentions(word, SceneCatalog.of(listOf(old)), null).isNotEmpty())
        assertFalse(protected.showInLookAhead)
        assertEquals(emptyList<String>(), protected.publicWordIds)
        assertTrue(SceneLinks.mentions(word, SceneCatalog.of(listOf(proposed)), null).isEmpty())
        assertTrue(SceneLinks.scenesForTopic("test", mapOf(word to "test"), SceneCatalog.of(listOf(proposed))).isEmpty())
        val directory = Files.createTempDirectory("station-transfer-reveal").toFile()
        try {
            val store = SceneProgressStore(directory).apply { use("test-account") }
            val session = ScenePracticeSession(proposed.copy(questions = listOf(protected), stage = null), store)
            val attempt = session.currentAttempt
            assertFalse(session.canOpenRelatedWord(attempt, word))
            session.answer(attempt, protected.choices.first { !it.correct }.id)
            assertFalse(session.canOpenRelatedWord(attempt, word))
            session.answer(attempt, protected.choices.single { it.correct }.id)
            assertTrue(session.canOpenRelatedWord(attempt, word))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun `fixed draft needs word IDs before the full scene can decode`() {
        val bytes = requireNotNull(javaClass.getResourceAsStream("/station-transfer/scene-working.json")).use { it.readBytes() }
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals("3707a14e1716dc175d0f8df3207c77fc71473549a7e7d2cbe1b131f0e8cfdfe6", sha)
        val source = bytes.toString(Charsets.UTF_8)
        val failure = assertThrows(SerializationException::class.java) { SceneFixture.scene(source) }
        assertTrue(failure.message.orEmpty().contains("wordIds"))

        val root = SceneCatalog.json.parseToJsonElement(source).jsonObject
        var patched = 0
        val questions = root.getValue("questions").jsonArray.map { element ->
            val question = element.jsonObject
            if (question.getValue("id").jsonPrimitive.content != "station-transfer.transfer-station") question
            else buildJsonObject {
                check("wordIds" !in question)
                question.forEach { (key, value) -> put(key, value) }
                put("wordIds", JsonArray(emptyList()))
                patched++
            }
        }
        assertEquals(1, patched)
        val diagnostic = buildJsonObject { root.forEach { (key, value) -> put(key, value) }; put("questions", JsonArray(questions)) }
        val decoded = SceneFixture.scene(diagnostic.toString())
        assertEquals(6, decoded.questions.size)
        // An empty list is a diagnostic placeholder, not a vocabulary decision.
        assertEquals(emptyList<String>(), decoded.questions.single { it.id.raw == "station-transfer.transfer-station" }.wordIds)
    }
}
