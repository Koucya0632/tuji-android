package app.tuji.android.core.scenes

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

// Where one account stands on each 問句, and what to practise next.
//
// A 問句 goes new → awaiting review (due the next local day) → reviewed, after
// two reviews understood in a row: the next day, then three days on. One not
// understood starts the two over, due the next day.
// It is kept apart from the word SRS on purpose: a 問句 is learnt when you
// understand it in the shop, not when a forgetting curve says so. Everything
// here is a pure function of the progress book, the content and a day.

/** A calendar day on this device, stored as `yyyy-MM-dd`. */
@Serializable(with = LocalDaySerializer::class)
data class LocalDay(val date: LocalDate) : Comparable<LocalDay> {
    val year: Int get() = date.year
    val month: Int get() = date.monthValue
    val day: Int get() = date.dayOfMonth

    fun addingDays(days: Int): LocalDay = LocalDay(date.plusDays(days.toLong()))

    /** Whole days from this day to `later`. */
    fun daysUntil(later: LocalDay): Int = ChronoUnit.DAYS.between(date, later.date).toInt()

    override fun compareTo(other: LocalDay): Int = date.compareTo(other.date)

    override fun toString(): String = date.toString()

    companion object {
        fun of(year: Int, month: Int, day: Int) = LocalDay(LocalDate.of(year, month, day))
        fun today(): LocalDay = LocalDay(LocalDate.now())
    }
}

object LocalDaySerializer : KSerializer<LocalDay> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDay", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDay) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder) = LocalDay(LocalDate.parse(decoder.decodeString()))
}

@Serializable
sealed interface QuestionStage {
    @Serializable @SerialName("new")
    data object New : QuestionStage

    @Serializable @SerialName("awaitingReview")
    data class AwaitingReview(val due: LocalDay) : QuestionStage

    @Serializable @SerialName("reviewed")
    data object Reviewed : QuestionStage
}

@Serializable
data class QuestionProgress(
    val stage: QuestionStage = QuestionStage.New,
    /** Every phrasing this account has practised, so a review prefers one not heard. */
    val usedPhrasingIds: Set<PhrasingId> = emptySet(),
    /** Reviews understood in a row. A file from before this has none. */
    val passes: Int = 0,
)

/** One account's whole 場面練習 record: the file `SceneProgressStore` keeps. */
@Serializable
data class SceneProgressBook(
    val questions: Map<SceneQuestionId, QuestionProgress> = emptyMap(),
    /**
     * The 問句 to open next in each scene. By id, so a revised scene that adds
     * or drops 問句 around it still reopens on it.
     */
    @SerialName("resumeAt") val cursors: Map<SceneId, SceneQuestionId> = emptyMap(),
    /**
     * Numbered cursors, from before `resumeAt`, that no 問句 could be found
     * for: scenes this app does not bring. In the file, `cursors` also holds
     * each saved 問句's number for an older build (`withLegacyCursorMirrors`).
     */
    @SerialName("cursors") val legacyCursors: Map<SceneId, Int> = emptyMap(),
    /** The scene last answered in, for 今天's card once every scene is done. */
    val lastSceneId: SceneId? = null,
    /**
     * Scenes whose practice reached the done page at least once. 走一遍 opens
     * from the scene page only for these; it never changes the rest of the book.
     * A file from before this has none.
     */
    val finishedScenes: Set<SceneId> = emptySet(),
    /** Questions explicitly skipped and still owed, without revoking prior progress. */
    val skippedQuestions: Map<SceneId, Set<SceneQuestionId>> = emptyMap(),
) {
    fun progress(id: SceneQuestionId): QuestionProgress = questions[id] ?: QuestionProgress()
}

/**
 * Turn numbered cursors into the 問句 they pointed at. The numbers counted
 * along `bundled`, the app's own first release, which never changes, so they
 * are read against it even when a later revision is on show. A scene that
 * already has a `resumeAt` keeps it: its number is only the mirror. A number
 * past a scene's end is dropped; a scene the app does not bring keeps its
 * number, since nothing here can say what it meant.
 */
fun SceneProgressBook.adoptLegacyCursors(bundled: SceneCatalog): SceneProgressBook {
    val adopted = cursors.toMutableMap()
    val kept = mutableMapOf<SceneId, Int>()
    for ((id, index) in legacyCursors) {
        if (id in cursors) continue
        val scene = bundled.scene(id)
        if (scene == null) kept[id] = index else scene.questions.getOrNull(index)?.let { adopted[id] = it.id }
    }
    return copy(cursors = adopted, legacyCursors = kept)
}

