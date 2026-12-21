package app.tuji.android.scenes

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.tuji.android.core.design.TujiTheme
import org.junit.Rule
import org.junit.Test

class SafetyAfterAttemptBannerTest {
    @get:Rule val rule = createComposeRule()

    @Test fun hintAppearsImmediatelyAndRemainsReachableAtSmallSizeAndLargeFont() {
        var attempted by mutableStateOf(false)
        rule.setContent {
            val current = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(current.density, 2f)) {
                TujiTheme {
                    Box(Modifier.size(width = 320.dp, height = 240.dp)) {
                        if (attempted) SafetyAfterAttemptBanner("Stay safe. ".repeat(40))
                    }
                }
            }
        }
        rule.onNodeWithTag("scene-safety-guidance").assertDoesNotExist()
        rule.runOnIdle { attempted = true }
        rule.onNodeWithTag("scene-safety-guidance").assertIsDisplayed()
        rule.onNodeWithTag("scene-safety-guidance").performTouchInput { swipeUp() }
        rule.onNodeWithTag("scene-safety-guidance").assertIsDisplayed()
        rule.runOnIdle { attempted = false }
        rule.onNodeWithTag("scene-safety-guidance").assertDoesNotExist()
    }
}
