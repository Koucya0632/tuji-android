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

class HeadTenantLabelTest {
    @get:Rule val rule = createComposeRule()
    @Test fun fourLanguagesDistinguishHeadTenant() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        listOf(Locale.forLanguageTag("zh-TW") to "主租客", Locale.forLanguageTag("zh-CN") to "主租客",
            Locale.ENGLISH to "Head tenant", Locale.JAPANESE to "主たる借主").forEach { (locale, expected) ->
            val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
            val localized = context.createConfigurationContext(config)
            assertEquals(expected, localized.getString(R.string.scene_speaker_head_tenant))
            org.junit.Assert.assertNotEquals(expected, localized.getString(R.string.scene_speaker_customer))
        }
    }

    @Test fun firstReviewAndDetailShareHeadTenantLabel() {
        val expected = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.scene_speaker_head_tenant)
        rule.setContent { TujiTheme { Column {
            Text(speakerLabel(Phrasing.Speaker.HeadTenant))
            Text(speakerLabel(Phrasing.Speaker.HeadTenant))
            SceneSpeakerTag(Phrasing.Speaker.HeadTenant)
        } } }
        rule.onAllNodesWithText(expected).assertCountEquals(3)
    }
}
