package app.tuji.android.core.scenes

import java.io.IOException

/** Where published 場面 come from. */
interface SceneRemote {
    /** The catalogue: the draft one in a debug build when the author may see it, else the published one. */
    suspend fun index(): RemoteSceneIndex

    /**
     * One 場面檔, clip or photo, by its name under `base`. Anything but a
     * whole file throws. Not `anyNetwork`, it goes only over a network that
     * does not count bytes, and stops if the phone leaves it halfway: it
     * throws `SceneNetworkRefused`.
     */
    suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray
}

/** A file the app may not fetch on the network there is now. */
class SceneNetworkRefused(cause: Throwable? = null) : IOException("not on an unmetered network", cause)

/** What the network allows right now. */
interface SceneNetwork {
    val online: Boolean

    /** On a network that does not count bytes, so 場面 may download without being asked. */
    val allowsAutoDownload: Boolean
}
