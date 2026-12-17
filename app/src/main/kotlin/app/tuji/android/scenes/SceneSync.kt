package app.tuji.android.scenes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tuji.android.ShellContext
import app.tuji.android.core.model.destination

/**
 * Keeps the 場面 up to date while someone is signed in: on coming to the front,
 * and when the 地區, the account's 永久會員 or the network changes. What it
 * starts runs in the app's scope, so leaving a page does not stop it.
 */
@Composable
fun SceneSync(shell: ShellContext) {
    if (shell.ownerId == null) return
    val library = shell.app.scenes.library
    val destination = shell.direction.destination
    val member = shell.sceneMember
    val online by shell.app.connectivity.online.collectAsStateWithLifecycle()
    val unmetered by shell.app.connectivity.unmetered.collectAsStateWithLifecycle()
    LifecycleStartEffect(destination, member, online, unmetered) {
        library.refresh(destination, member)
        onStopOrDispose {}
    }
}
