package app.tuji.android.core.scenes

import app.tuji.android.core.model.Destination
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The 場面 on show, and getting the ones the server has published since.
//
// The text of every 場面 is fetched wherever there is a network: it is a few
// KB, and the list should not promise less than there is. Clips and photos come
// by themselves on Wi-Fi, and on mobile data when someone opens the 場面
// (docs/adr/0006 in the parent repo). What is shown only ever changes through
// `SceneShelf`, so half a download is never half a 場面. tuji-ios `SceneLibrary`.

/** Whether the saved catalogue has been checked before opening a scene. */
enum class SceneCacheState { Loading, Ready, Failed }

/** Why a 場面 cannot be practised yet. None of these when it can. */
sealed interface SceneDownload {
    /** Not asked for yet: waiting for Wi-Fi, or for someone to open it. */
    data object Waiting : SceneDownload

    /** From 0 to 1. */
    data class Downloading(val fraction: Float) : SceneDownload

    data object Failed : SceneDownload

    data object Offline : SceneDownload
}

/**
 * One per process. `scope` outlives every screen, so turning the phone or
 * leaving a page does not stop a download, and its dispatcher runs one
 * coroutine at a time (the main thread): every field here is read and
 * written there. Disk and network work goes to `io`.
 *
 * The bundled catalogue is available immediately. The saved folder is verified
 * and pruned on `io` before refresh or open proceeds, so disk scanning never
 * blocks the caller constructing this library.
 */
