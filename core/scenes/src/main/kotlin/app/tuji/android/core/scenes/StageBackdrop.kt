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
 * `{"focus":[x,y],"spots":[[x,y]],"propWidth":n,"cardSpot"?:[x,y],"counterEdge"?:n}`.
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
) {
    companion object {
        private fun counter(x: Float, y: Float, edge: Float? = null) = StageBackdrop(x, y - 0.06f, listOf(x to y), 0.24f, x to y, edge)

        private val table = mapOf(
            "bg-konbini-register" to StageBackdrop(0.5f, 0.66f, listOf(0.43f to 0.71f, 0.76f to 0.8f, 0.17f to 0.76f), 0.28f, 0.5f to 0.72f, counterEdge = 0.55f),
            "story-restaurant-dining" to StageBackdrop(0.74f, 0.45f, listOf(0.8f to 0.425f), 0.12f, 0.5f to 0.72f),
            "story-restaurant-checkout" to StageBackdrop(0.8f, 0.45f, listOf(0.86f to 0.392f), 0.075f, 0.5f to 0.72f),
            "story-restaurant-entrance" to StageBackdrop(0.5f, 0.45f, listOf(0.83f to 0.41f), 0.1f, 0.5f to 0.72f),
            "scene-bg-ramen-shop" to counter(0.68f, 0.74f),
            "scene-bg-hotel-check-in" to counter(0.53f, 0.58f, 0.46f),
            "scene-bg-taxi" to counter(0.5f, 0.78f),
            "scene-bg-fast-food" to counter(0.72f, 0.75f),
            "scene-bg-ryokan" to counter(0.52f, 0.67f, 0.58f),
            "scene-bg-cafe" to counter(0.5f, 0.68f, 0.46f),
            "scene-bg-izakaya" to counter(0.49f, 0.68f, 0.47f),
            "scene-bg-conveyor-sushi" to counter(0.48f, 0.72f, 0.60f),
            "scene-bg-station-ticket-office" to counter(0.49f, 0.63f, 0.54f),
            "scene-bg-airport-check-in" to counter(0.49f, 0.7f, 0.43f),
            "scene-bg-car-rental" to counter(0.49f, 0.62f, 0.65f),
            "scene-bg-drugstore-checkout" to counter(0.49f, 0.68f, 0.52f),
            "scene-bg-clothing-store" to counter(0.54f, 0.73f),
            "scene-bg-electronics-store" to counter(0.47f, 0.69f, 0.56f),
            "scene-bg-department-tax-refund" to counter(0.5f, 0.72f, 0.53f),
            "scene-bg-post-office" to counter(0.58f, 0.7f, 0.58f),
            "scene-bg-hair-salon" to counter(0.49f, 0.69f, 0.65f),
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
            ),
        )
    }
}
