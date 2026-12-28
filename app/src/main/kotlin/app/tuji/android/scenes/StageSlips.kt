package app.tuji.android.scenes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.StageCard
import app.tuji.android.core.scenes.StageReply

// What the traveller can say, as slips of paper laid on the counter, and the
// paper the shop itself hands over (tuji-ios `StageSlips`).

/**
 * The replies, one slip each. `missed` holds the ids of those already tried
 * and wrong; what the one `told` led to takes the place of its meaning. Once
 * one has worked, `given`, the others are taken back. `askMeaning` is 「看中文」:
 * a review gives the Japanese alone, as the shop does, until asked.
 */
@Composable
internal fun StageSlips(
    replies: List<StageReply>,
    language: UiLanguage,
    missed: Set<String>,
    told: StageReply?,
    given: StageReply?,
    showsMeaning: Boolean,
    askMeaning: (() -> Unit)?,
    choose: (StageReply) -> Unit,
) {
    val gap = if (LocalStageIsShort.current) 6.dp else 8.dp
    val leave = if (rememberReduceMotion()) ExitTransition.None else fadeOut(TujiMotion.ease(TujiMotion.D2)) + shrinkVertically(TujiMotion.ease(TujiMotion.D2))
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.End) {
        AnimatedVisibility(askMeaning != null, enter = EnterTransition.None, exit = leave) { MeaningTab { askMeaning?.invoke() } }
        replies.forEachIndexed { index, reply ->
            AnimatedVisibility(given == null || given.id == reply.id, enter = EnterTransition.None, exit = leave) {
                val isMissed = reply.id in missed
                val under = when {
                    told?.id == reply.id -> reply.result.resolved(language)
                    reply.isSpoken && showsMeaning -> reply.prompt(language)
                    else -> null
                }
                StageSlip(
                    if (reply.isSpoken) reply.text else reply.prompt(language),
                    under,
                    isMissed,
                    onClick = { choose(reply) }.takeIf { given == null && !isMissed },
                    modifier = Modifier.padding(top = if (index == 0) 0.dp else gap),
                )
            }
        }
    }
}

/** 「看中文」 on the first slip's top edge; what it can be pressed by reaches up. */
@Composable
private fun MeaningTab(onClick: () -> Unit) {
    Box(
        Modifier.padding(end = 12.dp).tujiClickable(onClick = onClick).defaultMinSize(minHeight = 44.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(Modifier.background(TujiColor.Ink).defaultMinSize(minHeight = 30.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.scene_show_meaning), style = TujiType.label.leading(18), color = TujiColor.Paper)
        }
    }
}

@Composable
private fun StageSlip(words: String, under: String?, isMissed: Boolean, onClick: (() -> Unit)?, modifier: Modifier) {
    val isShort = LocalStageIsShort.current
    val wrong = stringResource(R.string.scene_answered_wrong)
    Row(
        modifier
            .fillMaxWidth()
            .background(if (isMissed) TujiColor.Paper2 else TujiColor.Paper)
            .border(1.5.dp, if (isMissed) TujiColor.Ink3 else TujiColor.Ink)
            // One that can no longer be pressed is still read out, and not as a button.
            .then(if (onClick != null) Modifier.tujiClickable(onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { if (isMissed) stateDescription = wrong }
            .defaultMinSize(minHeight = if (isShort) 52.dp else 56.dp)
            .padding(horizontal = TujiSpace.S3, vertical = if (isShort) 6.dp else TujiSpace.S2),
        horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(words, style = TujiType.h3.leading(if (isShort) 22 else 24), color = if (isMissed) TujiColor.Ink2 else TujiColor.Ink)
            under?.let { Text(it, style = TujiType.headwordRuby(13.sp).leading(16), color = TujiColor.Ink2) }
        }
        if (isMissed) StageWrong()
    }
}

/** ✕ 不對, on what was tried. */
@Composable
internal fun StageWrong() {
    Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(TujiSpace.S1), verticalAlignment = Alignment.CenterVertically) {
        TujiGlyph.Close(size = 13.dp, tint = TujiColor.AlertDeep)
        Text(stringResource(R.string.scene_wrong), style = TujiType.label.leading(18), color = TujiColor.AlertDeep, maxLines = 1)
    }
}

/** A slip the shop hands over. The Japanese is the paper's own. */
@Composable
internal fun StageCardView(card: StageCard, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(TujiColor.Paper)
            .border(1.5.dp, TujiColor.Ink)
            .defaultMinSize(minWidth = 180.dp)
            .padding(12.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(TujiSpace.S1),
    ) {
        Text(card.title, style = TujiType.label.leading(18), color = TujiColor.Ink2)
        card.lines.forEach { Text(it, style = TujiType.bodySmStrong.leading(20).copy(fontFeatureSettings = "tnum"), color = TujiColor.Ink) }
    }
}
