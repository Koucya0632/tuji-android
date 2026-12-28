package app.tuji.android.core.scenes

import org.junit.Assert.assertEquals
import org.junit.Test

/** The one thing a 場面's row in the list says after its name. */
class SceneRowMarkTest {
    private val tomorrow = LocalDay.of(2026, 12, 28)

    private fun mark(status: SceneStatus, locked: Boolean = false, download: SceneDownload? = null) =
        SceneRowMark.of(status, resumesAt = 3, isLocked = locked, download = download)

    @Test fun `a row says where the learner stands`() {
        assertEquals(SceneRowMark.Today, mark(SceneStatus.ReviewDue(5)))
        assertEquals(SceneRowMark.Resume(3), mark(SceneStatus.InProgress(2, 6)))
        assertEquals(SceneRowMark.Later(tomorrow), mark(SceneStatus.ReviewLater(tomorrow)))
        assertEquals(SceneRowMark.Complete, mark(SceneStatus.Complete))
    }

    @Test fun `a scene not visited yet says nothing`() = assertEquals(SceneRowMark.None, mark(SceneStatus.NotStarted))

    @Test fun `a lock comes before everything else`() {
        assertEquals(SceneRowMark.Locked, mark(SceneStatus.NotStarted, locked = true))
        // Practised while a member, and not one any more.
        assertEquals(SceneRowMark.Locked, mark(SceneStatus.ReviewDue(5), locked = true))
        assertEquals(SceneRowMark.Locked, mark(SceneStatus.NotStarted, locked = true, download = SceneDownload.Waiting))
    }

    @Test fun `a download shows only before the first visit`() {
        listOf(SceneDownload.Waiting, SceneDownload.Failed, SceneDownload.Offline).forEach {
            assertEquals(SceneRowMark.NotHere, mark(SceneStatus.NotStarted, download = it))
        }
        assertEquals(SceneRowMark.Downloading, mark(SceneStatus.NotStarted, download = SceneDownload.Downloading(0.4f)))
        // A review due today matters more than a file still on its way.
        assertEquals(SceneRowMark.Today, mark(SceneStatus.ReviewDue(5), download = SceneDownload.Downloading(0.4f)))
    }
}
