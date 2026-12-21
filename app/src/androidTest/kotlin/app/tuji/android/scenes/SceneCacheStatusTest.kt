package app.tuji.android.scenes

import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.R
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.scenes.SceneCacheState
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SceneCacheStatusTest {
    @get:Rule val rule = createComposeRule()

    @Test fun loadingAndFailureBlockSceneContentAndKeepBackAccessible() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val state = mutableStateOf(SceneCacheState.Loading)
        val backs = AtomicInteger()
        val retries = AtomicInteger()
        rule.setContent {
            TujiTheme {
                if (SceneCacheStatus(state.value, { backs.incrementAndGet() }, { retries.incrementAndGet() })) Text("fixture practice")
            }
        }
        rule.onNodeWithText(context.getString(R.string.study_loading)).assertIsDisplayed()
        rule.onNodeWithText("fixture practice").assertDoesNotExist()
        rule.onNodeWithContentDescription(context.getString(R.string.scene_back)).performClick()
        assertEquals(1, backs.get())
        rule.runOnIdle { state.value = SceneCacheState.Failed }
        rule.onNodeWithText(context.getString(R.string.load_failed)).assertIsDisplayed()
        rule.onNodeWithText("fixture practice").assertDoesNotExist()
        rule.onNodeWithText(context.getString(R.string.retry)).performScrollTo().performClick()
        assertEquals(1, retries.get())
        rule.runOnIdle { state.value = SceneCacheState.Ready }
        rule.onNodeWithText("fixture practice").assertIsDisplayed()
    }
}
