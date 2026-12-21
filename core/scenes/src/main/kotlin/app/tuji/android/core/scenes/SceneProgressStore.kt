package app.tuji.android.core.scenes

import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.NoSuchFileException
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
    enum class SaveStatus { Saved, Unsaved, Conflict }
    private val _saveStatus = MutableStateFlow(SaveStatus.Saved)
    val saveStatus: StateFlow<SaveStatus> = _saveStatus.asStateFlow()
    private var persistedBytes: ByteArray? = null
    private val _readable = MutableStateFlow(true)
    val readable: StateFlow<Boolean> = _readable.asStateFlow()
    private val _ownerVersion = MutableStateFlow(0L)
    val ownerVersion: StateFlow<Long> = _ownerVersion.asStateFlow()

    private var epoch: Long = 0
    private var mutationVersion: Long = 0
    private val leases = ConcurrentHashMap.newKeySet<AttemptLease>()
    @Synchronized fun registerLease(expected: Long, lease: AttemptLease) {
        if (epoch == expected && _readable.value) {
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
    @Synchronized fun <T> withEpoch(expected: Long, block: () -> T): T? = if (epoch == expected && _readable.value) block() else null

    var accountId: String? = null
        private set

    /** Load `account`'s book. The same account again is a no-op, so an unsaved edit is never read back over. */
    @Synchronized
    fun use(account: String) {
        if (account == accountId) return
        val previousEpoch = epoch
        _readable.value = false
        if (epoch != previousEpoch) return
        revokeLeases()
        if (epoch != previousEpoch) return
        epoch += 1
        accountId = account
        val loadEpoch = epoch
        _ownerVersion.value = loadEpoch
        if (epoch == loadEpoch && accountId == account) load(account)
    }

    /** Only a failed read may be retried; never reload over unsaved edits. */
    @Synchronized
    fun retryRead(expectedAccount: String, expectedEpoch: Long): Boolean {
        if (accountId != expectedAccount || epoch != expectedEpoch || _readable.value) return false
        load(expectedAccount)
        return accountId == expectedAccount && epoch == expectedEpoch && _readable.value
    }

    private fun load(account: String) {
        val loadEpoch = epoch
        fun stillOwner() = accountId == account && epoch == loadEpoch
        val raw = try {
            Files.readAllBytes(file(account).toPath())
        } catch (_: NoSuchFileException) {
            null
        } catch (error: Exception) {
            log("scene progress unreadable: ${error.message}")
            if (!stillOwner()) return
            _book.value = SceneProgressBook()
            if (stillOwner()) _readable.value = false
            return
        }
        val text = try {
            raw?.let { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(it)).toString() }
        } catch (error: Exception) {
            log("scene progress unreadable: ${error.message}")
            if (stillOwner()) _book.value = SceneProgressBook()
            if (stillOwner()) _readable.value = false
            return
        }
        val decoded = text?.let(::decode)
        if (!stillOwner()) return
        if (text != null && decoded == null) {
            _book.value = SceneProgressBook()
            if (stillOwner()) _readable.value = false
            return
        }
        val book = decoded?.adoptLegacyCursors(bundled()) ?: SceneProgressBook()
        if (!stillOwner()) return
        persistedBytes = raw
        var status = SaveStatus.Saved
        if (decoded != null && encode(book) != text) {
            val saved = write(book, account) { stillOwner() && !_readable.value }
            if (!stillOwner()) return
            if (saved != null) persistedBytes = saved else status = SaveStatus.Unsaved
        }
        _book.value = book
        if (!stillOwner()) return
        _saveStatus.value = status
        if (stillOwner()) _readable.value = true
    }

    @Synchronized
    fun update(change: (SceneProgressBook) -> SceneProgressBook) {
        if (!_readable.value) { log("scene progress update refused: unreadable file"); return }
        val account = accountId ?: run {
            log("scene progress changed with no account")
            return
        }
        val updateEpoch = epoch
        val previousMutation = mutationVersion
        val next = change(_book.value)
        if (epoch != updateEpoch || accountId != account || !_readable.value || mutationVersion != previousMutation) return
        val operation = ++mutationVersion
        // Persist before notifying observers: an observer may synchronously write a newer book.
        // A reentrant account change or newer mutation must not publish this older proposal.
        fun current() = epoch == updateEpoch && accountId == account && _readable.value && mutationVersion == operation
        val saved = if (_saveStatus.value == SaveStatus.Saved) write(next, account, ::current) else null
        if (!current()) return
        if (saved != null) persistedBytes = saved
        _book.value = next
        if (current() && saved == null && _saveStatus.value == SaveStatus.Saved) _saveStatus.value = SaveStatus.Unsaved
    }

    /** Retry only if the file still matches the last bytes read or successfully saved. */
    @Synchronized
    fun retrySave(expectedAccount: String, expectedEpoch: Long): Boolean {
        if (accountId != expectedAccount || epoch != expectedEpoch || !_readable.value || _saveStatus.value == SaveStatus.Saved) return false
        val operation = ++mutationVersion
        fun current() = accountId == expectedAccount && epoch == expectedEpoch && _readable.value && mutationVersion == operation
        val actual = try { Files.readAllBytes(file(expectedAccount).toPath()) }
        catch (_: NoSuchFileException) { null }
        catch (error: Exception) { log("scene progress retry unreadable: ${error.message}"); return false }
        if (!current()) return false
        val same = if (persistedBytes == null) actual == null else actual != null && persistedBytes!!.contentEquals(actual)
        if (!same) { _saveStatus.value = SaveStatus.Conflict; return false }
        if (_saveStatus.value == SaveStatus.Conflict) {
            _saveStatus.value = SaveStatus.Unsaved
            if (!current()) return false
        }
        val saved = write(_book.value, expectedAccount, ::current) ?: return false
        if (!current()) return false
        persistedBytes = saved
        _saveStatus.value = SaveStatus.Saved
        return current()
    }

    /** Sign-out. The book in memory is the signed-out account's; its file stays. */
    @Synchronized
    fun reset() {
        val previousEpoch = epoch
        _readable.value = false
        if (epoch != previousEpoch) return
        revokeLeases()
        if (epoch != previousEpoch) return
        epoch += 1
        accountId = null
        val resetEpoch = epoch
        _ownerVersion.value = resetEpoch
        if (epoch != resetEpoch || accountId != null) return
        _book.value = SceneProgressBook()
        if (epoch != resetEpoch || accountId != null) return
        persistedBytes = null
        _saveStatus.value = SaveStatus.Saved
        if (epoch == resetEpoch && accountId == null) _readable.value = true
    }

    private fun file(account: String) = File(directory, account.lowercase() + ".json")

    private fun decode(text: String): SceneProgressBook? =
        runCatching { json.decodeFromString(SceneProgressBook.serializer(), text) }
            .onFailure { log("scene progress unreadable: ${it.message}") }
            .getOrNull()

    private fun encode(book: SceneProgressBook): String =
        json.encodeToString(SceneProgressBook.serializer(), book.withLegacyCursorMirrors(bundled()))

    private fun write(book: SceneProgressBook, account: String, stillCurrent: () -> Boolean): ByteArray? {
        var temp: Path? = null
        try {
            Files.createDirectories(directory.toPath())
            val target = file(account).toPath()
            temp = Files.createTempFile(directory.toPath(), "scene-progress-", ".tmp")
            val bytes = encode(book).toByteArray(Charsets.UTF_8)
            temp.toFile().outputStream().use { stream ->
                stream.write(bytes)
                stream.fd.sync()
            }
            if (!stillCurrent()) return null
            replaceFile(temp, target)
            temp = null
            return bytes
        } catch (error: Exception) {
            log("scene progress not saved: ${error.message}")
            return null
        } finally {
            temp?.let { runCatching { Files.deleteIfExists(it) } }
        }
    }
}
