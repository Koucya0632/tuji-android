package app.tuji.android.core.auth

import android.content.Context
import android.util.Log
import androidx.credentials.exceptions.NoCredentialException
import app.tuji.android.core.network.AccessTokenProvider
import app.tuji.android.core.network.ApiError
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.annotations.SupabaseExperimental
import io.github.jan.supabase.auth.SignOutScope
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.event.AuthEvent
import io.github.jan.supabase.auth.providers.Apple
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.status.RefreshFailureCause
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.exceptions.RestException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.ExperimentalTime

/**
 * Supabase glue and the fan-outs. The transitions live in [AuthSession], which
 * a test can hold without a network client.
 *
 * The split is the whole point, and it is copied from what iOS had to learn:
 * there, `AuthService` is reached from 43 sites, cannot be constructed in a
 * test process, and every rule it enforces was documented in prose because
 * nothing could check it. Everything here is Supabase-shaped; everything that
 * is a *rule* is next door and covered.
 */
class AuthService(
    private val supabase: SupabaseClient,
    private val google: GoogleCredentialBridge,
    scope: CoroutineScope,
    owner: DeviceOwner,
    /** Where [accountScopedStores] are cleared; see [DeviceAccount]. */
    storesContext: CoroutineContext = EmptyCoroutineContext,
    /** Everything that must be forgotten when the account changes. */
    accountScopedStores: () -> List<AccountScopedStore> = { emptyList() },
) : AccessTokenProvider {

    /** Whose data those stores hold — it outlives the session. */
    private val deviceAccount = DeviceAccount(owner, storesContext, accountScopedStores)

    private val _session = MutableStateFlow(AuthSession())
    val session: StateFlow<AuthSession> = _session.asStateFlow()

    val state: AuthState get() = _session.value.state

    init {
        // The auth client publishes a stream, where iOS resolves once; each
        // status is folded through the state machine.
        scope.launch {
            supabase.auth.sessionStatus.collect { status -> apply(status) }
        }
        // An offline launch whose token is past 80% of its life but not yet
        // expired gets no status at all: the client retries every ten seconds
        // and stays Initializing, so the app sat on the splash until the
        // network came back. The retry is announced only as an event.
        scope.launch { settleStalledLaunch() }
    }

    /**
     * `events` is marked experimental; it is also the only place the client
     * says it is retrying. If it changes shape, this is the one call to fix.
     */
    @OptIn(SupabaseExperimental::class)
    private suspend fun settleStalledLaunch() {
        supabase.auth.events.collect { event ->
            // The same event fires every ten seconds for a session that is
            // already on screen and merely offline; only a waiting launch
            // needs the stored session decrypted.
            if (event is AuthEvent.RefreshFailure && state is AuthState.Checking) {
                val cached = storedUser() ?: return@collect
                deviceAccount.claim(cached.id)
                _session.update { it.refreshRetrying(cached) }
            }
        }
    }

    /**
     * The account on this device, whatever the client is doing with it.
     *
     * `currentSessionOrNull` is not that: it answers only while the status is
     * Authenticated, and a refresh that failed offline is exactly the moment
     * it is not. Asking it here made the offline rule in [AuthSession] find no
     * cached user every time, and an offline launch showed Welcome.
     */
    private suspend fun storedUser(): SessionUser? =
        (supabase.auth.currentSessionOrNull() ?: runCatching { supabase.auth.sessionManager.loadSessionOrNull() }.getOrNull())
            ?.user?.toSessionUser()

    private suspend fun apply(status: SessionStatus) {
        _session.value = when (status) {
            is SessionStatus.Initializing -> _session.value
            is SessionStatus.Authenticated -> {
                // `user` is nullable on the wire. A session we cannot name is
                // not a session we can show a 我的 page for, so it is dropped
                // rather than signed in as a blank account.
                val user = status.session.user?.toSessionUser()
                if (user != null) {
                    deviceAccount.claim(user.id)
                    _session.value.signedIn(user)
                } else {
                    Log.e(TAG, "authenticated session carried no user")
                    _session.value.observedNoSession()
                }
            }
            is SessionStatus.NotAuthenticated -> {
                // Set when a session was dropped: refused by the server, or by
                // 登出. A launch that finds none is not that — nobody has been
                // here, or the stored one was lost, and [DeviceAccount.claim]
                // compares when somebody signs in.
                if (status.isSignOut) deviceAccount.forget()
                _session.value.observedNoSession()
            }
            is SessionStatus.RefreshFailure -> {
                // A refresh that failed is not a sign-out. If a session is
                // still cached, the likely cause is a flat network, and
                // bouncing an authenticated user to Welcome over a transient
                // hiccup is worse than carrying a stale token to the next
                // refresh. That is the app's whole offline-launch behaviour.
                val cause = when (status.cause) {
                    is RefreshFailureCause.NetworkError -> SessionRefreshFailure.Unreachable
                    is RefreshFailureCause.InternalServerError -> SessionRefreshFailure.Unreachable
                    else -> SessionRefreshFailure.Unreachable
                }
                val cached = storedUser()
                cached?.let { deviceAccount.claim(it.id) }
                _session.value.failedRefresh(cause, cached)
            }
        }
    }

    // Email

    /**
     * Registration creates only the server-minted UID and default avatar.
     * A public nickname is optional and goes through profile-edit moderation
     * only after authentication.
     */
    suspend fun signUp(email: String, password: String): SignUpResult = try {
        supabase.auth.signUpWith(Email) {
            this.email = email
            this.password = password
        }
        if (supabase.auth.currentSessionOrNull() != null) {
            SignUpResult.SignedIn
        } else {
            SignUpResult.PendingEmailConfirmation
        }
    } catch (e: Throwable) {
        Log.e(TAG, "signup failed", e)
        SignUpResult.Failed(AuthFailure.from(e))
    }

    suspend fun signIn(email: String, password: String): AuthAttempt = try {
        supabase.auth.signInWith(Email) {
            this.email = email
            this.password = password
        }
        AuthAttempt.Succeeded
    } catch (e: Throwable) {
        Log.e(TAG, "signin failed", e)
        AuthAttempt.Failed(AuthFailure.from(e))
    }

    // Google

    /**
     * Credential Manager gets the ID token, then Supabase validates it.
     * [activityContext] must be an Activity — the credential sheet is UI.
     */
    suspend fun signInWithGoogle(activityContext: Context): AuthAttempt =
        when (val outcome = google.requestIdToken(activityContext)) {
            // Not [AuthAttempt.Cancelled]: see [AuthFailure.GoogleUnavailable].
            is GoogleCredentialBridge.Outcome.Cancelled -> AuthAttempt.Failed(AuthFailure.GoogleUnavailable)
            is GoogleCredentialBridge.Outcome.Failed -> {
                Log.e(TAG, "google credential failed", outcome.cause)
                AuthAttempt.Failed(
                    if (outcome.cause is NoCredentialException) AuthFailure.GoogleUnavailable
                    else AuthFailure.from(outcome.cause),
                )
            }
            is GoogleCredentialBridge.Outcome.Token -> try {
                supabase.auth.signInWith(IDToken) {
                    provider = Google
                    idToken = outcome.idToken
                    nonce = outcome.nonce
                }
                AuthAttempt.Succeeded
            } catch (e: Throwable) {
                Log.e(TAG, "google signin failed", e)
                AuthAttempt.Failed(AuthFailure.from(e))
            }
        }

    // Apple

    /**
     * Apple has no native Android sign-in, so this leaves the app: Supabase
     * opens the flow in a Custom Tab and the result comes back as a deep link
     * that `MainActivity` hands to `handleDeeplinks`.
     *
     * **This is not optional.** Existing users who registered on iPhone with
     * 「以 Apple 登入」 belong to Supabase's Apple provider; without this path
     * they cannot reach their own account on Android at all — and to them that
     * reads as the app being broken, not as a missing feature.
     */
    suspend fun signInWithApple(): AuthAttempt = try {
        supabase.auth.signInWith(Apple)
        AuthAttempt.LaunchedExternally
    } catch (e: Throwable) {
        Log.e(TAG, "apple signin failed to launch", e)
        AuthAttempt.Failed(AuthFailure.from(e))
    }

    // Sign out

    /**
     * Not cancellable: it is started from a screen, and turning the phone while
     * the server is being told would otherwise stop it half way.
     */
    suspend fun signOut() = withContext(NonCancellable) {
        // LOCAL: GLOBAL revokes every session the account has, so signing out
        // here also signed out the user's iPhone and the web, silently, until
        // their next request needed a token.
        runCatching { supabase.auth.signOut(SignOutScope.LOCAL) }
            .onFailure {
                Log.e(TAG, "supabase signOut failed; clearing locally anyway", it)
                // The client forgets the session once the server has answered,
                // whatever the answer. With no answer it throws and keeps it,
                // and the next launch would open signed in again.
                runCatching { supabase.auth.clearSession() }
                    .onFailure { e -> Log.e(TAG, "stored session could not be cleared", e) }
            }
        // Cleared even when the server call failed: a sign-out the user asked
        // for must not leave the previous account's data on the device because
        // the network was down.
        deviceAccount.forget()
        _session.value = _session.value.signedOut()
    }

    // Profile mirror

    fun applyNickname(nickname: String?) {
        _session.value = _session.value.applyNickname(nickname)
    }

    fun applyProfile(nickname: String?, avatar: String?) {
        _session.value = _session.value.applyProfile(nickname, avatar)
    }

    /**
     * Publish server truth into the session, if it is still the same account.
     *
     * The UID lives in `profiles.username`; the session carries only a copy
     * minted when the token was issued, and nothing the client does refreshes
     * that copy on demand. An account whose UID was assigned server-side reads
     * as null (OAuth signups, which never had the key) until the token rolls
     * over — which renders as a broken 我的公開主頁.
     */
    fun reconcileProfile(username: String?, nickname: String?, avatar: String?) {
        val current = _session.value.signedInUser ?: return
        val merged = current.merging(username, nickname, avatar)
        if (merged == current) return
        _session.value = _session.value.reconcile(merged, ifStillSignedInAs = current.id)
    }

    // AccessTokenProvider

    override val isSignedIn: Boolean get() = state is AuthState.SignedIn

    /**
     * Refreshes when the device believes the token is about to expire. The
     * margin is why this is not just "if expired": a token that is valid for
     * another two seconds when the request is built is expired by the time it
     * is validated.
     *
     * The device's belief is computed from its own clock when the token
     * arrives — supabase-kt stores `expiresAt` as "now + expires_in", not the
     * server's timestamp — so it is only as good as that clock. A 401 is the
     * server correcting it, and goes through [refreshedAccessToken] instead.
     */
    @OptIn(ExperimentalTime::class)
    override suspend fun validAccessToken(): String {
        val current = supabase.auth.currentSessionOrNull() ?: return recoverStoredSession()
        val expiresInMillis = current.expiresAt.toEpochMilliseconds() - System.currentTimeMillis()
        if (expiresInMillis > REFRESH_MARGIN_MILLIS) return current.accessToken

        runCatching { supabase.auth.refreshCurrentSession() }
            .onFailure { Log.e(TAG, "token refresh failed", it) }
        return supabase.auth.currentSessionOrNull()?.accessToken ?: throw ApiError.NotAuthenticated
    }

    private val replacing = Mutex()

    /**
     * Signed in on the strength of the stored session while the client, after
     * an offline refresh, holds none — and retries only every ten seconds. The
     * reload on reconnecting asks sooner than that, so the refresh is made here
     * from the stored token. Importing the result also ends the client's own
     * retry loop.
     */
    private suspend fun recoverStoredSession(): String = refreshedAccessToken(rejected = null)

    /**
     * One at a time, and at most one refresh per refused token — see
     * [TokenReplacement]. A reload or a reconnect asks from several stores at
     * once, and their 401s arrive together.
     */
    override suspend fun refreshedAccessToken(rejected: String?): String {
        if (state !is AuthState.SignedIn) throw ApiError.NotAuthenticated
        return replacing.withLock {
            val current = supabase.auth.currentSessionOrNull()
            val held = current?.accessToken
            if (held != null && TokenReplacement.decide(held, rejected) == TokenReplacement.UseCurrent) {
                return@withLock held
            }
            val refreshToken = current?.refreshToken
                ?: runCatching { supabase.auth.sessionManager.loadSessionOrNull() }.getOrNull()?.refreshToken
                ?: throw ApiError.NotAuthenticated
            val fresh = try {
                supabase.auth.refreshSession(refreshToken)
            } catch (e: CancellationException) {
                throw e
            } catch (e: RestException) {
                // The server answered and refused the refresh token itself:
                // revoked, or the account is gone. Not a network problem, and
                // not one a retry fixes.
                Log.w(TAG, "refresh refused: ${e.message}")
                throw ApiError.NotAuthenticated
            } catch (e: Throwable) {
                // Still offline. The client's own loop keeps trying and settles
                // the account. One line, not a trace: offline, every request
                // at launch lands here once.
                Log.w(TAG, "refresh failed: ${e.message}")
                throw ApiError.Transport(e)
            }
            supabase.auth.importSession(fresh)
            fresh.accessToken
        }
    }

    private companion object {
        const val TAG = "TujiAuth"

        /** A token about to expire is treated as expired. */
        const val REFRESH_MARGIN_MILLIS = 60_000L
    }
}

/**
 * `user_metadata` is a mirror of `profiles`, not the authority — see
 * [SessionUser].
 */
private fun UserInfo.toSessionUser() = SessionUser(
    id = id,
    email = email,
    username = userMetadata?.get("username")?.jsonPrimitive?.contentOrNull,
    nickname = userMetadata?.get("nickname")?.jsonPrimitive?.contentOrNull,
    avatar = userMetadata?.get("avatar")?.jsonPrimitive?.contentOrNull,
)
