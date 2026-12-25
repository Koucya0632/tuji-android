package app.tuji.android.core.scenes

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Where things sit in one background photo, as fractions of its size
 * (tuji-ios `StageBackdrop`). The photos the app ships are in the table; a
 * downloaded one brings its own, written as
 * `{"focus":[x,y],"spots":[[x,y]],"propWidth":n,"cardSpot"?:[x,y],"counterEdge"?:n,"clerkX"?:n,"front"?:[[x,y]]}`.
 */
@Serializable(with = StageBackdrop.Wire::class)
data class StageBackdrop(
    val focusX: Float,
    val focusY: Float,
    val spots: List<Pair<Float, Float>>,
    val propWidth: Float,
    val card: Pair<Float, Float> = 0.5f to 0.72f,
    /**
     * Where the counter's back edge meets what is behind it, as a fraction of
     * the photo's height: someone standing behind the counter shows above this
     * line and is hidden below it. Not the prop spot, which is mid-counter —
     * cropping there slices her in half. null: no counter to stand behind (a
     * kiosk, a table), so nobody is cropped. Measured on iOS; the photos are the
     * same files.
     */
    val counterEdge: Float? = null,
    /** Where they stand, across the photo: clear of what is on the counter. */
    val clerkX: Float = 0.4f,
    /** The outline of what stands on the counter in front of them (a till, a scanner), drawn over them. Empty: nothing does. */
    val front: List<Pair<Float, Float>> = emptyList(),
) {
    /** The lowest point of what stands on the counter. */
    fun lowest(props: Int, card: Boolean): Float = maxOf(
        (counterEdge ?: 0f) + 0.1f,
        spots.take(props).maxOfOrNull { it.second + propWidth * 0.27f } ?: 0f,
        if (card) slipSpot.second + 0.1f else 0f,
    )

    /** Where the slip lies with someone behind the counter: on it, not over them. */
    val slipSpot: Pair<Float, Float> get() = card.first to maxOf(card.second, (counterEdge ?: 0f) + 0.11f)

    companion object {
        private fun counter(x: Float, y: Float, edge: Float? = null, clerk: Float = 0.4f) =
            StageBackdrop(x, y - 0.06f, listOf(x to y), 0.24f, x to y, edge, clerk)

        /** The scanner, the screen and the counter they stand on. */
        private val konbiniFront = listOf(
            0f to 0.558f, 0.269f to 0.558f, 0.266f to 0.482f, 0.23f to 0.473f, 0.214f to 0.455f, 0.225f to 0.426f, 0.26f to 0.413f,
            0.32f to 0.412f, 0.35f to 0.43f, 0.356f to 0.45f, 0.345f to 0.47f, 0.333f to 0.482f, 0.338f to 0.558f, 0.698f to 0.558f,
            0.702f to 0.518f, 0.628f to 0.516f, 0.608f to 0.498f, 0.582f to 0.25f, 0.593f to 0.24f, 1f to 0.24f, 1f to 1f, 0f to 1f,
        )

        private val table = mapOf(
            "bg-konbini-register" to StageBackdrop(0.5f, 0.66f, listOf(0.43f to 0.7f, 0.8f to 0.67f, 0.17f to 0.7f), 0.28f, 0.5f to 0.72f, counterEdge = 0.558f, front = konbiniFront),
            "story-restaurant-dining" to StageBackdrop(0.74f, 0.45f, listOf(0.8f to 0.425f), 0.12f, 0.5f to 0.72f),
            "story-restaurant-checkout" to StageBackdrop(0.8f, 0.45f, listOf(0.86f to 0.392f), 0.075f, 0.5f to 0.72f),
            "story-restaurant-entrance" to StageBackdrop(0.5f, 0.45f, listOf(0.83f to 0.41f), 0.1f, 0.5f to 0.72f),
            "scene-bg-ramen-shop" to counter(0.68f, 0.74f),
            "scene-bg-hotel-check-in" to counter(0.53f, 0.58f, 0.485f),
            "scene-bg-taxi" to counter(0.5f, 0.78f),
            "scene-bg-fast-food" to counter(0.72f, 0.75f),
            "scene-bg-ryokan" to counter(0.52f, 0.67f, 0.58f),
            "scene-bg-cafe" to counter(0.5f, 0.68f, 0.46f, clerk = 0.62f),
            "scene-bg-izakaya" to counter(0.49f, 0.68f, 0.47f),
            "scene-bg-conveyor-sushi" to counter(0.48f, 0.72f, 0.60f, clerk = 0.58f),
            "scene-bg-station-ticket-office" to counter(0.49f, 0.63f, 0.54f),
            "scene-bg-airport-check-in" to counter(0.49f, 0.7f, 0.465f),
            "scene-bg-car-rental" to counter(0.49f, 0.62f, 0.65f),
            "scene-bg-drugstore-checkout" to counter(0.49f, 0.68f, 0.52f),
            "scene-bg-clothing-store" to counter(0.54f, 0.73f),
            "scene-bg-electronics-store" to counter(0.47f, 0.69f, 0.56f),
            "scene-bg-department-tax-refund" to counter(0.5f, 0.72f, 0.53f),
            "scene-bg-post-office" to counter(0.58f, 0.7f, 0.557f, clerk = 0.42f),
            "scene-bg-hair-salon" to counter(0.49f, 0.69f, 0.595f),
        )

        fun named(name: String) = table[name] ?: StageBackdrop(0.5f, 0.5f, listOf(0.5f to 0.8f), 0.25f, 0.5f to 0.72f)
    }

    @Serializable
    private class Written(
        val focus: List<Float>,
        val spots: List<List<Float>>,
        val propWidth: Float,
        val cardSpot: List<Float>? = null,
        val counterEdge: Float? = null,
        val clerkX: Float? = null,
        val front: List<List<Float>>? = null,
    )

    internal object Wire : KSerializer<StageBackdrop> {
        override val descriptor: SerialDescriptor = Written.serializer().descriptor

        override fun deserialize(decoder: Decoder): StageBackdrop {
            val written = decoder.decodeSerializableValue(Written.serializer())
            require(written.spots.isNotEmpty()) { "a photo needs at least one place for a prop" }
            fun point(values: List<Float>): Pair<Float, Float> {
                require(values.size == 2) { "a point is [x, y], not $values" }
                return values[0] to values[1]
            }
            return StageBackdrop(
                focusX = point(written.focus).first,
                focusY = point(written.focus).second,
                spots = written.spots.map(::point),
                propWidth = written.propWidth,
                card = written.cardSpot?.let(::point) ?: (0.5f to 0.72f),
                counterEdge = written.counterEdge,
                clerkX = written.clerkX ?: 0.4f,
                front = written.front.orEmpty().map(::point),
            )
        }

        override fun serialize(encoder: Encoder, value: StageBackdrop) = encoder.encodeSerializableValue(
            Written.serializer(),
            Written(
                focus = listOf(value.focusX, value.focusY),
                spots = value.spots.map { listOf(it.first, it.second) },
                propWidth = value.propWidth,
                cardSpot = listOf(value.card.first, value.card.second),
                counterEdge = value.counterEdge,
                clerkX = value.clerkX,
                front = value.front.map { listOf(it.first, it.second) },
            ),
        )
    }
}
