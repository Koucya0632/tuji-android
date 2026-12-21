package app.tuji.android.scenes

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.R
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.*
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SceneProgressReadGuardUiTest {
    @get:Rule val rule = createComposeRule()
    @Test fun failedReadShowsRetryAndNeverOverwritesTheFile() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val account = "read-guard-${UUID.randomUUID()}"
        val file = File(context.filesDir, "scenes/$account.json")
        file.parentFile!!.mkdirs()
        file.writeText("{broken")
        val scenes = Scenes(context, lazy { error("no speech") }, object : SceneRemote {
            override suspend fun index(): RemoteSceneIndex = error("no network")
            override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray = error("no network")
        }, object : SceneNetwork { override val online = false; override val allowsAutoDownload = false },
            File(context.cacheDir, "read-guard-${UUID.randomUUID()}"))
        val closes = AtomicInteger()
        try {
            rule.setContent { TujiTheme {
                ScenePracticeScreen(scenes, SceneId("not-a-scene"), null, account, UiLanguage.En, false,
                    onClose = { closes.incrementAndGet() }, onDone = {}, onUnlock = {})
            } }
            rule.onNodeWithText(context.getString(R.string.scene_progress_read_error)).assertIsDisplayed()
            rule.onNodeWithTag("scene-progress-retry").performClick()
            rule.onNodeWithText(context.getString(R.string.scene_progress_read_error)).assertIsDisplayed()
            assertEquals("{broken", file.readText())
            file.writeText("{}")
            rule.onNodeWithTag("scene-progress-retry").performClick()
            rule.waitUntil(5000) { closes.get() == 1 }
        } finally {
            file.delete()
        }
    }
}
