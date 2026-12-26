package app.tuji.android.core.auth

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** When the account-scoped stores start over, and when they must not. */
class DeviceAccountTest {

    private class Owner(override var id: String? = null) : DeviceOwner

    private class SpyStore(private val onReset: () -> Unit = {}) : AccountScopedStore {
        var resets = 0
        override fun reset() {
            resets++
            onReset()
        }
    }

    private val owner = Owner()
    private val store = SpyStore()

    /** A new one each time, as after a relaunch: only [owner] is remembered. */
    private fun launched(vararg stores: AccountScopedStore = arrayOf(store)) = DeviceAccount(owner) { stores.toList() }

    @Test fun `a different account starts from empty stores`() = runTest {
        launched().claim("a")
        assertEquals(0, store.resets)

        val relaunched = launched()
        relaunched.claim("b")
        assertEquals(1, store.resets)
        assertEquals("b", owner.id)

        relaunched.claim("b")
        assertEquals(1, store.resets)
    }

    /** Every launch restores the same account, and its unfinished captures must survive that. */
    @Test fun `the same account keeps its data`() = runTest {
        launched().claim("a")
        launched().claim("a")

        assertEquals(0, store.resets)
        assertEquals("a", owner.id)
    }

    /** What a guest chose during onboarding is the new account's own. */
    @Test fun `a first sign-in clears nothing`() = runTest {
        launched().claim("a")

        assertEquals(0, store.resets)
        assertEquals("a", owner.id)
    }

    @Test fun `forgetting clears once and leaves nothing for the next account to clear`() = runTest {
        val account = launched()
        account.claim("a")

        account.forget()
        account.forget()
        assertEquals(1, store.resets)
        assertNull(owner.id)

        account.claim("b")
        assertEquals(1, store.resets)
    }

    @Test fun `one store that fails to reset does not keep the others`() = runTest {
        val after = SpyStore()
        val account = launched(SpyStore { error("boom") }, after)
        account.claim("a")

        account.claim("b")

        assertEquals(1, after.resets)
        assertEquals("b", owner.id)
    }

    /** Killed half way, the next launch has to clear again. */
    @Test fun `the new owner is recorded only after the stores are clear`() = runTest {
        var ownerDuringReset: String? = null
        val account = launched(SpyStore { ownerDuringReset = owner.id })
        account.claim("a")

        account.claim("b")

        assertEquals("a", ownerDuringReset)
    }
}
