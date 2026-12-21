package app.tuji.android.core.scenes

import app.tuji.android.core.model.Destination
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

// When 場面 arrive: on Wi-Fi by themselves, on mobile data when one is opened.
class SceneLibraryTest {
    @get:Rule val temp = TemporaryFolder()

    /** taxi r1 is in the app; the server also has bank (free) and visa (永久會員). */
    private val bundle = SceneBundle(SceneCatalog(listOf(SceneFixture.group("town", listOf(SceneFixture.scene(SceneFixture.sceneJson("taxi"))))))) { _, _ -> false }
    private val remote = FakeSceneRemote()
    private val network = FakeSceneNetwork()
    private val directory: File get() = File(temp.root, "scene-packages")

    private val taxi = SceneId("taxi")
    private val bank = SceneId("bank")
    private val visa = SceneId("visa")
    private val post = SceneId("post")

    private fun TestScope.library(now: () -> Long = { 0L }, checksEveryTime: Boolean = true) = SceneLibrary(
        bundle = bundle,
        store = SceneStore(directory),
        remote = remote,
        network = network,
        scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
        io = StandardTestDispatcher(testScheduler),
        checksEveryTime = checksEveryTime,
        now = now,
    )

    private fun TestScope.refresh(library: SceneLibrary, isMember: Boolean = false, destination: Destination = Destination.JAPAN) {
        library.refresh(destination, isMember)
        advanceUntilIdle()
    }

    private fun TestScope.open(library: SceneLibrary, id: SceneId, isMember: Boolean = false) {
        library.open(id, isMember)
        advanceUntilIdle()
    }

    private fun publishBankAndVisa() = remote.publish(listOf(
        Published(SceneFixture.sceneJson("bank"), listOf("bank.q0.p1.mp3" to "bank clip", "bg-bank" to "bank photo")),
        Published(SceneFixture.sceneJson("visa", access = "lifetime"), listOf("visa.q0.p1.mp3" to "visa clip", "bg-visa" to "visa photo")),
    ))

    /** Bank at `revision`, with `clips` clips and a photo. */
    private fun bankAt(revision: Int, clips: Int): Published {
        val names = (0 until clips).map { "bank.q$it.p1.mp3" }
        return Published(SceneFixture.sceneJson("bank", revision = revision, clips = names), names.map { it to "r$revision $it" } + ("bg-bank" to "bank photo"))
    }

    @Test fun `damaged downloaded media is not ready after restart and is fetched again`() = runTest {
        remote.publish(listOf(bankAt(1, clips = 1)))
        val first = library()
        refresh(first)
        assertEquals(listOf("taxi r1", "bank r1"), ready(first))
        val clip = SceneFixture.file("r1 bank.q0.p1.mp3", "mp3")
        val store = SceneStore(directory)
        File(store.path(clip)).writeText("damaged")
        remote.forget()
        network.online = false
        val restarted = library()
        advanceUntilIdle()
        assertEquals(SceneDownload.Waiting, state(restarted, bank))
        network.online = true
        refresh(restarted)
        assertEquals(listOf("taxi r1", "bank r1"), ready(restarted))
        assertTrue(clip in remote.mediaRequested)
        assertEquals("r1 bank.q0.p1.mp3", File(store.path(clip)).readText())
    }

    @Test fun `changed but decodable package is hidden and fetched again`() = runTest {
        val published = bankAt(1, clips = 1)
        remote.publish(listOf(published))
        val first = library()
        refresh(first)
        val file = File(directory, "packages/${published.stored.file}")
        file.writeBytes(published.bytes + byteArrayOf(32))
        remote.forget()
        network.online = false
        val restarted = library()
        assertNull(restarted.catalog.value.scene(bank))
        network.online = true
        refresh(restarted)
        assertEquals(listOf("taxi r1", "bank r1"), ready(restarted))
        assertTrue(published.stored.file in remote.requested)
        assertTrue(file.readBytes().contentEquals(published.bytes))
    }

