package app.tuji.android.core.scenes

import app.tuji.android.core.model.Destination

// Which revision of each 場面 to show, and what is left to download.
//
// A pure function of the 場面 in the app, the catalogue last read, the 場面檔
// on this phone and the files on this phone. A 場面 changes over as a whole: a
// revision shows only once every clip and photo it names is here, and until
// then the one before it stays. Only a 場面 with nothing before it shows early,
// with its text and a list of what is missing. tuji-ios `SceneShelf`, rule for rule.

/** The 場面 the app was built with, and the files they brought. */
class SceneBundle(
    val catalog: SceneCatalog,
    /**
     * Whether the app has a clip of this name with these contents. A line
     * recorded again keeps its name, so the name alone does not tell.
     */
    val hasAudio: (name: String, sha256: String) -> Boolean,
) {
    /** The photos and props they use. The server refuses other contents under one of these names, so here the name does tell. */
    val images: Set<String> = catalog.scenes.flatMapTo(mutableSetOf()) { it.imageNames }

    /** Whether the app already brought this file. */
    fun has(media: SceneMediaFile): Boolean =
        if (media.name.endsWith(".mp3")) hasAudio(media.name, media.file.substringBefore('.')) else media.name in images
}

object SceneShelf {
    /** The 場面 formats this app plays. */
    val SUPPORTED_SCHEMAS = 3..4

    // English-learning scenes need their own delivery and UI support.
    fun supports(schema: Int, destination: String): Boolean =
        schema in SUPPORTED_SCHEMAS && (schema != 4 || destination == Destination.JAPAN.wire)

    /**
     * Whether `new` replaces the catalogue here: only one with a higher
     * number. The same number is the same catalogue; a lower one is an old
     * copy served late, and must not take down what came since. A
     * catalogue of the other channel (the debug app signed in or out) is
     * always taken.
     */
    fun accepts(new: RemoteSceneIndex, old: RemoteSceneIndex?): Boolean =
        old == null || old.channel != new.channel || new.catalogRevision > old.catalogRevision

    data class Contents(
        val catalog: SceneCatalog,
        /** The 場面檔 each downloaded 場面 on show comes from. */
        val onShow: Map<SceneId, String>,
        /** The 場面檔 not to delete: those on show and those on their way. */
        val keep: Set<String>,
    )

    fun contents(
        bundle: SceneBundle,
        index: RemoteSceneIndex?,
        packages: List<StoredScenePackage>,
        files: Set<String>,
        path: (String) -> String,
    ): Contents {
        val bundled = bundle.catalog.scenes.map { it.id }.toSet()
        val listed = index?.scenes?.map { it.id }?.toSet()
        // Taken down: no longer in the catalogue, and nothing in the app to go back to.
        val stored = packages.groupBy { it.content.scene.id }
            .filterKeys { listed == null || it in listed || it in bundled }

        val here = { media: SceneMediaFile -> media.file in files || bundle.has(media) }
        val shown = (bundled + stored.keys).mapNotNull { id ->
            choose(bundle.catalog.scene(id), stored[id].orEmpty(), index?.entry(id), here)?.let { id to it }
        }.toMap()
        val scenes = shown.mapValues { (_, choice) -> choice.scene(files, path) }
        val onShow = shown.mapNotNull { (id, choice) -> choice.file?.let { id to it } }.toMap()
        val pointedAt = index?.scenes?.map { it.packageFile }?.toSet().orEmpty()
        return Contents(
            catalog = SceneCatalog(groups(scenes, index, bundle.catalog)),
            onShow = onShow,
            keep = onShow.values.toSet() + packages.map { it.file }.filter { it in pointedAt },
        )
    }

    /**
     * The 場面檔 to read next: the catalogue's, when not here yet, in a format
     * this app plays, for the 地區 being learnt, and newer than the app's own.
     * The catalogue taken says which revision shows, even an older one than is here.
     */
    fun packagesToFetch(
        bundle: SceneBundle,
        index: RemoteSceneIndex,
        packages: List<StoredScenePackage>,
        destination: Destination,
    ): List<RemoteSceneIndex.Entry> {
        val stored = packages.map { it.file }.toSet()
        return index.scenes.filter { entry ->
            entry.destination == destination.wire &&
                supports(entry.schemaVersion, entry.destination) &&
                entry.packageFile !in stored &&
                (bundle.catalog.scene(entry.id)?.revision ?: 0) < entry.revision
        }
    }