class SceneLibrary(
    private val bundle: SceneBundle,
    private val store: SceneStore,
    private val remote: SceneRemote,
    private val network: SceneNetwork,
    scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val checksEveryTime: Boolean = false,
    private val now: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {},
) {
    /** A failed download is held by its caller, never by the app's scope. */
    private val scope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))

    private var index: RemoteSceneIndex? = null
    private var packages: List<StoredScenePackage> = emptyList()
    private var files: Set<String> = emptySet()

    /** The 場面檔 each downloaded 場面 on show comes from. */
    private var onShow: Map<SceneId, String> = emptyMap()

    private val shownCatalog = MutableStateFlow(bundle.catalog)

    /** The 場面 to show: what the app brought, with what has been downloaded. */
    val catalog: StateFlow<SceneCatalog> = shownCatalog.asStateFlow()

    private val cacheStatus = MutableStateFlow(SceneCacheState.Loading)
    val cacheState: StateFlow<SceneCacheState> = cacheStatus.asStateFlow()

    private val states = MutableStateFlow<Map<SceneId, SceneDownload>>(emptyMap())

    /** What is being fetched, or went wrong. Not listed: waiting, or here. */
    val downloads: StateFlow<Map<SceneId, SceneDownload>> = states.asStateFlow()

    private var checkedAt: Long? = null
    private var next: Request? = null
    private var running = false
    private val fetches = mutableMapOf<SceneId, Fetch>()

    /** One per file, so two 場面 that share a clip fetch it once. */
    private val inFlight = mutableMapOf<String, Deferred<Unit>>()

    /** Which recomputation of the shelf is the latest, so an older one finishing late is dropped. */
    private var shelfGeneration = 0

    private data class Loaded(
        val index: RemoteSceneIndex?,
        val packages: List<StoredScenePackage>,
        val files: Set<String>,
        val contents: SceneShelf.Contents,
    )

    private var loaded = startCacheLoad()

    private fun startCacheLoad(start: CoroutineStart = CoroutineStart.DEFAULT): Deferred<Unit> = scope.async(start = start) {
        try {
            val found = withContext(io) {
                val index = store.index()
                val stored = store.packages()
                val verifiedFiles = store.files()
                val contents = SceneShelf.contents(bundle, index, stored, verifiedFiles, store::path)
                val kept = stored.filter { it.file in contents.keep }
                store.prune(kept)
                val files = verifiedFiles.intersect(kept.flatMap { pkg -> pkg.content.media.map { it.file } }.toSet())
                Loaded(index, kept, files, contents)
            }
            index = found.index
            packages = found.packages
            files = found.files
            onShow = found.contents.onShow
            shownCatalog.value = found.contents.catalog
            cacheStatus.value = SceneCacheState.Ready
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            log("scene cache could not be loaded: $error")
            cacheStatus.value = SceneCacheState.Failed
        }
    }

    /** Try again after a failed read; simultaneous retries share one load. */
    fun retryCacheLoad() {
        scope.launch {
            if (cacheStatus.value != SceneCacheState.Failed) return@launch
            loaded = startCacheLoad(start = CoroutineStart.LAZY)
            cacheStatus.value = SceneCacheState.Loading
            loaded.start()
        }
    }

    // MARK: - For the screens

    /**
     * The draft catalogue's code, for whoever approves it before it is
     * published: every version, group and order (docs/adr/0006 in the parent
     * repo). Until every draft of `destination` is on show, what is on screen
     * is not yet what the code says.
     */
    fun catalogLabel(destination: Destination): String? {
        val index = index ?: return null
        val code = index.code
        if (index.channel != "draft" || code == null) return null
        val drafts = index.scenes.filter { it.draft }
        val waiting = drafts.any { it.destination == destination.wire && onShow[it.id] != it.packageFile }
        val label = "草稿目錄 r${index.catalogRevision} · ${if (waiting) "下載中" else code}"
        // The code publishes every place's drafts, not only those on show here.
        val elsewhere = drafts.map { it.destination }.filter { it != destination.wire }.toSortedSet()
        if (elsewhere.isEmpty()) return label
        return label + " · " + elsewhere.joinToString("、") { PLACE_NAMES[it] ?: it } + "也有草稿"
    }

    // MARK: - Fetching

    /**
     * Look for new 場面, and on Wi-Fi fetch those this account can practise.
     * Called while it is at work, it carries on with the latest place and account.
     */
    fun refresh(destination: Destination, isMember: Boolean) {
        scope.launch {
            next = Request(destination, isMember)
            loaded.await()
            if (cacheStatus.value != SceneCacheState.Ready) return@launch
            if (running) return@launch
            running = true
            try {
                while (true) {
                    val request = next ?: break
                    next = null
                    update(request)
                }
            } finally {
                running = false
            }
        }
    }

    /** Fetch one 場面 because someone opened it (or asked again), on any network. */
    fun open(id: SceneId, isMember: Boolean) {
        scope.launch {
            loaded.await()
            if (cacheStatus.value == SceneCacheState.Ready) fetchOpened(id, isMember)
        }
    }

    private suspend fun fetchOpened(id: SceneId, isMember: Boolean) {
        if (!network.online) {
            setState(id, SceneDownload.Offline)
            return
        }
        if (index == null) checkIndex()
        val index = index ?: return
        val entry = index.entry(id) ?: return
        val destination = destinationOf(entry.destination) ?: return
        val text = packagesToFetch(index, destination).filter { it.id == id }
        if (!fetchPackages(text, index.filesBase)) {
            setState(id, if (network.online) SceneDownload.Failed else SceneDownload.Offline)
            return
        }
        if (published(id)?.canPractise(isMember) != true) return
        fetchMedia(id, asked = true)
    }

    private data class Request(val destination: Destination, val isMember: Boolean)

    private suspend fun update(request: Request) {
        if (network.online) {
            states.update { all -> all.filterValues { it != SceneDownload.Offline } }
            if (isDue) checkIndex()
        }
        val index = index
        if (!network.online || index == null) return
        fetchPackages(packagesToFetch(index, request.destination), index.filesBase)
        for (scene in catalog.value.scenesIn(request.destination).scenes) {
            if (!network.allowsAutoDownload || next != null) return
            // Asked of the version to be fetched: one made free is no longer
            // behind the lock of the version still on show.
            if (published(scene.id)?.canPractise(request.isMember) != true) continue
            fetchMedia(scene.id, asked = false)
        }
    }

    private val isDue: Boolean
        get() {
            val checkedAt = checkedAt
            if (checksEveryTime || checkedAt == null) return true
            // A clock set back must not put the next check off for days.
            return now() - checkedAt !in 0 until CHECK_INTERVAL_MS
        }

    private suspend fun checkIndex() {
        try {
            val index = remote.index()
            checkedAt = now()
            if (!SceneShelf.accepts(index, this.index)) {
                log("scene catalogue ${index.channel} r${index.catalogRevision} is not newer than the one here")
                return
            }
            this.index = index
            showWhatIsHere()
            withContext(io) { store.save(index) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            log("scene catalogue not refreshed: $error")
        }
    }

    // MARK: - Texts

    private fun packagesToFetch(index: RemoteSceneIndex, destination: Destination) =
        SceneShelf.packagesToFetch(bundle, index, packages, destination)

    /** The published version of `id`, once its text is here. */
    private fun published(id: SceneId): PracticeScene? {
        val file = index?.entry(id)?.packageFile ?: return null
        return packages.firstOrNull { it.file == file }?.content?.scene
    }

    /** False when one of them could not be had. */
    private suspend fun fetchPackages(entries: List<RemoteSceneIndex.Entry>, base: String): Boolean {
        if (entries.isEmpty()) return true
        val queue = ArrayDeque(entries)
        var complete = true
        inParallel {
            while (true) {
                val entry = queue.removeFirstOrNull() ?: break
                try {
                    val stored = withContext(io) {
                        // A few KB, fetched wherever there is a network.
                        val bytes = remote.file(entry.packageFile, base, anyNetwork = true)
                        // Read before it is kept: one this app cannot read is no use on disk.
                        val content = SceneCatalog.json.decodeFromString(ScenePackage.serializer(), bytes.decodeToString())
                        store.savePackage(bytes, entry.packageFile)
                        StoredScenePackage(entry.packageFile, content)
                    }
                    if (packages.none { it.file == stored.file }) packages = packages + stored
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    complete = false
                    log("scene ${entry.id.raw} not read: $error")
                }
            }
        }
        showWhatIsHere()
        return complete
    }

    // MARK: - Clips and photos

    /** One 場面 on its way. */
    private class Fetch(
        /** Someone is waiting for it, so leaving Wi-Fi does not stop it. */
        var asked: Boolean,
        val total: Long,
    ) {
        var failed = false

        /** Not asked for, and cut off by leaving Wi-Fi: it waits for the next. */
        var stopped = false

        /** Files already taken on, by name in storage. */
        val taken = mutableSetOf<String>()
        var done = 0L
        var job: Job? = null

        val progress: Float get() = if (total > 0) minOf(1f, done.toFloat() / total) else 0f
    }

    private suspend fun fetchMedia(id: SceneId, asked: Boolean) {
        while (true) {
            val running = fetches[id] ?: break
            running.asked = running.asked || asked
            // Someone is waiting now: leaving Wi-Fi no longer stops it.
            if (asked) running.stopped = false
            running.job?.join()
            // Ended before it heard: what is left is fetched below, on any network.
            if (!asked || running.failed) return
        }
        val missing = missing(id)
        if (missing.isEmpty()) return
        val fetch = Fetch(asked, missing.distinctBy { it.file }.sumOf { it.bytes })
        fetches[id] = fetch
        setState(id, SceneDownload.Downloading(0f))
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                // Again when the last few arrived after it was asked for.
                while (!fetch.failed && !fetch.stopped && mayGoOn(fetch) && missing(id).isNotEmpty()) {
                    fetch.taken.clear()
                    inParallel {
                        while (true) {
                            val file = take(id, fetch) ?: break
                            get(file, id, fetch)
                        }
                    }
                }
            } finally {
                fetches.remove(id)
                setState(id, if (!fetch.failed) null else if (network.online) SceneDownload.Failed else SceneDownload.Offline)
                withContext(NonCancellable) { showWhatIsHere() }
            }
        }
        fetch.job = job
        job.start()
        job.join()
    }

    /** Also stops for a newer `refresh`, which may be for another place. */
    private fun mayGoOn(fetch: Fetch): Boolean = fetch.asked || (network.allowsAutoDownload && next == null)

    /** The next file of `id` nobody is on yet, if it may still be fetched. */
    private fun take(id: SceneId, fetch: Fetch): SceneMediaFile? {
        if (fetch.failed || fetch.stopped || !mayGoOn(fetch)) return null
        val file = missing(id).firstOrNull { it.file !in fetch.taken } ?: return null
        fetch.taken += file.file
        return file
    }

    private suspend fun get(file: SceneMediaFile, id: SceneId, fetch: Fetch) {
        try {
            fetchFile(file.file, anyNetwork = fetch.asked)
            fetch.done += file.bytes
            setState(id, SceneDownload.Downloading(fetch.progress))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (refused: SceneNetworkRefused) {
            // Opened while it was on its way over Wi-Fi: the next round asks again, on any network.
            if (!fetch.asked) fetch.stopped = true
            log("scene file ${file.name} waits for Wi-Fi: $refused")
        } catch (error: Exception) {
            if (!fetch.asked && !network.allowsAutoDownload) fetch.stopped = true else fetch.failed = true
            log("scene file ${file.name} not fetched: $error")
        }
    }

    private suspend fun fetchFile(file: String, anyNetwork: Boolean) {
        inFlight[file]?.let { return it.await() }
        if (file in files) return
        val base = index?.filesBase ?: return
        val task = scope.async(start = CoroutineStart.LAZY) {
            try {
                withContext(io) { store.saveFile(remote.file(file, base, anyNetwork), file) }
                files = files + file
            } finally {
                inFlight.remove(file)
            }
        }
        inFlight[file] = task
        task.await()
    }

    private fun missing(id: SceneId): List<SceneMediaFile> {
        val index = index ?: return emptyList()
        return SceneShelf.mediaToFetch(id, bundle, index, packages, files)
    }

    private fun setState(id: SceneId, state: SceneDownload?) {
        states.update { all -> if (state == null) all - id else all + (id to state) }
    }

    /** Worked out away from the main thread: it may hash the app's own clips. */
    private suspend fun showWhatIsHere() {
        val generation = ++shelfGeneration
        val index = index
        val packages = packages
        val files = files
        val contents = withContext(io) { SceneShelf.contents(bundle, index, packages, files, store::path) }
        if (generation != shelfGeneration) return
        shownCatalog.value = contents.catalog
        onShow = contents.onShow
    }

    private companion object {
        const val CHECK_INTERVAL_MS = 15 * 60 * 1000L

        /** How many files are asked for at a time, by one 場面 or one round of texts. */
        const val AT_ONCE = 4

        /** For the draft catalogue's code, which publishes every place's drafts. */
        val PLACE_NAMES = mapOf(Destination.JAPAN.wire to "日本", Destination.AUSTRALIA.wire to "澳洲")

        /** `worker` run `AT_ONCE` times side by side; each takes work until there is none. */
        suspend fun inParallel(worker: suspend () -> Unit) = coroutineScope {
            repeat(AT_ONCE) { launch { worker() } }
        }
    }
}

/** Null when every clip and photo of the version of `scene` on show is here. */
fun SceneLibrary.download(scene: PracticeScene, downloads: Map<SceneId, SceneDownload>): SceneDownload? {
    val current = catalog.value.scene(scene.id) ?: return null
    if (current.media.isReady) return null
    return downloads[scene.id] ?: SceneDownload.Waiting
}
