package app.tuji.android.core.scenes

import kotlinx.serialization.SerializationException
import org.junit.Assert.*
import org.junit.Test

class ReadOnlyScreenTest {
    private fun json(schema: Int = 4, interaction: String = "\"read-only\"", order: String = "[\"a\",\"c\",\"b\"]", buttons: String = "[]", kind: String = "screen") = """
        {"schemaVersion":$schema,"id":"readonly","revision":1,"destination":"australia","audience":{"primary":"student"},"access":"free",
         "title":{"zh-Hant":"t","zh-Hans":"t"},"summary":{"zh-Hant":"s","zh-Hans":"s"},"questions":[
          {"id":"readonly.q1","kind":"$kind","goal":{"zh-Hant":"目標","zh-Hans":"目标"},
           "phrasings":[{"id":"readonly.q1.p1","role":"first","speaker":"screen","speed":"normal","ambience":false,
             "screen":{"heading":"Tap on","buttons":$buttons,"interaction":$interaction,"choiceOrder":$order}},
             {"id":"readonly.q1.p2","role":"review","speaker":"screen","speed":"normal","ambience":false,
             "screen":{"heading":"Tap card","buttons":[],"interaction":"read-only","choiceOrder":["b","a","c"]}},
             {"id":"readonly.q1.p3","role":"review","speaker":"screen","speed":"normal","ambience":false,
             "screen":{"heading":"Tap to enter","buttons":[],"interaction":"read-only","choiceOrder":["c","b","a"]}}],
           "choices":[{"id":"a","text":{"zh-Hant":"感應卡","zh-Hans":"感应卡"},"correct":true},
             {"id":"b","text":{"zh-Hant":"現金","zh-Hans":"现金"},"correct":false},
             {"id":"c","text":{"zh-Hant":"取消","zh-Hans":"取消"},"correct":false}],
           "response":{"text":"OK"},"explanation":{"zh-Hant":"說明","zh-Hans":"说明"},"wordIds":[]}]}
    """.trimIndent()
    private fun scene(raw: String) = SceneFixture.scene(raw)

    @Test fun `read-only is schema4 with distinct per phrasing order and unchanged target text`() {
        val q = scene(json()).questions.single()
        assertEquals("Tap on", q.phrasings[0].screen?.heading)
        assertEquals(listOf("a", "c", "b"), q.phrasings[0].screen?.choiceOrder)
        assertEquals(listOf("b", "a", "c"), q.phrasings[1].screen?.choiceOrder)
        assertEquals(listOf("c", "b", "a"), q.phrasings[2].screen?.choiceOrder)
        assertEquals(ScreenMock.Interaction.ReadOnly, q.phrasings[0].screen?.interaction)
        val firstReview = ScenePractice.phrasing(q, QuestionProgress(QuestionStage.AwaitingReview(LocalDay.of(2026, 1, 1))), PracticeMode.Review)
        assertEquals("readonly.q1.p2", firstReview?.id?.raw)
        val secondReview = ScenePractice.phrasing(q, QuestionProgress(QuestionStage.AwaitingReview(LocalDay.of(2026, 1, 1)), setOf(PhrasingId("readonly.q1.p2")), passes = 1), PracticeMode.Review)
        assertEquals("readonly.q1.p3", secondReview?.id?.raw)
        assertEquals(3..3, SceneShelf.SUPPORTED_SCHEMAS)
    }

    @Test fun `silent screen variants remain distinct and voice is never treated as silence`() {
        val q = scene(json()).questions.single()
        assertEquals(3, q.phrasings.size)
        assertEquals(1, q.phrasings.count { it.role == Phrasing.Role.First })
        assertEquals(2, q.phrasings.count { it.role == Phrasing.Role.Review })
        assertEquals(3, q.phrasings.map { it.screen?.heading to it.screen?.detail }.distinct().size)
        assertTrue(q.phrasings.all { it.spoken == null && it.screen?.interaction == ScreenMock.Interaction.ReadOnly })
        assertTrue(q.phrasings.all { it.speed == Phrasing.Speed.Normal && !it.ambience })
        val voice = SpokenLine("Tap to enter", "test", "candidate.mp3")
        val mixed = q.copy(phrasings = q.phrasings.mapIndexed { index, p ->
            if (index == 2) p.copy(spoken = voice, speed = Phrasing.Speed.Fast, ambience = true) else p
        })
        assertNotNull(mixed.phrasings[2].spoken)
        assertTrue(mixed.phrasings[2].isHardest)
        val progress = QuestionProgress(QuestionStage.AwaitingReview(LocalDay.of(2026, 1, 1)), passes = 1)
        assertEquals(mixed.phrasings[2].id, ScenePractice.phrasing(mixed, progress, PracticeMode.Review)?.id)
        val partial = json().replace("\"screen\":{\"heading\":\"Tap on\"", "\"text\":\"Tap on\",\"screen\":{\"heading\":\"Tap on\"")
        assertThrows(SerializationException::class.java) { scene(partial) }
        val full = json().replace("\"screen\":{\"heading\":\"Tap on\"", "\"text\":\"Tap on\",\"voice\":\"test\",\"audio\":\"candidate.mp3\",\"screen\":{\"heading\":\"Tap on\"")
        assertNotNull(scene(full).questions.single().phrasings[0].spoken)
        val emptyTriple = full.replace("\"text\":\"Tap on\",\"voice\":\"test\",\"audio\":\"candidate.mp3\"", "\"text\":\"\",\"voice\":\"\",\"audio\":\"\"")
        assertNotNull(scene(emptyTriple).questions.single().phrasings[0].spoken)
    }

