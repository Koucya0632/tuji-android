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

class TutorLabelTest {
    @get:Rule val rule = createComposeRule()
    @Test fun fourLanguagesDistinguishTutor() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        listOf(Locale.forLanguageTag("zh-TW") to "導師", Locale.forLanguageTag("zh-CN") to "导师",
            Locale.ENGLISH to "Tutor", Locale.JAPANESE to "チューター").forEach { (locale, expected) ->
            val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
            val localized = context.createConfigurationContext(config)
            assertEquals(expected, localized.getString(R.string.scene_speaker_tutor))
            org.junit.Assert.assertNotEquals(expected, localized.getString(R.string.scene_speaker_customer))
        }
    }

    @Test fun firstReviewAndDetailShareTutorLabel() {
        val expected = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.scene_speaker_tutor)
        rule.setContent { TujiTheme { Column {
            Text(speakerLabel(Phrasing.Speaker.Tutor))
            Text(speakerLabel(Phrasing.Speaker.Tutor))
            SceneSpeakerTag(Phrasing.Speaker.Tutor)
        } } }
        rule.onAllNodesWithText(expected).assertCountEquals(3)
    }
}
