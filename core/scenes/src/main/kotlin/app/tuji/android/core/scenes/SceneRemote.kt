package app.tuji.android.core.scenes

/** Where published 場面 come from. */
interface SceneRemote {
    /** The catalogue: the draft one in a debug build when the author may see it, else the published one. */
    suspend fun index(): RemoteSceneIndex

    /** One 場面檔, clip or photo, by its name under `base`. Anything but a whole file throws. */
    suspend fun file(name: String, base: String): ByteArray
}

/** What the network allows right now. */
interface SceneNetwork {
    val online: Boolean

    /** On a network that does not count bytes, so 場面 may download without being asked. */
    val allowsAutoDownload: Boolean
}
