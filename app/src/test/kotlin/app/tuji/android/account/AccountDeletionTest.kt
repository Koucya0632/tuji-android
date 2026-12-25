package app.tuji.android.account

import app.tuji.android.core.network.AccountErasure
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class AccountDeletionTest {

    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private var calls = 0
    private var signOuts = 0

    private fun deletion(answer: suspend () -> Unit) = AccountDeletion(
        erasure = object : AccountErasure {
            override suspend fun clearProgress() = error("not this screen's call")
            override suspend fun deleteAccount() {
                calls++
                answer()
            }
        },
        signOut = { signOuts++ },
        scope = scope,
    )

    /** A failed delete that had already signed the user out looks like one that worked. */
    @Test fun `a failed delete keeps the user signed in and says so`() = runTest(dispatcher) {
        val deletion = deletion { throw IOException("offline") }

        deletion.delete(); advanceUntilIdle()

        assertEquals(1, calls)
        assertEquals(0, signOuts)
        assertEquals(AccountDeletion.State(deleting = false, failed = true), deletion.state.value)
    }

    @Test fun `a delete the server accepted signs the user out`() = runTest(dispatcher) {
        val deletion = deletion { }

        deletion.delete(); advanceUntilIdle()

        assertEquals(1, signOuts)
        assertFalse(deletion.state.value.failed)
    }

    @Test fun `nobody is signed out while the server has not answered`() = runTest(dispatcher) {
        val answer = CompletableDeferred<Unit>()
        val deletion = deletion { answer.await() }

        deletion.delete(); advanceUntilIdle()
        assertTrue(deletion.state.value.deleting)
        assertEquals(0, signOuts)

        answer.complete(Unit); advanceUntilIdle()
        assertEquals(1, signOuts)
    }

    @Test fun `a second tap while deleting sends nothing`() = runTest(dispatcher) {
        val answer = CompletableDeferred<Unit>()
        val deletion = deletion { answer.await() }

        deletion.delete(); deletion.delete(); advanceUntilIdle()
        answer.complete(Unit); advanceUntilIdle()

        assertEquals(1, calls)
        assertEquals(1, signOuts)
    }

    @Test fun `the failure can be dismissed and the delete tried again`() = runTest(dispatcher) {
        var offline = true
        val deletion = deletion { if (offline) throw IOException("offline") }
        deletion.delete(); advanceUntilIdle()

        deletion.dismissFailure()
        assertFalse(deletion.state.value.failed)

        offline = false
        deletion.delete(); advanceUntilIdle()
        assertEquals(2, calls)
        assertEquals(1, signOuts)
        assertFalse(deletion.state.value.failed)
    }

    /** Being cut off is not an answer: it is neither a deletion nor a failure to report. */
    @Test fun `a cancelled delete signs nobody out`() = runTest(dispatcher) {
        val deletion = deletion { CompletableDeferred<Unit>().await() }
        deletion.delete(); advanceUntilIdle()

        scope.cancel(); advanceUntilIdle()

        assertEquals(0, signOuts)
        assertFalse(deletion.state.value.failed)
    }
}
