package app.tuji.android.core.scenes

import app.tuji.android.core.model.Destination
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Which revision of each 場面 to show, and what is left to download.
class SceneShelfTest {
    /** cafe r1 and taxi r1 are in the app, with the clips the app has. */
    private val bundle = SceneBundle(
        SceneCatalog(listOf(
            SceneFixture.group("food", listOf(SceneFixture.scene(SceneFixture.sceneJson("cafe")))),
            SceneFixture.group("town", listOf(SceneFixture.scene(SceneFixture.sceneJson("taxi")))),
        )),
    ) { name, sha256 ->
        name in setOf("cafe.q0.p1.mp3", "taxi.q0.p1.mp3") && SceneFixture.sha256("bundled $name".toByteArray()) == sha256
    }
    private val both = listOf("food" to listOf("cafe"), "town" to listOf("taxi", "bank"))

    /** cafe r2 adds a 問句 with a new clip and keeps the old clip and photo. */
    private val cafe2 = SceneFixture.stored(
        SceneFixture.sceneJson("cafe", revision = 2, title = "第二版", clips = listOf("cafe.q0.p1.mp3", "cafe.q1.p1.mp3")),
        listOf("cafe.q0.p1.mp3" to "bundled cafe.q0.p1.mp3", "cafe.q1.p1.mp3" to "new clip", "bg-cafe" to "photo"),
    )
    private val newClip = SceneFixture.file("new clip", "mp3")
    private val bank = SceneFixture.stored(
        SceneFixture.sceneJson("bank", title = "銀行"),
        listOf("bank.q0.p1.mp3" to "bank clip", "bg-bank" to "bank photo"),
    )
    private val bankFiles = setOf(SceneFixture.file("bank clip", "mp3"), SceneFixture.file("bank photo", "jpg"))

    private fun cafe(revision: Int, title: String = "t", clips: List<String> = listOf("cafe.q0.p1.mp3"), schema: Int = 3, media: List<Pair<String, String>>) =
        SceneFixture.stored(SceneFixture.sceneJson("cafe", revision = revision, title = title, clips = clips, schema = schema), media)

    private val sameMedia = listOf("cafe.q0.p1.mp3" to "bundled cafe.q0.p1.mp3", "bg-cafe" to "photo")

    private fun contents(index: RemoteSceneIndex?, packages: List<StoredScenePackage> = emptyList(), files: Set<String> = emptySet()) =
        SceneShelf.contents(bundle, index, packages, files) { "/downloaded/$it" }

    private fun shown(contents: SceneShelf.Contents) = contents.catalog.scenes.map { "${it.id.raw} r${it.revision}" }

    private fun toFetch(index: RemoteSceneIndex, packages: List<StoredScenePackage>) =
        SceneShelf.packagesToFetch(bundle, index, packages, Destination.JAPAN).map { "${it.id.raw} r${it.revision}" }

    private fun missing(id: String, index: RemoteSceneIndex, packages: List<StoredScenePackage>, files: Set<String>) =
        SceneShelf.mediaToFetch(SceneId(id), bundle, index, packages, files).map { it.name }

    private fun index(vararg stored: StoredScenePackage, draft: Boolean = false, groups: List<Pair<String, List<String>>> = both) =
        SceneFixture.index(stored.map { SceneFixture.entry(it, draft) }, groups)

    @Test fun `a catalogue is taken only when it is newer than the one here`() {
        fun index(channel: String, number: Int) = SceneFixture.index(emptyList(), listOf("town" to emptyList()), channel, number)
        assertTrue(SceneShelf.accepts(index("published", 1), null))
        assertTrue(SceneShelf.accepts(index("published", 6), index("published", 5)))
        assertFalse(SceneShelf.accepts(index("published", 5), index("published", 5)))
        assertFalse(SceneShelf.accepts(index("published", 4), index("published", 5)))
        // Another catalogue: the debug app signed in or out.
        assertTrue(SceneShelf.accepts(index("published", 1), index("draft", 9)))
        assertTrue(SceneShelf.accepts(index("draft", 1), index("published", 9)))
    }

    @Test fun `a catalogue without a number does not decode`() {
        val start = """{"filesBase":"https://files.example.com/f","groups":[],"scenes":[],"channel":"""
        val missing = runCatching {
            SceneCatalog.json.decodeFromString(RemoteSceneIndex.serializer(), start + "\"published\"}")
        }.exceptionOrNull()
        assertTrue("got $missing", missing is SerializationException)
        val draft = SceneCatalog.json.decodeFromString(RemoteSceneIndex.serializer(), start + "\"draft\",\"catalogRevision\":3,\"code\":\"1a2b3c4d\"}")
        assertEquals("draft", draft.channel)
        assertEquals(3, draft.catalogRevision)
        assertEquals("1a2b3c4d", draft.code)
    }

