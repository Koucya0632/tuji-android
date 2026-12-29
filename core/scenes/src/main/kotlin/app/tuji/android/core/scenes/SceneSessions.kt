package app.tuji.android.core.scenes

/**
 * The pass on screen, kept outside the composable so opening a word from it and
 * coming back finds the same 問句 in the same state, and the same revision of
 * the 場面 even if a newer one arrived meanwhile. A new 場面 or trip, or a
 * finished pass, starts over.
 */
class SceneSessions(
    private val progress: SceneProgressStore,
    private val report: (SceneId, ScenePracticeSession.Milestone) -> Unit = { _, _ -> },
) {
    private var active: Pair<String, ScenePracticeSession>? = null

    fun session(scene: PracticeScene, routeId: String?): ScenePracticeSession {
        val key = scene.id.raw + "|" + routeId
        active?.let { (k, s) -> if (k == key && s.phase.value !is ScenePracticeSession.Phase.Finished) return s }
        return ScenePracticeSession(scene, progress, scene.stage?.route(routeId), report = { report(scene.id, it) }).also { active = key to it }
    }

    /** Go over the 問句 missed on the pass just finished. Null when there is no such pass. */
    fun retry(summary: ScenePracticeSession.Summary): ScenePracticeSession? {
        val (key, finished) = active ?: return null
        return ScenePracticeSession(finished.scene, progress, finished.route, retrying = summary).also { active = key to it }
    }

    /** The pass last on screen, finished or not. Null once it was ended. */
    val current: ScenePracticeSession? get() = active?.second

    /** Leaving the practice screen on purpose (✕ or 完成) ends the pass. */
    fun end() {
        active = null
    }
}