    @Test fun `refresh and open wait for background cache verification`() = runTest {
        remote.publish(listOf(bankAt(1, clips = 1)))
        val delegate = StandardTestDispatcher(testScheduler)
        var released = false
        val pending = mutableListOf<Pair<CoroutineContext, Runnable>>()
        val gate = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                if (released) delegate.dispatch(context, block) else pending += context to block
            }
        }
        val library = SceneLibrary(
            bundle = bundle,
            store = SceneStore(directory),
            remote = remote,
            network = network,
            scope = CoroutineScope(SupervisorJob() + delegate),
            io = gate,
            checksEveryTime = true,
        )
        library.refresh(Destination.JAPAN, isMember = false)
        library.open(bank, isMember = false)
        runCurrent()
        assertEquals(listOf(taxi), library.catalog.value.scenes.map { it.id })
        assertEquals(SceneCacheState.Loading, library.cacheState.value)
        assertTrue(pending.isNotEmpty())
        assertEquals(0, remote.indexRequests)
        assertTrue(remote.requested.isEmpty())
        released = true
        pending.toList().forEach { (context, block) -> delegate.dispatch(context, block) }
        pending.clear()
        advanceUntilIdle()
        assertEquals(SceneCacheState.Ready, library.cacheState.value)
        assertEquals(listOf("taxi r1", "bank r1"), ready(library))
    }

    @Test fun `cache load failure keeps scene operations closed`() = runTest {
        remote.publish(listOf(bankAt(1, clips = 1)))
        val first = library()
        refresh(first)
        val clip = SceneFixture.file("r1 bank.q0.p1.mp3", "mp3")
        File(SceneStore(directory).path(clip)).delete()
        remote.forget()
        val failing = SceneLibrary(
            bundle = SceneBundle(bundle.catalog) { _, _ -> error("fixture read failure") },
            store = SceneStore(directory),
            remote = remote,
            network = network,
            scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
            io = StandardTestDispatcher(testScheduler),
        )
        failing.refresh(Destination.JAPAN, isMember = false)
        failing.open(bank, isMember = false)
        advanceUntilIdle()
        assertEquals(SceneCacheState.Failed, failing.cacheState.value)
        assertEquals(0, remote.indexRequests)
        assertTrue(remote.requested.isEmpty())
    }

    @Test fun `failed cache can be retried once and opened after recovery`() = runTest {
        remote.publish(listOf(bankAt(1, clips = 1)))
        val first = library()
        refresh(first)
        val clip = SceneFixture.file("r1 bank.q0.p1.mp3", "mp3")
        File(SceneStore(directory).path(clip)).delete()
        remote.forget()
        var broken = true
        var ioDispatches = 0
        val delegate = StandardTestDispatcher(testScheduler)
        val countingIo = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                ioDispatches++
                delegate.dispatch(context, block)
            }
        }
        val recovering = SceneLibrary(
            bundle = SceneBundle(bundle.catalog) { _, _ ->
                if (broken) error("fixture read failure")
                false
            },
            store = SceneStore(directory),
            remote = remote,
            network = network,
            scope = CoroutineScope(SupervisorJob() + delegate),
            io = countingIo,
        )
        recovering.open(bank, isMember = false)
        advanceUntilIdle()
        assertEquals(SceneCacheState.Failed, recovering.cacheState.value)
        assertEquals(1, ioDispatches)
        assertTrue(remote.requested.isEmpty())
        recovering.retryCacheLoad()
        advanceUntilIdle()
        assertEquals(SceneCacheState.Failed, recovering.cacheState.value)
        assertEquals(2, ioDispatches)
        broken = false
        recovering.retryCacheLoad()
        recovering.retryCacheLoad()
        advanceUntilIdle()
        assertEquals(SceneCacheState.Ready, recovering.cacheState.value)
        assertEquals(3, ioDispatches)
        assertEquals(SceneDownload.Waiting, state(recovering, bank))
        assertTrue(remote.requested.isEmpty())
        open(recovering, bank)
        assertEquals(listOf("taxi r1", "bank r1"), ready(recovering))
        assertTrue(clip in remote.mediaRequested)
    }

    @Test fun `an older catalogue served after a newer one changes nothing`() = runTest {
        remote.publish(listOf(bankAt(1, clips = 1)), number = 5)
        val library = library()
        refresh(library)
        assertEquals(listOf("taxi r1", "bank r1"), ready(library))
        // Served late, by a CDN or another server: from before bank.
        remote.publish(emptyList(), number = 4)
        refresh(library)
        assertEquals(listOf("taxi r1", "bank r1"), ready(library))
        assertEquals(5, SceneStore(directory).index()?.catalogRevision)
        // The same number is the same catalogue.
        remote.publish(emptyList(), number = 5)
        refresh(library)
        assertEquals(listOf("taxi r1", "bank r1"), ready(library))
        // A newer one without bank takes it down.
        remote.publish(emptyList(), number = 6)
        refresh(library)
        assertEquals(listOf("taxi r1"), ready(library))
    }

    private fun ready(library: SceneLibrary) = library.catalog.value.scenes.filter { it.media.isReady }.map { "${it.id.raw} r${it.revision}" }

    private fun state(library: SceneLibrary, id: SceneId) = library.download(library.catalog.value.scene(id)!!, library.downloads.value)

    // MARK: - On Wi-Fi

    @Test fun `japanese schema four downloads and survives offline restart`() = runTest {
        val json = SceneFixture.sceneJson("jp-new", schema = 4).replace(
            "\"wordIds\":[]",
            """"beforeQuestion":{"zh-Hant":"背景","zh-Hans":"背景","en":"Context"},"wordReveal":"afterResolution","wordIds":["door"]""",
        )
        remote.publish(listOf(Published(json, listOf("jp-new.q0.p1.mp3" to "jp clip", "bg-jp-new" to "jp photo"))))
        val first = library()
        refresh(first)
        val scene = first.catalog.value.scene(SceneId("jp-new"))!!
        assertTrue(scene.media.isReady)
        assertTrue(scene.questions.single().hasProtectedWords)
        assertEquals("Context", scene.questions.single().beforeQuestion?.en)
        network.online = false
        val relaunched = library()
        advanceUntilIdle()
        val restored = relaunched.catalog.value.scene(SceneId("jp-new"))!!
        assertTrue(restored.media.isReady)
        assertTrue(restored.questions.single().hasProtectedWords)
        assertEquals("jp clip", File(restored.media.files.getValue("jp-new.q0.p1.mp3")).readText())
    }

    @Test fun `on wifi every scene this account can practise is fetched`() = runTest {
        publishBankAndVisa()
        val library = library()
        assertEquals(listOf(taxi), library.catalog.value.scenes.map { it.id })
        refresh(library)
        assertEquals(listOf("taxi r1", "bank r1"), ready(library))
        // Visa is in the list, behind its lock, and none of its files were asked for.
        assertEquals(2, library.catalog.value.scene(visa)!!.media.missing.size)
        assertEquals(SceneDownload.Waiting, state(library, visa))
        assertEquals(setOf(SceneFixture.file("bank clip", "mp3"), SceneFixture.file("bank photo", "jpg")), remote.mediaRequested.toSet())
        assertNull(state(library, bank))
        val clip = library.catalog.value.scene(bank)!!.media.files.getValue("bank.q0.p1.mp3")
        assertEquals("bank clip", File(clip).readText())
    }

    @Test fun `buying lifetime fetches the rest`() = runTest {
        publishBankAndVisa()
        val library = library()
        refresh(library)
        refresh(library, isMember = true)
        assertEquals(listOf("taxi r1", "bank r1", "visa r1"), ready(library))
        assertEquals(remote.requested.size, remote.requested.toSet().size)
    }

    @Test fun `a scene made free reaches a free account`() = runTest {
        remote.publish(listOf(Published(SceneFixture.sceneJson("bank", access = "lifetime"), listOf("bank.q0.p1.mp3" to "bank clip", "bg-bank" to "bank photo"))))
        val library = library()
        refresh(library, isMember = true)
        remote.publish(listOf(bankAt(2, clips = 1)))
        refresh(library)
        assertEquals(listOf("taxi r1", "bank r2"), ready(library))
    }

    @Test fun `leaving wifi stops the queue`() = runTest {
        remote.publish(listOf(bankAt(1, clips = 12)))
        remote.onMedia = { if (it == 2) network.allowsAutoDownload = false }
        val library = library()
        refresh(library)
        // Those already on their way, and not one more.
        assertTrue("${remote.mediaRequested.size}", remote.mediaRequested.size in 2..4)
        assertEquals(listOf("taxi r1"), ready(library))
        assertEquals(SceneDownload.Waiting, state(library, bank))
    }

    @Test fun `an automatic download cut off by leaving Wi-Fi waits instead of failing`() = runTest {
        remote.publish(listOf(bankAt(1, clips = 12)))
        // The connection was bound to Wi-Fi; the phone is off it before this app is told.
        remote.onMedia = { if (it == 2) remote.cutOff = SceneNetworkRefused() }
        val library = library()
        refresh(library)
        assertEquals(SceneDownload.Waiting, state(library, bank))
        assertTrue("${remote.mediaRequested.size}", remote.mediaRequested.size < 12)
        // Opened on mobile data: the rest comes, the refused ones too.
        remote.onMedia = null
        network.allowsAutoDownload = false
        open(library, bank)
        assertEquals(listOf("taxi r1", "bank r1"), ready(library))
    }

    @Test fun `a file that fails just as Wi-Fi goes waits instead of failing`() = runTest {
        remote.publish(listOf(bankAt(1, clips = 12)))
        remote.onMedia = {
            if (it == 2) {
                network.allowsAutoDownload = false
                remote.cutOff = IOException("connection reset")
            }
        }
        val library = library()
        refresh(library)
        assertEquals(SceneDownload.Waiting, state(library, bank))
    }

    @Test fun `opening a scene whose download has just stopped fetches the rest`() = runTest {
        remote.publish(listOf(bankAt(1, clips = 12)))
        val library = library()
        // Off Wi-Fi before this app is told: the first clip is refused, the next three hang.
        val held = CompletableDeferred<Unit>()
        remote.hold = held
        remote.onMedia = { if (it == 1) throw SceneNetworkRefused() }
        library.refresh(Destination.JAPAN, false)
        advanceUntilIdle()
        network.allowsAutoDownload = false
        // Opened now, while the stopped round winds down.
        library.open(bank, false)
        advanceUntilIdle()
        remote.onMedia = null
        remote.hold = null
        held.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("taxi r1", "bank r1"), ready(library))
    }

    @Test fun `only someone opening a scene lets its files use any network`() = runTest {
        publishBankAndVisa()
        val library = library()
        refresh(library)
        val bankFiles = listOf(SceneFixture.file("bank clip", "mp3"), SceneFixture.file("bank photo", "jpg"))
        assertEquals(listOf(false, false), bankFiles.map { remote.anyNetwork[it] })
        // A 場面's text is a few KB, fetched wherever there is a network.
        assertTrue(remote.requested.filter { it.endsWith(".json") }.all { remote.anyNetwork[it] == true })
        open(library, visa, isMember = true)
        val visaFiles = listOf(SceneFixture.file("visa clip", "mp3"), SceneFixture.file("visa photo", "jpg"))
        assertEquals(listOf(true, true), visaFiles.map { remote.anyNetwork[it] })
    }

    @Test fun `an interrupted download picks up where it stopped`() = runTest {
        remote.publish(listOf(bankAt(1, clips = 12)))
        remote.onMedia = { if (it == 2) network.allowsAutoDownload = false }
        refresh(library())
        val first = remote.mediaRequested.toSet()

        // The process is gone; a new one reads the same folder.
        network.allowsAutoDownload = true
        remote.onMedia = null
        remote.forget()
        val relaunched = library()
        advanceUntilIdle()
        assertEquals(SceneDownload.Waiting, state(relaunched, bank))
        refresh(relaunched)
        assertEquals(listOf("taxi r1", "bank r1"), ready(relaunched))
        assertEquals(13 - first.size, remote.mediaRequested.size)
        assertTrue(first.intersect(remote.mediaRequested.toSet()).isEmpty())
        assertEquals(remote.mediaRequested.size, remote.requested.size)
    }

    @Test fun `what was downloaded is on show after cache verification`() = runTest {
        publishBankAndVisa()
        refresh(library())
        network.online = false
        val relaunched = library()
        assertEquals(listOf(taxi), relaunched.catalog.value.scenes.map { it.id })
        advanceUntilIdle()
        assertEquals(listOf(taxi, bank, visa), relaunched.catalog.value.scenes.map { it.id })
        assertEquals(listOf("taxi r1", "bank r1"), ready(relaunched))
    }

    @Test fun `the old version stays until the new one is complete`() = runTest {
        remote.publish(listOf(bankAt(1, clips = 2)))
        val library = library()
        refresh(library)
        remote.publish(listOf(bankAt(2, clips = 6)))
        val during = mutableSetOf<String>()
        remote.onMedia = { during += ready(library) }
        refresh(library)
        assertEquals(setOf("taxi r1", "bank r1"), during)
        assertEquals(listOf("taxi r1", "bank r2"), ready(library))
    }

    @Test fun `airport bus stable IDs load versioned clips through update rollback and offline restart`() = runTest {
        fun published(name: String, expectedSha: String, revision: Int, voiceVersion: String): Published {
            val bytes = requireNotNull(javaClass.getResourceAsStream("/airport-bus/$name")).use { it.readBytes() }
            assertEquals(expectedSha, SceneFixture.sha256(bytes))
            val root = SceneCatalog.json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
            val questions = root.getValue("questions").jsonArray.map { element ->
                val q = element.jsonObject
                check("wordIds" !in q)
                buildJsonObject { q.forEach { (k, v) -> put(k, v) }; put("wordIds", JsonArray(emptyList())) }
            }
            val scene = buildJsonObject {
                root.forEach { (k, v) -> put(k, v) }
                put("questions", JsonArray(questions))
                put("revision", JsonPrimitive(revision))
            }.toString()
            val decoded = SceneFixture.scene(scene)
            val names = decoded.questions.flatMap { q ->
                q.phrasings.mapNotNull { it.spoken?.audio } + listOfNotNull(q.response.clip?.audio)
            }.distinct()
            assertEquals(24, names.size)
            // Synthetic media bytes; no real audio is loaded or played.
            return Published(scene, names.map { it to if (it.endsWith(".p2.mp3")) "$voiceVersion $it" else "unchanged $it" })
        }
        val oldSha = "974dc67de51324576b624dea922f65c016b543ace943e1b1a282d2b73ddacfaf"
        val stableSha = "13b29d0a2f8e46a6b8f3f9c8674666f257b8cf393b10f089aadd8bae731039b1"
        val old = published("pre-voice.json", oldSha, 1, "old")
        val stable = published("stable.json", stableSha, 2, "new")
        val rollback = published("pre-voice.json", oldSha, 3, "old")
        val airport = SceneId("airport-bus")
        val clips = old.stored.content.media.filter { it.name.endsWith(".p2.mp3") }.map { it.name }
        assertEquals(6, clips.size)
        fun checkMedia(library: SceneLibrary, revision: Int, version: String) {
            val scene = requireNotNull(library.catalog.value.scene(airport))
            assertEquals(revision, scene.revision)
            assertTrue(scene.media.isReady)
            for (name in clips) assertEquals("$version $name", File(requireNotNull(scene.media.files[name])).readText())
        }
        val library = library()
        remote.publish(listOf(old)); refresh(library, isMember = true)
        checkMedia(library, 1, "old")
        val observed = mutableSetOf<Int>()
        remote.publish(listOf(stable)); remote.forget()
        remote.onMedia = { library.catalog.value.scene(airport)?.let { observed += it.revision } }
        refresh(library, isMember = true)
        assertEquals(setOf(1), observed)
        checkMedia(library, 2, "new")
        assertEquals(clips.map { SceneFixture.file("new $it", "mp3") }.toSet(), remote.mediaRequested.toSet())
        remote.onMedia = null
        remote.publish(listOf(rollback)); refresh(library, isMember = true)
        checkMedia(library, 3, "old")
        network.online = false
        val reopened = library(); advanceUntilIdle()
        checkMedia(reopened, 3, "old")
    }

    @Test fun `station stable IDs load versioned clips through update rollback and offline restart`() = runTest {
        fun published(name: String, expectedSha: String, revision: Int, voiceVersion: String): Published {
            val bytes = requireNotNull(javaClass.getResourceAsStream("/station-stable/$name")).use { it.readBytes() }
            assertEquals(expectedSha, SceneFixture.sha256(bytes))
            val root = SceneCatalog.json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
            val questions = root.getValue("questions").jsonArray.map { element ->
                val q = element.jsonObject
                if ("wordIds" in q) q else buildJsonObject {
                    q.forEach { (k, v) -> put(k, v) }; put("wordIds", JsonArray(emptyList()))
                }
            }
            val scene = buildJsonObject {
                root.forEach { (k, v) -> put(k, v) }
                put("questions", JsonArray(questions))
                put("revision", JsonPrimitive(revision))
            }.toString()
            val decoded = SceneFixture.scene(scene)
            val names = decoded.questions.flatMap { q ->
                q.phrasings.mapNotNull { it.spoken?.audio } + listOfNotNull(q.response.clip?.audio)
            }.distinct()
            assertEquals(24, names.size)
            // Synthetic media bytes; no real audio is loaded or played.
            return Published(scene, names.map { it to if (it.endsWith(".p2.mp3") && !it.contains(".direction.")) "$voiceVersion $it" else "unchanged $it" })
        }
        val oldSha = "4b3d1544ef72ffcd39ffb5c56ff0a45a9d2cf5e13b553304c2799337969ccb72"
        val stableSha = "ce73372b7cf3e2e0ba56299488abeecb49a11f060970581ac82e4455970fa8e3"
        val old = published("before.json", oldSha, 1, "old")
        val stable = published("stable.json", stableSha, 2, "new")
        val rollback = published("before.json", oldSha, 3, "old")
        val station = SceneId("station-transfer")
        val clips = old.stored.content.media.filter { it.name.endsWith(".p2.mp3") && !it.name.contains(".direction.") }.map { it.name }
        assertEquals(5, clips.size)
        fun checkMedia(library: SceneLibrary, revision: Int, version: String) {
            val scene = requireNotNull(library.catalog.value.scene(station))
            assertEquals(revision, scene.revision)
            assertTrue(scene.media.isReady)
            for (name in clips) assertEquals("$version $name", File(requireNotNull(scene.media.files[name])).readText())
        }
        val library = library()
        remote.publish(listOf(old)); refresh(library, isMember = true)
        checkMedia(library, 1, "old")
        val observed = mutableSetOf<Int>()
        remote.publish(listOf(stable)); remote.forget()
        remote.onMedia = { library.catalog.value.scene(station)?.let { observed += it.revision } }
        refresh(library, isMember = true)
        assertEquals(setOf(1), observed)
        checkMedia(library, 2, "new")
        assertEquals(clips.map { SceneFixture.file("new $it", "mp3") }.toSet(), remote.mediaRequested.toSet())
        remote.onMedia = null
        remote.publish(listOf(rollback)); refresh(library, isMember = true)
        checkMedia(library, 3, "old")
        network.online = false
        val reopened = library(); advanceUntilIdle()
        checkMedia(reopened, 3, "old")
    }

    @Test fun `a session keeps its files while a new version arrives`() = runTest {
        remote.publish(listOf(bankAt(1, clips = 2)))
        val library = library()
        refresh(library)
        val session = ScenePracticeSession(library.catalog.value.scene(bank)!!, SceneProgressStore(File(temp.root, "scenes")))

        remote.publish(listOf(bankAt(2, clips = 6)))
        refresh(library)
        assertEquals(listOf("taxi r1", "bank r2"), ready(library))
        assertEquals(1, session.scene.revision)
        assertEquals(3, session.scene.media.files.size)
        session.scene.media.files.values.forEach { assertTrue(it, File(it).exists()) }
    }

    @Test fun `the last place and account asked for are the ones fetched`() = runTest {
        remote.publish(listOf(
            bankAt(1, clips = 12),
            Published(SceneFixture.sceneJson("visa", destination = "australia", access = "lifetime"), listOf("visa.q0.p1.mp3" to "visa clip", "bg-visa" to "visa photo")),
        ))
        val library = library()
        remote.onMedia = { if (it == 1) library.refresh(Destination.AUSTRALIA, true) }
        refresh(library)
        assertTrue(ready(library).contains("visa r1"))
        // Japan's stopped once it was no longer what was asked for.
        assertTrue(!ready(library).contains("bank r1"))
    }

    // MARK: - On mobile data

    @Test fun `on a metered network only the text arrives`() = runTest {
        publishBankAndVisa()
        network.allowsAutoDownload = false
        val library = library()
        refresh(library, isMember = true)
        assertEquals(listOf(taxi, bank, visa), library.catalog.value.scenes.map { it.id })
        assertEquals(SceneDownload.Waiting, state(library, bank))
        assertTrue(remote.mediaRequested.isEmpty())
    }

    @Test fun `opening a scene fetches it on a metered network`() = runTest {
        publishBankAndVisa()
        network.allowsAutoDownload = false
        val library = library()
        refresh(library, isMember = true)
        val seen = mutableListOf<SceneDownload?>()
        remote.onMedia = { seen += state(library, bank) }
        open(library, bank, isMember = true)
        assertEquals(listOf("taxi r1", "bank r1"), ready(library))
        assertEquals(SceneDownload.Downloading(0f), seen.first())
        assertNull(state(library, bank))
    }

    @Test fun `opening a locked scene fetches nothing`() = runTest {
        publishBankAndVisa()
        network.allowsAutoDownload = false
        val library = library()
        refresh(library)
        open(library, visa)
        assertTrue(remote.mediaRequested.isEmpty())
    }

    @Test fun `a scene being fetched goes on when it is opened and wifi is left`() = runTest {
        remote.publish(listOf(bankAt(1, clips = 12)))
        val library = library()
        remote.onMedia = {
            if (it == 2) {
                library.open(bank, false)
                network.allowsAutoDownload = false
            }
        }
        refresh(library)
        assertEquals(listOf("taxi r1", "bank r1"), ready(library))
        assertEquals(13, remote.mediaRequested.size)
    }

    @Test fun `two callers asking for the same file fetch it once`() = runTest {
        remote.publish(listOf(
            Published(SceneFixture.sceneJson("bank", clips = listOf("shared.mp3")), listOf("shared.mp3" to "same", "bg-bank" to "b")),
            Published(SceneFixture.sceneJson("post", clips = listOf("shared.mp3")), listOf("shared.mp3" to "same", "bg-post" to "p")),
        ))
        val library = library()
        // On Wi-Fi the queue is on bank when bank (turning the phone: twice) and post are opened.
        val held = CompletableDeferred<Unit>()
        remote.hold = held
        refresh(library)
        open(library, bank)
        open(library, bank)
        open(library, post)
        held.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("taxi r1", "bank r1", "post r1"), ready(library))
        assertEquals(1, remote.mediaRequested.count { it == SceneFixture.file("same", "mp3") })
        assertEquals(remote.mediaRequested.size, remote.mediaRequested.toSet().size)
    }

    // MARK: - When it does not work

    @Test fun `a full disk is a failure, not a half scene`() = runTest {
        publishBankAndVisa()
        network.allowsAutoDownload = false
        val library = library()
        refresh(library)
        // Nothing can be written where the files go.
        val files = File(directory, "files")
        files.writeText("")
        open(library, bank)
        assertEquals(SceneDownload.Failed, state(library, bank))
        assertEquals(listOf("taxi r1"), ready(library))
        assertEquals(listOf("files"), directory.listFiles()!!.filter { it.isFile && it.name != "index.json" }.map { it.name })
        // Room again, and 再試一次.
        files.delete()
        open(library, bank)
        assertEquals(listOf("taxi r1", "bank r1"), ready(library))
    }

    @Test fun `a file the server does not have is a failure`() = runTest {
        publishBankAndVisa()
        remote.lose(SceneFixture.file("bank photo", "jpg"))
        val library = library()
        refresh(library, isMember = true)
        assertEquals(SceneDownload.Failed, state(library, bank))
        // One 場面 that cannot be had does not hold up the next.
        assertEquals(listOf("taxi r1", "visa r1"), ready(library))
    }

    @Test fun `offline nothing changes and asking says so`() = runTest {
        publishBankAndVisa()
        network.allowsAutoDownload = false
        val library = library()
        refresh(library)
        remote.forget()
        network.online = false
        refresh(library)
        assertEquals(0, remote.indexRequests)
        assertEquals(listOf(taxi, bank, visa), library.catalog.value.scenes.map { it.id })
        assertEquals(SceneDownload.Waiting, state(library, bank))
        open(library, bank)
        assertEquals(SceneDownload.Offline, state(library, bank))
        assertTrue(remote.requested.isEmpty())
        // Back on mobile data it is waiting to be asked for again.
        network.online = true
        refresh(library)
        assertEquals(SceneDownload.Waiting, state(library, bank))
    }

    @Test fun `losing the network on the way says so`() = runTest {
        publishBankAndVisa()
        network.allowsAutoDownload = false
        val library = library()
        refresh(library)
        remote.lose(SceneFixture.file("bank photo", "jpg"))
        remote.onMedia = { network.online = false }
        open(library, bank)
        assertEquals(SceneDownload.Offline, state(library, bank))
    }

    // MARK: - The catalogue

    @Test fun `the index is asked for once in 15 minutes`() = runTest {
        var now = 1_800_000_000_000L
        val library = library(now = { now }, checksEveryTime = false)
        // One that failed does not count.
        refresh(library)
        assertEquals(1, remote.indexRequests)
        publishBankAndVisa()
        refresh(library)
        refresh(library)
        assertEquals(2, remote.indexRequests)
        now += 14 * 60_000L
        refresh(library)
        assertEquals(2, remote.indexRequests)
        now += 60_000L
        refresh(library)
        assertEquals(3, remote.indexRequests)
        // A clock set back does not put the next check off.
        now -= 60 * 60_000L
        refresh(library)
        assertEquals(4, remote.indexRequests)
    }

    @Test fun `a debug catalogue is asked for every time`() = runTest {
        publishBankAndVisa()
        val library = library(checksEveryTime = true)
        refresh(library)
        refresh(library)
        assertEquals(2, remote.indexRequests)
    }

    @Test fun `the draft catalogue's code says which other places have drafts`() = runTest {
        val sydney = Published(
            SceneFixture.sceneJson("cafe-au", destination = "australia"),
            listOf("cafe-au.q0.p1.mp3" to "au clip", "bg-cafe-au" to "au photo"),
        )
        remote.publish(listOf(bankAt(2, clips = 1), sydney), draft = true, number = 12, code = "1a2b3c4d")
        val library = library()
        refresh(library)
        assertEquals("草稿目錄 r12 · 1a2b3c4d · 澳洲也有草稿", library.catalogLabel(Destination.JAPAN))
    }

    @Test fun `a discarded draft goes back to the published revision`() = runTest {
        remote.publish(listOf(bankAt(1, clips = 1)))
        val library = library()
        refresh(library)
        remote.publish(listOf(bankAt(2, clips = 1)), draft = true, code = "1a2b3c4d")
        refresh(library)
        assertEquals(listOf("taxi r1", "bank r2"), ready(library))
        // Discarded: the draft catalogue lists the published bank again.
        remote.publish(listOf(bankAt(1, clips = 1)), channel = "draft", code = "5e6f7a8b")
        refresh(library)
        assertEquals(listOf("taxi r1", "bank r1"), ready(library))
        assertEquals("草稿目錄 r3 · 5e6f7a8b", library.catalogLabel(Destination.JAPAN))
    }

    @Test fun `the draft catalogue's code shows once every draft of the place is on show`() = runTest {
        val draft = bankAt(2, clips = 1)
        remote.publish(listOf(draft), draft = true, number = 12, code = "1a2b3c4d")
        // Its text cannot be had yet: what is on show is not what the code says.
        remote.lose(draft.stored.file)
        network.allowsAutoDownload = false
        val library = library()
        refresh(library)
        assertEquals("草稿目錄 r12 · 下載中", library.catalogLabel(Destination.JAPAN))
        remote.publish(listOf(draft), draft = true, code = "1a2b3c4d")
        refresh(library)
        assertEquals("草稿目錄 r13 · 1a2b3c4d", library.catalogLabel(Destination.JAPAN))
        // The published catalogue has nothing to approve.
        remote.publish(listOf(draft), number = 1)
        refresh(library)
        assertNull(library.catalogLabel(Destination.JAPAN))
    }
}

