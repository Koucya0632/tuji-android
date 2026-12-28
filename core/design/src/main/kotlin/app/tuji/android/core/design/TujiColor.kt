package app.tuji.android.core.design

import androidx.compose.ui.graphics.Color

/**
 * Color tokens — 紙與墨 (Paper & Ink). Ported 1:1 from
 * `tuji-ios/Tuji/Core/Theme/TujiColor.swift`; the hex values are the same
 * numbers, and this is the only file in the app allowed to spell one.
 *
 * The system has exactly six meanings, and every colour belongs to one of them.
 * A colour that cannot be written into one of these sentences does not enter
 * the system:
 *
 *   紙 (paper) — the ground. Three steps, expressing region hierarchy.
 *   墨 (ink)   — text, and "this one is selected / this one is primary".
 *   品牌 (brand) — Tuji's identity. Yellow is primary; cocoa is the supporting ground.
 *   現在 (current) — Where the next step is, where you are, what is running.
 *   積累 (accumulation) — Mastery, completion, learned, published, streak.
 *   alert      — errors and destructive actions.
 *
 * Depth is expressed by changing the ground, never by shadow — there is no
 * shadow token. Focus and selection use [TujiBorder] widths instead, which on
 * Android also means never reaching for Material's `elevation`.
 */
object TujiColor {
    // 紙 — carries every "region" signal

    /** App background. The default ground for all content. */
    val Paper = Color(0xFFFBF7EF)

    /** Secondary region: pressed state, input field, skeleton, unselected chip, image container. */
    val Paper2 = Color(0xFFF2ECE0)

    /** Tertiary: disabled ground, lowest heatmap step, progress track. */
    val Paper3 = Color(0xFFE5DCCB)

    // 墨 — text and the only depth layer

    /** Primary text **and** dark-block ground. One role, not two. */
    val Ink = Color(0xFF191512)

    /** Secondary text; tappable text that is not selected. */
    val Ink2 = Color(0xFF4A4239)

    /** Tertiary text, captions, placeholders, disabled text. */
    val Ink3 = Color(0xFF8A8073)

    /** The only line. 1dp, for list separators and the scrolled nav bar underline. */
    val Rule = Color(0xFFD9D0C0)

    // 品牌 — identity, independent from UI state

    /**
     * Tuji's primary brand colour, taken from the mascot's eyes. Brand surfaces
     * and the app's primary action share this value today, but use different
     * semantic tokens so either can evolve without recolouring the other.
     */
    val BrandPrimary = Color(0xFFF5C84B)
    val BrandPrimaryPressed = Color(0xFFC79A1E)

    /** Warm supporting brand ground, shared with the app icon background. */
    val BrandSecondary = Color(0xFF59483D)

    // 現在 — current focus and action

    /** Selected tab indicator, active progress, check mark, focus ring and search hit. */
    val Current = BrandPrimary

    /** Pressed state for current-coloured elements; text under 16sp on a current ground. */
    val CurrentDeep = BrandPrimaryPressed

    // 積累 — learned value, not brand identity

    /**
     * Means only 你的積累 — never a generic button, nav, link or heading. A
     * screen with no accumulation colour means the user has accumulated nothing
     * here yet, which is the correct thing to show.
     */
    val Accumulation = Color(0xFF5A718A)

    /** High mastery ground; text on the soft accumulation ground. */
    val AccumulationDeep = Color(0xFF40566D)

    /** Low mastery ground, and the accumulation signal on ink surfaces. */
    val AccumulationSoft = Color(0xFFDDE5EC)

    // 警示

    /** Errors, deletion, destructive actions, review rejection. */
    val Alert = Color(0xFFD8452B)

    /** [Alert] as small text on paper, where the lighter one is hard to read. */
    val AlertDeep = Color(0xFFB5341D)

    // 遮罩

    /** Behind sheets and dialogs. */
    val Scrim = Color(0xFF191512).copy(alpha = 0.4f)

    // 旅遊地圖
    //
    // A travel map is a drawn place, like the 場面 machines: its sea and its
    // regions are the picture, not UI state, so they sit outside the six
    // meanings. Nothing but a travel map uses them.

    /** The sea on a country map; water on a city map. */
    val MapSea = Color(0xFFC9E0E6)

    /** Names written on water. */
    val MapSeaInk = Color(0xFF2F5866)

    /** Rivers on a city map, a shade deeper than the sea so a thin line reads. */
    val MapRiver = Color(0xFF9CC9D6)

    /** One colour per region, in the order the server's `tone` counts. A region with nothing open is [Paper3]. */
    val MapTones = listOf(
        Color(0xFFA9D69B), Color(0xFFF4A9B8), Color(0xFFF28C6B),
        Color(0xFFCFDD8A), Color(0xFFF5C84B), Color(0xFF8ED1C0),
        Color(0xFFC3A6E0), Color(0xFF8DB5EE), Color(0xFFF6B89A),
    )

    /** A region's colour; an older server sends no tone, and gets the brand's. */
    fun mapTone(tone: Int?): Color = if (tone == null) BrandPrimary else MapTones[Math.floorMod(tone, MapTones.size)]

    /**
     * What a ground becomes under the finger.
     *
     * Depth is a change of ground, so "pressed" is not a new colour — it is the
     * next step down the ladder the ground already belongs to, and both steps
     * are already named above: 紙2 is *the* pressed step for paper, 瞳黃深 for
     * anything current-coloured.
     *
     * One function because the rule was being spelled out at every control that
     * wanted it, and a rule written four times is a rule that will be four
     * different rules by the next screen. Anything unnamed comes back
     * unchanged: a ground with no step below it should not invent one.
     */
    fun pressed(ground: Color): Color = when (ground) {
        Paper -> Paper2
        Paper2 -> Paper3
        Current -> CurrentDeep
        else -> ground
    }
}