    @Test fun `invalid and unsupported read-only data fails closed`() {
        for (raw in listOf(json(schema = 3), json(schema = 5), json(order = "null"), json(order = "[\"a\",\"a\",\"b\"]"),
            json(order = "[\"a\",\"b\",\"z\"]"), json(order = "[\"a\",\"b\"]"),
            json(buttons = "[{\"choiceId\":\"a\",\"text\":\"Fake\"}]"), json(kind = "listening"),
            json().replace("\"heading\":\"Tap on\"", "\"heading\":\" \""),
            json().replace("\"zh-Hans\":\"感应卡\"", "\"zh-Hans\":\"\""),
            json().replace("\"correct\":true", "\"correct\":false"))) {
            assertThrows(IllegalArgumentException::class.java) { scene(raw) }
        }
        assertThrows(SerializationException::class.java) { scene(json(interaction = "\"unknown\"")) }
        assertThrows(IllegalArgumentException::class.java) { scene(json(interaction = "null")) }
    }

    @Test fun `every provided locale is nonblank and Japan requires English`() {
        val base = json()
        assertNotNull(scene(base))
        assertThrows(IllegalArgumentException::class.java) {
            scene(base.replace("\"zh-Hans\":\"感应卡\"", "\"zh-Hans\":\"感应卡\",\"en\":\"  \""))
        }
        assertNotNull(scene(base.replace("\"zh-Hans\":\"感应卡\"", "\"zh-Hans\":\"感应卡\",\"en\":null")))
        assertThrows(IllegalArgumentException::class.java) { scene(base.replace("\"australia\"", "\"japan\"")) }
        val japan = base.replace("\"australia\"", "\"japan\"")
            .replace("\"zh-Hans\":\"感应卡\"", "\"zh-Hans\":\"感应卡\",\"en\":\"Tap card\"")
            .replace("\"zh-Hans\":\"现金\"", "\"zh-Hans\":\"现金\",\"en\":\"Cash\"")
            .replace("\"zh-Hans\":\"取消\"", "\"zh-Hans\":\"取消\",\"en\":\"Cancel\"")
        assertNotNull(scene(japan))
    }

    @Test fun `read-only cannot be combined with a stage machine`() {
        val base = scene(json())
        val stage = SceneStage(emptyList(), mapOf("readonly.q1" to StageStep("background", machine = StageMachine(MachineKind.Payment))))
        assertThrows(IllegalArgumentException::class.java) { base.copy(stage = stage) }
    }

    @Test fun `legacy schema3 screen and null new fields keep their existing behavior`() {
        val legacy = json().replace("\"interaction\":\"read-only\",\"choiceOrder\":[\"a\",\"c\",\"b\"]", "\"interaction\":null,\"choiceOrder\":null")
            .replace("\"interaction\":\"read-only\",\"choiceOrder\":[\"b\",\"a\",\"c\"]", "\"interaction\":null,\"choiceOrder\":null")
            .replace("\"buttons\":[]", "\"buttons\":[{\"choiceId\":\"a\",\"text\":\"Yes\"}]")
            .replace("\"interaction\":\"read-only\",\"choiceOrder\":[\"c\",\"b\",\"a\"]", "\"interaction\":null,\"choiceOrder\":null")
            .replace("\"schemaVersion\":4", "\"schemaVersion\":3")
        val q = scene(legacy).questions.single()
        assertNull(q.phrasings[0].screen?.interaction)
        assertEquals("Yes", q.phrasings[0].screen?.buttons?.single()?.text)
    }
}
