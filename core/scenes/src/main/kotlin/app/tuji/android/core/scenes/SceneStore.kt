package app.tuji.android.core.scenes

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Downloaded 場面: `filesDir/scene-packages`, with the catalogue last read, the
 * 場面檔 and the files they name.
 *
 * Every file is named by the sha256 of its bytes and only gets that name once
 * the bytes have been checked and fully written, so a name that is there is a
 * file that is whole.
 */
class SceneStore(private val directory: File, private val log: (String) -> Unit = {}) {
    class Corrupt(file: String) : Exception("bytes do not match $file")

    private val indexFile get() = File(directory, "index.json")
    private val packagesFolder get() = File(directory, "packages")
    private val filesFolder get() = File(directory, "files")

    // MARK: - The catalogue

    /** The catalogue last saved, null when there is none yet. */
    fun index(): RemoteSceneIndex? {
        if (!indexFile.exists()) return null
        return runCatching { SceneCatalog.json.decodeFromString(RemoteSceneIndex.serializer(), indexFile.readText()) }
            .onFailure { log("scene catalogue unreadable: $it") }
            .getOrNull()
    }

    fun save(index: RemoteSceneIndex) {
        directory.mkdirs()
        write(SceneCatalog.json.encodeToString(RemoteSceneIndex.serializer(), index).toByteArray(), indexFile)
    }

    // MARK: - 場面檔

    /** Every 場面檔 this app can read. One it cannot (from a newer format) is left out. */
    fun packages(): List<StoredScenePackage> = names(packagesFolder).sorted().mapNotNull { file ->
        runCatching {
            StoredScenePackage(file, SceneCatalog.json.decodeFromString(ScenePackage.serializer(), File(packagesFolder, file).readText()))
        }.onFailure { log("scene package $file skipped: $it") }.getOrNull()
    }

    fun savePackage(bytes: ByteArray, file: String) = save(bytes, file, packagesFolder)

    // MARK: - Clips and photos

    fun files(): Set<String> = names(filesFolder)

    fun saveFile(bytes: ByteArray, file: String) = save(bytes, file, filesFolder)

    fun path(file: String): String = File(filesFolder, file).path

    /** Delete everything but these 場面檔 and the files they name. */
    fun prune(keeping: Set<String>) = prune(packages().filter { it.file in keeping })

    /** The same, for 場面檔 already read. */
    fun prune(kept: List<StoredScenePackage>) {
        delete(packagesFolder, kept.map { it.file }.toSet())
        delete(filesFolder, kept.flatMap { pkg -> pkg.content.media.map { it.file } }.toSet())
    }

    // MARK: - Files

    private fun save(bytes: ByteArray, file: String, folder: File) {
        SceneFileName.require(file)
        if (!file.startsWith(sha256(bytes))) throw Corrupt(file)
        folder.mkdirs()
        write(bytes, File(folder, file))
    }

    /** Written beside its place, then given its name. */
    private fun write(bytes: ByteArray, target: File) {
        val partial = File.createTempFile(".partial-", null, target.parentFile)
        try {
            partial.writeBytes(bytes)
            Files.move(partial.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            partial.delete()
        }
    }

    private fun names(folder: File): Set<String> = folder.list().orEmpty().filter(SceneFileName::isValid).toSet()

    private fun delete(folder: File, kept: Set<String>) {
        for (name in folder.list().orEmpty()) {
            if (name in kept) continue
            if (!File(folder, name).delete()) log("scene file $name not deleted")
        }
    }

    companion object {
        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
