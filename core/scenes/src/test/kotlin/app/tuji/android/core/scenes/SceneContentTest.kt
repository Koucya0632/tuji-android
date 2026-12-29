package app.tuji.android.core.scenes

import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.UiLanguage
import java.io.File
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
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

    /** A 場面 may be published with fields added after an App shipped. That App skips them and reads the 場面 as it always has. */
    @Test fun `fields this app does not know are skipped`() {
        val raw = read("taxi.json")
        val added = mapOf("addedLater" to JsonObject(mapOf("zh-Hant" to JsonPrimitive("x"))))
        fun JsonElement.withAdded(vararg changed: Pair<String, JsonElement>) = JsonObject(jsonObject + added + changed)
        val scene = SceneCatalog.json.parseToJsonElement(raw)
        val newer = scene.withAdded(
            "questions" to JsonArray(scene.jsonObject.getValue("questions").jsonArray.map { question ->
                question.withAdded("phrasings" to JsonArray(question.jsonObject.getValue("phrasings").jsonArray.map { it.withAdded() }))
            }),
        )
        assertEquals(SceneFixture.scene(raw), SceneFixture.scene(newer.toString()))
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

    /** 進店前看一眼 shows each way to answer on its own line. */
    @Test fun `a response splits into its ways with nothing lost`() {
        catalog.scenes.forEach { scene ->
            scene.questions.forEach { question ->
                val ways = scene.ways(question.response)
                assertEquals(question.id.raw, question.response.text, ways.joinToString("／") { it.text })
                assertTrue(question.id.raw, ways.none { it.text.isEmpty() })
                ways.forEach { way -> way.tokens?.let { tokens -> assertEquals(question.id.raw, way.text, tokens.joinToString("") { it.t }) } }
            }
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
