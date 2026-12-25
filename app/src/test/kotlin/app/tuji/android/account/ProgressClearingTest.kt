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
class ProgressClearingTest {

    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private var calls = 0
    private var cleared = 0

    private fun clearing(answer: suspend () -> Unit) = ProgressClearing(
        erasure = object : AccountErasure {
            override suspend fun deleteAccount() = error("not this row's call")
            override suspend fun clearProgress() {
                calls++
                answer()
            }
        },
        onSuccess = { cleared++ },
        scope = scope,
    )

    /** Leaving the page as if it had worked is how the user comes to believe it did. */
    @Test fun `a failed clear stays on the page and says so`() = runTest(dispatcher) {
        val clearing = clearing { throw IOException("offline") }

        clearing.clear(); advanceUntilIdle()

        assertEquals(1, calls)
        assertEquals(0, cleared)
        assertEquals(ProgressClearing.State(clearing = false, failed = true), clearing.state.value)
    }

    @Test fun `a clear the server accepted refreshes and leaves once`() = runTest(dispatcher) {
        val clearing = clearing { }

        clearing.clear(); advanceUntilIdle()

        assertEquals(1, cleared)
        assertEquals(ProgressClearing.State(), clearing.state.value)
    }

    @Test fun `nothing is refreshed while the server has not answered`() = runTest(dispatcher) {
        val answer = CompletableDeferred<Unit>()
        val clearing = clearing { answer.await() }

        clearing.clear(); advanceUntilIdle()
        assertTrue(clearing.state.value.clearing)
        assertEquals(0, cleared)

        answer.complete(Unit); advanceUntilIdle()
        assertEquals(1, cleared)
    }

    @Test fun `a second tap while clearing sends nothing`() = runTest(dispatcher) {
        val answer = CompletableDeferred<Unit>()
        val clearing = clearing { answer.await() }

        clearing.clear(); clearing.clear(); advanceUntilIdle()
        answer.complete(Unit); advanceUntilIdle()

        assertEquals(1, calls)
        assertEquals(1, cleared)
    }

    @Test fun `the failure can be dismissed and the clear tried again`() = runTest(dispatcher) {
        var offline = true
        val clearing = clearing { if (offline) throw IOException("offline") }
        clearing.clear(); advanceUntilIdle()

        clearing.dismissFailure()
        assertFalse(clearing.state.value.failed)

        offline = false
        clearing.clear(); advanceUntilIdle()
        assertEquals(2, calls)
        assertEquals(1, cleared)
        assertFalse(clearing.state.value.failed)
    }

    /** Being cut off is not an answer: it is neither a clear nor a failure to report. */
    @Test fun `a cancelled clear refreshes nothing`() = runTest(dispatcher) {
        val clearing = clearing { CompletableDeferred<Unit>().await() }
        clearing.clear(); advanceUntilIdle()

        scope.cancel(); advanceUntilIdle()

        assertEquals(0, cleared)
        assertFalse(clearing.state.value.failed)
    }
}