    @Test fun `without an index the shelf is the bundle`() {
        val contents = contents(null)
        assertEquals(listOf("food", "town"), contents.catalog.groups.map { it.id })
        assertEquals(bundle.catalog.scenes, contents.catalog.scenes)
        assertTrue(contents.keep.isEmpty())
    }

    @Test fun `a revision shows only once every file is here`() {
        val index = index(cafe2)
        assertEquals(listOf("cafe r2"), toFetch(index, emptyList()))
        assertTrue(toFetch(index, listOf(cafe2)).isEmpty())
        assertEquals(listOf("cafe r1", "taxi r1"), shown(contents(index, listOf(cafe2))))
        assertEquals(listOf("cafe.q1.p1.mp3"), missing("cafe", index, listOf(cafe2), emptySet()))

        val here = contents(index, listOf(cafe2), setOf(newClip))
        assertEquals(listOf("cafe r2", "taxi r1"), shown(here))
        val cafe = here.catalog.scene(SceneId("cafe"))!!
        assertTrue(cafe.media.isReady)
        assertEquals(mapOf("cafe.q1.p1.mp3" to "/downloaded/$newClip"), cafe.media.files)
        assertTrue(missing("cafe", index, listOf(cafe2), setOf(newClip)).isEmpty())
    }

    @Test fun `a brand new scene shows its text before its files`() {
        val index = index(bank)
        assertEquals(listOf("cafe r1", "taxi r1"), shown(contents(index)))
        val contents = contents(index, listOf(bank))
        assertEquals(listOf("taxi", "bank"), contents.catalog.groups.last().scenes.map { it.id.raw })
        val bank = contents.catalog.scene(SceneId("bank"))!!
        assertFalse(bank.media.isReady)
        assertEquals(listOf("bank.q0.p1.mp3", "bg-bank"), bank.media.missing.map { it.name })
        assertTrue(contents(index, listOf(this.bank), bankFiles).catalog.scene(SceneId("bank"))!!.media.isReady)
    }

    @Test fun `a rollback published under a larger number replaces the bad one`() {
        val good = cafe(3, title = "第一版", media = sameMedia)
        val index = index(good)
        assertEquals(listOf("cafe r3"), toFetch(index, listOf(cafe2)))
        // All its files are the app's own, so it shows as soon as its text is here.
        val contents = contents(index, listOf(cafe2, good), setOf(newClip))
        assertEquals(listOf("cafe r3", "taxi r1"), shown(contents))
        assertEquals(setOf(good.file), contents.keep)
    }

    @Test fun `the catalogue taken says which revision shows, even an older one`() {
        // A draft discarded, or the debug app signed out: the catalogue taken
        // lists cafe r2 while r3 is here. Older copies are kept out by number.
        val cafe3 = cafe(3, title = "第三版", media = sameMedia)
        val older = index(cafe2)
        assertEquals(listOf("cafe r2"), toFetch(older, listOf(cafe3)))
        // Until r2 is all here, the one before it.
        assertEquals(listOf("cafe r1", "taxi r1"), shown(contents(older, listOf(cafe3))))
        assertEquals(listOf("cafe.q1.p1.mp3"), missing("cafe", older, listOf(cafe2, cafe3), emptySet()))
        val here = contents(older, listOf(cafe2, cafe3), setOf(newClip))
        assertEquals(listOf("cafe r2", "taxi r1"), shown(here))
        assertEquals(setOf(cafe2.file), here.keep)
    }

    @Test fun `a draft pushed again under the same number replaces the first`() {
        val again = cafe(2, title = "又改了", media = sameMedia)
        val index = index(again, draft = true)
        assertEquals(listOf("cafe r2"), toFetch(index, listOf(cafe2)))
        for (packages in listOf(listOf(cafe2, again), listOf(again, cafe2))) {
            val contents = contents(index, packages, setOf(newClip))
            assertEquals("又改了", contents.catalog.scene(SceneId("cafe"))!!.title.zhHant)
            assertEquals(setOf(again.file), contents.keep)
        }
    }