/**
 * The book as an older build should find it: beside each saved 問句, its
 * number in `bundled`. A 問句 the first release does not have gets none, so
 * an older build is never sent to some other 問句; it starts from the first
 * one owed instead.
 */
fun SceneProgressBook.withLegacyCursorMirrors(bundled: SceneCatalog): SceneProgressBook {
    val numbers = legacyCursors.toMutableMap()
    for ((id, question) in cursors) {
        val index = bundled.scene(id)?.questions?.indexOfFirst { it.id == question }?.takeIf { it >= 0 }
        if (index == null) numbers.remove(id) else numbers[id] = index
    }
    return copy(legacyCursors = numbers)
}

enum class PracticeMode {
    /** Never practised. The clear phrasing, with slow playback and a transcript. */
    First,

    /** Due today. Another phrasing: a clear one first, the hardest last. */
    Review,

    /** Nothing owed today; practised again without moving its stage. */
    Rehearsal,
}

data class PracticeStep(val questionIndex: Int, val mode: PracticeMode, val phrasing: Phrasing)

/** What the scene list and the scene page say about a scene. */
sealed interface SceneStatus {
    data object NotStarted : SceneStatus
    data class InProgress(val practised: Int, val total: Int) : SceneStatus
    data class ReviewDue(val count: Int) : SceneStatus

    /** Every question practised, the earliest review still ahead. */
    data class ReviewLater(val due: LocalDay) : SceneStatus
    data object Complete : SceneStatus
}

object ScenePractice {
    /** Reviews understood in a row that finish a 問句. */
    const val PASSES_NEEDED = 2

    /** Days from a review understood to the next one. */
    const val DAYS_AFTER_PASS = 3

    fun mode(progress: QuestionProgress, today: LocalDay): PracticeMode = when (val stage = progress.stage) {
        QuestionStage.New -> PracticeMode.First
        is QuestionStage.AwaitingReview -> if (stage.due <= today) PracticeMode.Review else PracticeMode.Rehearsal
        QuestionStage.Reviewed -> PracticeMode.Rehearsal
    }

    /**
     * First practice takes the `first` phrasing. The first review takes a
     * clear review phrasing and the last one the fast phrasing with ambience;
     * each prefers one this account has not heard, and repeats one rather than
     * spend the other's. A rehearsal before the review is due repeats the first
     * phrasing, so it does not spend tomorrow's.
     */
    fun phrasing(question: SceneQuestion, progress: QuestionProgress, mode: PracticeMode): Phrasing? {
        val first = question.firstPhrasing
        val usesFirst = mode == PracticeMode.First ||
            (mode == PracticeMode.Rehearsal && progress.stage !is QuestionStage.Reviewed)
        if (usesFirst) return first
        if (mode == PracticeMode.Review) {
            val all = question.phrasings.filter { it.role == Phrasing.Role.Review }
            val last = progress.passes + 1 >= PASSES_NEEDED
            val pool = all.filter { it.isHardest == last }.ifEmpty { all }
            return pool.firstOrNull { it.id !in progress.usedPhrasingIds } ?: pool.firstOrNull() ?: first
        }
        val reviews = question.phrasings
            .withIndex()
            .filter { it.value.role == Phrasing.Role.Review }
            .sortedWith(compareBy({ if (it.value.isHardest) 0 else 1 }, { it.index }))
            .map { it.value }
        return reviews.firstOrNull { it.id !in progress.usedPhrasingIds } ?: reviews.firstOrNull() ?: first
    }

