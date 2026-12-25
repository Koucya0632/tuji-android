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
 * 設定 → 清除學習進度, behind the screen's confirmation — iOS's
 * `SettingsVM.clearProgress`.
 *
 * Refreshes and leaves the page only after the server accepts, for the reason
 * [AccountDeletion] signs out only then: a failed clear that had already left
 * looks exactly like one that worked, and the progress is still there.
 */
class ProgressClearing(
    private val erasure: AccountErasure,
    private val onSuccess: () -> Unit,
    private val scope: CoroutineScope? = null,
) : ViewModel() {

    data class State(val clearing: Boolean = false, val failed: Boolean = false)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Not the screen's scope: turning the phone must not cut off the answer. */
    private val work: CoroutineScope get() = scope ?: viewModelScope

    fun clear() {
        if (_state.value.clearing) return
        _state.value = State(clearing = true)
        work.launch {
            try {
                erasure.clearProgress()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w(TAG, "clearing progress failed", failure)
                _state.value = State(failed = true)
                return@launch
            }
            _state.value = State()
            onSuccess()
        }
    }

    fun dismissFailure() {
        _state.value = _state.value.copy(failed = false)
    }

    private companion object {
        const val TAG = "TujiProgressClearing"
    }
}