    /**
     * The files the catalogue's revision of `id` still needs: none when it is
     * complete, not stored, not playable here, or not newer than the app's own.
     */
    fun mediaToFetch(
        id: SceneId,
        bundle: SceneBundle,
        index: RemoteSceneIndex,
        packages: List<StoredScenePackage>,
        files: Set<String>,
    ): List<SceneMediaFile> {
        val wanted = index.entry(id) ?: return emptyList()
        val bundled = bundle.catalog.scene(id)
        val candidates = candidates(bundled, packages.filter { it.content.scene.id == id }, wanted) { it.file in files || bundle.has(it) }
        val target = candidates.firstOrNull { it.isCurrent } ?: return emptyList()
        if (target.revision <= (bundled?.revision ?: 0)) return emptyList()
        if (target.revision < (Choice.best(candidates, readyOnly = true)?.revision ?: 0)) return emptyList()
        return target.missing
    }

    // MARK: - One 場面

    /** One revision that could be shown. */
    private class Choice(
        val revision: Int,
        /** The one the catalogue points at, which settles a tie: a draft pushed again keeps its number. */
        val isCurrent: Boolean,
        val bundled: PracticeScene?,
        val stored: StoredScenePackage?,
        val missing: List<SceneMediaFile>,
    ) {
        val file: String? get() = stored?.file

        fun scene(files: Set<String>, path: (String) -> String): PracticeScene {
            val stored = stored ?: return bundled!!
            val media = stored.content.media
            return stored.content.scene.copy(
                media = SceneMedia(
                    files = media.filter { it.file in files }.associate { it.name to path(it.file) },
                    backdrops = media.mapNotNull { file -> file.backdrop?.let { file.name to it } }.toMap(),
                    labels = media.mapNotNull { file -> file.label?.let { file.name to it } }.toMap(),
                    missing = missing,
                ),
            )
        }

        companion object {
            fun best(choices: List<Choice>, readyOnly: Boolean): Choice? = choices
                .filter { !readyOnly || it.missing.isEmpty() }
                .maxWithOrNull(compareBy<Choice> { it.revision }.thenBy { it.isCurrent })
        }
    }

    private fun choose(bundled: PracticeScene?, stored: List<StoredScenePackage>, current: RemoteSceneIndex.Entry?, here: (SceneMediaFile) -> Boolean): Choice? {
        val candidates = candidates(bundled, stored, current, here)
        // Not all here: only the catalogue's own revision, the one that will be fetched.
        return Choice.best(candidates, readyOnly = true) ?: candidates.firstOrNull { it.isCurrent }
    }

    /**
     * What could show. Nothing newer than the catalogue's own revision: a
     * catalogue is taken only when it is newer than the one before (`accepts`),
     * so one that lists an older revision means it (a draft discarded, the
     * debug app signed out).
     */
    private fun candidates(bundled: PracticeScene?, stored: List<StoredScenePackage>, current: RemoteSceneIndex.Entry?, here: (SceneMediaFile) -> Boolean): List<Choice> {
        val downloaded = stored
            .filter { supports(it.content.scene.schemaVersion, it.content.scene.destination.wire) }
            .filter { current == null || it.content.scene.revision <= current.revision }
            .map { Choice(it.content.scene.revision, it.file == current?.packageFile, null, it, it.content.media.filterNot(here)) }
        val own = bundled?.let { Choice(it.revision, false, it, null, emptyList()) }
        return listOfNotNull(own) + downloaded
    }

    // MARK: - The list

    /**
     * The catalogue's groups in its order. A bundled 場面 it does not list
     * joins the group of its own group's id, or keeps that group at the end.
     */
    private fun groups(shown: Map<SceneId, PracticeScene>, index: RemoteSceneIndex?, bundle: SceneCatalog): List<SceneGroup> {
        val groups = index?.groups.orEmpty().map { group ->
            SceneGroup(group.id, group.title, group.scenes.mapNotNull { shown[it] })
        }.toMutableList()
        val placed = groups.flatMap { it.scenes }.map { it.id }.toMutableSet()
        for (group in bundle.groups) {
            val left = group.scenes.filter { it.id !in placed }.mapNotNull { shown[it.id] }
            if (left.isEmpty()) continue
            val same = groups.indexOfFirst { it.id == group.id }
            if (same >= 0) groups[same] = groups[same].copy(scenes = groups[same].scenes + left) else groups += SceneGroup(group.id, group.title, left)
            placed += left.map { it.id }
        }
        if (index == null && groups.isNotEmpty()) {
            // Downloaded before, and the catalogue that said where is gone.
            val rest = shown.values.filter { it.id !in placed }.sortedBy { it.id.raw }
            groups[groups.lastIndex] = groups.last().copy(scenes = groups.last().scenes + rest)
        }
        return groups
    }
}

/** Every photo and prop its staging names. */
val PracticeScene.imageNames: Set<String>
    get() = stage?.steps.orEmpty().values.flatMapTo(mutableSetOf()) { step ->
        listOf(step.background) + step.props.orEmpty() + step.replies.orEmpty().flatMap { it.show.orEmpty() }
    }
