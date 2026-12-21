package app.tuji.android.core.scenes

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/**
 * One `SceneProgressBook` per account, one file each: `<directory>/<account id>.json`.
 *
 * Only this device keeps it (the first version does not sync, as on iOS).
 * Signing out drops the book in memory and leaves the file, so the next
 * account starts from its own file and switching back finds this one.
 *
 * `bundled` is the app's own 場面, the first release: what a file from before
 * `resumeAt` counted 練到一半 along. Reading such a file turns its numbers into
 * 問句 and saves it; every file written also carries the numbers, for a build
 * that still reads only those.
 */
class SceneProgressStore(
    private val directory: File,
    private val bundled: () -> SceneCatalog = { SceneCatalog.empty },
    private val log: (String) -> Unit = {},
) {
    internal var replaceFile: (Path, Path) -> Unit = { source, target ->
        Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
    private val json = Json { ignoreUnknownKeys = true; allowStructuredMapKeys = true }
    private val _book = MutableStateFlow(SceneProgressBook())
    val book: StateFlow<SceneProgressBook> = _book.asStateFlow()
    private val _ownerVersion = MutableStateFlow(0L)
    val ownerVersion: StateFlow<Long> = _ownerVersion.asStateFlow()

    private var epoch: Long = 0
    private val leases = ConcurrentHashMap.newKeySet<AttemptLease>()
    @Synchronized fun registerLease(expected: Long, lease: AttemptLease) {
        if (epoch == expected) {
            leases += lease
            lease.onInvalidated { leases.remove(lease) }
        } else lease.invalidate()
    }
    @Synchronized fun leaseForOwner(expected: String?): AttemptLease = AttemptLease().also {
        if (accountId == expected) registerLease(epoch, it) else it.invalidate()
    }
    private fun revokeLeases() {
        leases.forEach { it.invalidate() }
        leases.clear()
    }
    @Synchronized fun currentEpoch(): Long = epoch
    @Synchronized fun <T> withEpoch(expected: Long, block: () -> T): T? = if (epoch == expected) block() else null

    var accountId: String? = null
        private set

    /** Load `account`'s book. The same account again is a no-op, so an unsaved edit is never read back over. */
    @Synchronized
    fun use(account: String) {
        if (account == accountId) return
        revokeLeases()
        epoch += 1
        accountId = account
        _ownerVersion.value = epoch
        val text = file(account).takeIf { it.exists() }?.let { runCatching { it.readText() }.getOrNull() }
        val decoded = text?.let(::decode)
        val book = decoded?.adoptLegacyCursors(bundled()) ?: SceneProgressBook()
        _book.value = book
        // Only a file this build would not write as it is, such as one from
        // before `resumeAt`. One that does not decode is left for the next save.
        if (decoded != null && encode(book) != text) write(book, account)
    }

    @Synchronized
    fun update(change: (SceneProgressBook) -> SceneProgressBook) {
        val account = accountId ?: run {
            log("scene progress changed with no account")
            return
        }
        val next = change(_book.value)
        _book.value = next
        write(next, account)
    }

    /** Sign-out. The book in memory is the signed-out account's; its file stays. */
    @Synchronized
    fun reset() {
        revokeLeases()
        epoch += 1
        accountId = null
        _ownerVersion.value = epoch
        _book.value = SceneProgressBook()
    }

    private fun file(account: String) = File(directory, account.lowercase() + ".json")

    private fun decode(text: String): SceneProgressBook? =
        runCatching { json.decodeFromString(SceneProgressBook.serializer(), text) }
            .onFailure { log("scene progress unreadable: ${it.message}") }
            .getOrNull()

    private fun encode(book: SceneProgressBook): String =
        json.encodeToString(SceneProgressBook.serializer(), book.withLegacyCursorMirrors(bundled()))

    private fun write(book: SceneProgressBook, account: String) {
        var temp: Path? = null
        try {
            Files.createDirectories(directory.toPath())
            val target = file(account).toPath()
            temp = Files.createTempFile(directory.toPath(), "scene-progress-", ".tmp")
            temp.toFile().outputStream().use { stream ->
                stream.write(encode(book).toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            replaceFile(temp, target)
            temp = null
        } catch (error: Exception) {
            log("scene progress not saved: ${error.message}")
        } finally {
            temp?.let { runCatching { Files.deleteIfExists(it) } }
        }
    }
}
