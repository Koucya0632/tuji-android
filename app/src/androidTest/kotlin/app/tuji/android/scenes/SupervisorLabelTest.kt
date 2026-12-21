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

class SupervisorLabelTest {
    @get:Rule val rule = createComposeRule()
    @Test fun fourLanguagesDistinguishSupervisor() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        listOf(Locale.forLanguageTag("zh-TW") to "領班", Locale.forLanguageTag("zh-CN") to "领班",
            Locale.ENGLISH to "Supervisor", Locale.JAPANESE to "スーパーバイザー").forEach { (locale, expected) ->
            val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
            val localized = context.createConfigurationContext(config)
            assertEquals(expected, localized.getString(R.string.scene_speaker_supervisor))
            org.junit.Assert.assertNotEquals(expected, localized.getString(R.string.scene_speaker_manager))
        }
    }

    @Test fun firstReviewAndDetailShareSupervisorLabel() {
        val expected = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.scene_speaker_supervisor)
        rule.setContent { TujiTheme { Column {
            Text(speakerLabel(Phrasing.Speaker.Supervisor))
            Text(speakerLabel(Phrasing.Speaker.Supervisor))
            SceneSpeakerTag(Phrasing.Speaker.Supervisor)
        } } }
        rule.onAllNodesWithText(expected).assertCountEquals(3)
    }
}
