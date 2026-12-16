package app.tuji.android.scenes

import app.tuji.android.core.network.ApiError
import app.tuji.android.core.scenes.RemoteSceneIndex
import app.tuji.android.core.scenes.SceneFileName
import app.tuji.android.core.scenes.SceneRemote
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The server's 場面. `drafts` is given only in a debug build: an author sees
 * what they pushed before it is published, and an account it turns away
 * (signed out, not on the list) gets the published catalogue as everyone
 * does. Offline or a server error is not "no drafts": it throws, and the
 * list stays as it is.
 */
class LiveSceneRemote(
    private val index: suspend () -> RemoteSceneIndex,
    private val drafts: (suspend () -> RemoteSceneIndex)?,
) : SceneRemote {
    override suspend fun index(): RemoteSceneIndex {
        if (drafts != null) {
            try {
                return drafts.invoke()
            } catch (refused: ApiError) {
                val turnedAway = refused is ApiError.NotAuthenticated || (refused is ApiError.Http && refused.status in setOf(401, 403))
                if (!turnedAway) throw refused
                // Not an author here: read what everyone reads.
            }
        }
        return index.invoke()
    }

    /** Files never change under a name, so there is nothing to revalidate: straight from the CDN. */
    override suspend fun file(name: String, base: String): ByteArray {
        SceneFileName.require(name)
        return withContext(Dispatchers.IO) {
            val connection = (URL("$base/$name").openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 30_000
                useCaches = false
            }
            try {
                val status = connection.responseCode
                if (status != 200) throw IOException("HTTP $status for $name")
                connection.inputStream.use { it.readBytes() }
            } finally {
                connection.disconnect()
            }
        }
    }
}