    @Test fun `a withdrawn scene disappears and a bundled one does not`() {
        val empty = SceneFixture.index(emptyList(), emptyList())
        val contents = contents(empty, listOf(bank, cafe2), bankFiles + newClip)
        assertEquals(listOf("cafe r2", "taxi r1"), shown(contents))
        assertEquals(setOf(cafe2.file), contents.keep)
        // Before any catalogue was read there is no telling, so what is here stays.
        assertEquals(listOf("cafe r2", "taxi r1", "bank r1"), shown(contents(null, listOf(bank, cafe2), bankFiles + newClip)))
    }

    @Test fun `japanese schema four downloads while australian schema four remains unavailable`() {
        val japan = SceneFixture.stored(
            SceneFixture.sceneJson("jp-new", schema = 4).replace(
                "\"wordIds\":[]",
                """"beforeQuestion":{"zh-Hant":"背景","zh-Hans":"背景","en":"Context"},"wordReveal":"afterResolution","wordIds":["door"]""",
            ),
            listOf("jp-new.q0.p1.mp3" to "jp clip", "bg-jp-new" to "jp photo"),
        )
        val australia = SceneFixture.stored(
            SceneFixture.sceneJson("au-new", schema = 4, destination = "australia"),
            listOf("au-new.q0.p1.mp3" to "au clip", "bg-au-new" to "au photo"),
        )
        val index = index(japan, australia, groups = listOf("town" to listOf("jp-new"), "sydney" to listOf("au-new")))
        assertEquals(listOf("jp-new r1"), toFetch(index, emptyList()))
        assertTrue(SceneShelf.packagesToFetch(bundle, index, emptyList(), Destination.AUSTRALIA).isEmpty())
        val packages = listOf(japan, australia)
        val files = setOf(SceneFixture.file("jp clip", "mp3"), SceneFixture.file("jp photo", "jpg"),
            SceneFixture.file("au clip", "mp3"), SceneFixture.file("au photo", "jpg"))
        val loaded = contents(index, packages, files).catalog.scene(SceneId("jp-new"))!!
        assertTrue(loaded.media.isReady)
        assertEquals("Context", loaded.questions.single().beforeQuestion?.en)
        assertTrue(loaded.questions.single().hasProtectedWords)
        assertNull(contents(index, packages, files).catalog.scene(SceneId("au-new")))
        assertNull(contents(null, packages, files).catalog.scene(SceneId("au-new")))
        assertTrue(missing("au-new", index, packages, emptySet()).isEmpty())
    }

    @Test fun `a scene this app cannot play is nowhere`() {
        val future = cafe(2, schema = 99, media = sameMedia)
        val unknown = RemoteSceneIndex.Entry(SceneId("bank"), 1, 99, "japan", bank.file)
        val index = SceneFixture.index(listOf(SceneFixture.entry(future), unknown), both)
        assertTrue(toFetch(index, emptyList()).isEmpty())
        assertEquals(listOf("cafe r1", "taxi r1"), shown(contents(index, listOf(future))))
        assertTrue(missing("cafe", index, listOf(future), emptySet()).isEmpty())
    }

    @Test fun `a half downloaded scene the catalogue no longer points at is hidden`() {
        // bank r1's text came; before its files did, the server moved it to a format this app does not play.
        val future = RemoteSceneIndex.Entry(SceneId("bank"), 2, 99, "japan", SceneFixture.file("bank r2", "json"))
        val moved = SceneFixture.index(listOf(future), both)
        assertEquals(listOf("cafe r1", "taxi r1"), shown(contents(moved, listOf(bank))))
        assertTrue(missing("bank", moved, listOf(bank), emptySet()).isEmpty())
        // Once all of it is here it plays.
        assertEquals(listOf("cafe r1", "taxi r1", "bank r1"), shown(contents(moved, listOf(bank), bankFiles)))
        // The same for a stale catalogue that points below it.
        val bank2 = SceneFixture.stored(SceneFixture.sceneJson("bank", revision = 2), listOf("bank.q0.p1.mp3" to "bank clip 2"))
        val stale = SceneFixture.index(listOf(SceneFixture.entry(bank)), both)
        assertEquals(listOf("cafe r1", "taxi r1"), shown(contents(stale, listOf(bank2))))
    }

