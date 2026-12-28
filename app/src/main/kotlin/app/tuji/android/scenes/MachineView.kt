package app.tuji.android.scenes

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuji.android.R
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiGlyph
import app.tuji.android.core.design.TujiMotion
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.design.rememberReduceMotion
import app.tuji.android.core.design.tujiClickable
import app.tuji.android.core.scenes.AgeConfirm
import app.tuji.android.core.scenes.FoodTicket
import app.tuji.android.core.scenes.Kiosk
import app.tuji.android.core.scenes.MachineAction
import app.tuji.android.core.scenes.MachineControl
import app.tuji.android.core.scenes.OrderTablet
import app.tuji.android.core.scenes.Payment
import app.tuji.android.core.scenes.SceneMachine
import app.tuji.android.core.scenes.ScreenMock
import app.tuji.android.core.scenes.yen
import kotlin.math.roundToInt

// A machine on the counter (tuji-ios `MachineView`): its touch screen, with the
// keys in the machine's own Japanese, and what it lets out under it. The parts
// the traveller uses with their hands (card reader, coin slot, tray) are
// buttons in the box.

internal object MachineColor {
    val Bezel = Color(0xFF2E2B28)
    val Bar = Color(0xFF46505A)
    val Edge = Color(0xFF9AA1A8)
    val Face = Color(0xFFFFFFFF)
}

/** A small phone, or a larger one with its display size turned up: everything on the counter sits a little closer. */
internal val LocalStageIsShort = compositionLocalOf { false }

@Composable
internal fun MachineView(machine: SceneMachine, brandOverride: String?, send: (MachineAction) -> Unit) {
    val screen = machine.screen
    val isTotal = machine is Payment && screen.info?.contains("¥") == true
    MachineFace(brandOverride ?: machineBrand(machine), slip = screen.paper) {
        // At the till the amount comes first, as the register shows it.
        if (isTotal) screen.info?.let { MachineInfo(it, isLarge = true) }
        Text(
            screen.headline,
            style = TujiType.bodyStrong.leading(22),
            color = TujiColor.Ink,
            modifier = Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
        )
        if (!isTotal) screen.info?.let { MachineInfo(it) }
        if (screen.buttons.isNotEmpty()) MachineKeys(screen.buttons) { control, modifier ->
            MachineKey(
                (control.role as? MachineControl.Role.OnScreen)?.label.orEmpty(),
                look = if (control.isSelected) MachineKeyLook.Lit else MachineKeyLook.Plain,
                modifier = modifier
                    .alpha(if (control.isEnabled) 1f else 0.45f)
                    .tujiClickable(enabled = control.isEnabled) { send(control.action) },
            )
        }
    }
}

private fun machineBrand(machine: SceneMachine): String = when (machine) {
    is Payment -> "お会計"
    is AgeConfirm -> "年齢確認"
    is FoodTicket -> "食券販売機"
    is OrderTablet -> "テーブル 08"
    is Kiosk -> "セルフオーダー"
}

/** What the traveller does with a part of a machine, in their own language. */
@Composable
internal fun hardwareTitle(control: MachineControl): String =
    when (val part = (control.role as? MachineControl.Role.Hardware)?.kind) {
        MachineControl.HardwareKind.CardReader -> stringResource(R.string.scene_hw_card)
        is MachineControl.HardwareKind.CoinSlot -> stringResource(R.string.scene_hw_insert, yen(part.yen))
        is MachineControl.HardwareKind.Tray ->
            stringResource(if (part.withChange) R.string.scene_hw_change_receipt else R.string.scene_hw_receipt)
        MachineControl.HardwareKind.TicketTray -> stringResource(R.string.scene_hw_ticket)
        null -> ""
    }

/**
 * A drawn register or ordering screen a 問句 shows. The Japanese on it is the
 * machine's, so it is never translated. `tried` are the buttons already
 * pressed and wrong; `correctId` is set once answered, to mark the right one.
 */
