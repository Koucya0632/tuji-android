package app.tuji.android.scenewalk

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import app.tuji.android.ProvideAppLanguage
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiFace
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.model.UiLanguage

/**
 * 走一遍's screen in one of the states it is checked in, on a walk that
 * answers from memory, so it can be looked at without the server or points —
 * iOS's `SceneWalkPreview`. Debug builds only:
 *
 *     adb shell am start -n app.tuji.android.debug/app.tuji.android.scenewalk.SceneWalkDemoActivity --es state sending
 *
 * `state` is opening, waiting, subtitles, sending, outOfPoints, recap or recapNoPoints; `lang` is a
 * wire language (zh-Hant, the default, zh-Hans, en, ja).
 */
class SceneWalkDemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val preview = SceneWalkPreview.of(intent.getStringExtra("state"))
        val language = UiLanguage.entries.firstOrNull { it.wire == intent.getStringExtra("lang") } ?: UiLanguage.ZhHant
        setContent {
            TujiTheme(face = TujiFace.forUiLanguage(language.wire)) {
                ProvideAppLanguage(language) {
                    Box(Modifier.fillMaxSize().background(TujiColor.Paper).safeDrawingPadding()) {
                        SceneWalkPreviewHost(preview, onClose = ::finish)
                    }
                }
            }
        }
    }
}
