package app.tuji.android.scenes


import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.tuji.android.core.scenes.ScreenMock
import org.junit.Rule
import org.junit.Test

class ContextScreenUiTest {
    @get:Rule val rule = createComposeRule()
    private val screen = ScreenMock("Signed in", buttons = listOf(
        ScreenMock.Button("a", "Clock in"), ScreenMock.Button("b", "Roster"), ScreenMock.Button("c", "Help"),
    ), interaction = ScreenMock.Interaction.ContextOnly)

    @Test fun illustrationIsInertBeforeAndAfterResolution() {
        rule.setContent { ContextScreenView(screen, null) }
        for (label in listOf("Clock in", "Roster", "Help")) {
            rule.onNodeWithText(label).assertExists().assertHasNoClickAction()
        }
        rule.onNodeWithText("Example: Clock in").assertDoesNotExist()
    }

    @Test fun resolvedIllustrationIsStillInert() {
        rule.setContent { ContextScreenView(screen, "a") }
        rule.onNodeWithText("Example: Clock in").assertExists().assertHasNoClickAction()
        rule.onNodeWithText("Roster").assertExists().assertHasNoClickAction()
        rule.onNodeWithText("Help").assertExists().assertHasNoClickAction()
    }
}
