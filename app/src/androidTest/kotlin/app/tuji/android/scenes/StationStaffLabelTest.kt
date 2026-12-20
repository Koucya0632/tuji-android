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

class StationStaffLabelTest {
    @get:Rule val rule = createComposeRule()
    @Test fun fourLanguagesDistinguishStationStaff() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        listOf(Locale.forLanguageTag("zh-TW") to "站務員", Locale.forLanguageTag("zh-CN") to "站务员",
            Locale.ENGLISH to "Station staff", Locale.JAPANESE to "駅係員").forEach { (locale, expected) ->
            val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
            val localized = context.createConfigurationContext(config)
            assertEquals(expected, localized.getString(R.string.scene_speaker_station_staff))
            org.junit.Assert.assertNotEquals(expected, localized.getString(R.string.scene_speaker_staff))
        }
    }

    @Test fun firstReviewAndDetailShareStationStaffLabel() {
        val expected = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.scene_speaker_station_staff)
        rule.setContent { TujiTheme { Column {
            Text(speakerLabel(Phrasing.Speaker.StationStaff))
            Text(speakerLabel(Phrasing.Speaker.StationStaff))
            SceneSpeakerTag(Phrasing.Speaker.StationStaff)
        } } }
        rule.onAllNodesWithText(expected).assertCountEquals(3)
    }
}