/** One 場面檔 and the files it names. */
class Published(scene: String, media: List<Pair<String, String>>) {
    val bytes: ByteArray
    val stored: StoredScenePackage = SceneFixture.stored(scene, media)
    val files: Map<String, ByteArray> = media.associate { (name, contents) ->
        SceneFixture.file(contents, if (name.endsWith(".mp3")) "mp3" else "jpg") to contents.toByteArray()
    }

    init {
        bytes = SceneFixture.pkg(scene, media).first
    }
}

class FakeSceneRemote : SceneRemote {
    private var catalogue: RemoteSceneIndex? = null
    private val served = mutableMapOf<String, ByteArray>()
    var indexRequests = 0
        private set
    val requested = mutableListOf<String>()

    /** Called as a clip or photo is asked for, with how many have been. */
    var onMedia: ((Int) -> Unit)? = null

    /** Whether each file was asked for on any network, by name, as last asked. */
    val anyNetwork = mutableMapOf<String, Boolean>()

    /** Thrown for every file not asked for on any network: how leaving Wi-Fi looks from here. */
    var cutOff: Exception? = null

    val mediaRequested: List<String> get() = requested.filterNot { it.endsWith(".json") }

    /** Clips and photos are answered once this completes. */
    var hold: CompletableDeferred<Unit>? = null

