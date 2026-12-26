package app.tuji.android.core.auth

import android.content.Context
import android.util.Log
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** The account whose data this phone holds. Null when it holds nobody's. */
interface DeviceOwner {
    var id: String?
}

/** On disk, because a session can also end while the app is closed. */
class StoredDeviceOwner(context: Context) : DeviceOwner {
    private val prefs = context.applicationContext.getSharedPreferences("tuji.device-account", Context.MODE_PRIVATE)

    override var id: String?
        get() = prefs.getString(KEY, null)
        set(value) {
            prefs.edit().putString(KEY, value).commit()
        }

    private companion object {
        const val KEY = "owner"
    }
}

/**
 * Which account the [AccountScopedStore]s belong to — iOS's `DeviceAccount`.
 *
 * Signing out is the obvious moment to clear them, and it was the only one. A
 * session the server ends goes to Welcome without passing there, so whoever
 * signed in next found the last account's notes and unfinished captures. The
 * phone therefore remembers the owner: that is the only way to tell the same
 * person coming back, whose data is worth keeping, from somebody else.
 */
class DeviceAccount(
    private val owner: DeviceOwner,
    /** Where the stores are cleared: the thread that writes them. */
    private val context: CoroutineContext = EmptyCoroutineContext,
    private val stores: () -> List<AccountScopedStore>,
) {
    /** 登出 and the client's own report of it arrive together, from two places. */
    private val changing = Mutex()

    /**
     * An account is about to become the signed-in one. Call before publishing
     * it, so every screen starts from this account's stores.
     *
     * No recorded owner means a first sign-in, or an install from before this
     * was recorded: nothing to compare with, so what a guest picked during
     * onboarding is left alone.
     */
    suspend fun claim(id: String) = changing.withLock {
        val last = owner.id
        if (last == id) return@withLock
        if (last != null) clear()
        owner.id = id
    }

    /** The account is gone from this phone: drop what belonged to it. */
    suspend fun forget() = changing.withLock {
        if (owner.id == null) return@withLock
        clear()
        owner.id = null
    }

    /** One store that throws must not keep the rest. */
    private suspend fun clear() = withContext(context) {
        stores().forEach { store ->
            runCatching { store.reset() }
                .onFailure { Log.e(TAG, "${store::class.simpleName} did not reset", it) }
        }
    }

    private companion object {
        const val TAG = "TujiAuth"
    }
}
