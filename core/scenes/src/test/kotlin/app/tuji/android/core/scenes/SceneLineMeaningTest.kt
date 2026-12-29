package app.tuji.android.core.scenes

import app.tuji.android.core.model.UiLanguage
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a line means and who says it: as the 場面 writes them, or as the App has always shown them where it does not. */
class SceneLineMeaningTest {
    private fun copy(zhHant: String, en: String = "en") = """{"zh-Hant":"$zhHant","zh-Hans":"$zhHant (简)","en":"$en"}"""

    /** One phrasing. The first of a 問句 is its first practice's. */
    private fun phrasing(text: String?, meaning: String? = null, by: String = "clerk", named: String? = null) = listOfNotNull(
        """"speaker":"$by","speed":"normal","ambience":false""",
        text?.let { """"text":"$it","voice":"csagent-7","audio":"a.mp3"""" },
        meaning?.let { """"meaning":$it""" },
        named?.let { """"speakerName":$it""" },
    ).joinToString(",")

    private fun question(kind: String, vararg phrasings: String): String {
        val lines = phrasings.mapIndexed { at, it -> """{"id":"s.q.p$at","role":"${if (at == 0) "first" else "review"}",$it}""" }
        return """
            {"id":"s.q","kind":"$kind","goal":${copy("聽懂先付款")},"phrasings":[${lines.joinToString(",")}],
             "choices":[{"id":"a","text":${copy("怎麼付款")},"correct":true},{"id":"b","text":${copy("要去哪裡")},"correct":false}],
             "response":{"text":"カードで"},"explanation":${copy("e")},"wordIds":[]}
        """
    }

    private fun scene(vararg questions: String) = SceneFixture.scene(
        """
        {"schemaVersion":3,"id":"s","revision":1,"destination":"japan","audience":{"primary":"travel"},"access":"free",
         "title":${copy("t")},"summary":${copy("s")},"questions":[${questions.joinToString(",")}]}
        """,
    )

    private fun only(question: String): SceneQuestion = scene(question).questions.single()

    // MARK: - What it means

    @Test fun `a screen question shows what the line over it means`() {
        val question = only(question("screen", phrasing("お支払いは後ろの画面でお願いします。", copy("付款請用後面的螢幕。", "Please pay on the screen in the back."))))
        val line = question.firstPhrasing?.spoken

        assertEquals("付款請用後面的螢幕。", question.meaning(line)?.zhHant)
        assertEquals("付款請用後面的螢幕。", question.caption(line).zhHant)
        assertEquals("Please pay on the screen in the back.", question.caption(line).resolved(UiLanguage.En))
    }

    /** Each way of asking says it a little differently, and the one heard last is the one on show. */
    @Test fun `each phrasing brings its own translation`() {
        val question = only(
            question(
                "screen",
                phrasing("お支払いは後ろの画面でお願いします。", copy("付款請用後面的螢幕。")),
                phrasing("お支払いは現金ですか、カードですか？", copy("付現金還是刷卡？")),
            ),
        )
        assertEquals(listOf("付款請用後面的螢幕。", "付現金還是刷卡？"), question.phrasings.map { question.meaning(it.spoken)?.zhHant })
    }

    @Test fun `a listening line with a translation shows it over the right answer`() {
        val question = only(question("listening", phrasing("お支払いはどうなさいますか？", copy("您要怎麼付？"))))

        assertEquals("您要怎麼付？", question.meaning(question.firstPhrasing?.spoken)?.zhHant)
        assertEquals("您要怎麼付？", question.caption(question.firstPhrasing?.spoken).zhHant)
    }

    /** The 場面 every App so far has come with say neither. */
    @Test fun `a scene that says neither reads as it did`() {
        val dir = File("../../app/src/main/assets/scenes")
        SceneCatalog.loadAll { File(dir, it).readText() }.scenes.flatMap { it.questions }.forEach { question ->
            question.phrasings.forEach { phrasing ->
                assertNull(phrasing.id.raw, phrasing.speakerName)
                when (question.kind) {
                    SceneQuestion.Kind.Listening -> {
                        assertEquals(phrasing.id.raw, question.correctChoice?.text, question.meaning(phrasing.spoken))
                        assertEquals(phrasing.id.raw, question.correctChoice?.text, question.caption(phrasing.spoken))
                    }
                    SceneQuestion.Kind.Screen -> {
                        // What there is to do is no translation of what was said.
                        assertNull(phrasing.id.raw, question.meaning(phrasing.spoken))
                        assertEquals(phrasing.id.raw, question.goal, question.caption(phrasing.spoken))
                    }
                }
            }
        }
    }

    // MARK: - Who says it

    @Test fun `a speaker goes by what the scene calls them`() {
        val driver = only(question("listening", phrasing("どちらまで行かれますか？", named = copy("司機", "Driver")))).firstPhrasing!!

        assertEquals("司機", driver.speakerName?.resolved(UiLanguage.ZhHant))
        assertEquals("Driver", driver.speakerName?.resolved(UiLanguage.En))
        assertEquals(Phrasing.Speaker.Clerk, driver.speaker)
    }

    /** 進店前看一眼 passes over a screen with nothing said, for the first phrasing that does speak: its line and whoever says it. */
    @Test fun `the look list names who says the line it shows`() {
        val question = only(
            question("screen", phrasing(null, by = "screen"), phrasing("お支払いは後ろの画面でお願いします。", named = copy("司機"))),
        )
        assertEquals("お支払いは後ろの画面でお願いします。", question.lookLine?.text)
        assertEquals("司機", question.lookPhrasing?.speakerName?.zhHant)
    }

    /** At a salon the desk takes the name and the stylist does the rest. */
    @Test fun `whoever speaks last says goodbye`() {
        val salon = scene(
            question("listening", phrasing("お名前をお願いします。")),
            question("listening", phrasing("お湯加減はいかがですか？", named = copy("設計師"))),
            question("screen", phrasing(null, by = "screen")),
            question("listening", phrasing("お会計は千円です。", by = "register")),
        )
        assertEquals("設計師", salon.host?.speakerName?.zhHant)
        assertNull(scene(question("screen", phrasing(null, by = "screen"))).host)
    }

    @Test fun `both are still there when a phrasing is written out and read again`() {
        val said = only(question("screen", phrasing("お支払いは後ろの画面でお願いします。", copy("付款請用後面的螢幕。"), named = copy("司機")))).phrasings.single()
        val written = SceneCatalog.json.encodeToString(Phrasing.serializer(), said)
        val read = SceneCatalog.json.decodeFromString(Phrasing.serializer(), written)

        assertEquals("付款請用後面的螢幕。", read.spoken?.meaning?.zhHant)
        assertEquals("司機", read.speakerName?.zhHant)
    }
}