@Composable
internal fun ScreenMockView(screen: ScreenMock, tried: Set<String>, correctId: String?, onTap: (String) -> Unit) {
    MachineFace(screen.heading) {
        screen.detail?.let { Text(it, style = TujiType.bodyStrong.leading(22), color = TujiColor.Ink) }
        MachineKeys(screen.buttons) { button, modifier ->
            val state = when {
                button.choiceId == correctId -> stringResource(R.string.scene_answered_right)
                button.choiceId in tried -> stringResource(R.string.scene_answered_wrong)
                else -> null
            }
            MachineKey(
                button.text,
                look = when {
                    button.choiceId == correctId -> MachineKeyLook.Lit
                    button.choiceId in tried -> MachineKeyLook.Wrong
                    else -> MachineKeyLook.Plain
                },
                modifier = modifier
                    .semantics { state?.let { stateDescription = it } }
                    .tujiClickable(enabled = button.choiceId !in tried && correctId == null) { onTap(button.choiceId) },
            )
        }
    }
}

/** The same screen at a glance, for 進店前看一眼: the heading and the buttons, the right one outlined. */
@Composable
internal fun ScreenMockThumbnail(screen: ScreenMock, correctId: String?, modifier: Modifier = Modifier) {
    Column(modifier.width(220.dp).background(MachineColor.Bezel).padding(6.dp).background(MachineColor.Face).semantics(mergeDescendants = true) {}) {
        Text(
            screen.heading,
            style = TujiType.headword(11.sp).leading(16),
            color = MachineColor.Face,
            modifier = Modifier.fillMaxWidth().background(MachineColor.Bar).padding(horizontal = TujiSpace.S2, vertical = TujiSpace.S1),
        )
        Column(Modifier.padding(TujiSpace.S2), verticalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
            screen.detail?.let { Text(it, style = TujiType.headword(13.sp).leading(18), color = MachineColor.Bezel) }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                screen.buttons.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { button ->
                            val isCorrect = button.choiceId == correctId
                            Box(
                                Modifier
                                    .weight(1f)
                                    .border(if (isCorrect) 2.dp else 1.dp, if (isCorrect) TujiColor.Ink else MachineColor.Edge)
                                    .padding(horizontal = 2.dp, vertical = 5.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                OneRow(button.text, listOf(12, 10, 8), if (isCorrect) TujiColor.Ink else MachineColor.Bar)
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** Bold, on one row, at the first of `sizes` that fits. */
@Composable
internal fun OneRow(text: String, sizes: List<Int>, color: Color) {
    FirstThatFits(
        Orientation.Horizontal,
        *sizes.map<Int, @Composable () -> Unit> { size -> { Text(text, style = TujiType.headword(size.sp).leading(size * 4 / 3), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis) } }.toTypedArray(),
    )
}

// MARK: - The face every machine shares

/** A touch screen in its bezel, `title` the Japanese on its bar, and the slip coming out under it. */
@Composable
private fun MachineFace(title: String, slip: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().background(MachineColor.Bezel).padding(8.dp).background(MachineColor.Face)) {
            Box(
                Modifier.fillMaxWidth().background(MachineColor.Bar).defaultMinSize(minHeight = 32.dp).padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(title, style = TujiType.bodySmStrong.leading(20), color = MachineColor.Face)
            }
            Column(
                Modifier.fillMaxWidth().padding(start = 12.dp, top = TujiSpace.S2, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(TujiSpace.S1),
                content = content,
            )
        }
        if (slip != null) {
            Box(Modifier.fillMaxWidth().background(MachineColor.Bezel).padding(horizontal = TujiSpace.S3).height(8.dp).background(TujiColor.Ink))
            MachineSlip(slip.split("\n"), Modifier.padding(horizontal = 48.dp))
        }
    }
}

/** A line of the machine's: what it is on the left, the amount on the right. */
@Composable
private fun MachinePair(text: String, isLarge: Boolean = false) {
    // At the wide space, or before a lone amount.
    val cut = text.lastIndexOf('　').takeIf { it >= 0 } ?: text.lastIndexOf('¥')
    val name = if (cut > 0) text.take(cut).trim() else text
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
        Text(name, style = TujiType.bodySm.leading(20), color = TujiColor.Ink, modifier = Modifier.weight(1f).alignByBaseline())
        if (cut > 0) Text(
            text.substring(cut).trimStart('　'),
            style = (if (isLarge) TujiType.headword(22.sp).leading(28) else TujiType.bodySmStrong.leading(20)).copy(fontFeatureSettings = "tnum"),
            color = TujiColor.Ink,
            modifier = Modifier.alignByBaseline(),
        )
    }
}

@Composable
private fun MachineInfo(text: String, isLarge: Boolean = false) {
    val lines = text.split("\n")
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        lines.forEach { MachinePair(it, isLarge = isLarge && lines.size == 1) }
    }
}

/** Paper, torn off at the foot. It slides out from under the machine. */
@Composable
private fun MachineSlip(lines: List<String>, modifier: Modifier) {
    val reduceMotion = rememberReduceMotion()
    val out = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(Unit) { out.animateTo(1f, TujiMotion.ease(TujiMotion.D3)) }
    Box(modifier.fillMaxWidth().clipToBounds()) {
        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { translationY = (out.value - 1f) * size.height }
                .background(MachineColor.Face, TornFoot)
                .padding(start = 20.dp, top = 12.dp, end = 20.dp, bottom = 20.dp)
                .semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(TujiSpace.S1),
        ) {
            lines.forEachIndexed { index, line ->
                if (index == 0 && '　' !in line) Text(line, style = TujiType.bodySmStrong.leading(20), color = TujiColor.Ink) else MachinePair(line)
            }
        }
    }
}

private object TornFoot : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val deep = with(density) { 8.dp.toPx() }
        val teeth = maxOf(1, (size.width / with(density) { 20.dp.toPx() }).roundToInt())
        val half = size.width / teeth / 2f
        return Outline.Generic(
            Path().apply {
                lineTo(size.width, 0f)
                lineTo(size.width, size.height - deep)
                repeat(teeth) { tooth ->
                    val right = size.width - tooth * half * 2f
                    lineTo(right - half, size.height)
                    lineTo(right - half * 2f, size.height - deep)
                }
                close()
            },
        )
    }
}

