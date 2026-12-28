package app.tuji.android.scenes

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints

/**
 * The first of `choices` with room for all of it, across or down, or the last
 * when none has (SwiftUI's `ViewThatFits`). `within` is the height to fit,
 * where that is less than the layout may grow to.
 */
@Composable
internal fun FirstThatFits(
    along: Orientation,
    vararg choices: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    within: Int = Constraints.Infinity,
) {
    Layout(
        content = { choices.forEach { choice -> Box { choice() } } },
        modifier = modifier,
        measurePolicy = FirstThatFitsPolicy(along, within),
    )
}

private data class FirstThatFitsPolicy(val along: Orientation, val within: Int) : MeasurePolicy {
    private fun <T : IntrinsicMeasurable> pick(choices: List<T>, width: Int, height: Int): T = choices.dropLast(1).firstOrNull {
        when (along) {
            Orientation.Horizontal -> it.maxIntrinsicWidth(Constraints.Infinity) <= width
            Orientation.Vertical -> it.minIntrinsicHeight(width) <= minOf(height, within)
        }
    } ?: choices.last()

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val chosen = pick(measurables, constraints.maxWidth, constraints.maxHeight).measure(constraints)
        return layout(chosen.width, chosen.height) { chosen.place(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) =
        measurables.last().minIntrinsicWidth(height)

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) =
        measurables.first().maxIntrinsicWidth(height)

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) =
        pick(measurables, width, Constraints.Infinity).minIntrinsicHeight(width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) =
        pick(measurables, width, Constraints.Infinity).maxIntrinsicHeight(width)
}
