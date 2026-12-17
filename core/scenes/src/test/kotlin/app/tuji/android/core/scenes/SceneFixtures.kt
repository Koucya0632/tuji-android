package app.tuji.android.core.scenes

import java.security.MessageDigest

// Small 場面, 場面檔 and catalogues for the delivery tests.
object SceneFixture {
    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** The stored name of a file whose contents are `contents`. */
    fun file(contents: String, ext: String): String = sha256(contents.toByteArray()) + "." + ext

    /** One 問句 per clip, all in front of `background`. */
    fun sceneJson(
        id: String,
        revision: Int = 1,
        title: String = "t",
        schema: Int = 3,
        destination: String = "japan",
        access: String = "free",
        clips: List<String> = listOf("$id.q0.p1.mp3"),
        background: String = "bg-$id",
    ): String {
        val text = """{"zh-Hant":"t","zh-Hans":"t","en":"t"}"""
        val questions = clips.mapIndexed { index, clip ->
            """
            {"id":"$id.q$index","kind":"listening","goal":$text,
             "phrasings":[{"id":"$id.q$index.p1","role":"first","speaker":"clerk","text":"はい","voice":"Aoede",
                           "speed":"normal","ambience":false,"screen":null,"audio":"$clip"}],
             "choices":[{"id":"a","text":$text,"correct":true},{"id":"b","text":$text,"correct":false}],
             "response":{"text":"はい","audio":null,"voice":null},"explanation":$text,"wordIds":[]}
            """
        }
        val steps = clips.indices.joinToString(",") { """"$id.q$it":{"background":"$background"}""" }
        return """
        {"schemaVersion":$schema,"id":"$id","revision":$revision,"destination":"$destination",
         "audience":{"primary":"travel"},"access":"$access",
         "title":{"zh-Hant":"$title","zh-Hans":"$title","en":"$title"},"summary":$text,
         "questions":[${questions.joinToString(",")}],
         "stage":{"routes":[],"steps":{$steps}}}
        """
    }

    fun scene(json: String): PracticeScene = SceneCatalog.json.decodeFromString(PracticeScene.serializer(), json)

    /** The bytes of a 場面檔, and its name. `media` is name → contents. */
    fun pkg(scene: String, media: List<Pair<String, String>>): Pair<ByteArray, String> {
        val files = media.joinToString(",") { (name, contents) ->
            val file = file(contents, if (name.endsWith(".mp3")) "mp3" else "jpg")
            """{"name":"$name","file":"$file","bytes":${contents.toByteArray().size}}"""
        }
        val text = """{"packageVersion":1,"scene":$scene,"media":[$files]}"""
        return text.toByteArray() to file(text, "json")
    }

    fun stored(scene: String, media: List<Pair<String, String>>): StoredScenePackage {
        val (bytes, file) = pkg(scene, media)
        return StoredScenePackage(file, SceneCatalog.json.decodeFromString(ScenePackage.serializer(), bytes.decodeToString()))
    }

    fun entry(stored: StoredScenePackage, draft: Boolean = false): RemoteSceneIndex.Entry {
        val scene = stored.content.scene
        return RemoteSceneIndex.Entry(scene.id, scene.revision, scene.schemaVersion, scene.destination.wire, stored.file, draft)
    }

    fun index(
        entries: List<RemoteSceneIndex.Entry>,
        groups: List<Pair<String, List<String>>>,
        channel: String = "published",
        number: Int = 1,
        code: String? = null,
    ) = RemoteSceneIndex(
        channel = channel,
        catalogRevision = number,
        code = code,
        filesBase = "https://files.example.com/scene-media/files",
        groups = groups.map { (id, scenes) -> RemoteSceneIndex.Group(id, LocalizedText(id, id, id), scenes.map(::SceneId)) },
        scenes = entries,
    )

    fun group(id: String, scenes: List<PracticeScene>) = SceneGroup(id, LocalizedText(id, id, id), scenes)
}
