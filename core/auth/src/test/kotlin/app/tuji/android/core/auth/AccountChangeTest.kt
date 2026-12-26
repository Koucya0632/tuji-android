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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.ExperimentalTime

/**
 * What happens to one account's data when the session changes without 登出,
 * against the real Supabase client with only its network replaced: which status
 * it reports for a refused session is exactly what these rest on.
 */
@OptIn(ExperimentalTime::class)
class AccountChangeTest {

    private val scope = CoroutineScope(Job() + Dispatchers.Default)
    private val stored = MemorySessionManager()
    private val owner = object : DeviceOwner {
        @Volatile override var id: String? = null
    }
    private lateinit var service: AuthService

    /** The state on screen each time the stores were cleared. */
    private val clearedDuring = mutableListOf<AuthState>()
    private val store = object : AccountScopedStore {
        override fun reset() {
            clearedDuring += service.state
        }
    }

    @After fun tearDown() = scope.cancel()

    private fun session(account: String, expired: Boolean = false) = UserSession(
        accessToken = "access-$account",
        refreshToken = "refresh-$account",
        expiresIn = 3600,
        tokenType = "bearer",
        user = UserInfo(id = account, aud = "authenticated"),
        expiresAt = Clock.System.now() + if (expired) (-1).hours else 1.hours,
    )

    /** Opens the app on whatever [stored] and [owner] hold. */
    private fun launchApp(
        refresh: suspend MockRequestHandleScope.() -> HttpResponseData = { throw IOException("offline") },
    ): SupabaseClient {
        val client = createSupabaseClient("https://stub.test", "stub") {
            httpEngine = MockEngine { refresh() }
            install(Auth) {
                sessionManager = stored
                codeVerifierCache = MemoryCodeVerifierCache()
                enableLifecycleCallbacks = false
            }
        }
        service = AuthService(client, GoogleCredentialBridge(""), scope, owner) { listOf(store) }
        return client
    }

    private suspend fun shown(matches: (AuthState) -> Boolean): AuthState =
        withTimeout(5_000) { service.session.first { matches(it.state) } }.state

    private suspend fun signedInAs(account: String) =
        shown { it is AuthState.SignedIn && it.user.id == account }

    private fun MockRequestHandleScope.refused() = respond(
        """{"code":400,"error_code":"refresh_token_not_found","msg":"stub"}""",
        HttpStatusCode.BadRequest,
        headersOf("Content-Type", "application/json"),
    )

    @Test fun `a session the server ended takes its data with it`() = runBlocking {
        stored.saveSession(session("a", expired = true))
        owner.id = "a"

        launchApp { refused() }
        shown { it is AuthState.SignedOut }

        assertNull(stored.loadSessionOrNull())
        assertEquals("cleared before Welcome", listOf<AuthState>(AuthState.Checking), clearedDuring)
        assertNull(owner.id)
    }

    @Test fun `a session that ends while the app is in use takes its data with it`() = runBlocking {
        stored.saveSession(session("a"))
        val client = launchApp()
        val a = signedInAs("a")

        // What the client does with a refresh token the server has refused.
        client.auth.clearSession()
        shown { it is AuthState.SignedOut }

        assertEquals(listOf(a), clearedDuring)
        assertNull(owner.id)
    }

    /** An Apple callback can land while somebody else is already signed in. */
    @Test fun `another account taking over directly starts from empty stores`() = runBlocking {
        stored.saveSession(session("a"))
        val client = launchApp()
        val a = signedInAs("a")

        client.auth.importSession(session("b"))
        signedInAs("b")

        assertEquals("cleared before b is shown", listOf(a), clearedDuring)
        assertEquals("b", owner.id)
    }

    /** The stored session can be lost without the server saying so — an unreadable key. */
    @Test fun `another account signing in after the session was lost starts from empty stores`() = runBlocking {
        owner.id = "a"
        val client = launchApp()
        shown { it is AuthState.SignedOut }
        assertEquals(emptyList<AuthState>(), clearedDuring)

        client.auth.importSession(session("b"))
        signedInAs("b")

        assertEquals(listOf<AuthState>(AuthState.SignedOut), clearedDuring)
        assertEquals("b", owner.id)
    }

    @Test fun `the same account coming back finds its data`() = runBlocking {
        owner.id = "a"
        val client = launchApp()
        shown { it is AuthState.SignedOut }

        client.auth.importSession(session("a"))
        signedInAs("a")

        assertEquals(emptyList<AuthState>(), clearedDuring)
    }

    @Test fun `a relaunch keeps the account's data`() = runBlocking {
        stored.saveSession(session("a"))
        owner.id = "a"

        launchApp()
        signedInAs("a")

        assertEquals(emptyList<AuthState>(), clearedDuring)
    }

    @Test fun `an offline launch keeps the account's data and remembers whose it is`() = runBlocking {
        stored.saveSession(session("a", expired = true))

        launchApp()
        signedInAs("a")

        assertEquals(emptyList<AuthState>(), clearedDuring)
        assertEquals("a", owner.id)
    }

    /** Nobody has been here: what a guest chose during onboarding stays. */
    @Test fun `a first launch clears nothing`() = runBlocking {
        launchApp()
        shown { it is AuthState.SignedOut }

        assertEquals(emptyList<AuthState>(), clearedDuring)
    }
}