    @Test fun `a newer bundle wins over an older download`() {
        val newer = SceneBundle(SceneCatalog.of(listOf(SceneFixture.scene(SceneFixture.sceneJson("cafe", revision = 5))))) { _, _ -> false }
        val index = index(cafe2)
        val contents = SceneShelf.contents(newer, index, listOf(cafe2), setOf(newClip)) { it }
        assertEquals(listOf("cafe r5"), shown(contents))
        assertTrue(SceneShelf.packagesToFetch(newer, index, emptyList(), Destination.JAPAN).isEmpty())
        assertTrue(SceneShelf.mediaToFetch(SceneId("cafe"), newer, index, listOf(cafe2), emptySet()).isEmpty())
    }

    @Test fun `a small edit fetches only what changed`() {
        // The first line was recorded again: same name, other bytes.
        val edited = cafe(3, clips = listOf("cafe.q0.p1.mp3", "cafe.q1.p1.mp3"), media = listOf(
            "cafe.q0.p1.mp3" to "recorded again", "cafe.q1.p1.mp3" to "new clip", "bg-cafe" to "photo",
        ))
        assertEquals(listOf("cafe.q0.p1.mp3"), missing("cafe", index(edited), listOf(cafe2, edited), setOf(newClip)))
    }

    @Test fun `a half downloaded draft does not hold back the agreed version`() {
        val draft = SceneFixture.stored(SceneFixture.sceneJson("bank", revision = 2), listOf("bank.q0.p1.mp3" to "never finished", "bg-bank" to "bank photo"))
        val index = index(bank)
        assertEquals(listOf("bank.q0.p1.mp3", "bg-bank"), missing("bank", index, listOf(bank, draft), emptySet()))
        assertEquals("bank r1", shown(contents(index, listOf(bank, draft), bankFiles)).last())
    }

    @Test fun `scenes of another destination are not fetched`() {
        val sydney = SceneFixture.stored(
            SceneFixture.sceneJson("sydney-cafe", destination = "australia"),
            listOf("sydney-cafe.q0.p1.mp3" to "g'day", "bg-sydney-cafe" to "photo"),
        )
        val index = index(bank, sydney, groups = listOf("town" to listOf("bank"), "sydney" to listOf("sydney-cafe")))
        assertEquals(listOf("bank r1"), toFetch(index, emptyList()))
        assertEquals(listOf("sydney-cafe"), SceneShelf.packagesToFetch(bundle, index, emptyList(), Destination.AUSTRALIA).map { it.id.raw })
    }

    @Test fun `what is kept includes the version in use and the one on its way`() {
        val cafe3 = cafe(3, clips = listOf("cafe.q9.p1.mp3"), media = listOf("cafe.q9.p1.mp3" to "not here yet", "bg-cafe" to "photo"))
        val contents = contents(index(cafe3), listOf(cafe2, cafe3), setOf(newClip))
        assertEquals(listOf("cafe r2", "taxi r1"), shown(contents))
        assertEquals(setOf(cafe2.file, cafe3.file), contents.keep)
    }

    @Test fun `the groups are the catalogue's and a bundled scene is never lost`() {
        val contents = contents(index(bank, groups = listOf("money" to listOf("bank"), "town" to emptyList())), listOf(bank))
        // taxi joins the group of its own id, cafe's group comes last.
        assertEquals(listOf("money", "town", "food"), contents.catalog.groups.map { it.id })
        assertEquals(listOf(listOf("bank"), listOf("taxi"), listOf("cafe")), contents.catalog.groups.map { g -> g.scenes.map { it.id.raw } })
    }

    @Test fun `a new photo brings its places and a prop its name`() {
        val places = StageBackdrop(0.4f, 0.6f, listOf(0.5f to 0.7f), 0.2f)
        val label = LocalizedText("存摺", "存折", "Passbook")
        val pkg = StoredScenePackage(bank.file, bank.content.copy(media = bank.content.media.map {
            if (it.name == "bg-bank") it.copy(backdrop = places) else it.copy(label = label)
        }))
        val media = contents(index(bank), listOf(pkg), bankFiles).catalog.scene(SceneId("bank"))!!.media
        assertEquals(places, media.backdrop("bg-bank"))
        assertEquals(label, media.labels["bank.q0.p1.mp3"])
    }

    @Test fun `the app's own pictures are known by name`() {
        val scene = SceneFixture.scene(SceneFixture.sceneJson("cafe", background = "scene-bg-cafe"))
        assertEquals(setOf("scene-bg-cafe"), scene.imageNames)
        assertTrue("scene-bg-cafe" in SceneBundle(SceneCatalog.of(listOf(scene))) { _, _ -> false }.images)
    }
}
