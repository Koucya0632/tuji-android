package app.tuji.android.core.scenes

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class ExistingSkippedDebtTest {
    @Test fun `existing skipped debt survives restart and is retried without revoking previous completion`() {
        val scene = SceneFixture.scene(SceneFixture.sceneJson("debt", clips = (0..2).map { "debt.q$it.p1.mp3" })).copy(stage = null)
        val dir = Files.createTempDirectory("existing-debt").toFile()
        val old = QuestionProgress(QuestionStage.Reviewed, setOf(PhrasingId("debt.q2.p1")), passes = 2)
        val original = SceneProgressStore(dir).apply { use("acct") }
        original.update { it.copy(finishedScenes = setOf(scene.id), questions = scene.questions.associate { q -> q.id to old },
            skippedQuestions = mapOf(scene.id to setOf(scene.questions[2].id))) }
        val restored = SceneProgressStore(dir).apply { use("acct") }
        assertTrue(scene.id in restored.book.value.finishedScenes)
        assertTrue(ScenePractice.status(scene, restored.book.value, LocalDay.of(2026, 11, 8)) is SceneStatus.InProgress)
        val session = ScenePracticeSession(scene, restored, today = { LocalDay.of(2026, 11, 8) })
        assertEquals(scene.questions[2].id, session.currentQuestion?.id)
        assertTrue(ScenePracticeSession::class.java.methods.none { it.name == "skip" })
        session.answer(session.currentAttempt, "b")
        assertTrue(scene.questions[2].id in restored.book.value.skippedQuestions[scene.id].orEmpty())
        session.answer(session.currentAttempt, "a")
        assertTrue(restored.book.value.skippedQuestions[scene.id].isNullOrEmpty())
        session.next(session.currentAttempt)
        assertTrue(scene.id in restored.book.value.finishedScenes)
        val reloaded = SceneProgressStore(dir).apply { use("acct") }
        assertTrue(reloaded.book.value.skippedQuestions[scene.id].isNullOrEmpty())
        assertTrue(scene.id in reloaded.book.value.finishedScenes)
    }

    @Test fun `other route cannot clear or mark existing debt completed`() {
        val scene = SceneFixture.scene(SceneFixture.sceneJson("route", clips = (0..1).map { "route.q$it.p1.mp3" }))
        val l = LocalizedText("x", "x", "x")
        val route1 = StageRoute("first", l, l, l, listOf(scene.questions[0].id))
        val route2 = StageRoute("other", l, l, l, listOf(scene.questions[1].id), optional = true)
        val fixture = scene.copy(stage = SceneStage(listOf(route1, route2), emptyMap()))
        val store = SceneProgressStore(Files.createTempDirectory("route-debt").toFile()).apply { use("acct") }
        store.update { it.copy(skippedQuestions = mapOf(scene.id to setOf(scene.questions[1].id))) }
        assertEquals(route2, ScenePractice.suggestedRoute(fixture, store.book.value, LocalDay.of(2026, 11, 8)))
        val pass = ScenePracticeSession(fixture, store, route = route1, today = { LocalDay.of(2026, 11, 8) })
        pass.answer(pass.currentAttempt, "a"); pass.next(pass.currentAttempt)
        assertTrue(scene.id !in store.book.value.finishedScenes)
        assertEquals(1, (pass.phase.value as ScenePracticeSession.Phase.Finished).summary.pendingSkipped)
        assertTrue(scene.questions[1].id in store.book.value.skippedQuestions[scene.id].orEmpty())
    }
}
