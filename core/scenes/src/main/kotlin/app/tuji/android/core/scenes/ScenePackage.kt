package app.tuji.android.core.scenes

import app.tuji.android.core.model.Destination
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// What the server publishes: a catalogue of 場面, and one 場面檔 per 場面 that
// holds its content and names its clips and photos (docs/adr/0006 in the parent repo).

/** A file a published 場面 needs, as its package lists it. */
@Serializable
data class SceneMediaFile(
    /** What the 場面 calls it: a clip's file name, or a photo's asset name. */
    val name: String,
    /** Its name in storage and on disk: the sha256 of its bytes. */
    val file: String,
    val bytes: Long,
    /** Where things are in it, for a photo the app does not have. */
    val backdrop: StageBackdrop? = null,
    /** What TalkBack reads, for a prop the app does not have. */
    val label: LocalizedText? = null,
) {
    init {
        SceneFileName.require(file)
    }
}

/** One published revision of a 場面, with the files it needs. */
@Serializable
data class ScenePackage(val packageVersion: Int, val scene: PracticeScene, val media: List<SceneMediaFile>) {
    init {
        require(packageVersion == 1) { "this app reads package version 1, not $packageVersion" }
    }
}

/** `GET /api/scenes`: which revision of which 場面 to show, and where files are. */
@Serializable
data class RemoteSceneIndex(
    /** `published`, or `draft` for the catalogue the debug app reads. Each counts on its own. */
    val channel: String,
    /** One more on every change to this catalogue: an older one served late is not taken. */
    val catalogRevision: Int,
    /** The draft catalogue's code, which publishing it takes (tuji-web docs/SCENES_RELEASE.md). */
    val code: String? = null,
    /** A file is at `<filesBase>/<its name>`. */
    val filesBase: String,
    val groups: List<Group>,
    val scenes: List<Entry>,
) {
    @Serializable
    data class Group(val id: String, val title: LocalizedText, val scenes: List<SceneId>)

    @Serializable
    data class Entry(
        val id: SceneId,
        val revision: Int,
        val schemaVersion: Int,
        /** Not a `Destination`: one this app does not know leaves out that 場面, not the whole catalogue. */
        val destination: String,
        /** The 場面檔's name. */
        @SerialName("package") val packageFile: String,
        /** Only in the catalogue the debug app reads. */
        val draft: Boolean = false,
    ) {
        init {
            SceneFileName.require(packageFile)
        }
    }

    fun entry(id: SceneId): Entry? = scenes.firstOrNull { it.id == id }
}

/** A 場面檔 on this phone. */
data class StoredScenePackage(val file: String, val content: ScenePackage)

/**
 * A downloaded file is named by the sha256 of its bytes. A name from the
 * server becomes a path, so nothing else is let through.
 */
object SceneFileName {
    private val pattern = Regex("[0-9a-f]{64}\\.(mp3|jpg|png|json)")

    fun isValid(name: String): Boolean = pattern.matches(name)

    fun require(name: String) = require(isValid(name)) { "not a file name: $name" }
}

/** How the server names a 地區. */
val Destination.wire: String
    get() = when (this) {
        Destination.JAPAN -> "japan"
        Destination.AUSTRALIA -> "australia"
    }

fun destinationOf(wire: String): Destination? = Destination.entries.firstOrNull { it.wire == wire }
