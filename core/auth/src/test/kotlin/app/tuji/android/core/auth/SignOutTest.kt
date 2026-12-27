package app.tuji.android.core.auth

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.createSupabaseClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * What is left on the phone after 登出, against the real Supabase client with
 * only its network replaced — the client decides what a failed logout request
 * does to the stored session, so a stand-in for it would prove nothing.
 */
class SignOutTest {

    private val scope = CoroutineScope(Job() + Dispatchers.Default)
    private val stored = MemorySessionManager()
    private val owner = object : DeviceOwner {
        @Volatile override var id: String? = null
    }

    @After fun tearDown() = scope.cancel()

    private class SpyStore(private val onReset: () -> Unit = {}) : AccountScopedStore {
        var resets = 0
        override fun reset() {
            resets++
            onReset()
        }
    }

    private suspend fun signedIn(
        stores: List<AccountScopedStore> = emptyList(),
        logout: suspend MockRequestHandleScope.() -> HttpResponseData,
    ): AuthService {
        val client: SupabaseClient = createSupabaseClient("https://stub.test", "stub") {
            httpEngine = MockEngine { logout() }
            install(Auth) {
                sessionManager = stored
                codeVerifierCache = MemoryCodeVerifierCache()
                autoLoadFromStorage = false
                alwaysAutoRefresh = false
                enableLifecycleCallbacks = false
            }
        }
        val service = AuthService(client, GoogleCredentialBridge(""), scope, owner) { stores }
        // Start-up reports "no session" on its own time, and would overwrite this one.
        client.auth.awaitInitialization()
        client.auth.importSession(
            UserSession(
                accessToken = "stub-access",
                refreshToken = "stub-refresh",
                expiresIn = 3600,
                tokenType = "bearer",
                user = UserInfo(id = "a", aud = "authenticated"),
            ),
            autoRefresh = false,
        )
        withTimeout(5_000) { service.session.first { it.state is AuthState.SignedIn } }
        assertEquals("stub-refresh", stored.loadSessionOrNull()?.refreshToken)
        return service
    }

    private fun MockRequestHandleScope.answer(status: HttpStatusCode) =
        respond("""{"code":"stub","message":"stub"}""", status, headersOf("Content-Type", "application/json"))

    private suspend fun assertGone(service: AuthService) {
        assertEquals(AuthState.SignedOut, service.state)
        assertNull("the refresh token is still on the phone", stored.loadSessionOrNull())
    }

    @Test fun `signing out with no connection leaves no session on the phone`() = runBlocking {
        val store = SpyStore()
        val service = signedIn(listOf(store)) { throw IOException("offline") }

        service.signOut()

        assertGone(service)
        assertEquals(1, store.resets)
    }

    @Test fun `a server error leaves no session on the phone`() = runBlocking {
        val service = signedIn { answer(HttpStatusCode.InternalServerError) }

        service.signOut()

        assertGone(service)
    }

    /** What the server says once the account has been deleted. */
    @Test fun `a session the server no longer knows is forgotten`() = runBlocking {
        val service = signedIn { answer(HttpStatusCode.Forbidden) }

        service.signOut()

        assertGone(service)
    }

    @Test fun `an accepted sign-out leaves no session on the phone`() = runBlocking {
        val service = signedIn { respond("", HttpStatusCode.NoContent) }

        service.signOut()

        assertGone(service)
    }

    /**
     * Turning the phone cancels the screen's scope while the request is out.
     * Cut off there, the server would never hear that the session is over.
     */
    @Test fun `a sign-out whose screen goes away still finishes`() = runBlocking {
        val asked = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Unit>()
        var told = false
        val store = SpyStore()
        val service = signedIn(listOf(store)) {
            asked.complete(Unit)
            answer.await()
            told = true
            respond("", HttpStatusCode.NoContent)
        }

        val screen = scope.launch { service.signOut() }
        withTimeout(5_000) { asked.await() }
        screen.cancel()
        answer.complete(Unit)
        withTimeout(5_000) { screen.join() }

        assertTrue("the logout request was cut off", told)
        assertGone(service)
        assertEquals(1, store.resets)
    }

    @Test fun `one store that fails to reset does not keep the others`() = runBlocking {
        val before = SpyStore()
        val after = SpyStore()
        val service = signedIn(listOf(before, SpyStore { error("boom") }, after)) {
            respond("", HttpStatusCode.NoContent)
        }

        service.signOut()

        assertGone(service)
        assertEquals(1, before.resets)
        assertEquals(1, after.resets)
    }
}
