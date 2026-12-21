package app.tuji.android.core.scenes

/**
 * The pass on screen, kept outside the composable so opening a word from it and
 * coming back finds the same 問句 in the same state, and the same revision of
 * the 場面 even if a newer one arrived meanwhile. A new 場面 or trip, or a
 * finished pass, starts over.
 */
class SceneSessions(private val progress: SceneProgressStore) {
    private var active: Pair<String, ScenePracticeSession>? = null

    @Synchronized
    fun session(scene: PracticeScene, routeId: String?): ScenePracticeSession {
        check(progress.readable.value) { "scene progress is unavailable" }
        val key = scene.id.raw + "|" + routeId
        active?.let { (k, s) -> if (k == key && s.phase.value !is ScenePracticeSession.Phase.Finished) return s }
        active?.second?.invalidate()
        return ScenePracticeSession(scene, progress, scene.stage?.route(routeId)).also { active = key to it }
    }

    /** Refuse creation if a read failure or account change won the race. */
    @Synchronized
    fun sessionIfReadable(scene: PracticeScene, routeId: String?, expectedOwner: String?, expectedEpoch: Long): ScenePracticeSession? =
        progress.withEpoch(expectedEpoch) {
            if (progress.accountId == expectedOwner) session(scene, routeId) else null
        }

    /** Account changes invalidate the pass before progress changes owner. */
    @Synchronized
    fun switchOwner(owner: String?) {
        if (progress.accountId == owner) return
        active?.second?.invalidate()
        active = null
        if (owner == null) progress.reset() else progress.use(owner)
    }

    /** An old screen may only close its own pass. */
    @Synchronized
    fun end(expected: ScenePracticeSession): Boolean {
        if (active?.second !== expected) return false
        expected.invalidate()
        active = null
        return true
    }
}
