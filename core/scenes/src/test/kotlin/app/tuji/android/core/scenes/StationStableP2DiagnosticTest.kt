package app.tuji.android.core.scenes

import java.security.MessageDigest
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Test

class StationStableP2DiagnosticTest {
    private fun draft(name: String, sha: String): PracticeScene {
        val bytes = requireNotNull(javaClass.getResourceAsStream("/station-stable/$name")).use { it.readBytes() }
        assertEquals(sha, MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        val root = SceneCatalog.json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
        val questions = root.getValue("questions").jsonArray.map { element ->
            val question = element.jsonObject
            if ("wordIds" in question) question else buildJsonObject {
                question.forEach { (key, value) -> put(key, value) }
                put("wordIds", JsonArray(emptyList())) // Decoder scaffold only.
            }
        }
        return SceneFixture.scene(buildJsonObject {
            root.forEach { (key, value) -> put(key, value) }
            put("questions", JsonArray(questions))
        }.toString())
    }

    @Test fun `stable IDs preserve selection for five synthetic reviewed questions`() {
        val old = draft("before.json", "4b3d1544ef72ffcd39ffb5c56ff0a45a9d2cf5e13b553304c2799337969ccb72")
        val renamed = draft("renamed.json", "3707a14e1716dc175d0f8df3207c77fc71473549a7e7d2cbe1b131f0e8cfdfe6")
        val stable = draft("stable.json", "ce73372b7cf3e2e0ba56299488abeecb49a11f060970581ac82e4455970fa8e3")
        val affected = renamed.questions.filter { q -> q.phrasings.any { it.id.raw.endsWith(".p2.accepted-kore") } }
        assertEquals(5, affected.size)
        for (changed in affected) {
            val before = old.questions.single { it.id == changed.id }
            val fixed = stable.questions.single { it.id == changed.id }
            val oldP2 = before.phrasings.single { it.id.raw.endsWith(".p2") }
            val newP2 = changed.phrasings.single { it.id.raw.endsWith(".p2.accepted-kore") }
            val p3 = before.phrasings.single { it.id.raw.endsWith(".p3") }
            assertEquals(requireNotNull(oldP2.spoken).text, requireNotNull(newP2.spoken).text)
            val progress = QuestionProgress(stage = QuestionStage.Reviewed, usedPhrasingIds = setOf(oldP2.id, p3.id))
            assertEquals(p3.id, ScenePractice.phrasing(before, progress, PracticeMode.Rehearsal)?.id)
            assertEquals(newP2.id, ScenePractice.phrasing(changed, progress, PracticeMode.Rehearsal)?.id)
            assertEquals(p3.id, ScenePractice.phrasing(fixed, progress, PracticeMode.Rehearsal)?.id)
            val fixedP2 = fixed.phrasings.single { it.id == oldP2.id }
            assertEquals(requireNotNull(oldP2.spoken).text, requireNotNull(fixedP2.spoken).text)
            assertEquals("${oldP2.id.raw}.mp3", requireNotNull(fixedP2.spoken).audio)
        }
    }
}
