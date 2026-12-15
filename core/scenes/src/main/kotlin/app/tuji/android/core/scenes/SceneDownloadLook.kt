package app.tuji.android.core.scenes

/** What the 場面 page's start button and the list say about a download. */
object SceneDownloadLook {
    sealed interface Call {
        /** Everything is here. */
        data object Practise : Call

        /** 下載中, with how far it is. Never 100: at 100 it is Practise. */
        data class Busy(val percent: Int) : Call

        /** Tap to ask again. */
        data object Retry : Call

        data object Offline : Call
    }

    fun call(download: SceneDownload?): Call = when (download) {
        null -> Call.Practise
        SceneDownload.Waiting -> Call.Busy(0)
        is SceneDownload.Downloading -> Call.Busy(minOf(99, (download.fraction * 100f + 0.001f).toInt()))
        SceneDownload.Failed -> Call.Retry
        SceneDownload.Offline -> Call.Offline
    }

    /** Every 場面 this account can practise is on the phone: the list can say it all works offline. */
    fun everythingIsHere(scenes: List<PracticeScene>, isMember: Boolean): Boolean =
        scenes.filter { it.canPractise(isMember) }.all { it.media.isReady }
}
