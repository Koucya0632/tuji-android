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

class CustomerLabelTest {
    @get:Rule val rule = createComposeRule()

    @Test fun fourInterfaceLanguagesHaveCustomerLabels() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        listOf(Locale.forLanguageTag("zh-TW") to "客人", Locale.forLanguageTag("zh-CN") to "客人",
            Locale.ENGLISH to "Customer", Locale.JAPANESE to "お客さん").forEach { (locale, expected) ->
            val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
            assertEquals(expected, context.createConfigurationContext(config).getString(R.string.scene_speaker_customer))
        }
    }

    @Test fun firstReviewAndDetailUseCustomerLabel() {
        val expected = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.scene_speaker_customer)
        rule.setContent {
            TujiTheme {
                Column {
                    Text(speakerLabel(Phrasing.Speaker.Customer))
                    Text(speakerLabel(Phrasing.Speaker.Customer))
                    SceneSpeakerTag(Phrasing.Speaker.Customer)
                }
            }
        }
        rule.onAllNodesWithText(expected).assertCountEquals(3)
    }
}
