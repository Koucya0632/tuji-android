package app.tuji.android.core.scenes

import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.UiLanguage
import java.io.File
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shipped scenes, decoded strictly from the APK's assets: every file the
 * index names loads, and what the screens rely on is there.
 */
class SceneContentTest {
    private val dir = File("../../app/src/main/assets/scenes")
    private val read: (String) -> String = { File(dir, it).readText() }
    private val catalog by lazy { SceneCatalog.loadAll(read) }

    @Test fun `before question context is schema gated and localized`() {
        val base = SceneFixture.sceneJson("context", schema = 4, destination = "australia")
        fun add(value: String) = base.replace("\"kind\":\"listening\",", "\"kind\":\"listening\",\"beforeQuestion\":$value,")
        val chinese = """{"zh-Hant":"題前背景","zh-Hans":"题前背景"}"""
        val scene = SceneFixture.scene(add(chinese))
        assertEquals("題前背景", scene.questions.single().beforeQuestion?.resolved(UiLanguage.ZhHant))
        assertEquals("题前背景", scene.questions.single().beforeQuestion?.resolved(UiLanguage.ZhHans))
        val screen = scene.questions.single().copy(kind = SceneQuestion.Kind.Screen, goal = LocalizedText("答案", "答案"))
        assertEquals("題前背景", screen.meaning?.zhHant)
        assertEquals("答案", screen.copy(beforeQuestion = null).meaning?.zhHant)
        assertEquals(null, SceneFixture.scene(base).questions.single().beforeQuestion)
        assertEquals(null, SceneFixture.scene(add("null").replace("\"schemaVersion\":4", "\"schemaVersion\":3")).questions.single().beforeQuestion)
        for (schema in listOf(3, 5)) {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                SceneFixture.scene(add(chinese).replace("\"schemaVersion\":4", "\"schemaVersion\":$schema"))
            }
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SceneFixture.scene(add(chinese).replace("\"destination\":\"australia\"", "\"destination\":\"japan\""))
        }
        val japanese = """{"zh-Hant":"背景","zh-Hans":"背景","en":"Context"}"""
        assertEquals("Context", SceneFixture.scene(add(japanese).replace("\"destination\":\"australia\"", "\"destination\":\"japan\"")).questions.single().beforeQuestion?.en)
        for (bad in listOf("""{"zh-Hant":" ","zh-Hans":"背景"}""", """{"zh-Hant":"背景","zh-Hans":"背景","en":" "}""")) {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { SceneFixture.scene(add(bad)) }
        }
        org.junit.Assert.assertThrows(SerializationException::class.java) { SceneFixture.scene(add("""{"zh-Hant":"背景"}""")) }
        assertEquals(3..3, SceneShelf.SUPPORTED_SCHEMAS)
    }

    @Test fun `protected word reveal is schema 4 only and strict`() {
        val base = SceneFixture.sceneJson("protect", schema = 4, destination = "japan")
        fun value(v: String) = base.replace("\"wordIds\":[]", "\"wordIds\":[\"secret\"],\"wordReveal\":$v")
        val protected = SceneFixture.scene(value("\"afterResolution\""))
        assertTrue(protected.questions.single().hasProtectedWords)
        assertFalse(protected.questions.single().showInLookAhead)
        assertEquals(emptyList<String>(), protected.questions.single().publicWordIds)
        for (schema in listOf(2, 3, 5)) org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SceneFixture.scene(value("\"afterResolution\"").replace("\"schemaVersion\":4", "\"schemaVersion\":$schema"))
        }
        org.junit.Assert.assertThrows(SerializationException::class.java) { SceneFixture.scene(value("\"other\"")) }
        for (schema in listOf(3, 4, 5)) {
            val q = SceneFixture.scene(value("null").replace("\"schemaVersion\":4", "\"schemaVersion\":$schema")).questions.single()
            assertFalse(q.hasProtectedWords); assertEquals(listOf("secret"), q.publicWordIds)
        }
        val protectedScreen = value("\"afterResolution\"").replace("\"kind\":\"listening\"", "\"kind\":\"screen\"")
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { SceneFixture.scene(protectedScreen) }
        val withContext = protectedScreen.replace("\"wordReveal\":\"afterResolution\"", "\"wordReveal\":\"afterResolution\",\"beforeQuestion\":{\"zh-Hant\":\"背景\",\"zh-Hans\":\"背景\",\"en\":\"Context\"}")
        assertNotNull(SceneFixture.scene(withContext).questions.single().beforeQuestion)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SceneFixture.scene(withContext.replace("\"zh-Hant\":\"背景\"", "\"zh-Hant\":\" \""))
        }
        assertFalse(SceneFixture.scene(base).questions.single().hasProtectedWords)
        assertTrue(SceneFixture.scene(base).questions.single().showInLookAhead)
        assertEquals(3..3, SceneShelf.SUPPORTED_SCHEMAS)
    }

    @Test fun `protected words never generate reverse links or topic recommendations`() {
        val original = SceneFixture.scene(SceneFixture.sceneJson("s", schema = 4, destination = "japan"))
        val q = original.questions.single().copy(wordIds = listOf("secret"), wordReveal = SceneQuestion.WordReveal.AfterResolution)
        val protected = original.copy(questions = listOf(q))
        val catalog = SceneCatalog.of(listOf(protected))
        assertTrue(SceneLinks.mentions("secret", catalog, null).isEmpty())
        assertTrue(SceneLinks.scenesForTopic("topic", mapOf("secret" to "topic"), catalog).isEmpty())
        val visible = original.copy(questions = listOf(q.copy(wordReveal = null)))
        assertEquals(1, SceneLinks.mentions("secret", SceneCatalog.of(listOf(visible)), null).size)
        assertEquals(listOf(visible), SceneLinks.scenesForTopic("topic", mapOf("secret" to "topic"), SceneCatalog.of(listOf(visible))))
        val mixed = original.copy(questions = listOf(q, q.copy(id = SceneQuestionId("other"), wordIds = listOf("public"), wordReveal = null)))
        assertTrue(SceneLinks.mentions("secret", SceneCatalog.of(listOf(mixed)), null).isEmpty())
        assertEquals(1, SceneLinks.mentions("public", SceneCatalog.of(listOf(mixed)), null).size)
    }

    @Test fun `lifeguard is accepted only in schema 4 and existing speakers remain compatible`() {
        val base = SceneFixture.sceneJson("beach", schema = 4, destination = "australia", clips = listOf("beach.q0.p1.mp3"))
        val p1 = "\"role\":\"first\",\"speaker\":\"clerk\""
        val beach = base.replace(p1, "\"role\":\"first\",\"speaker\":\"lifeguard\"")
        val scene = SceneFixture.scene(beach)
        assertEquals(Phrasing.Speaker.Lifeguard, scene.questions.single().firstPhrasing?.speaker)
        assertEquals(Phrasing.Speaker.Lifeguard, scene.questions.single().lookSpeaker)
        val review = beach.replace("\"role\":\"first\"", "\"role\":\"review\"")
        assertEquals(Phrasing.Speaker.Lifeguard, SceneFixture.scene(review).questions.single().phrasings.single().speaker)
        assertEquals(Phrasing.Speaker.Lifeguard, SceneFixture.scene(review).questions.single().lookSpeaker)
        for (schema in listOf(3, 5)) {
            val invalid = beach.replace("\"schemaVersion\":4", "\"schemaVersion\":$schema")
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { SceneFixture.scene(invalid) }
        }
        for (speaker in listOf("clerk", "staff", "register", "screen")) {
            val legacy = SceneFixture.sceneJson("old", schema = 3).replace("\"speaker\":\"clerk\"", "\"speaker\":\"$speaker\"")
            assertEquals(speaker, SceneFixture.scene(legacy).questions.single().phrasings.single().speaker.name.lowercase())
        }
        org.junit.Assert.assertThrows(SerializationException::class.java) {
            SceneFixture.scene(beach.replace("\"speaker\":\"lifeguard\"", "\"speaker\":\"unknown\""))
        }
        assertEquals(3..3, SceneShelf.SUPPORTED_SCHEMAS)
    }

    @Test fun `customer is schema 4 only and its speaker is used by first review and detail`() {
        val raw = SceneFixture.sceneJson("customer-scene", schema = 4, destination = "japan")
            .replace("\"speaker\":\"clerk\"", "\"speaker\":\"customer\"")
        val scene = SceneFixture.scene(raw)
        val question = scene.questions.single()
        assertEquals(Phrasing.Speaker.Customer, question.firstPhrasing?.speaker)
        assertEquals(Phrasing.Speaker.Customer, question.lookSpeaker)
        val reviewed = SceneFixture.scene(raw.replace("\"role\":\"first\"", "\"role\":\"review\""))
        assertEquals(Phrasing.Speaker.Customer, reviewed.questions.single().phrasings.single().speaker)
        assertEquals(Phrasing.Speaker.Customer, reviewed.questions.single().lookSpeaker)
        for (schema in listOf(3, 5)) {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                SceneFixture.scene(raw.replace("\"schemaVersion\":4", "\"schemaVersion\":$schema"))
            }
        }
        org.junit.Assert.assertThrows(SerializationException::class.java) {
            SceneFixture.scene(raw.replace("\"speaker\":\"customer\"", "\"speaker\":\"unknown\""))
        }
        for (speaker in listOf("clerk", "staff", "register", "screen")) {
            val legacy = SceneFixture.sceneJson("old", schema = 3).replace("\"speaker\":\"clerk\"", "\"speaker\":\"$speaker\"")
            assertEquals(speaker, SceneFixture.scene(legacy).questions.single().phrasings.single().speaker.name.lowercase())
        }
        assertEquals(3..3, SceneShelf.SUPPORTED_SCHEMAS)
    }

    @Test fun `manager is schema 4 only while unknown speakers remain unknown`() {
        val raw = SceneFixture.sceneJson("manager-scene", schema = 4, destination = "japan")
            .replace("\"speaker\":\"clerk\"", "\"speaker\":\"manager\"")
        val question = SceneFixture.scene(raw).questions.single()
        assertEquals(Phrasing.Speaker.Manager, question.firstPhrasing?.speaker)
        assertEquals(Phrasing.Speaker.Manager, question.lookSpeaker)
        val review = SceneFixture.scene(raw.replace("\"role\":\"first\"", "\"role\":\"review\""))
        assertEquals(Phrasing.Speaker.Manager, review.questions.single().phrasings.single().speaker)
        assertEquals(Phrasing.Speaker.Manager, review.questions.single().lookSpeaker)
        for (schema in listOf(2, 3, 5)) {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                SceneFixture.scene(raw.replace("\"schemaVersion\":4", "\"schemaVersion\":$schema"))
            }
        }
        for (unknown in listOf("unknown", "alien")) {
            org.junit.Assert.assertThrows(SerializationException::class.java) {
                SceneFixture.scene(raw.replace("\"speaker\":\"manager\"", "\"speaker\":\"$unknown\""))
            }
        }
        for (role in listOf("clerk", "staff", "register", "screen", "lifeguard", "customer")) {
            assertNotNull(SceneFixture.scene(raw.replace("\"speaker\":\"manager\"", "\"speaker\":\"$role\"")))
        }
        assertEquals(3..3, SceneShelf.SUPPORTED_SCHEMAS)
    }

    @Test fun `supervisor is schema 4 only and is not manager`() {
        val raw = SceneFixture.sceneJson("supervisor-scene", schema = 4, destination = "australia")
            .replace("\"speaker\":\"clerk\"", "\"speaker\":\"supervisor\"")
        val q = SceneFixture.scene(raw).questions.single()
        assertEquals(Phrasing.Speaker.Supervisor, q.firstPhrasing?.speaker)
        assertEquals(Phrasing.Speaker.Supervisor, q.lookSpeaker)
        val review = SceneFixture.scene(raw.replace("\"role\":\"first\"", "\"role\":\"review\""))
        assertEquals(Phrasing.Speaker.Supervisor, review.questions.single().phrasings.single().speaker)
        assertEquals(Phrasing.Speaker.Supervisor, review.questions.single().lookSpeaker)
        for (schema in listOf(2, 3, 5)) {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                SceneFixture.scene(raw.replace("\"schemaVersion\":4", "\"schemaVersion\":$schema"))
            }
        }
        org.junit.Assert.assertThrows(SerializationException::class.java) {
            SceneFixture.scene(raw.replace("\"speaker\":\"supervisor\"", "\"speaker\":\"unknown\""))
        }
        for (role in listOf("clerk", "staff", "register", "screen", "lifeguard", "customer", "manager")) {
            assertNotNull(SceneFixture.scene(raw.replace("\"speaker\":\"supervisor\"", "\"speaker\":\"$role\"")))
        }
        assertEquals(3..3, SceneShelf.SUPPORTED_SCHEMAS)
    }

    @Test fun `guest is schema 4 only and is not customer`() {
        val raw = SceneFixture.sceneJson("guest-scene", schema = 4, destination = "australia")
            .replace("\"speaker\":\"clerk\"", "\"speaker\":\"guest\"")
        val q = SceneFixture.scene(raw).questions.single()
        assertEquals(Phrasing.Speaker.Guest, q.firstPhrasing?.speaker)
        assertEquals(Phrasing.Speaker.Guest, q.lookSpeaker)
        val review = SceneFixture.scene(raw.replace("\"role\":\"first\"", "\"role\":\"review\""))
        assertEquals(Phrasing.Speaker.Guest, review.questions.single().phrasings.single().speaker)
        assertEquals(Phrasing.Speaker.Guest, review.questions.single().lookSpeaker)
        for (schema in listOf(2, 3, 5)) {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                SceneFixture.scene(raw.replace("\"schemaVersion\":4", "\"schemaVersion\":$schema"))
            }
        }
        org.junit.Assert.assertThrows(SerializationException::class.java) {
            SceneFixture.scene(raw.replace("\"speaker\":\"guest\"", "\"speaker\":\"unknown\""))
        }
        for (role in listOf("clerk", "staff", "register", "screen", "lifeguard", "customer", "manager", "supervisor")) {
            assertNotNull(SceneFixture.scene(raw.replace("\"speaker\":\"guest\"", "\"speaker\":\"$role\"")))
        }
        assertEquals(3..3, SceneShelf.SUPPORTED_SCHEMAS)
    }

    @Test fun `tutor is schema 4 only and is a distinct speaker`() {
        val raw = SceneFixture.sceneJson("tutor-scene", schema = 4, destination = "australia")
            .replace("\"speaker\":\"clerk\"", "\"speaker\":\"tutor\"")
        val q = SceneFixture.scene(raw).questions.single()
        assertEquals(Phrasing.Speaker.Tutor, q.firstPhrasing?.speaker)
        assertEquals(Phrasing.Speaker.Tutor, q.lookSpeaker)
        val review = SceneFixture.scene(raw.replace("\"role\":\"first\"", "\"role\":\"review\""))
        assertEquals(Phrasing.Speaker.Tutor, review.questions.single().phrasings.single().speaker)
        assertEquals(Phrasing.Speaker.Tutor, review.questions.single().lookSpeaker)
        for (schema in listOf(2, 3, 5)) {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                SceneFixture.scene(raw.replace("\"schemaVersion\":4", "\"schemaVersion\":$schema"))
            }
        }
        org.junit.Assert.assertThrows(SerializationException::class.java) {
            SceneFixture.scene(raw.replace("\"speaker\":\"tutor\"", "\"speaker\":\"unknown\""))
        }
        for (role in listOf("clerk", "staff", "register", "screen", "lifeguard", "customer", "manager", "supervisor", "guest")) {
            assertNotNull(SceneFixture.scene(raw.replace("\"speaker\":\"tutor\"", "\"speaker\":\"$role\"")))
        }
        assertEquals(3..3, SceneShelf.SUPPORTED_SCHEMAS)
    }

    @Test fun `headTenant is schema 4 only and is a distinct speaker`() {
        val raw = SceneFixture.sceneJson("headTenant-scene", schema = 4, destination = "australia")
            .replace("\"speaker\":\"clerk\"", "\"speaker\":\"headTenant\"")
        val q = SceneFixture.scene(raw).questions.single()
        assertEquals(Phrasing.Speaker.HeadTenant, q.firstPhrasing?.speaker)
        assertEquals(Phrasing.Speaker.HeadTenant, q.lookSpeaker)
        val review = SceneFixture.scene(raw.replace("\"role\":\"first\"", "\"role\":\"review\""))
        assertEquals(Phrasing.Speaker.HeadTenant, review.questions.single().phrasings.single().speaker)
        assertEquals(Phrasing.Speaker.HeadTenant, review.questions.single().lookSpeaker)
        for (schema in listOf(2, 3, 5)) {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                SceneFixture.scene(raw.replace("\"schemaVersion\":4", "\"schemaVersion\":$schema"))
            }
        }
        for (unknown in listOf("unknown", "head-tenant")) {
            org.junit.Assert.assertThrows(SerializationException::class.java) {
                SceneFixture.scene(raw.replace("\"speaker\":\"headTenant\"", "\"speaker\":\"$unknown\""))
            }
        }
        for (role in listOf("clerk", "staff", "register", "screen", "lifeguard", "customer", "manager", "supervisor", "guest", "tutor")) {
            assertNotNull(SceneFixture.scene(raw.replace("\"speaker\":\"headTenant\"", "\"speaker\":\"$role\"")))
        }
        assertEquals(3..3, SceneShelf.SUPPORTED_SCHEMAS)
    }

    @Test fun `coworker is schema 4 only and is distinct from manager`() {
        val raw = SceneFixture.sceneJson("coworker-scene", schema = 4, destination = "australia")
            .replace("\"speaker\":\"clerk\"", "\"speaker\":\"coworker\"")
        val q = SceneFixture.scene(raw).questions.single()
        assertEquals(Phrasing.Speaker.Coworker, q.firstPhrasing?.speaker)
        assertEquals(Phrasing.Speaker.Coworker, q.lookSpeaker)
        val review = SceneFixture.scene(raw.replace("\"role\":\"first\"", "\"role\":\"review\""))
        assertEquals(Phrasing.Speaker.Coworker, review.questions.single().phrasings.single().speaker)
        assertEquals(Phrasing.Speaker.Coworker, review.questions.single().lookSpeaker)
        for (schema in listOf(2, 3, 5)) {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                SceneFixture.scene(raw.replace("\"schemaVersion\":4", "\"schemaVersion\":$schema"))
            }
        }
        for (unknown in listOf("unknown", "colleague")) {
            org.junit.Assert.assertThrows(SerializationException::class.java) {
                SceneFixture.scene(raw.replace("\"speaker\":\"coworker\"", "\"speaker\":\"$unknown\""))
            }
        }
        for (role in listOf("clerk", "staff", "register", "screen", "lifeguard", "customer", "manager", "supervisor", "guest", "tutor", "headTenant")) {
            assertNotNull(SceneFixture.scene(raw.replace("\"speaker\":\"coworker\"", "\"speaker\":\"$role\"")))
        }
        assertEquals(3..3, SceneShelf.SUPPORTED_SCHEMAS)
    }

    @Test fun `stationStaff is schema 4 only and is distinct from staff`() {
        val raw = SceneFixture.sceneJson("stationStaff-scene", schema = 4, destination = "australia")
            .replace("\"speaker\":\"clerk\"", "\"speaker\":\"stationStaff\"")
        val q = SceneFixture.scene(raw).questions.single()
        assertEquals(Phrasing.Speaker.StationStaff, q.firstPhrasing?.speaker)
        assertEquals(Phrasing.Speaker.StationStaff, q.lookSpeaker)
        val review = SceneFixture.scene(raw.replace("\"role\":\"first\"", "\"role\":\"review\""))
        assertEquals(Phrasing.Speaker.StationStaff, review.questions.single().phrasings.single().speaker)
        assertEquals(Phrasing.Speaker.StationStaff, review.questions.single().lookSpeaker)
        for (schema in listOf(2, 3, 5)) {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                SceneFixture.scene(raw.replace("\"schemaVersion\":4", "\"schemaVersion\":$schema"))
            }
        }
        for (unknown in listOf("unknown", "station-staff")) {
            org.junit.Assert.assertThrows(SerializationException::class.java) {
                SceneFixture.scene(raw.replace("\"speaker\":\"stationStaff\"", "\"speaker\":\"$unknown\""))
            }
        }
        for (role in listOf("clerk", "staff", "register", "screen", "lifeguard", "customer", "manager", "supervisor", "guest", "tutor", "headTenant", "coworker")) {
            assertNotNull(SceneFixture.scene(raw.replace("\"speaker\":\"stationStaff\"", "\"speaker\":\"$role\"")))
        }
        assertEquals(3..3, SceneShelf.SUPPORTED_SCHEMAS)
    }

    @Test fun `driver and announcement require schema 4 and preserve first review and detail`() {
        for ((wire, speaker) in listOf("driver" to Phrasing.Speaker.Driver, "announcement" to Phrasing.Speaker.Announcement)) {
            val raw = SceneFixture.sceneJson("bus-$wire", schema = 4, destination = "japan")
                .replace("\"speaker\":\"clerk\"", "\"speaker\":\"$wire\"")
            val first = SceneFixture.scene(raw).questions.single()
            assertEquals(speaker, first.firstPhrasing?.speaker)
            assertEquals(speaker, first.lookSpeaker)
            val review = SceneFixture.scene(raw.replace("\"role\":\"first\"", "\"role\":\"review\""))
            assertEquals(speaker, review.questions.single().phrasings.single().speaker)
            assertEquals(speaker, review.questions.single().lookSpeaker)
            for (schema in listOf(2, 3, 5)) org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                SceneFixture.scene(raw.replace("\"schemaVersion\":4", "\"schemaVersion\":$schema"))
            }
            org.junit.Assert.assertThrows(SerializationException::class.java) {
                SceneFixture.scene(raw.replace("\"speaker\":\"$wire\"", "\"speaker\":\"bus-driver\""))
            }
            for (old in listOf("clerk", "staff", "register", "screen", "stationStaff"))
                assertNotNull(SceneFixture.scene(raw.replace("\"speaker\":\"$wire\"", "\"speaker\":\"$old\"")))
        }
        assertEquals(3..3, SceneShelf.SUPPORTED_SCHEMAS)
    }

    @Test fun `teacher and seniorColleague require schema 4 and preserve first review and detail`() {
        for ((wire, speaker) in listOf("teacher" to Phrasing.Speaker.Teacher, "seniorColleague" to Phrasing.Speaker.SeniorColleague)) {
            val raw = SceneFixture.sceneJson("class-$wire", schema = 4, destination = "japan")
                .replace("\"speaker\":\"clerk\"", "\"speaker\":\"$wire\"")
            val first = SceneFixture.scene(raw).questions.single()
            assertEquals(speaker, first.firstPhrasing?.speaker)
            assertEquals(speaker, first.lookSpeaker)
            val review = SceneFixture.scene(raw.replace("\"role\":\"first\"", "\"role\":\"review\""))
            assertEquals(speaker, review.questions.single().phrasings.single().speaker)
            assertEquals(speaker, review.questions.single().lookSpeaker)
            for (schema in listOf(2, 3, 5)) org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                SceneFixture.scene(raw.replace("\"schemaVersion\":4", "\"schemaVersion\":$schema"))
            }
            org.junit.Assert.assertThrows(SerializationException::class.java) {
                SceneFixture.scene(raw.replace("\"speaker\":\"$wire\"", "\"speaker\":\"senior-colleague\""))
            }
            for (old in listOf("clerk", "staff", "register", "screen", "stationStaff", "driver", "announcement"))
                assertNotNull(SceneFixture.scene(raw.replace("\"speaker\":\"$wire\"", "\"speaker\":\"$old\"")))
        }
        assertEquals(3..3, SceneShelf.SUPPORTED_SCHEMAS)
    }

    @Test fun `action responses are exclusive localized and schema gated`() {
        val json = SceneCatalog.json
        val action = json.decodeFromString(SceneResponse.serializer(), """{"action":{"zh-Hant":"拿取講義","zh-Hans":"拿取讲义","en":"Take a handout"}}""")
        assertEquals("拿取講義", action.action?.resolved(UiLanguage.ZhHant))
        assertEquals("拿取讲义", action.action?.resolved(UiLanguage.ZhHans))
        assertEquals("Take a handout", action.action?.resolved(UiLanguage.En))
        assertEquals(null, action.clip)
        val explicitNulls = json.decodeFromString(SceneResponse.serializer(), """{"action":{"zh-Hant":"拿取講義","zh-Hans":"拿取讲义","en":"Take a handout"},"audio":null,"voice":null}""")
        assertEquals(action, explicitNulls)
        val legacyEmpty = json.decodeFromString(SceneResponse.serializer(), """{"text":""}""")
        assertEquals("", legacyEmpty.text)
        assertEquals(action, json.decodeFromString(SceneResponse.serializer(), json.encodeToString(SceneResponse.serializer(), action)))
        val legacy = json.decodeFromString(SceneResponse.serializer(), """{"text":"按下按鈕"}""")
        assertEquals("按下按鈕", legacy.text)
        assertEquals(null, legacy.clip)
        val scene = catalog.scenes.first()
        val questions = scene.questions.toMutableList()
        questions[0] = questions[0].copy(response = action)
        assertEquals(action, scene.copy(schemaVersion = 4, questions = questions).questions[0].response)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { scene.copy(schemaVersion = 3, questions = questions) }
        val noEnglishSafety = LocalizedText("注意安全", "注意安全")
        questions[0] = questions[0].copy(safetyAfterAttempt = noEnglishSafety)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { scene.copy(schemaVersion = 4, destination = Destination.JAPAN, questions = questions) }
        assertEquals(noEnglishSafety, scene.copy(schemaVersion = 4, destination = Destination.AUSTRALIA, questions = questions).questions[0].safetyAfterAttempt)
        questions[0] = questions[0].copy(safetyAfterAttempt = LocalizedText("", "安全", "Safe"))
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { scene.copy(schemaVersion = 4, questions = questions) }
        questions[0] = questions[0].copy(safetyAfterAttempt = null)
        val noEnglish = action.copy(action = LocalizedText("動作", "动作"))
        questions[0] = questions[0].copy(response = noEnglish)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { scene.copy(schemaVersion = 4, destination = Destination.JAPAN, questions = questions) }
        assertEquals(noEnglish, scene.copy(schemaVersion = 4, destination = Destination.AUSTRALIA, questions = questions).questions[0].response)
        questions[0] = questions[0].copy(response = legacyEmpty)
        assertEquals(legacyEmpty, scene.copy(schemaVersion = 3, questions = questions).questions[0].response)
        val blank = action.copy(action = LocalizedText("", "动作"))
        questions[0] = questions[0].copy(response = blank)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { scene.copy(schemaVersion = 4, questions = questions) }
        for (invalid in listOf(
            """{}""",
            """{"text":"x","action":{"zh-Hant":"動作","zh-Hans":"动作"}}""",
            """{"action":{"zh-Hant":"動作","zh-Hans":"动作"},"audio":"a.mp3","voice":"v"}""",
            """{"text":"x","audio":"a.mp3"}""",
        )) org.junit.Assert.assertThrows(SerializationException::class.java) { json.decodeFromString(SceneResponse.serializer(), invalid) }
    }

    @Test fun `every scene in the index decodes, and every scene file is in the index`() {
        val files = dir.listFiles { f -> f.extension == "json" && f.name != "index.json" }!!.map { it.nameWithoutExtension }.toSet()
        assertEquals(files, catalog.scenes.map { it.id.raw }.toSet())
        assertEquals(22, catalog.scenes.size)
        assertTrue(catalog.scenes.all { it.schemaVersion == 3 })
    }

    /**
     * The APK's own 場面 are the first release and stay as they are: a progress
     * file from before `resumeAt` counted 練到一半 along their 問句, so that
     * number is read against them. They hash the same as tuji-ios's copy
     * (`theBundledScenesAreTheFirstRelease`). To change a 場面, publish it
     * from the server (docs/adr/0006 in the parent repo).
     */
    @Test fun `the bundled scenes are the first release`() {
        assertEquals(22, catalog.scenes.size)
        assertTrue(catalog.scenes.all { it.revision == 1 })
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        dir.listFiles { file -> file.name.endsWith(".json") }!!.sortedBy { it.name }.forEach { digest.update(it.readBytes()) }
        assertEquals(
            "81632e9ed21a14ff8ee585a67843b02312ad0df72ddc8542b57dfdbab5f8c758",
            digest.digest().joinToString("") { "%02x".format(it) },
        )
    }

    /** The scene list filters groups by 地區, so a group is one 地區's. */
    @Test fun `the scenes of a group share a destination`() {
        catalog.groups.forEach { assertEquals(it.id, 1, it.scenes.map { s -> s.destination }.toSet().size) }
    }

    /** Japanese 場面 are explained in 繁中, 簡中 and English; Australian ones in 繁中 and 簡中. */
    @Test fun `every copy is written in its destination's languages`() {
        catalog.scenes.forEach { scene ->
            val needsEnglish = when (scene.destination) {
                Destination.JAPAN -> true
                Destination.AUSTRALIA -> false
            }
            val texts = listOf(scene.title, scene.summary) + scene.questions.flatMap { q -> listOf(q.goal, q.explanation) + q.choices.map { it.text } }
            texts.forEach { text ->
                assertTrue(scene.id.raw, text.all.all { it.isNotBlank() })
                assertTrue("${scene.id.raw}: ${text.zhHant} has no English", !needsEnglish || text.en != null)
            }
            scene.questions.forEach { assertTrue(it.id.raw, it.response.text.isNotEmpty()) }
            assertFalse(scene.id.raw, scene.audience.primary in scene.audience.also)
            assertEquals(scene.id.raw, scene.audience.also.toSet().size, scene.audience.also.size)
        }
    }

    @Test fun `a scene outside the known destinations does not decode`() {
        val raw = read("cafe.json")
        val other = SceneCatalog.json.parseToJsonElement(raw).jsonObject.toMutableMap()
        other["destination"] = JsonPrimitive("korea")
        val failed = runCatching { SceneCatalog.json.decodeFromString(PracticeScene.serializer(), kotlinx.serialization.json.JsonObject(other).toString()) }
        assertTrue(failed.exceptionOrNull() is SerializationException)
        other["destination"] = JsonPrimitive("australia")
        val australian = SceneCatalog.json.decodeFromString(PracticeScene.serializer(), kotlinx.serialization.json.JsonObject(other).toString())
        assertEquals(Destination.AUSTRALIA, australian.destination)
    }

    /** An Australian scene explained in Chinese only reads its 繁中 in an English or Japanese interface. */
    @Test fun `copy without English reads Traditional Chinese`() {
        val text = LocalizedText("加熱", "加热")
        assertEquals("加热", text.resolved(UiLanguage.ZhHans))
        assertEquals("加熱", text.resolved(UiLanguage.En))
        assertEquals("加熱", text.resolved(UiLanguage.Ja))
        assertEquals(listOf("加熱", "加热"), text.all)
    }

    @Test fun `each destination gets its own scenes`() {
        assertEquals(catalog.scenes.size, catalog.scenesIn(Destination.JAPAN).scenes.size)
        assertTrue(catalog.scenesIn(Destination.AUSTRALIA).isEmpty)
    }

    @Test fun `every scene has five to seven 問句`() {
        catalog.scenes.forEach { assertTrue(it.id.raw, it.questions.size in 5..7) }
    }

    @Test fun `released scenes are in the index and the free ones are released`() {
        val index = SceneCatalog.index(read)
        assertTrue(index.released.all { it in index.ids })
        catalog.scenes.filter { it.access == SceneAccess.Free }.forEach { assertTrue(it.id.raw, it.id in index.released) }
    }

    @Test fun `a staged scene stages every 問句 and every route names only its own`() {
        catalog.scenes.forEach { scene ->
            val stage = scene.stage ?: return@forEach
            val ids = scene.questions.map { it.id }.toSet()
            assertEquals(scene.id.raw, ids.map { it.raw }.toSet(), stage.steps.keys)
            assertEquals(scene.id.raw, ids, stage.routes.flatMap { it.questions }.toSet())
            assertFalse(scene.id.raw, stage.routes.first().isOptional)
        }
    }

    @Test fun `every clip a scene names is in the APK`() {
        val audio = File(dir, "audio")
        catalog.scenes.forEach { scene ->
            scene.questions.forEach { q ->
                q.phrasings.mapNotNull { it.spoken?.audio }.forEach { assertTrue(it, File(audio, it).exists()) }
                q.response.clip?.let { assertTrue(it.audio, File(audio, it.audio).exists()) }
            }
            scene.stage?.steps?.values?.flatMap { it.replies.orEmpty() }?.filter { it.isSpoken }?.forEach {
                assertTrue("${it.text} has no ${it.clip}", File(audio, it.clip).exists())
            }
        }
    }

    @Test fun `every stage image is in the APK`() {
        val images = File(dir, "images").list()!!.map { it.substringBeforeLast('.') }.toSet()
        catalog.scenes.forEach { scene ->
            scene.stage?.steps?.values?.forEach { step ->
                assertTrue(step.background, step.background in images)
                step.props.orEmpty().forEach { assertTrue(it, it in images) }
            }
        }
    }

    /** Australian scenes have no 點詞翻譯 yet. */
    @Test fun `every Japanese scene glosses every line it says`() {
        catalog.scenes.filter { it.destination == Destination.JAPAN }.forEach { scene ->
            assertNotNull(scene.id.raw, scene.glossTable)
            val lines = scene.questions.flatMap { q -> q.phrasings.mapNotNull { it.spoken?.text } + q.response.text } +
                scene.stage?.steps?.values?.flatMap { it.replies.orEmpty() }?.filter { it.isSpoken }?.map { it.text }.orEmpty()
            lines.forEach { assertNotNull("${scene.id.raw}: $it", scene.gloss(it)) }
        }
    }

    @Test fun `a screen's buttons answer its question's choices`() {
        catalog.scenes.flatMap { it.questions }.forEach { q ->
            q.phrasings.mapNotNull { it.screen }.forEach { screen ->
                assertTrue(q.id.raw, screen.buttons.all { b -> q.choices.any { it.id == b.choiceId } })
            }
        }
    }

    /** The clip name is the SHA-256 of what it says, as tuji-ios and the audio pipeline name it. */
    @Test fun `a reply's clip is named like iOS names it`() {
        val reply = StageReply("x", "はい", LocalizedText("", "", ""), true, LocalizedText("", "", ""))
        assertEquals("reply-8f90d85ec13a.mp3", reply.clip)
    }

    /** Same order as tuji-ios for the same phrasing, so both apps show one order. */
    @Test fun `choices are mixed by phrasing the way iOS mixes them`() {
        val question = catalog.scene(SceneId("konbini-checkout"))!!.questions.first()
        assertEquals(listOf("b", "c", "a"), question.choices(question.phrasings.first().id).map { it.id })
    }
}
