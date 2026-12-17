package app.tuji.android.scenes

import android.content.ContextWrapper
import app.tuji.android.core.scenes.RemoteSceneIndex
import app.tuji.android.core.scenes.SceneNetwork
import app.tuji.android.core.scenes.SceneRemote
import app.tuji.android.study.TtsSpeaker
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScenesTest {
    private val folder: File = Files.createTempDirectory("scene-packages").toFile()

    @Before
    fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        folder.deleteRecursively()
    }

    /**
     * The folder a phone had after downloading 餐廳 r4 (2026-12-17): its clips
     * are the app's own, so building the library asks `hasAudio` about them.
     * It did that before the map it caches hashes in was made, and every
     * cold start after a download crashed.
     */
    @Test
    fun aDownloadedSceneOnDiskDoesNotStopTheScenesFromBeingBuilt() {
        copyFixture("index.json")
        copyFixture("packages/84638f1e4b07497a11122e25c247508df2f4a3baaab5f211d940a1881607a25f.json")

        val scenes = Scenes(
            context = ContextWrapper(null),
            speech = lazy<TtsSpeaker> { error("nothing is spoken here") },
            remote = Silent,
            network = Offline,
            directory = folder,
        )

        assertNotNull(scenes.catalog.value)
    }

    private fun copyFixture(path: String) {
        val bytes = javaClass.getResourceAsStream("/scene-store-with-download/$path")!!.use { it.readBytes() }
        File(folder, path).apply { parentFile?.mkdirs() }.writeBytes(bytes)
    }

    private object Silent : SceneRemote {
        override suspend fun index(): RemoteSceneIndex = awaitCancellation()
        override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray = awaitCancellation()
    }

    private object Offline : SceneNetwork {
        override val online = false
        override val allowsAutoDownload = false
    }
}
