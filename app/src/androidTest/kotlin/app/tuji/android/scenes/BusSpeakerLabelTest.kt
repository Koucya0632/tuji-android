package app.tuji.android.scenes

import android.content.res.Configuration
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.R
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class BusSpeakerLabelTest {
    @Test fun fourLanguagesDistinguishDriverAndAnnouncement() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        listOf(
            Triple(Locale.forLanguageTag("zh-TW"), "司機", "車內廣播"),
            Triple(Locale.forLanguageTag("zh-CN"), "司机", "车内广播"),
            Triple(Locale.ENGLISH, "Driver", "Onboard announcement"),
            Triple(Locale.JAPANESE, "運転手", "車内アナウンス"),
        ).forEach { (locale, driver, announcement) ->
            val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
            val localized = context.createConfigurationContext(config)
            assertEquals(driver, localized.getString(R.string.scene_speaker_driver))
            assertEquals(announcement, localized.getString(R.string.scene_speaker_announcement))
            assertNotEquals(driver, announcement)
        }
    }
}
