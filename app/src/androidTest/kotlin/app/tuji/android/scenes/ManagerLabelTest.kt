package app.tuji.android.scenes

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.R
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.scenes.Phrasing
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ManagerLabelTest {
    @get:Rule val rule = createComposeRule()

    @Test fun fourInterfaceLanguagesHaveManagerLabels() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        listOf(Locale.forLanguageTag("zh-TW") to "主管", Locale.forLanguageTag("zh-CN") to "主管",
            Locale.ENGLISH to "Manager", Locale.JAPANESE to "上司").forEach { (locale, expected) ->
            val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
            assertEquals(expected, context.createConfigurationContext(config).getString(R.string.scene_speaker_manager))
        }
    }

    @Test fun firstReviewAndDetailShareManagerLabel() {
        val expected = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.scene_speaker_manager)
        rule.setContent {
            TujiTheme {
                Column {
                    Text(speakerLabel(Phrasing.Speaker.Manager))
                    Text(speakerLabel(Phrasing.Speaker.Manager))
                    SceneSpeakerTag(Phrasing.Speaker.Manager)
                }
            }
        }
        rule.onAllNodesWithText(expected).assertCountEquals(3)
    }
}
