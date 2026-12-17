package app.tuji.android.core.scenes

/**
 * Where one 場面's clips and photos are. A bundled 場面 has them in the app; a
 * downloaded one brings files for whatever the app does not have.
 *
 * The screens ask the 場面 for its media and never look a file up themselves,
 * so a pass that began on one revision keeps that revision's sounds and photos.
 */
data class SceneMedia(
    /** Media name → downloaded file's path. One not listed is the app's own. */
    val files: Map<String, String> = emptyMap(),
    val backdrops: Map<String, StageBackdrop> = emptyMap(),
    val labels: Map<String, LocalizedText> = emptyMap(),
    /** What still has to be downloaded before the 場面 can be practised. */
    val missing: List<SceneMediaFile> = emptyList(),
) {
    val isReady: Boolean get() = missing.isEmpty()

    fun backdrop(name: String): StageBackdrop = backdrops[name] ?: StageBackdrop.named(name)

    companion object {
        /** Everything is in the app. */
        val Bundled = SceneMedia()
    }
}
