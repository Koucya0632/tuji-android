package app.tuji.android.scenes

import app.tuji.android.core.network.ApiError
import app.tuji.android.core.scenes.RemoteSceneIndex
import app.tuji.android.core.scenes.SceneFileName
import app.tuji.android.core.scenes.SceneNetworkRefused
import app.tuji.android.core.scenes.SceneRemote
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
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
    /**
     * Opens a connection over the network that does not count bytes, null
     * when there is none (`ConnectivityMonitor.unmeteredNetwork`). Bound to
     * it, a download breaks when the phone leaves Wi-Fi instead of going on
     * over mobile data.
     */
    private val unmetered: () -> ((URL) -> URLConnection)?,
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
    override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray {
        SceneFileName.require(name)
        val url = URL("$base/$name")
        val open: (URL) -> URLConnection = if (anyNetwork) URL::openConnection else unmetered() ?: throw SceneNetworkRefused()
        return withContext(Dispatchers.IO) {
            val connection = (open(url) as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 30_000
                useCaches = false
            }
            try {
                val status = connection.responseCode
                if (status != 200) throw IOException("HTTP $status for $name")
                connection.inputStream.use { stream ->
                    val bytes = stream.readBytes()
                    val length = connection.contentLengthLong
                    if (length >= 0 && bytes.size.toLong() != length) throw IOException("$name: ${bytes.size} of $length bytes")
                    bytes
                }
            } catch (broken: IOException) {
                // Wi-Fi went while it was on its way: it waits for the next, not a failure.
                if (!anyNetwork && unmetered() == null) throw SceneNetworkRefused(broken)
                throw broken
            } finally {
                connection.disconnect()
            }
        }
    }
}
