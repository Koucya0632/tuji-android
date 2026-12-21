package app.tuji.android.core.scenes

import kotlinx.serialization.SerializationException
import org.junit.Assert.*
import org.junit.Test

class ContextScreenTest {
    private fun json(schema: Int = 4, kind: String = "listening", interaction: String = "context-only", buttons: String = validButtons, order: String = "null") = """
        {"schemaVersion":$schema,"id":"context","revision":1,"destination":"australia","audience":{"primary":"student"},"access":"free",
         "title":{"zh-Hant":"t","zh-Hans":"t"},"summary":{"zh-Hant":"s","zh-Hans":"s"},"questions":[
          {"id":"context.q1","kind":"$kind","goal":{"zh-Hant":"目標","zh-Hans":"目标"},
           "phrasings":[{"id":"context.q1.p1","role":"first","speaker":"manager","speed":"normal","ambience":false,
             "text":"Tap Clock in","voice":"voice","audio":"p1.mp3",
             "screen":{"heading":"Signed in","buttons":$buttons,"interaction":"$interaction","choiceOrder":$order}},
             {"id":"context.q1.p2","role":"review","speaker":"manager","speed":"normal","ambience":false,
              "text":"Start your shift","voice":"voice","audio":"p2.mp3"}],
           "choices":[{"id":"a","text":{"zh-Hant":"打卡","zh-Hans":"打卡"},"correct":true},
             {"id":"b","text":{"zh-Hant":"班表","zh-Hans":"班表"},"correct":false},
             {"id":"c","text":{"zh-Hant":"幫助","zh-Hans":"帮助"},"correct":false}],
           "response":{"text":"OK"},"explanation":{"zh-Hant":"說明","zh-Hans":"说明"},"wordIds":[]}]}
    """.trimIndent()
    private val validButtons get() = """[{"choiceId":"a","text":"Clock in"},{"choiceId":"b","text":"Roster"},{"choiceId":"c","text":"Help"}]"""

    @Test fun `context screen preserves original labels and other phrasing has no screen`() {
        val q = SceneFixture.scene(json()).questions.single()
        assertEquals(ScreenMock.Interaction.ContextOnly, q.phrasings.first().screen?.interaction)
        assertEquals(listOf("Clock in", "Roster", "Help"), q.phrasings.first().screen?.buttons?.map { it.text })
        assertNull(q.phrasings[1].screen)
        assertEquals(3..3, SceneShelf.SUPPORTED_SCHEMAS)
    }

    @Test fun `context screens reject unsupported and malformed data`() {
        for (raw in listOf(json(schema = 3), json(schema = 5), json(kind = "screen"), json(order = "[]"),
            json(buttons = "[]"), json(buttons = validButtons.replace("\"choiceId\":\"b\"", "\"choiceId\":\"a\"")),
            json(buttons = validButtons.replace("\"choiceId\":\"c\"", "\"choiceId\":\"z\"")),
            json(buttons = validButtons.replace("Roster", " ")), json().replace("Signed in", " "),
            json().replace("\"correct\":true", "\"correct\":false"))) {
            assertThrows(IllegalArgumentException::class.java) { SceneFixture.scene(raw) }
        }
        assertThrows(SerializationException::class.java) { SceneFixture.scene(json(interaction = "future")) }
    }

    @Test fun `context screen prevents reverse links and recommendations without muting practice`() {
        val scene = SceneFixture.scene(json())
        val protected = scene.copy(questions = listOf(scene.questions.single().copy(wordIds = listOf("secret"))))
        val q = protected.questions.single()
        assertTrue(q.hasProtectedPreview)
        assertFalse(q.showInLookAhead)
        assertTrue(q.publicWordIds.isEmpty())
        assertEquals("Tap Clock in", q.firstPhrasing?.spoken?.text)
        val catalog = SceneCatalog.of(listOf(protected))
        assertTrue(SceneLinks.mentions("secret", catalog, null).isEmpty())
        assertTrue(SceneLinks.scenesForTopic("topic", mapOf("secret" to "topic"), catalog).isEmpty())
        val p = q.phrasings.first().copy(screen = null)
        val legacy = protected.copy(questions = listOf(q.copy(phrasings = listOf(p))))
        assertEquals(1, SceneLinks.mentions("secret", SceneCatalog.of(listOf(legacy)), null).size)
        assertEquals(listOf(legacy), SceneLinks.scenesForTopic("topic", mapOf("secret" to "topic"), SceneCatalog.of(listOf(legacy))))
    }

    @Test fun `context screen rejects a staged question`() {
        val scene = SceneFixture.scene(json())
        val stage = SceneStage(emptyList(), mapOf("context.q1" to StageStep("background")))
        assertThrows(IllegalArgumentException::class.java) { scene.copy(stage = stage) }
    }
}
