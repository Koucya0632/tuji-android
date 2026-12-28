package app.tuji.android.core.scenes

/**
 * The one thing a 場面's row in the list says after its name. A 場面 not
 * visited yet says nothing, so what is in sight is where the learner has been.
 */
sealed interface SceneRowMark {
    /** Due today: the list's only yellow. */
    data object Today : SceneRowMark

    /** Half done: the 問句 practice resumes on. */
    data class Resume(val question: Int) : SceneRowMark
    data class Later(val due: LocalDay) : SceneRowMark
    data object Complete : SceneRowMark

    /** 永久會員 only, for an account that is not one. */
    data object Locked : SceneRowMark
    data object Downloading : SceneRowMark
    data object NotHere : SceneRowMark
    data object None : SceneRowMark

    companion object {
        /**
         * A lock comes first, since nothing behind it can be practised; then
         * where the learner stands, which matters more than whether the files
         * are here.
         */
        fun of(status: SceneStatus, resumesAt: Int, isLocked: Boolean, download: SceneDownload?): SceneRowMark = when {
            isLocked -> Locked
            else -> when (status) {
                is SceneStatus.ReviewDue -> Today
                is SceneStatus.InProgress -> Resume(resumesAt)
                is SceneStatus.ReviewLater -> Later(status.due)
                SceneStatus.Complete -> Complete
                SceneStatus.NotStarted -> when (download) {
                    null -> None
                    is SceneDownload.Downloading -> Downloading
                    else -> NotHere
                }
            }
        }
    }
}
