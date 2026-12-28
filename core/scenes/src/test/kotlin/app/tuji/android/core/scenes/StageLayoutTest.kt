package app.tuji.android.core.scenes

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where a 場面's photo and its counter end up, over every photo the app ships, as tuji-ios's `StageLayoutTests` holds it. */
class StageLayoutTest {
    /** From the smallest phone Android 10 still runs on to the largest, in dp. The small ones also cover a larger display size. */
    private val screens = listOf(
        StageLayout.Screen(320f, 569f, 24f),
        StageLayout.Screen(320f, 693f, 47f),
        StageLayout.Screen(360f, 640f, 24f),
        StageLayout.Screen(360f, 780f, 32f),
        StageLayout.Screen(393f, 851f, 40f),
        StageLayout.Screen(402f, 874f, 62f),
        StageLayout.Screen(412f, 915f, 48f),
        StageLayout.Screen(448f, 998f, 52f),
    )

    private val photos = listOf(
        "bg-konbini-register", "story-restaurant-dining", "story-restaurant-checkout", "scene-bg-ramen-shop",
        "scene-bg-hotel-check-in", "scene-bg-taxi", "scene-bg-fast-food", "scene-bg-ryokan", "scene-bg-cafe",
        "scene-bg-izakaya", "scene-bg-conveyor-sushi", "scene-bg-station-ticket-office", "scene-bg-airport-check-in",
        "scene-bg-car-rental", "scene-bg-drugstore-checkout", "scene-bg-clothing-store", "scene-bg-electronics-store",
        "scene-bg-department-tax-refund", "scene-bg-post-office", "scene-bg-hair-salon", "story-restaurant-entrance",
    )

    private fun each(test: (String, StageLayout.Screen) -> Unit) = photos.forEach { name -> screens.forEach { test(name, it) } }

    @Test fun `at the counter the photo reaches from the status bar to the words`() = each { name, screen ->
        for (words in listOf(186f, 206f, 226f, 246f)) {
            val photo = StageLayout.counter(StageBackdrop.named(name), screen, words).photo
            val case = "$name $screen $words"
            assertTrue(case, photo.left <= 0f && photo.right >= screen.width)
            assertTrue(case, photo.top <= 0f && photo.bottom >= screen.height - screen.top - words - 1f)
            assertTrue(case, abs(photo.height - photo.width * 1.5f) < 0.01f)
        }
    }

    @Test fun `at the door the photo fills its space`() = each { name, screen ->
        for (height in listOf(160f, 259f, 390f, 472f)) {
            val photo = StageLayout.door(StageBackdrop.named(name), screen.width, height).photo
            val case = "$name $screen $height"
            assertTrue(case, photo.left <= 0f && photo.right >= screen.width)
            assertTrue(case, photo.top <= 0f && photo.bottom >= height - 1f)
        }
    }

    /** Three replies lie on the counter, and the buttons in the top corners stay clear of her. */
    @Test fun `she stands at the counter with room for the replies and the buttons`() = each { name, screen ->
        val backdrop = StageBackdrop.named(name)
        val layout = StageLayout.counter(backdrop, screen, 226f)
        val case = "$name $screen"
        val edge = backdrop.counterEdge
        val figure = layout.figure
        when {
            edge == null -> assertNull(case, figure)
            figure == null -> assertTrue("$case: only a short phone has no room for her", screen.isShort)
            else -> {
                assertEquals(case, layout.y(edge), figure.bottom, 0.5f)
                assertTrue(case, figure.width >= 100f)
                assertEquals(case, figure.width * StageLayout.ASPECT, figure.height, 0.01f)
                assertTrue(case, figure.top >= 60f)
                assertTrue(case, figure.centerX > 0f && figure.centerX < screen.width)
            }
        }
    }

    @Test fun `her paw is split only by something that stops halfway down it`() {
        val screen = StageLayout.Screen(402f, 874f, 62f)
        val layout = StageLayout.counter(StageBackdrop.named("scene-bg-hotel-check-in"), screen, 226f)
        val figure = layout.figure!!
        assertTrue(layout.splitsPaw(figure.bottom - 10f))
        assertFalse(layout.splitsPaw(figure.bottom))
        assertFalse(layout.splitsPaw(figure.top + figure.height / 2f))
        assertFalse(StageLayout.counter(StageBackdrop.named("scene-bg-taxi"), screen, 226f).splitsPaw(300f))
    }

    /** As far as each photo goes: one with little above its counter starts at the status bar and leaves the counter a little higher. */
    @Test fun `the counter keeps its place for every shop`() {
        val screen = StageLayout.Screen(402f, 874f, 62f)
        photos.forEach { name ->
            val backdrop = StageBackdrop.named(name)
            val edge = backdrop.counterEdge ?: return@forEach
            val back = StageLayout.counter(backdrop, screen, 226f).y(edge)
            assertTrue("$name $back", back in 352f..379f)
        }
    }

    /** What the drawings of the two iPhones say, so the two apps cannot drift apart. */
    @Test fun `the sizes are the ones on iOS`() {
        val konbini = StageBackdrop.named("bg-konbini-register")
        fun figure(width: Float, height: Float, top: Float, words: Float) =
            StageLayout.counter(konbini, StageLayout.Screen(width, height, top), words).let { it.photo.width to it.figure?.width }
        assertEquals(512f, figure(402f, 874f, 62f, 226f).first, 0f)
        assertEquals(230f, figure(402f, 874f, 62f, 226f).second!!, 0.5f)
        assertEquals(560f, figure(440f, 956f, 62f, 226f).first, 0f)
        assertEquals(252f, figure(440f, 956f, 62f, 226f).second!!, 0.5f)
        assertEquals(420f, figure(375f, 667f, 20f, 200f).first, 0f)
        assertNotNull(figure(375f, 667f, 20f, 200f).second)
    }
}
