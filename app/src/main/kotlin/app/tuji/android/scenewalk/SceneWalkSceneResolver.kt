package app.tuji.android.scenewalk

import app.tuji.android.core.model.Destination
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.SceneCatalog
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.SceneShelf
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Resolves only from the app's catalogue. A missing/download-failed scene can be retried. */
object SceneWalkSceneResolver {
    fun accepts(scene: PracticeScene, id: SceneId): Boolean =
        scene.id == id && scene.schemaVersion in SceneShelf.SUPPORTED_SCHEMAS &&
            scene.destination == Destination.JAPAN && scene.media.isReady && SceneWalkOffer.partner(scene) != null

    suspend fun resolve(id: SceneId, catalog: StateFlow<SceneCatalog>, request: (SceneId) -> Unit,
        allowed: (PracticeScene) -> Boolean, timeoutMillis: Long = 15_000): PracticeScene? {
        fun candidate(): PracticeScene? = catalog.value.scene(id)
        fun reject(scene: PracticeScene): Boolean = scene.id != id || scene.schemaVersion !in SceneShelf.SUPPORTED_SCHEMAS ||
            scene.destination != Destination.JAPAN || SceneWalkOffer.partner(scene) == null || !allowed(scene)
        candidate()?.let { if (reject(it)) return null; if (it.media.isReady) return it }
        request(id)
        val updated = withTimeoutOrNull(timeoutMillis) {
            catalog.first { shelf -> shelf.scene(id)?.let { reject(it) || it.media.isReady } == true }
        }?.scene(id) ?: return null
        return updated.takeIf { !reject(it) && accepts(it, id) }
    }
}
