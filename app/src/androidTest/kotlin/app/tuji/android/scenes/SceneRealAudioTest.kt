package app.tuji.android.scenes

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.core.model.AudioTurn
import app.tuji.android.core.model.Destination
import app.tuji.android.core.scenes.LocalizedText
import app.tuji.android.core.scenes.Phrasing
import app.tuji.android.core.scenes.PhrasingId
import app.tuji.android.core.scenes.SceneChoice
import app.tuji.android.core.scenes.ScenePracticeSession
import app.tuji.android.core.scenes.SceneQuestion
import app.tuji.android.core.scenes.SceneQuestionId
import app.tuji.android.core.scenes.SceneResponse
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.RemoteSceneIndex
import app.tuji.android.core.scenes.SceneAccess
import app.tuji.android.core.scenes.SceneAudience
import app.tuji.android.core.scenes.SceneAudiences
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.SceneMedia
import app.tuji.android.core.scenes.SceneNetwork
import app.tuji.android.core.scenes.SceneRemote
import app.tuji.android.core.scenes.SpokenLine
import app.tuji.android.study.TtsSpeaker
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real MediaPlayer and scene audio ownership; the test asset is generated silence.
 * Fixture: ffmpeg -f lavfi -i anullsrc=r=44100:cl=mono -t 3 -c:a libmp3lame -b:a 64k -map_metadata -1 -write_xing 0
 */
@RunWith(AndroidJUnit4::class)
class SceneRealAudioTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private lateinit var directory: File
    private lateinit var clip: File
    private lateinit var scenes: Scenes
    private lateinit var first: Scenes.Audio
    private var second: Scenes.Audio? = null
    private val manager get() = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var baseline = 0
    private val owner = "scene-test-${System.nanoTime()}"
    private val line = SpokenLine("", "test", "silent.mp3")

    @Before fun setup() {
        directory = File(context.cacheDir, "scene-real-audio-${System.nanoTime()}").apply { mkdirs() }
        clip = File(directory, "silence.mp3")
        instrumentation.context.assets.open("scene-test-silence.mp3").use { input -> clip.outputStream().use(input::copyTo) }
        baseline = manager.activePlaybackConfigurations.size
        val speaker = lazy { TtsSpeaker(context, AudioTurn()) }
        scenes = Scenes(context, speaker, object : SceneRemote {
            override suspend fun index(): RemoteSceneIndex = error("no network in audio test")
            override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray = error("no network in audio test")
        }, object : SceneNetwork {
            override val online = false
            override val allowsAutoDownload = false
        }, File(directory, "packages"))
        instrumentation.runOnMainSync {
            scenes.progress.use(owner)
            first = scenes.audio(owner)
        }
    }

    @After fun tearDown() {
        instrumentation.runOnMainSync {
            first.close()
            second?.close()
        }
        directory.deleteRecursively()
        File(context.filesDir, "scenes/$owner.json").delete()
        File(context.filesDir, "scenes/$owner.json.lock").delete()
    }

    private fun scene(): PracticeScene {
        val text = LocalizedText("scene", "scene", "scene")
        return PracticeScene(
            3, SceneId("test"), 1, Destination.JAPAN,
            SceneAudiences(SceneAudience.Travel), SceneAccess.Free, text, text, emptyList(),
            media = SceneMedia(files = mapOf(line.audio to clip.absolutePath)),
        )
    }

    private fun waitFor(description: String, condition: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + 8_000
        while (SystemClock.elapsedRealtime() < until) {
            if (condition()) return
            SystemClock.sleep(50)
        }
        assertTrue(description, condition())
    }

    @Test fun realSceneMP3StartsAndCompletes() {
        instrumentation.runOnMainSync { first.play(line, scene()) }
        waitFor("MediaPlayer never became active") { manager.activePlaybackConfigurations.size > baseline }
        waitFor("MediaPlayer did not finish") { manager.activePlaybackConfigurations.size == baseline }
    }

    @Test fun skippingTheCurrentQuestionStopsItsRealClip() {
        val text = LocalizedText("scene", "scene", "scene")
        val phrasing = Phrasing(
            PhrasingId("test.q.p1"), Phrasing.Role.First, Phrasing.Speaker.Staff,
            Phrasing.Speed.Normal, false, line, null,
        )
        val question = SceneQuestion(
            SceneQuestionId("test.q"), SceneQuestion.Kind.Listening, text, listOf(phrasing),
            listOf(SceneChoice("a", text, true), SceneChoice("b", text, false)),
            SceneResponse("ok", null), text, emptyList(),
        )
        val scene = scene().copy(questions = listOf(question))
        lateinit var session: ScenePracticeSession
        lateinit var token: ScenePracticeSession.Attempt
        lateinit var lease: app.tuji.android.core.scenes.AttemptLease
        instrumentation.runOnMainSync {
            session = ScenePracticeSession(scene, scenes.progress)
            token = session.currentAttempt
            lease = requireNotNull(session.playbackLease(token))
            first.play(line, scene, lease = lease)
        }
        waitFor("question clip never became active") { manager.activePlaybackConfigurations.size > baseline }
        instrumentation.runOnMainSync { assertTrue(session.skip(token)) }
        waitFor("skipping did not stop clip") { manager.activePlaybackConfigurations.size == baseline }
        instrumentation.runOnMainSync { first.play(line, scene, lease = lease) }
        SystemClock.sleep(500)
        assertEquals("skipped question restarted audio", baseline, manager.activePlaybackConfigurations.size)
    }

    @Test fun oldOwnerCannotStopNewerAudioAndAccountSwitchStopsIt() {
        instrumentation.runOnMainSync { first.play(line, scene()) }
        waitFor("first clip never became active") { manager.activePlaybackConfigurations.size > baseline }
        instrumentation.runOnMainSync {
            second = scenes.audio(owner)
            second!!.play(line, scene())
            first.close()
        }
        SystemClock.sleep(500)
        assertTrue("closing old owner stopped newer audio", manager.activePlaybackConfigurations.size > baseline)
        instrumentation.runOnMainSync { scenes.progress.use("new-account") }
        waitFor("account switch did not stop clip") { manager.activePlaybackConfigurations.size == baseline }
        instrumentation.runOnMainSync { second!!.play(line, scene()) }
        SystemClock.sleep(500)
        assertEquals("old account restarted audio", baseline, manager.activePlaybackConfigurations.size)
    }
}
