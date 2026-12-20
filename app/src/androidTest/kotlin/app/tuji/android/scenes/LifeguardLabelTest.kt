package app.tuji.android.scenes

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.R
import app.tuji.android.core.scenes.Phrasing
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LifeguardLabelTest {
    @get:Rule val rule = createComposeRule()

    @Test fun fourInterfaceLanguagesHaveLifeguardLabels() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        listOf(
            Locale.forLanguageTag("zh-TW") to "救生員",
            Locale.forLanguageTag("zh-CN") to "救生员",
            Locale.ENGLISH to "Lifeguard",
            Locale.JAPANESE to "ライフガード",
        ).forEach { (locale, expected) ->
            val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
            assertEquals(expected, context.createConfigurationContext(config).getString(R.string.scene_speaker_lifeguard))
        }
    }

    @Test fun practiceAndDetailUseSameSpeakerLabel() {
        val expected = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.scene_speaker_lifeguard)
        rule.setContent {
            Column {
                Text(speakerLabel(Phrasing.Speaker.Lifeguard)) // first practice
                Text(speakerLabel(Phrasing.Speaker.Lifeguard)) // review
                SceneSpeakerTag(Phrasing.Speaker.Lifeguard) // detail
            }
        }
        rule.onAllNodesWithText(expected).assertCountEquals(3)
    }
}