    /**
     * The questions to practise now, starting from the scene's cursor and
     * wrapping around. Only what is owed today (new or due) when anything is;
     * otherwise the whole scene as a rehearsal.
     */
    fun plan(scene: PracticeScene, book: SceneProgressBook, today: LocalDay, route: StageRoute? = null): List<PracticeStep> {
        val indices = route?.questions?.mapNotNull { id -> scene.questions.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
            ?: scene.questions.indices.toList()
        val all = indices.mapNotNull { index ->
            val question = scene.questions[index]
            val progress = book.progress(question.id)
            val mode = mode(progress, today)
            phrasing(question, progress, mode)?.let { PracticeStep(index, mode, it) }
        }
        val skipped = book.skippedQuestions[scene.id].orEmpty()
        val owed = all.filter { it.mode != PracticeMode.Rehearsal || scene.questions[it.questionIndex].id in skipped }
        val steps = owed.ifEmpty { all }
        // A 問句 the scene no longer has starts from the first one owed.
        val cursor = book.cursors[scene.id]?.let { id -> scene.questions.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
        val start = when {
            cursor == null -> steps.indexOfFirst { scene.questions[it.questionIndex].id in skipped }.takeIf { it >= 0 } ?: 0
            route == null -> steps.indexOfFirst { it.questionIndex >= cursor }.takeIf { it >= 0 } ?: 0
            else -> steps.indexOfFirst { it.questionIndex == cursor }.takeIf { it >= 0 } ?: 0
        }
        return steps.drop(start) + steps.take(start)
    }

    /**
     * The progress after `step` is answered. `understood`: right the first time,
     * without the subtitle or slow playback. Only a review asks for it.
     */
    fun completing(progress: QuestionProgress, step: PracticeStep, understood: Boolean, today: LocalDay): QuestionProgress {
        val next = progress.copy(usedPhrasingIds = progress.usedPhrasingIds + step.phrasing.id)
        return when (step.mode) {
            PracticeMode.First -> next.copy(stage = QuestionStage.AwaitingReview(today.addingDays(1)))
            PracticeMode.Review -> {
                val passes = if (understood) progress.passes + 1 else 0
                val stage = if (passes >= PASSES_NEEDED) {
                    QuestionStage.Reviewed
                } else {
                    QuestionStage.AwaitingReview(today.addingDays(if (understood) DAYS_AFTER_PASS else 1))
                }
                next.copy(stage = stage, passes = passes)
            }
            PracticeMode.Rehearsal -> next
        }
    }

    fun status(scene: PracticeScene, book: SceneProgressBook, today: LocalDay): SceneStatus {
        val counted = scene.counted(book)
        val stages = counted.map { book.progress(it.id).stage }
        val fresh = stages.count { it == QuestionStage.New }
        val skipped = book.skippedQuestions[scene.id].orEmpty()
        val pending = counted.count { it.id in skipped }
        val unfinished = counted.count { it.id in skipped || book.progress(it.id).stage == QuestionStage.New }
        val dues = stages.filterIsInstance<QuestionStage.AwaitingReview>().map { it.due }
        val dueNow = dues.count { it <= today }
        return when {
            pending > 0 -> SceneStatus.InProgress(stages.size - unfinished, stages.size)
            fresh == stages.size -> SceneStatus.NotStarted
            dueNow > 0 -> SceneStatus.ReviewDue(dueNow)
            fresh > 0 -> SceneStatus.InProgress(stages.size - fresh, stages.size)
            dues.isNotEmpty() -> SceneStatus.ReviewLater(dues.min())
            else -> SceneStatus.Complete
        }
    }

    /**
     * The trip the scene page starts: one with a 問句 due today, so a review
     * meets its own premise again, else the default trip.
     */
    fun suggestedRoute(scene: PracticeScene, book: SceneProgressBook, today: LocalDay): StageRoute? {
        val stage = scene.stage ?: return null
        val skipped = book.skippedQuestions[scene.id].orEmpty()
        stage.routes.firstOrNull { route -> route.questions.any { it in skipped } }?.let { return it }
        val due = stage.routes.firstOrNull { route ->
            route.questions.any { mode(book.progress(it), today) == PracticeMode.Review }
        }
        return due ?: stage.defaultRoute
    }
}

/**
 * The 問句 a scene's standing is measured on: its default trip, plus any other
 * 問句 already practised. A route never taken does not hold the scene open.
 */
fun PracticeScene.counted(book: SceneProgressBook): List<SceneQuestion> {
    val route = stage?.defaultRoute ?: return questions
    val core = route.questions.toSet()
    return questions.filter { it.id in core || book.progress(it.id).stage != QuestionStage.New || it.id in book.skippedQuestions[id].orEmpty() }
}

/** One flag per counted question: practised at least once. */
fun PracticeScene.practised(book: SceneProgressBook): List<Boolean> =
    counted(book).map { book.progress(it.id).stage != QuestionStage.New }
