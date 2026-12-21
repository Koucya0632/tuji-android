package app.tuji.android.study

import app.tuji.android.core.model.SpeechResult
import app.tuji.android.core.model.TargetLanguage
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TtsSpeakerFakeTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun before() = Dispatchers.setMain(dispatcher)
    @After fun after() = Dispatchers.resetMain()

    private class FakeEngine : SpeechEngine {
        lateinit var listener: SpeechEngine.Listener
        var startAction: (String) -> Boolean = { true }
        val ids = mutableListOf<String>()
        var stops = 0
        override fun listen(listener: SpeechEngine.Listener) { this.listener = listener }
        override fun available(language: TargetLanguage, accent: String) = true
        override fun start(text: String, language: TargetLanguage, accent: String, rate: Float, id: String): Boolean {
            ids += id
            return startAction(id)
        }
        override fun stop() { stops++ }
    }

    @Test fun `real adapter handles both errors rejection and synchronous callbacks`() = runTest(dispatcher) {
        val engine = FakeEngine()
        val speaker = TtsSpeaker(engine, { it() }, { true })
        suspend fun request() = speaker.speakResult("word", TargetLanguage.EN, "au")
        engine.startAction = { id -> engine.listener.error(id); true }
        assertEquals(SpeechResult.Failed, request())
        engine.startAction = { id -> engine.listener.error(id, 7); true }
        assertEquals(SpeechResult.Failed, request())
        engine.startAction = { false }
        assertEquals(SpeechResult.Failed, request())
        engine.startAction = { id -> engine.listener.done(id); true }
        assertEquals(SpeechResult.Finished, request())
        engine.startAction = { id -> engine.listener.done(id); false }
        assertEquals(SpeechResult.Failed, request())
    }

    @Test fun `cancel and late callbacks cannot complete a newer owner`() = runTest(dispatcher) {
        val engine = FakeEngine()
        val speaker = TtsSpeaker(engine, { it() }, { true })
        val old = speaker.owned()
        val next = speaker.owned()
        val first = async { old.speakResult("old", TargetLanguage.EN, "us") }
        runCurrent()
        val firstId = engine.ids.last()
        first.cancelAndJoin()
        val second = async { next.speakResult("new", TargetLanguage.EN, "us") }
        runCurrent()
        val secondId = engine.ids.last()
        val before = engine.stops
        old.stop()
        engine.listener.error(firstId)
        engine.listener.done(firstId)
        assertEquals(before, engine.stops)
        assertEquals(false, second.isCompleted)
        engine.listener.done(secondId)
        assertEquals(SpeechResult.Finished, second.await())
    }
}
