package app.tuji.android.core.scenes

import kotlin.math.ceil
import kotlin.math.floor

/** A rectangle on the screen, in dp. */
data class StageRect(val left: Float, val top: Float, val width: Float, val height: Float) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
    val centerX: Float get() = left + width / 2f
}

/**
 * Where a 場面's photo goes on a phone, and where its counter ends up
 * (tuji-ios `StageLayout`). Everything is in dp.
 *
 * One photo carries a visit from the door to the goodbye. It is drawn at one
 * size for the phone, wider than the screen and taller than what shows. At the
 * counter, the counter's back edge keeps one distance above the words: room on
 * it for the replies, and a face above it.
 */
data class StageLayout(
    /** The whole photo as drawn, in the space it is given. Parts of it are off the screen, or under the words. */
    val photo: StageRect,
    /** Moira, from the top of her head down to the counter. Null with no counter to stand behind, or no room for a face. */
    val figure: StageRect?,
) {
    data class Screen(
        /** The whole screen, status and navigation bars included. */
        val width: Float,
        val height: Float,
        /** The status bar's height, which the photo starts below. */
        val top: Float,
    ) {
        /** A small phone, or a larger one with its display size turned up. */
        val isShort: Boolean get() = height < 700f
    }

    /**
     * Whether something on the counter, `top` being where it starts, covers
     * only part of the paw she points with. What is left of it reads as a
     * stray white shape.
     */
    fun splitsPaw(top: Float): Boolean =
        figure != null && top < figure.bottom && top > figure.bottom - 0.15f * figure.height

    /** A place in the photo, given as fractions of it. */
    fun x(fraction: Float): Float = photo.left + fraction * photo.width
    fun y(fraction: Float): Float = photo.top + fraction * photo.height

    /** The sizes one phone gives everything. */
    private class Scale(width: Float, figure: Float, covering: Float) {
        /** The widest she can be and keep her head clear of the top. */
        val figure = minOf(0.5725f * width, figure)

        /**
         * As wide as she needs to look her size beside a till, and as tall as
         * the photo has to be to fill `covering`; in whole dp so that no edge
         * of it falls short.
         */
        val width = ceil(maxOf(1.12f * width, this.figure / 0.45f, covering / 1.5f) / 2f) * 2f
        val height = this.width * 1.5f
    }

    companion object {
        /** How tall the part of her above the counter is for its width: the head and the start of the chest. */
        const val ASPECT = 0.8f

        /**
         * At the counter, in the space under the status bar. `words` is the
         * height of the box under the photo, down to the bottom of the screen.
         */
        fun counter(backdrop: StageBackdrop, screen: Screen, words: Float): StageLayout {
            val shown = screen.height - words - screen.top
            // From the counter's back edge down to the words: three replies.
            val reach = maxOf(0.238f * screen.height, 205f)
            val scale = Scale(screen.width, figure = shown - reach - 64f, covering = shown)
            val top = backdrop.counterEdge?.let { edge ->
                // As far as the photo's own top and bottom allow.
                minOf(maxOf(shown - reach - edge * scale.height, shown - scale.height), 0f)
            } ?: maxOf(shown - scale.height, 0f)
            return place(backdrop, scale, top, screen.width)
        }

        /** At the door: the photo as wide as it is at the counter, as much of it as `height` shows. */
        fun door(backdrop: StageBackdrop, width: Float, height: Float): StageLayout {
            val counter = 0.8f * height
            val scale = Scale(width, figure = (counter - 64f) / ASPECT, covering = height)
            val top = backdrop.counterEdge?.let { edge ->
                maxOf(height - scale.height, minOf(0f, counter - edge * scale.height))
            } ?: maxOf(height - scale.height, -0.08f * scale.height)
            return place(backdrop, scale, top, width)
        }

        private fun place(backdrop: StageBackdrop, scale: Scale, top: Float, width: Float): StageLayout {
            val edge = backdrop.counterEdge
            // She stands left of the middle; with nobody there, what the photo is about goes in the middle.
            val left = if (edge != null) 0.355f * width - backdrop.clerkX * scale.width else 0.5f * width - backdrop.focusX * scale.width
            val photo = StageRect(floor(left.coerceIn(width - scale.width, 0f)), floor(top), scale.width, scale.height)
            if (edge == null || scale.figure < 100f) return StageLayout(photo, null)
            val height = scale.figure * ASPECT
            return StageLayout(
                photo,
                StageRect(
                    left = photo.left + backdrop.clerkX * photo.width - scale.figure / 2f,
                    top = photo.top + edge * photo.height - height,
                    width = scale.figure,
                    height = height,
                ),
            )
        }
    }
}
