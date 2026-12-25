package app.tuji.android.study

import app.tuji.android.core.model.LearningDirection
import app.tuji.android.core.model.SRSRating
import app.tuji.android.core.model.StudyAnswerPayload
import app.tuji.android.core.model.StudyAnswerResponse
import app.tuji.android.core.model.StudyCard
import app.tuji.android.core.model.StudyMode
import app.tuji.android.core.model.StudyQueueItem
import app.tuji.android.core.model.StudyQueueResponse
import app.tuji.android.core.model.StudyQueueWord
import app.tuji.android.core.model.TargetLanguage
import app.tuji.android.core.network.StudyQueueReading
import app.tuji.android.core.study.ActiveAccount
import app.tuji.android.core.study.AnswerSubmitting
import app.tuji.android.core.study.DurableAnswerWriter
import app.tuji.android.core.study.StudyAnswerOutbox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A card nothing can fairly stand beside must not stop the session it is in. */
@OptIn(ExperimentalCoroutinesApi::class)
class ShortChoicesStudyTest {

    @get:Rule val temp = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    private val posted = mutableListOf<StudyAnswerPayload>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun item(id: String, word: String) = StudyQueueItem(
        card = StudyCard(id = "card-$id"),
        word = StudyQueueWord(
            id = id, word = word, chinese = "詞-$id",
            imageUrl = "https://img.test/$id.webp", pronunciation = "", category = "custom",
            targetLanguage = TargetLanguage.EN,
        ),
    )

    private fun queues(vararg items: StudyQueueItem) = object : StudyQueueReading {
        override suspend fun queue(
            mode: StudyMode, limit: Int, new: Int,
            categories: List<String>, lang: String, learning: LearningDirection,
        ) = StudyQueueResponse(queue = items.toList())
    }

    private fun writer() = DurableAnswerWriter(
        AnswerSubmitting { posted += it; StudyAnswerResponse(ok = true) },
        StudyAnswerOutbox(File(temp.root, "o.json"), ActiveAccount { "u1" }),
        backoff = {},
    )

    @Test fun `複習 asks it with the choices there are and goes on`() = runTest(dispatcher) {
        val vm = ReviewViewModel(
            queues = queues(item("atlas:1", "-"), item("w2", "cat")),
            writer = writer(), direction = LearningDirection.ZH_EN, uiLang = "zh-Hant",
            pool = { emptyList() }, nowMs = { 0L }, scope = TestScope(dispatcher),
        )
        vm.load(StudyMode.Review); advanceUntilIdle()

        val first = vm.state.value as ReviewViewModel.State.Studying
        assertEquals(listOf("-"), first.choices)
        vm.pick("-"); advanceUntilIdle()
        assertEquals(4, (vm.state.value as ReviewViewModel.State.Studying).choices.size)
        vm.pick("cat"); advanceUntilIdle()
        assertTrue(vm.state.value is ReviewViewModel.State.Done)
    }

    @Test fun `學新字 teaches it to the end`() = runTest(dispatcher) {
        val vm = NewFlowViewModel(
            queues = queues(item("atlas:1", "-")),
            writer = writer(), direction = LearningDirection.ZH_EN, uiLang = "zh-Hant",
            pool = { emptyList() }, nowMs = { 0L }, scope = TestScope(dispatcher),
        )
        vm.load(); advanceUntilIdle()

        vm.rateRecognize(SRSRating.Hard); advanceUntilIdle()
        val identify = (vm.state.value as NewFlowViewModel.State.Studying).stage as NewFlowViewModel.Stage.Identify
        assertEquals(listOf("-"), identify.choices)
        vm.pickIdentify("-"); advanceUntilIdle()
        vm.pickSpell(0); advanceUntilIdle()
        assertTrue(vm.state.value is NewFlowViewModel.State.Done)
    }
}
