package app.tuji.android.scenes

import android.content.res.Configuration
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.R
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ClassSpeakerLabelTest {
    @Test fun fourLanguagesDistinguishTeacherAndSeniorColleague() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        listOf(
            Triple(Locale.forLanguageTag("zh-TW"), "老師", "前輩"),
            Triple(Locale.forLanguageTag("zh-CN"), "老师", "前辈"),
            Triple(Locale.ENGLISH, "Teacher", "Senior colleague"),
            Triple(Locale.JAPANESE, "先生", "先輩"),
        ).forEach { (locale, teacher, senior) ->
            val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
            val localized = context.createConfigurationContext(config)
            assertEquals(teacher, localized.getString(R.string.scene_speaker_teacher))
            assertEquals(senior, localized.getString(R.string.scene_speaker_senior_colleague))
            assertNotEquals(teacher, senior)
        }
    }
}
