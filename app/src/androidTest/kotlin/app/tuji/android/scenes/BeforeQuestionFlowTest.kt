package app.tuji.android.scenes

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.core.model.Destination
import app.tuji.android.R
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.scenes.*
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Uses the real question panel and session; audio is a no-op test seam. */
class BeforeQuestionFlowTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun text(value: String) = LocalizedText(value, value, value)

    private fun question(id: String, kind: SceneQuestion.Kind, sound: Boolean, before: String): SceneQuestion {
        val screen = if (kind == SceneQuestion.Kind.Screen) ScreenMock("Screen", null, listOf(ScreenMock.Button("a", "Correct"), ScreenMock.Button("b", "Wrong"))) else null
        val line = if (sound) SpokenLine("Example", "test", "not-played.mp3") else null
        val phrasing = Phrasing(PhrasingId("$id.p1"), Phrasing.Role.First, Phrasing.Speaker.Staff, Phrasing.Speed.Normal, false, line, screen)
        return SceneQuestion(SceneQuestionId(id), kind, text("Goal"), listOf(phrasing, phrasing.copy(id = PhrasingId("$id.p2"), role = Phrasing.Role.Review)),
            listOf(SceneChoice("a", text("Correct"), true), SceneChoice("b", text("Wrong"), false)),
            SceneResponse("Okay", null), text("Explanation"), emptyList(), beforeQuestion = text(before))
    }

    private fun scene(questions: List<SceneQuestion>, staged: Boolean = false): PracticeScene {
        val step = if (staged) SceneStage(emptyList(), questions.associate { q -> q.id.raw to StageStep("missing-test-image", replies = listOf(
            StageReply("a", "", text("Correct"), true, text("Good"), says = false),
            StageReply("b", "", text("Wrong"), false, text("Try again"), says = false))) }) else null
        return PracticeScene(4, SceneId("fixture"), 1, Destination.AUSTRALIA, SceneAudiences(SceneAudience.Student), SceneAccess.Free,
            text("Title"), text("Summary"), questions, stage = step)
    }

    private fun scenes(): Scenes = Scenes(context, lazy { error("TTS must not be accessed") }, object : SceneRemote {
        override suspend fun index(): RemoteSceneIndex = error("network must not be accessed")
        override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray = error("network must not be accessed")
    }, object : SceneNetwork { override val online = false; override val allowsAutoDownload = false },
        File(context.cacheDir, "before-question-packages-${System.nanoTime()}"))

    private fun render(scene: PracticeScene, review: Boolean = false, routeEntry: Boolean = false, small: Boolean = false, plays: AtomicInteger = AtomicInteger()): ScenePracticeSession {
        val store = SceneProgressStore(File(context.cacheDir, "before-question-progress-${System.nanoTime()}"))
        store.use("fixture")
        if (review) store.update { book -> book.copy(questions = scene.questions.associate { q -> q.id to QuestionProgress(QuestionStage.AwaitingReview(LocalDay.of(2020, 1, 1))) }) }
        val route = if (routeEntry) StageRoute("route", text("Route"), text("Route intro"), text("Enter"), scene.questions.map { it.id }) else null
        val session = ScenePracticeSession(scene, store, route)
        val scenes = scenes()
        val audio = scenes.audio(null)
        rule.setContent {
            TujiTheme {
            val phase by session.phase.collectAsState()
            var entered by remember { mutableStateOf(!routeEntry) }
            val now = phase as? ScenePracticeSession.Phase.Practising
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides if (small) Density(density.density, 2f) else density) {
            Box(if (small) Modifier.size(320.dp, 240.dp) else Modifier) {
            if (now != null) key(now.step) {
                val step = session.steps[now.step]
                val q = scene.questions[step.questionIndex]
                StagedQuestion(scenes, audio, session, scene, now.step, step, q, scene.stageStep(q.id), now.question,
                    route = route, entered = entered, language = UiLanguage.ZhHant, related = emptyList(), onOpenWord = {},
                    playLine = { _, _, _ -> plays.incrementAndGet() }, onEnter = { entered = true })
            }
            }
            }
            }
        }
        return session
    }

    @Test fun listeningContextPersistsOnWrongAndResetsOnNext() {
        val session = render(scene(listOf(question("one", SceneQuestion.Kind.Listening, true, "First context"), question("two", SceneQuestion.Kind.Listening, true, "Second context"))))
        rule.onNodeWithTag("scene-before-question").assertIsDisplayed()
        rule.onNodeWithText("First context").assertIsDisplayed()
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText("Wrong").performClick()
        rule.onNodeWithText("First context").assertIsDisplayed()
        rule.onNodeWithText("Correct").performClick()
        rule.runOnIdle { session.next(session.currentAttempt) }
        rule.onNodeWithText("First context").assertDoesNotExist()
        rule.onNodeWithText("Second context").assertIsDisplayed()
    }

    @Test fun reviewAndStagedReplyShowContext() {
        val session = render(scene(listOf(question("one", SceneQuestion.Kind.Listening, true, "Review context")), staged = true), review = true)
        assertEquals(PracticeMode.Review, session.steps.single().mode)
        rule.onNodeWithText("Review context").assertIsDisplayed()
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText("Wrong").performClick()
        rule.onNodeWithText("Review context").assertIsDisplayed()
    }

    @Test fun silentScreenShowsContext() {
        render(scene(listOf(question("one", SceneQuestion.Kind.Screen, false, "Silent screen context"))))
        rule.onNodeWithText("Silent screen context").assertIsDisplayed()
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText("Correct").assertIsDisplayed()
    }

    @Test fun spokenScreenShowsContext() {
        render(scene(listOf(question("one", SceneQuestion.Kind.Screen, true, "Spoken screen context"))))
        rule.onNodeWithText("Spoken screen context").assertIsDisplayed()
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText("Correct").assertIsDisplayed()
    }

    @Test fun stagedScreenShowsContext() {
        render(scene(listOf(question("one", SceneQuestion.Kind.Screen, true, "Staged screen context")), staged = true))
        rule.onNodeWithText("Staged screen context").assertIsDisplayed()
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText("Correct").assertIsDisplayed()
    }

    @Test fun legacyQuestionDoesNotShowNewContext() {
        val q = question("one", SceneQuestion.Kind.Listening, true, "unused").copy(beforeQuestion = null)
        render(scene(listOf(q)).copy(schemaVersion = 3))
        rule.onNodeWithTag("scene-before-question").assertDoesNotExist()
        rule.onNodeWithText("Correct").assertIsDisplayed()
    }

    @Test fun routeMustEnterAndContextMustBeConfirmedBeforeAudio() {
        val plays = AtomicInteger()
        render(scene(listOf(question("one", SceneQuestion.Kind.Listening, true, "Context before audio")), staged = true), routeEntry = true, plays = plays)
        rule.onNodeWithText("Route intro").assertIsDisplayed()
        rule.onNodeWithText("Context before audio").assertDoesNotExist()
        assertEquals(0, plays.get())
        rule.onNodeWithText("Enter").performClick()
        rule.onNodeWithText("Context before audio").assertIsDisplayed()
        rule.onNodeWithText("Correct").assertDoesNotExist()
        assertEquals(0, plays.get())
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.waitForIdle()
        assertEquals(1, plays.get())
        rule.onNodeWithText("Correct").assertIsDisplayed()
    }

    @Test fun smallScreenContextIsReachableBeforeConfirmationAndAudio() {
        val plays = AtomicInteger()
        render(scene(listOf(question("one", SceneQuestion.Kind.Listening, true, "Small context"))), small = true, plays = plays)
        rule.onNodeWithText("Small context").assertIsDisplayed()
        assertEquals(0, plays.get())
        rule.onNodeWithTag("scene-confirm-context").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(1, plays.get())
    }

    @Test fun reviewedScreenContextDoesNotShowOldGoalAnswer() {
        val q = question("one", SceneQuestion.Kind.Screen, false, "Neutral context").copy(goal = text("LEAKED ANSWER"))
        render(scene(listOf(q)))
        rule.onNodeWithText("Neutral context").assertIsDisplayed()
        rule.onNodeWithText("LEAKED ANSWER").assertDoesNotExist()
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText("LEAKED ANSWER").assertDoesNotExist()
        rule.onNodeWithText("Correct").performClick()
        rule.onNodeWithText("LEAKED ANSWER").assertDoesNotExist()
    }

    @Test fun legacyScreenStillShowsItsGoal() {
        val q = question("one", SceneQuestion.Kind.Screen, false, "unused").copy(beforeQuestion = null, goal = text("Legacy goal"))
        render(scene(listOf(q)).copy(schemaVersion = 3))
        rule.onNodeWithText("Legacy goal").assertIsDisplayed()
    }

    private fun machineScene(hasContext: Boolean): PracticeScene {
        val q = question("machine", SceneQuestion.Kind.Screen, false, "Neutral machine context")
            .copy(goal = text(if (hasContext) "MACHINE SECRET GOAL" else "LEGACY MACHINE GOAL"),
                beforeQuestion = if (hasContext) text("Neutral machine context") else null)
        val stage = SceneStage(emptyList(), mapOf(q.id.raw to StageStep("machine-test-image", machine = StageMachine(MachineKind.AgeConfirm, expect = "yes"))))
        return scene(listOf(q)).copy(schemaVersion = if (hasContext) 4 else 3, stage = stage)
    }

    @Test fun stagedMachineWrongDoesNotShowOldGoalWithContext() {
        val session = render(machineScene(true))
        rule.onNodeWithText("Neutral machine context").assertIsDisplayed()
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText("いいえ").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(true, (session.phase.value as ScenePracticeSession.Phase.Practising).question is ScenePracticeSession.QuestionPhase.AnsweredWrong) }
        rule.onNodeWithText("MACHINE SECRET GOAL").assertDoesNotExist()
    }

    @Test fun stagedMachineWrongKeepsLegacyGoal() {
        val session = render(machineScene(false))
        rule.onNodeWithText("いいえ").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(true, (session.phase.value as ScenePracticeSession.Phase.Practising).question is ScenePracticeSession.QuestionPhase.AnsweredWrong) }
        rule.onNodeWithText("LEGACY MACHINE GOAL").performScrollTo().assertIsDisplayed()
    }

    private fun customerQuestion(): SceneQuestion {
        val q = question("customer", SceneQuestion.Kind.Listening, true, "Customer context")
        return q.copy(phrasings = q.phrasings.map { it.copy(speaker = Phrasing.Speaker.Customer) })
    }

    @Test fun customerFirstPracticeUsesCustomerLabel() {
        val session = render(scene(listOf(customerQuestion())))
        assertEquals(PracticeMode.First, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_customer)).assertIsDisplayed()
    }

    @Test fun customerReviewUsesCustomerLabel() {
        val session = render(scene(listOf(customerQuestion())), review = true)
        assertEquals(PracticeMode.Review, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_customer)).assertIsDisplayed()
    }

    private fun managerQuestion(): SceneQuestion {
        val q = question("manager", SceneQuestion.Kind.Listening, true, "Manager context")
        return q.copy(phrasings = q.phrasings.map { it.copy(speaker = Phrasing.Speaker.Manager) })
    }

    @Test fun managerFirstPracticeUsesManagerLabel() {
        val session = render(scene(listOf(managerQuestion())))
        assertEquals(PracticeMode.First, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_manager)).assertIsDisplayed()
    }

    @Test fun managerReviewUsesManagerLabel() {
        val session = render(scene(listOf(managerQuestion())), review = true)
        assertEquals(PracticeMode.Review, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_manager)).assertIsDisplayed()
    }

    @Test fun managerDetailRowUsesManagerLabel() {
        val q = managerQuestion()
        val scene = scene(listOf(q))
        val audio = scenes().audio(null)
        rule.setContent {
            TujiTheme {
                LookRow(audio, scene, q, 1, UiLanguage.ZhHant, emptyList(), onOpenWord = {}, playable = false, onPick = {})
            }
        }
        rule.onNodeWithText(context.getString(R.string.scene_speaker_manager)).assertIsDisplayed()
    }

    private fun supervisorQuestion(): SceneQuestion {
        val q = question("supervisor", SceneQuestion.Kind.Listening, true, "Supervisor context")
        return q.copy(phrasings = q.phrasings.map { it.copy(speaker = Phrasing.Speaker.Supervisor) })
    }

    @Test fun supervisorFirstPracticeUsesSupervisorLabel() {
        val session = render(scene(listOf(supervisorQuestion())))
        assertEquals(PracticeMode.First, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_supervisor)).assertIsDisplayed()
    }

    @Test fun supervisorReviewUsesSupervisorLabel() {
        val session = render(scene(listOf(supervisorQuestion())), review = true)
        assertEquals(PracticeMode.Review, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_supervisor)).assertIsDisplayed()
    }

    @Test fun supervisorDetailRowUsesSupervisorLabel() {
        val q = supervisorQuestion()
        val audio = scenes().audio(null)
        rule.setContent {
            TujiTheme { LookRow(audio, scene(listOf(q)), q, 1, UiLanguage.ZhHant, emptyList(), onOpenWord = {}, playable = false, onPick = {}) }
        }
        rule.onNodeWithText(context.getString(R.string.scene_speaker_supervisor)).assertIsDisplayed()
    }
    private fun guestQuestion(): SceneQuestion {
        val q = question("guest", SceneQuestion.Kind.Listening, true, "Guest context")
        return q.copy(phrasings = q.phrasings.map { it.copy(speaker = Phrasing.Speaker.Guest) })
    }

    @Test fun guestFirstPracticeUsesGuestLabel() {
        val session = render(scene(listOf(guestQuestion())))
        assertEquals(PracticeMode.First, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_guest)).assertIsDisplayed()
    }

    @Test fun guestReviewUsesGuestLabel() {
        val session = render(scene(listOf(guestQuestion())), review = true)
        assertEquals(PracticeMode.Review, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_guest)).assertIsDisplayed()
    }

    @Test fun guestDetailRowUsesGuestLabel() {
        val q = guestQuestion()
        val audio = scenes().audio(null)
        rule.setContent {
            TujiTheme { LookRow(audio, scene(listOf(q)), q, 1, UiLanguage.ZhHant, emptyList(), onOpenWord = {}, playable = false, onPick = {}) }
        }
        rule.onNodeWithText(context.getString(R.string.scene_speaker_guest)).assertIsDisplayed()
    }
    private fun tutorQuestion(): SceneQuestion {
        val q = question("tutor", SceneQuestion.Kind.Listening, true, "Tutor context")
        return q.copy(phrasings = q.phrasings.map { it.copy(speaker = Phrasing.Speaker.Tutor) })
    }

    @Test fun tutorFirstPracticeUsesTutorLabel() {
        val session = render(scene(listOf(tutorQuestion())))
        assertEquals(PracticeMode.First, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_tutor)).assertIsDisplayed()
    }

    @Test fun tutorReviewUsesTutorLabel() {
        val session = render(scene(listOf(tutorQuestion())), review = true)
        assertEquals(PracticeMode.Review, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_tutor)).assertIsDisplayed()
    }

    @Test fun tutorDetailRowUsesTutorLabel() {
        val q = tutorQuestion()
        val audio = scenes().audio(null)
        rule.setContent {
            TujiTheme { LookRow(audio, scene(listOf(q)), q, 1, UiLanguage.ZhHant, emptyList(), onOpenWord = {}, playable = false, onPick = {}) }
        }
        rule.onNodeWithText(context.getString(R.string.scene_speaker_tutor)).assertIsDisplayed()
    }
    private fun headTenantQuestion(): SceneQuestion {
        val q = question("headTenant", SceneQuestion.Kind.Listening, true, "HeadTenant context")
        return q.copy(phrasings = q.phrasings.map { it.copy(speaker = Phrasing.Speaker.HeadTenant) })
    }

    @Test fun headTenantFirstPracticeUsesHeadTenantLabel() {
        val session = render(scene(listOf(headTenantQuestion())))
        assertEquals(PracticeMode.First, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_head_tenant)).assertIsDisplayed()
    }

    @Test fun headTenantReviewUsesHeadTenantLabel() {
        val session = render(scene(listOf(headTenantQuestion())), review = true)
        assertEquals(PracticeMode.Review, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_head_tenant)).assertIsDisplayed()
    }

    @Test fun headTenantDetailRowUsesHeadTenantLabel() {
        val q = headTenantQuestion()
        val audio = scenes().audio(null)
        rule.setContent {
            TujiTheme { LookRow(audio, scene(listOf(q)), q, 1, UiLanguage.ZhHant, emptyList(), onOpenWord = {}, playable = false, onPick = {}) }
        }
        rule.onNodeWithText(context.getString(R.string.scene_speaker_head_tenant)).assertIsDisplayed()
    }
    private fun coworkerQuestion(): SceneQuestion {
        val q = question("coworker", SceneQuestion.Kind.Listening, true, "Coworker context")
        return q.copy(phrasings = q.phrasings.map { it.copy(speaker = Phrasing.Speaker.Coworker) })
    }

    @Test fun coworkerFirstPracticeUsesCoworkerLabel() {
        val session = render(scene(listOf(coworkerQuestion())))
        assertEquals(PracticeMode.First, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_coworker)).assertIsDisplayed()
    }

    @Test fun coworkerReviewUsesCoworkerLabel() {
        val session = render(scene(listOf(coworkerQuestion())), review = true)
        assertEquals(PracticeMode.Review, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_coworker)).assertIsDisplayed()
    }

    @Test fun coworkerDetailRowUsesCoworkerLabel() {
        val q = coworkerQuestion()
        val audio = scenes().audio(null)
        rule.setContent {
            TujiTheme { LookRow(audio, scene(listOf(q)), q, 1, UiLanguage.ZhHant, emptyList(), onOpenWord = {}, playable = false, onPick = {}) }
        }
        rule.onNodeWithText(context.getString(R.string.scene_speaker_coworker)).assertIsDisplayed()
    }
    private fun stationStaffQuestion(): SceneQuestion {
        val q = question("stationStaff", SceneQuestion.Kind.Listening, true, "StationStaff context")
        return q.copy(phrasings = q.phrasings.map { it.copy(speaker = Phrasing.Speaker.StationStaff) })
    }

    @Test fun stationStaffFirstPracticeUsesStationStaffLabel() {
        val session = render(scene(listOf(stationStaffQuestion())))
        assertEquals(PracticeMode.First, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_station_staff)).assertIsDisplayed()
    }

    @Test fun stationStaffReviewUsesStationStaffLabel() {
        val session = render(scene(listOf(stationStaffQuestion())), review = true)
        assertEquals(PracticeMode.Review, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_station_staff)).assertIsDisplayed()
    }

    @Test fun stationStaffDetailRowUsesStationStaffLabel() {
        val q = stationStaffQuestion()
        val audio = scenes().audio(null)
        rule.setContent {
            TujiTheme { LookRow(audio, scene(listOf(q)), q, 1, UiLanguage.ZhHant, emptyList(), onOpenWord = {}, playable = false, onPick = {}) }
        }
        rule.onNodeWithText(context.getString(R.string.scene_speaker_station_staff)).assertIsDisplayed()
    }
    @Test fun driverFirstUsesSpeakerLabel() {
        val q = question("driver", SceneQuestion.Kind.Listening, true, "Context").let { it.copy(phrasings = it.phrasings.map { p -> p.copy(speaker = Phrasing.Speaker.Driver) }) }
        val session = render(scene(listOf(q)), review = false)
        assertEquals(PracticeMode.First, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_driver)).assertIsDisplayed()
    }

    @Test fun driverReviewUsesSpeakerLabel() {
        val q = question("driver", SceneQuestion.Kind.Listening, true, "Context").let { it.copy(phrasings = it.phrasings.map { p -> p.copy(speaker = Phrasing.Speaker.Driver) }) }
        val session = render(scene(listOf(q)), review = true)
        assertEquals(PracticeMode.Review, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_driver)).assertIsDisplayed()
    }

    @Test fun driverDetailUsesSpeakerLabel() {
        val q = question("driver", SceneQuestion.Kind.Listening, true, "Context").let { it.copy(phrasings = it.phrasings.map { p -> p.copy(speaker = Phrasing.Speaker.Driver) }) }
        val audio = scenes().audio(null)
        rule.setContent { TujiTheme { LookRow(audio, scene(listOf(q)), q, 1, UiLanguage.ZhHant, emptyList(), onOpenWord = {}, playable = false, onPick = {}) } }
        rule.onNodeWithText(context.getString(R.string.scene_speaker_driver)).assertIsDisplayed()
    }

    @Test fun announcementFirstUsesSpeakerLabel() {
        val q = question("announcement", SceneQuestion.Kind.Listening, true, "Context").let { it.copy(phrasings = it.phrasings.map { p -> p.copy(speaker = Phrasing.Speaker.Announcement) }) }
        val session = render(scene(listOf(q)), review = false)
        assertEquals(PracticeMode.First, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_announcement)).assertIsDisplayed()
    }

    @Test fun announcementReviewUsesSpeakerLabel() {
        val q = question("announcement", SceneQuestion.Kind.Listening, true, "Context").let { it.copy(phrasings = it.phrasings.map { p -> p.copy(speaker = Phrasing.Speaker.Announcement) }) }
        val session = render(scene(listOf(q)), review = true)
        assertEquals(PracticeMode.Review, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_announcement)).assertIsDisplayed()
    }

    @Test fun announcementDetailUsesSpeakerLabel() {
        val q = question("announcement", SceneQuestion.Kind.Listening, true, "Context").let { it.copy(phrasings = it.phrasings.map { p -> p.copy(speaker = Phrasing.Speaker.Announcement) }) }
        val audio = scenes().audio(null)
        rule.setContent { TujiTheme { LookRow(audio, scene(listOf(q)), q, 1, UiLanguage.ZhHant, emptyList(), onOpenWord = {}, playable = false, onPick = {}) } }
        rule.onNodeWithText(context.getString(R.string.scene_speaker_announcement)).assertIsDisplayed()
    }


    @Test fun teacherFirstUsesSpeakerLabel() {
        val q = question("teacher", SceneQuestion.Kind.Listening, true, "Context").let { it.copy(phrasings = it.phrasings.map { p -> p.copy(speaker = Phrasing.Speaker.Teacher) }) }
        val session = render(scene(listOf(q)), review = false)
        assertEquals(PracticeMode.First, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_teacher)).assertIsDisplayed()
    }

    @Test fun teacherReviewUsesSpeakerLabel() {
        val q = question("teacher", SceneQuestion.Kind.Listening, true, "Context").let { it.copy(phrasings = it.phrasings.map { p -> p.copy(speaker = Phrasing.Speaker.Teacher) }) }
        val session = render(scene(listOf(q)), review = true)
        assertEquals(PracticeMode.Review, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_teacher)).assertIsDisplayed()
    }

    @Test fun teacherDetailUsesSpeakerLabel() {
        val q = question("teacher", SceneQuestion.Kind.Listening, true, "Context").let { it.copy(phrasings = it.phrasings.map { p -> p.copy(speaker = Phrasing.Speaker.Teacher) }) }
        val audio = scenes().audio(null)
        rule.setContent { TujiTheme { LookRow(audio, scene(listOf(q)), q, 1, UiLanguage.ZhHant, emptyList(), onOpenWord = {}, playable = false, onPick = {}) } }
        rule.onNodeWithText(context.getString(R.string.scene_speaker_teacher)).assertIsDisplayed()
    }

    @Test fun senior_colleagueFirstUsesSpeakerLabel() {
        val q = question("senior_colleague", SceneQuestion.Kind.Listening, true, "Context").let { it.copy(phrasings = it.phrasings.map { p -> p.copy(speaker = Phrasing.Speaker.SeniorColleague) }) }
        val session = render(scene(listOf(q)), review = false)
        assertEquals(PracticeMode.First, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_senior_colleague)).assertIsDisplayed()
    }

    @Test fun senior_colleagueReviewUsesSpeakerLabel() {
        val q = question("senior_colleague", SceneQuestion.Kind.Listening, true, "Context").let { it.copy(phrasings = it.phrasings.map { p -> p.copy(speaker = Phrasing.Speaker.SeniorColleague) }) }
        val session = render(scene(listOf(q)), review = true)
        assertEquals(PracticeMode.Review, session.steps.single().mode)
        rule.onNodeWithTag("scene-confirm-context").performClick()
        rule.onNodeWithText(context.getString(R.string.scene_speaker_senior_colleague)).assertIsDisplayed()
    }

    @Test fun senior_colleagueDetailUsesSpeakerLabel() {
        val q = question("senior_colleague", SceneQuestion.Kind.Listening, true, "Context").let { it.copy(phrasings = it.phrasings.map { p -> p.copy(speaker = Phrasing.Speaker.SeniorColleague) }) }
        val audio = scenes().audio(null)
        rule.setContent { TujiTheme { LookRow(audio, scene(listOf(q)), q, 1, UiLanguage.ZhHant, emptyList(), onOpenWord = {}, playable = false, onPick = {}) } }
        rule.onNodeWithText(context.getString(R.string.scene_speaker_senior_colleague)).assertIsDisplayed()
    }


}