    /** The catalogue's number: each publish is one more, unless told otherwise. */
    var number = 0
        private set

    /** All in one group, after taxi. */
    fun publish(scenes: List<Published>, draft: Boolean = false, channel: String? = null, number: Int? = null, code: String? = null) {
        this.number = number ?: (this.number + 1)
        catalogue = SceneFixture.index(
            scenes.map { SceneFixture.entry(it.stored, draft) },
            listOf("town" to listOf("taxi") + scenes.map { it.stored.content.scene.id.raw }),
            channel = channel ?: if (draft) "draft" else "published",
            number = this.number,
            code = code,
        )
        for (scene in scenes) {
            served[scene.stored.file] = scene.bytes
            served += scene.files
        }
    }

    fun lose(file: String) {
        served.remove(file)
    }

    fun forget() {
        indexRequests = 0
        requested.clear()
    }

    override suspend fun index(): RemoteSceneIndex {
        indexRequests++
        yield()
        return catalogue ?: throw IOException("HTTP 404")
    }

    override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray {
        requested += name
        this.anyNetwork[name] = anyNetwork
        if (!name.endsWith(".json")) {
            onMedia?.invoke(mediaRequested.size)
            hold?.await()
        }
        yield()
        if (!anyNetwork) cutOff?.let { throw it }
        return served[name] ?: throw IOException("HTTP 404")
    }
}

class FakeSceneNetwork : SceneNetwork {
    override var online = true
    override var allowsAutoDownload = true
}
