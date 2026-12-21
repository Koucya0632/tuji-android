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

class CoworkerLabelTest {
    @get:Rule val rule = createComposeRule()
    @Test fun fourLanguagesDistinguishCoworker() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        listOf(Locale.forLanguageTag("zh-TW") to "同事", Locale.forLanguageTag("zh-CN") to "同事",
            Locale.ENGLISH to "Coworker", Locale.JAPANESE to "同僚").forEach { (locale, expected) ->
            val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
            val localized = context.createConfigurationContext(config)
            assertEquals(expected, localized.getString(R.string.scene_speaker_coworker))
            org.junit.Assert.assertNotEquals(expected, localized.getString(R.string.scene_speaker_manager))
        }
    }

    @Test fun firstReviewAndDetailShareCoworkerLabel() {
        val expected = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.scene_speaker_coworker)
        rule.setContent { TujiTheme { Column {
            Text(speakerLabel(Phrasing.Speaker.Coworker))
            Text(speakerLabel(Phrasing.Speaker.Coworker))
            SceneSpeakerTag(Phrasing.Speaker.Coworker)
        } } }
        rule.onAllNodesWithText(expected).assertCountEquals(3)
    }
}