/** Keys two to a row, those of a row as tall as each other. One alone has the row to itself. */
@Composable
private fun <T> MachineKeys(items: List<T>, key: @Composable (T, Modifier) -> Unit) {
    Column(Modifier.padding(top = TujiSpace.S1), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(2).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { key(it, Modifier.weight(1f).fillMaxHeight()) }
                if (row.size == 1 && items.size > 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private enum class MachineKeyLook {
    Plain,

    /** Selected, or the right one. */
    Lit,

    /** Tried, and not what was wanted. */
    Wrong,
}

@Composable
private fun MachineKey(text: String, look: MachineKeyLook, modifier: Modifier) {
    val isShort = LocalStageIsShort.current
    val style = (if (isShort) TujiType.bodySmStrong.leading(18) else TujiType.bodyStrong.leading(20)).copy(
        color = when (look) {
            MachineKeyLook.Plain -> TujiColor.Ink
            MachineKeyLook.Lit -> MachineColor.Face
            MachineKeyLook.Wrong -> TujiColor.Ink2
        },
        textAlign = TextAlign.Center,
    )
    // On one row, or broken at the wide space before an amount.
    val broken = text.replace('　', '\n')
    Row(
        modifier
            .background(
                when (look) {
                    MachineKeyLook.Plain -> MachineColor.Face
                    MachineKeyLook.Lit -> MachineColor.Bar
                    MachineKeyLook.Wrong -> TujiColor.Paper2
                },
            )
            .border(1.5.dp, if (look == MachineKeyLook.Wrong) MachineColor.Edge else MachineColor.Bar)
            .defaultMinSize(minHeight = if (isShort) 48.dp else 56.dp)
            .padding(horizontal = 6.dp, vertical = TujiSpace.S1),
        horizontalArrangement = Arrangement.spacedBy(TujiSpace.S1, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (look == MachineKeyLook.Wrong) TujiGlyph.Close(size = 12.dp, tint = TujiColor.AlertDeep)
        FirstThatFits(
            Orientation.Horizontal,
            { Text(text, style = style, maxLines = 1) },
            { Text(broken, style = style) },
            { Text(broken, style = style.copy(fontSize = style.fontSize * 0.8f)) },
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}
