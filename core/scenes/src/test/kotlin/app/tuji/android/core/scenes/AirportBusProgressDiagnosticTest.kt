package app.tuji.android.core.scenes

import java.security.MessageDigest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class AirportBusProgressDiagnosticTest {
    private fun draft(name: String, sha: String): PracticeScene {
        val bytes = requireNotNull(javaClass.getResourceAsStream("/airport-bus/$name")).use { it.readBytes() }
        assertEquals(sha, MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        val root = SceneCatalog.json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
        val questions = root.getValue("questions").jsonArray.map { element ->
            val question = element.jsonObject
            check("wordIds" !in question)
            buildJsonObject { question.forEach { (k, v) -> put(k, v) }; put("wordIds", JsonArray(emptyList())) }
        }
        return SceneFixture.scene(buildJsonObject {
            root.forEach { (k, v) -> put(k, v) }; put("questions", JsonArray(questions))
        }.toString())
    }

    @Test fun `old used IDs can select the same review again after the ID proposal`() {
        val old = draft("before.json", "ff1aca7d1be8aba66043db75175d5b241cc07815eb5483e1843e510ac38f332d")
        val changed = draft("after.json", "6b32b233db02b793320ddd00d7e7b761edb06e4cc2a563e75c112c14cb16be1f")
        val stable = draft("stable.json", "13b29d0a2f8e46a6b8f3f9c8674666f257b8cf393b10f089aadd8bae731039b1")
        assertEquals(6, old.questions.size)
        for (before in old.questions) {
            val after = changed.questions.single { it.id == before.id }
            val fixed = stable.questions.single { it.id == before.id }
            val oldP2 = before.phrasings.single { it.id.raw.endsWith(".p2") }
            val newP2 = after.phrasings.single { it.id.raw.endsWith(".p2.accepted-kore") }
            val p3 = before.phrasings.single { it.id.raw.endsWith(".p3") }
            assertEquals(requireNotNull(oldP2.spoken).text, requireNotNull(newP2.spoken).text)
            val progress = QuestionProgress(stage = QuestionStage.Reviewed, usedPhrasingIds = setOf(oldP2.id, p3.id))
            assertEquals(p3.id, ScenePractice.phrasing(before, progress, PracticeMode.Rehearsal)?.id)
            assertEquals(newP2.id, ScenePractice.phrasing(after, progress, PracticeMode.Rehearsal)?.id)
            assertEquals(p3.id, ScenePractice.phrasing(fixed, progress, PracticeMode.Rehearsal)?.id)
            val fixedP2 = fixed.phrasings.single { it.id == oldP2.id }
            assertEquals(requireNotNull(oldP2.spoken).text, requireNotNull(fixedP2.spoken).text)
            assertEquals("${oldP2.id.raw}.mp3", requireNotNull(fixedP2.spoken).audio)
        }
    }
}
