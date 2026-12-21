package app.tuji.android.scenes

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.SceneProgressStore
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SceneProgressSaveWarningUiTest {
    @get:Rule val rule = createComposeRule()
    @Test fun warningShowsFailureAndConflictAndRetryCanSaveAfterRestoringPreimage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, "save-warning-${UUID.randomUUID()}").apply { mkdirs() }
        val store = SceneProgressStore(dir).apply { use("a") }
        val target = dir.resolve("a.json").apply { mkdir() }
        rule.setContent { TujiTheme {
            val status by store.saveStatus.collectAsState()
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                Box(Modifier.size(320.dp, 240.dp)) { SceneSaveWarning(status) { store.retrySave("a", store.ownerVersion.value) } }
            }
        } }
        rule.runOnIdle { store.update { it.copy(finishedScenes = setOf(SceneId("done"))) } }
        rule.onNodeWithTag("scene-save-warning").assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(SceneProgressStore.SaveStatus.Unsaved, store.saveStatus.value)
            target.delete()
            target.writeText("external")
        }
        rule.onNodeWithTag("scene-save-retry").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(SceneProgressStore.SaveStatus.Conflict, store.saveStatus.value)
            assertEquals("external", target.readText())
            target.delete()
        }
        rule.onNodeWithTag("scene-save-retry").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(SceneProgressStore.SaveStatus.Saved, store.saveStatus.value)
            assertEquals(setOf(SceneId("done")), SceneProgressStore(dir).apply { use("a") }.book.value.finishedScenes)
        }
        rule.onNodeWithTag("scene-save-warning").assertDoesNotExist()
        org.junit.Assert.assertTrue(target.isFile)
        dir.deleteRecursively()
    }
}
