package app.tuji.android.core.auth

/**
 * What has to be forgotten when the account changes.
 *
 * On iOS, sign-out reset several app-lifetime singletons by name, in a method
 * whose own comment explained why each one mattered — and nothing anywhere said
 * that a new account-scoped store would have to come there and enrol. The
 * obligation existed only as prose inside the method that discharges it, which
 * is the worst possible place for it: you have to already be editing sign-out
 * to learn that sign-out is what you must edit.
 *
 * Conform, add yourself to the roster the app hands to [AuthService], and
 * [DeviceAccount] takes care of when: 登出, a session the server ends, and a
 * different account signing in.
 *
 * What belongs on it is application-lifetime — it outlives the screens that
 * read it — and holds one account's data, which is the combination that makes a
 * stale one visible: the previous account's streak, their badges, their deck.
 *
 * The study outbox is deliberately **not** here: it tags each
 * parked answer with the account that made it (`ActiveAccount`), so it survives
 * sign-out on purpose — dropping it would throw away ratings the user cannot
 * re-enter.
 */
fun interface AccountScopedStore {
    /** Drop everything belonging to the account that left. */
    fun reset()
}
