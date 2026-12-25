package app.tuji.android.account

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tuji.android.core.network.AccountErasure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 設定 → 帳號 → 刪除帳號, behind the screen's two confirmations — iOS's
 * `SettingsVM.deleteAccount`.
 *
 * Signs out only after the server accepts: a failed delete that had already
 * signed the user out looks exactly like one that worked, and the account is
 * still there.
 */
class AccountDeletion(
    private val erasure: AccountErasure,
    private val signOut: suspend () -> Unit,
    private val scope: CoroutineScope? = null,
) : ViewModel() {

    data class State(val deleting: Boolean = false, val failed: Boolean = false)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Not the screen's scope: turning the phone must not cut off the answer. */
    private val work: CoroutineScope get() = scope ?: viewModelScope

    fun delete() {
        if (_state.value.deleting) return
        _state.value = State(deleting = true)
        work.launch {
            try {
                erasure.deleteAccount()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w(TAG, "account deletion failed", failure)
                _state.value = State(failed = true)
                return@launch
            }
            // Signing out is what takes the user off the screen; the account
            // it belonged to is gone.
            signOut()
            _state.value = State()
        }
    }

    fun dismissFailure() {
        _state.value = _state.value.copy(failed = false)
    }

    private companion object {
        const val TAG = "TujiAccountDeletion"
    }
}
