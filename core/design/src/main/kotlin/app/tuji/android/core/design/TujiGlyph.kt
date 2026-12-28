package app.tuji.android.core.design

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The two glyphs 聽句 needs, drawn rather than imported.
 *
 * `material-icons-extended` is ~30 MB of vector functions to pull in for two
 * shapes, and its icons are Material's line weight rather than this app's. Both
 * of these are a handful of path commands, they scale with Dynamic Type because
 * the caller passes a size, and they take the ink colour like any other mark on
 * the paper.
 */
object TujiGlyph {

    /** A speaker with two waves — 再聽一次. */
    @Composable
    fun Speaker(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val h = this.size.height
            val stroke = w * 0.09f

            // The body and cone as one filled path.
            val body = Path().apply {
                moveTo(w * 0.06f, h * 0.36f)
                lineTo(w * 0.24f, h * 0.36f)
                lineTo(w * 0.46f, h * 0.16f)
                lineTo(w * 0.46f, h * 0.84f)
                lineTo(w * 0.24f, h * 0.64f)
                lineTo(w * 0.06f, h * 0.64f)
                close()
            }
            drawPath(body, tint)

            // Two arcs, the outer one wider: a single arc reads as a bracket.
            listOf(0.62f to 0.30f, 0.80f to 0.46f).forEach { (right, spread) ->
                drawArc(
                    color = tint,
                    startAngle = -55f,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = Offset(w * (right - spread), h * (0.5f - spread)),
                    size = Size(w * spread * 2f, h * spread * 2f),
                    style = Stroke(width = stroke),
                )
            }
        }
    }

    /** A cross — leave, dismiss, close. */
    @Composable
    fun Close(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val h = this.size.height
            val stroke = w * 0.11f
            val inset = w * 0.18f
            drawLine(tint, Offset(inset, inset), Offset(w - inset, h - inset), stroke)
            drawLine(tint, Offset(w - inset, inset), Offset(inset, h - inset), stroke)
        }
    }

    /** Three dots — 更多. */
    @Composable
    fun More(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val r = w * 0.075f
            listOf(0.22f, 0.5f, 0.78f).forEach { x ->
                drawCircle(tint, radius = r, center = Offset(w * x, this.size.height / 2f))
            }
        }
    }

    /**
     * An eye — 顯示例句, and the 顯示／隱藏密碼 toggle.
     *
     * [crossed] draws the slash that means "hidden": **the state the button
     * will switch _to_ is the one the icon shows**, which is the pairing iOS
     * makes with `eye` / `eye.slash`.
     *
     * One function rather than two marks. The password field's eye and 聽句's
     * eye are the same affordance — "let me look at what is being kept from
     * me" — and a second drawing of it is a second set of curves to keep in
     * step with the first.
     */
    @Composable
    fun Eye(
        size: Dp = 20.dp,
        tint: Color = TujiColor.Ink2,
        modifier: Modifier = Modifier,
        crossed: Boolean = false,
    ) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val h = this.size.height
            val stroke = w * 0.09f

            // Two mirrored quadratic curves make the lens. Drawn as an outline
            // so the pupil inside it stays legible at 20dp.
            val lens = Path().apply {
                moveTo(w * 0.06f, h * 0.5f)
                quadraticTo(w * 0.5f, h * 0.10f, w * 0.94f, h * 0.5f)
                quadraticTo(w * 0.5f, h * 0.90f, w * 0.06f, h * 0.5f)
                close()
            }
            drawPath(lens, tint, style = Stroke(width = stroke))
            drawCircle(tint, radius = w * 0.15f, center = Rect(Offset.Zero, this.size).center)
            if (crossed) {
                drawLine(
                    tint,
                    Offset(w * 0.14f, h * 0.12f),
                    Offset(w * 0.86f, h * 0.88f),
                    stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
    }

    /**
     * 設定.
     *
     * Eight teeth on a ring, drawn rather than shipped as an asset — the same
     * 2dp round-cap stroke every other mark here uses, so it does not arrive
     * looking like it came from another app's icon set.
     */
    @Composable
    fun Gear(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.09f
            val centre = Rect(Offset.Zero, this.size).center
            val ring = w * 0.30f
            drawCircle(tint, radius = ring, center = centre, style = Stroke(width = stroke))
            // Teeth as spokes from the ring outward. A ring plus spokes reads
            // as a gear at 20dp where a toothed silhouette turns to mush.
            repeat(TEETH) { i ->
                val angle = (2.0 * Math.PI / TEETH) * i
                val dx = kotlin.math.cos(angle).toFloat()
                val dy = kotlin.math.sin(angle).toFloat()
                drawLine(
                    color = tint,
                    start = Offset(centre.x + dx * ring, centre.y + dy * ring),
                    end = Offset(centre.x + dx * w * 0.44f, centre.y + dy * w * 0.44f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
    }

    /**
     * AI 在做事 — SF Symbols' `sparkles`, drawn.
     *
     * One large four-pointed star with two smaller ones tucked around it. The
     * concave sides are what separate a sparkle from a plus sign: each arm is
     * a quadratic curve pulled towards the centre, not a straight spike.
     *
     * [phases] fades the three stars independently, which is the shape of
     * iOS's `.variableColor.iterative.nonReversing` — the large one is index 0.
     */
    @Composable
    fun Sparkles(
        size: Dp = 20.dp,
        tint: Color = TujiColor.Ink,
        modifier: Modifier = Modifier,
        phases: (Int) -> Float = { 1f },
    ) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            fun star(cx: Float, cy: Float, r: Float, alpha: Float) {
                val path = Path()
                val waist = r * 0.26f
                path.moveTo(cx, cy - r)
                path.quadraticTo(cx + waist, cy - waist, cx + r, cy)
                path.quadraticTo(cx + waist, cy + waist, cx, cy + r)
                path.quadraticTo(cx - waist, cy + waist, cx - r, cy)
                path.quadraticTo(cx - waist, cy - waist, cx, cy - r)
                path.close()
                drawPath(path, tint, alpha = alpha)
            }
            star(w * 0.42f, w * 0.44f, w * 0.34f, phases(0))
            star(w * 0.82f, w * 0.20f, w * 0.16f, phases(1))
            star(w * 0.80f, w * 0.74f, w * 0.13f, phases(2))
        }
    }

    /** 刪除 — SF Symbols' `trash`, drawn: a lid, a handle, and a tapered can. */
    @Composable
    fun Trash(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            // Lid.
            drawLine(
                tint,
                Offset(w * 0.14f, w * 0.26f),
                Offset(w * 0.86f, w * 0.26f),
                strokeWidth = w * 0.10f,
                cap = StrokeCap.Round,
            )
            // Handle.
            val handle = Path()
            handle.moveTo(w * 0.38f, w * 0.26f)
            handle.lineTo(w * 0.40f, w * 0.13f)
            handle.lineTo(w * 0.60f, w * 0.13f)
            handle.lineTo(w * 0.62f, w * 0.26f)
            drawPath(handle, tint, style = stroke)
            // Can, narrower at the foot.
            val can = Path()
            can.moveTo(w * 0.24f, w * 0.26f)
            can.lineTo(w * 0.31f, w * 0.88f)
            can.lineTo(w * 0.69f, w * 0.88f)
            can.lineTo(w * 0.76f, w * 0.26f)
            drawPath(can, tint, style = stroke)
        }
    }

    /** 重試 — a circular arrow, open at the top with a head on the right. */
    @Composable
    fun Refresh(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.10f
            drawArc(
                color = tint,
                startAngle = -50f,
                sweepAngle = 300f,
                useCenter = false,
                topLeft = Offset(stroke, stroke),
                size = Size(w - stroke * 2f, w - stroke * 2f),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            // The head, on the open end. Two strokes rather than a filled
            // triangle, so it keeps the same weight as the arc it ends.
            val tip = Offset(w * 0.82f, w * 0.26f)
            drawLine(tint, tip, Offset(w * 0.62f, w * 0.24f), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(tint, tip, Offset(w * 0.84f, w * 0.05f), strokeWidth = stroke, cap = StrokeCap.Round)
        }
    }

    /** 警示 — a triangle with a bar and a dot, for a dead end. */
    @Composable
    fun Warning(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.10f
            val path = Path()
            path.moveTo(w * 0.5f, w * 0.12f)
            path.lineTo(w * 0.94f, w * 0.86f)
            path.lineTo(w * 0.06f, w * 0.86f)
            path.close()
            drawPath(path, tint, style = Stroke(width = stroke, join = StrokeJoin.Round))
            drawLine(
                tint,
                Offset(w * 0.5f, w * 0.40f),
                Offset(w * 0.5f, w * 0.60f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawCircle(tint, radius = stroke * 0.6f, center = Offset(w * 0.5f, w * 0.73f))
        }
    }

    /**
     * Four everyday things, for the intro's picture grid.
     *
     * iOS draws these as SF Symbols and says in its own comment that they are
     * placeholders until the real tiles land. There is no SF Symbols here, so
     * they are drawn like every other mark in this file — same subjects
     * (fork, cup, leaf, carrot) so the two intros illustrate the same idea.
     *
     * [filled] is the one place they diverge from the rest of this object.
     * Three of iOS's four are `.fill` variants (`cup.and.saucer.fill`,
     * `leaf.fill`, `carrot.fill`) and the fourth (`fork.knife`) is a solid
     * silhouette, so the grid reads as four **solid** shapes. The stroked
     * default is this file's own weight and is what everything outside the
     * intro wants; only the intro asks for the solid pair.
     */
    @Composable
    fun Fork(
        size: Dp = 40.dp,
        tint: Color = TujiColor.Ink,
        modifier: Modifier = Modifier,
        filled: Boolean = false,
    ) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            // Solid: the tines are bars rather than lines, and the neck widens
            // into the handle — a stroked fork thickened in place turns into a
            // blob at this size.
            val stroke = if (filled) w * 0.13f else w * 0.08f
            // Three tines into a shared neck, then the handle.
            listOf(0.32f, 0.5f, 0.68f).forEach { x ->
                drawLine(tint, Offset(w * x, w * 0.12f), Offset(w * x, w * 0.36f), stroke, StrokeCap.Round)
            }
            drawLine(tint, Offset(w * 0.32f, w * 0.36f), Offset(w * 0.68f, w * 0.36f), stroke, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.5f, w * 0.36f), Offset(w * 0.5f, w * 0.88f), stroke, StrokeCap.Round)
        }
    }

    @Composable
    fun Cup(
        size: Dp = 40.dp,
        tint: Color = TujiColor.Ink,
        modifier: Modifier = Modifier,
        filled: Boolean = false,
    ) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = Stroke(width = w * 0.08f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val body = Path()
            body.moveTo(w * 0.22f, w * 0.30f)
            body.lineTo(w * 0.30f, w * 0.80f)
            body.lineTo(w * 0.62f, w * 0.80f)
            body.lineTo(w * 0.70f, w * 0.30f)
            body.close()
            drawPath(body, tint, style = if (filled) Fill else stroke)
            // The handle, on the right where a right-handed cup has one.
            drawArc(
                color = tint,
                startAngle = -80f,
                sweepAngle = 160f,
                useCenter = false,
                topLeft = Offset(w * 0.62f, w * 0.36f),
                size = Size(w * 0.22f, w * 0.26f),
                style = stroke,
            )
            drawLine(tint, Offset(w * 0.18f, w * 0.30f), Offset(w * 0.74f, w * 0.30f), w * 0.08f, StrokeCap.Round)
        }
    }

    @Composable
    fun Leaf(
        size: Dp = 40.dp,
        tint: Color = TujiColor.Ink,
        modifier: Modifier = Modifier,
        filled: Boolean = false,
    ) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = Stroke(width = w * 0.08f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val leaf = Path()
            leaf.moveTo(w * 0.22f, w * 0.78f)
            leaf.quadraticTo(w * 0.20f, w * 0.20f, w * 0.80f, w * 0.18f)
            leaf.quadraticTo(w * 0.80f, w * 0.76f, w * 0.22f, w * 0.78f)
            leaf.close()
            drawPath(leaf, tint, style = if (filled) Fill else stroke)
            // The midrib, which is what separates a leaf from a petal. On the
            // solid leaf it has to be cut *out* of the blade, not drawn over
            // it, or the shape loses the one line that names it.
            drawLine(
                if (filled) TujiColor.Paper else tint,
                Offset(w * 0.26f, w * 0.74f),
                Offset(w * 0.72f, w * 0.26f),
                w * 0.07f,
                StrokeCap.Round,
            )
        }
    }

    @Composable
    fun Carrot(
        size: Dp = 40.dp,
        tint: Color = TujiColor.Ink,
        modifier: Modifier = Modifier,
        filled: Boolean = false,
    ) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = Stroke(width = w * 0.08f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val root = Path()
            root.moveTo(w * 0.30f, w * 0.36f)
            root.lineTo(w * 0.70f, w * 0.36f)
            root.lineTo(w * 0.46f, w * 0.88f)
            root.close()
            drawPath(root, tint, style = if (filled) Fill else stroke)
            listOf(-0.14f, 0f, 0.14f).forEach { lean ->
                drawLine(
                    tint,
                    Offset(w * (0.50f + lean * 0.4f), w * 0.34f),
                    Offset(w * (0.50f + lean), w * 0.10f),
                    w * 0.07f,
                    StrokeCap.Round,
                )
            }
        }
    }

    /**
     * 書籤.
     *
     * A five-pointed star drawn from its own geometry rather than shipped as an
     * asset, so it takes the same 2dp round-cap stroke as every other mark here
     * and the filled state is the *same shape* filled — not a second icon that
     * has to be kept in step with the first.
     *
     * Because it is one shape, filling it in can be a crossfade between the two
     * renderings rather than a cut between two pictures — which is what iOS
     * gets for free from `.symbolEffect(.replace)` on the SF Symbol. Marking a
     * word is a state change, so it travels D1.
     */
    @Composable
    fun Star(
        size: Dp = 20.dp,
        filled: Boolean = false,
        tint: Color = TujiColor.Ink,
        modifier: Modifier = Modifier,
    ) {
        val fill by animateFloatAsState(
            if (filled) 1f else 0f,
            TujiMotion.ease(TujiMotion.D1),
            label = "starFill",
        )
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val centre = Rect(Offset.Zero, this.size).center
            val outer = w * 0.44f
            // The classic ratio. Anything nearer 0.5 reads as a pentagon.
            val inner = outer * 0.382f
            val path = Path()
            repeat(POINTS * 2) { i ->
                val radius = if (i % 2 == 0) outer else inner
                // Start at the top: a star resting on a point is upside down.
                val angle = -Math.PI / 2 + (Math.PI / POINTS) * i
                val x = centre.x + (kotlin.math.cos(angle) * radius).toFloat()
                val y = centre.y + (kotlin.math.sin(angle) * radius).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            // Both, at opposite alphas, for the 120ms in between: the outline
            // is still the star's edge, so what the eye sees is the middle
            // filling in rather than two icons swapping places.
            if (fill > 0f) drawPath(path, tint, alpha = fill)
            if (fill < 1f) {
                drawPath(
                    path,
                    tint,
                    alpha = 1f - fill,
                    style = Stroke(width = w * 0.09f, join = StrokeJoin.Round),
                )
            }
        }
    }

    /**
     * 我的筆記 — iOS's `note.text`: a sheet with three lines of writing, the
     * last one short so it reads as text rather than a grid.
     */
    @Composable
    fun Note(size: Dp = 13.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val h = this.size.height
            val stroke = w * 0.10f
            drawRect(
                tint,
                topLeft = Offset(w * 0.14f, h * 0.08f),
                size = Size(w * 0.72f, h * 0.84f),
                style = Stroke(width = stroke),
            )
            listOf(0.32f to 0.70f, 0.50f to 0.70f, 0.68f to 0.54f).forEach { (y, end) ->
                drawLine(tint, Offset(w * 0.30f, h * y), Offset(w * end, h * y), strokeWidth = stroke, cap = StrokeCap.Round)
            }
        }
    }

    /**
     * 圖鑑. Three spines standing on one shelf line, the last leaning — the
     * lean is what makes three rectangles read as books rather than a chart.
     */
    @Composable
    fun Books(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val h = this.size.height
            val base = h * 0.90f
            drawRect(tint, topLeft = Offset(w * 0.06f, h * 0.10f), size = Size(w * 0.20f, base - h * 0.10f))
            drawRect(tint, topLeft = Offset(w * 0.30f, h * 0.22f), size = Size(w * 0.16f, base - h * 0.22f))
            // The leaning one: a parallelogram whose foot stays on the shelf.
            val lean = Path().apply {
                moveTo(w * 0.52f, base)
                lineTo(w * 0.70f, base)
                lineTo(w * 0.96f, h * 0.20f)
                lineTo(w * 0.78f, h * 0.14f)
                close()
            }
            drawPath(lean, tint)
        }
    }

    /** 更換頭像. A camera body with a lens cut out of it and a bump on top, filled. */
    @Composable
    fun Camera(size: Dp = 14.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val h = this.size.height
            val body = Path().apply {
                fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
                addRect(androidx.compose.ui.geometry.Rect(w * 0.06f, h * 0.30f, w * 0.94f, h * 0.86f))
                addRect(androidx.compose.ui.geometry.Rect(w * 0.34f, h * 0.16f, w * 0.66f, h * 0.30f))
                addOval(androidx.compose.ui.geometry.Rect(Offset(w * 0.5f, h * 0.57f), w * 0.17f))
            }
            drawPath(body, tint)
        }
    }

    /** 會員. Three points over a band, filled — iOS's `crown.fill` on the paywall. */
    @Composable
    fun Crown(size: Dp = 34.dp, tint: Color = TujiColor.Current, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val h = this.size.height
            val crown = Path().apply {
                moveTo(w * 0.10f, h * 0.30f)
                lineTo(w * 0.32f, h * 0.52f)
                lineTo(w * 0.50f, h * 0.18f)
                lineTo(w * 0.68f, h * 0.52f)
                lineTo(w * 0.90f, h * 0.30f)
                lineTo(w * 0.82f, h * 0.72f)
                lineTo(w * 0.18f, h * 0.72f)
                close()
            }
            drawPath(crown, tint)
            drawRect(tint, topLeft = Offset(w * 0.18f, h * 0.77f), size = Size(w * 0.64f, h * 0.09f))
        }
    }

    /**
     * 連勝. A flame — a teardrop leaning its tip a little off centre, filled,
     * so it reads at 12dp where an outlined one turns into a smudge.
     */
    @Composable
    fun Flame(size: Dp = 12.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val h = this.size.height
            val flame = Path().apply {
                moveTo(w * 0.54f, h * 0.04f)
                cubicTo(w * 0.60f, h * 0.24f, w * 0.86f, h * 0.38f, w * 0.86f, h * 0.62f)
                cubicTo(w * 0.86f, h * 0.83f, w * 0.70f, h * 0.96f, w * 0.50f, h * 0.96f)
                cubicTo(w * 0.30f, h * 0.96f, w * 0.14f, h * 0.83f, w * 0.14f, h * 0.63f)
                cubicTo(w * 0.14f, h * 0.44f, w * 0.30f, h * 0.36f, w * 0.38f, h * 0.22f)
                cubicTo(w * 0.42f, h * 0.30f, w * 0.44f, h * 0.36f, w * 0.48f, h * 0.40f)
                cubicTo(w * 0.52f, h * 0.30f, w * 0.54f, h * 0.18f, w * 0.54f, h * 0.04f)
                close()
            }
            drawPath(flame, tint)
        }
    }

    /** 鎖. A shackle over a solid body — what a collection keeps back until it is saved. */
    @Composable
    fun Lock(size: Dp = 12.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val h = this.size.height
            val shackle = Path().apply {
                moveTo(w * 0.30f, h * 0.48f)
                lineTo(w * 0.30f, h * 0.32f)
                cubicTo(w * 0.30f, h * 0.06f, w * 0.70f, h * 0.06f, w * 0.70f, h * 0.32f)
                lineTo(w * 0.70f, h * 0.48f)
            }
            drawPath(shackle, tint, style = Stroke(width = w * 0.12f, cap = StrokeCap.Round))
            drawRect(tint, topLeft = Offset(w * 0.16f, h * 0.46f), size = Size(w * 0.68f, h * 0.48f))
        }
    }

    /** 完成. A tick, stroked, for inside a small filled dot. */
    @Composable
    fun Check(size: Dp = 12.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val h = this.size.height
            val tick = Path().apply {
                moveTo(w * 0.14f, h * 0.54f)
                lineTo(w * 0.40f, h * 0.80f)
                lineTo(w * 0.88f, h * 0.24f)
            }
            drawPath(tick, tint, style = Stroke(width = w * 0.18f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    /** 加入. Two strokes, for inside a small pill. */
    @Composable
    fun Plus(size: Dp = 12.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val h = this.size.height
            val stroke = w * 0.18f
            drawLine(tint, Offset(w * 0.5f, h * 0.14f), Offset(w * 0.5f, h * 0.86f), stroke, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.14f, h * 0.5f), Offset(w * 0.86f, h * 0.5f), stroke, StrokeCap.Round)
        }
    }

    /** 離線. Three arcs of a Wi-Fi mark, crossed out. */
    @Composable
    fun WifiOff(size: Dp = 16.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.1f
            val centre = Offset(w * 0.5f, w * 0.86f)
            listOf(0.72f, 0.48f, 0.24f).forEach { r ->
                drawArc(
                    color = tint,
                    startAngle = 225f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(centre.x - w * r, centre.y - w * r),
                    size = androidx.compose.ui.geometry.Size(w * r * 2, w * r * 2),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
            drawCircle(tint, radius = stroke * 0.9f, center = centre)
            drawLine(tint, Offset(w * 0.12f, w * 0.1f), Offset(w * 0.88f, w * 0.9f), stroke, StrokeCap.Round)
        }
    }

    /** 搜尋. A lens and its handle. */
    @Composable
    fun Search(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.11f
            val centre = Offset(w * 0.42f, w * 0.42f)
            val radius = w * 0.29f
            drawCircle(tint, radius = radius, center = centre, style = Stroke(width = stroke))
            val reach = radius * 0.7071f + stroke * 0.3f
            drawLine(
                color = tint,
                start = Offset(centre.x + reach, centre.y + reach),
                end = Offset(w * 0.90f, w * 0.90f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }

    /** 返回. A shaft with an open head — not a chevron, which is iOS's own. */
    @Composable
    fun ArrowLeft(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val h = this.size.height
            val stroke = w * 0.11f
            val y = h * 0.5f
            drawLine(tint, Offset(w * 0.12f, y), Offset(w * 0.88f, y), stroke, cap = StrokeCap.Round)
            val head = Path().apply {
                moveTo(w * 0.46f, h * 0.16f)
                lineTo(w * 0.12f, y)
                lineTo(w * 0.46f, h * 0.84f)
            }
            drawPath(
                head,
                tint,
                style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }

    /** The mirror of [ArrowLeft]: same shaft, head on the other end. */
    @Composable
    fun ArrowRight(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val h = this.size.height
            val stroke = w * 0.11f
            val y = h * 0.5f
            drawLine(tint, Offset(w * 0.12f, y), Offset(w * 0.88f, y), stroke, cap = StrokeCap.Round)
            val head = Path().apply {
                moveTo(w * 0.54f, h * 0.16f)
                lineTo(w * 0.88f, y)
                lineTo(w * 0.54f, h * 0.84f)
            }
            drawPath(
                head,
                tint,
                style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }

    /**
     * The pull-up affordance, and the one chevron in this file.
     *
     * [ArrowLeft]'s note says a chevron is iOS's own mark and this system uses
     * an arrow instead — that is about *navigation*, where a chevron reads as
     * the platform's back button. This one points at a gesture, which is the
     * shape iOS uses here too (`chevron.up`), and an arrow would read as a
     * button to press rather than an edge to drag.
     */
    @Composable
    fun ChevronUp(size: Dp = 14.dp, tint: Color = TujiColor.Ink3, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val h = this.size.height
            val path = Path().apply {
                moveTo(w * 0.18f, h * 0.66f)
                lineTo(w * 0.5f, h * 0.34f)
                lineTo(w * 0.82f, h * 0.66f)
            }
            drawPath(
                path,
                tint,
                style = Stroke(width = w * 0.14f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }

    /** Rotate [ArrowLeft] a quarter turn: 熟練度 crossed into a higher tier. */
    @Composable
    fun ArrowUp(size: Dp = 12.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val h = this.size.height
            val stroke = w * 0.16f
            val x = w * 0.5f
            drawLine(tint, Offset(x, h * 0.88f), Offset(x, h * 0.12f), stroke, cap = StrokeCap.Round)
            val head = Path().apply {
                moveTo(w * 0.16f, h * 0.46f)
                lineTo(x, h * 0.12f)
                lineTo(w * 0.84f, h * 0.46f)
            }
            drawPath(
                head,
                tint,
                style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }

    /** AI 查詞. Two lines of text with a lens over the end — iOS's `text.magnifyingglass`. */
    @Composable
    fun Lookup(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.09f
            drawLine(tint, Offset(w * 0.08f, w * 0.22f), Offset(w * 0.70f, w * 0.22f), stroke, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.08f, w * 0.42f), Offset(w * 0.36f, w * 0.42f), stroke, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.08f, w * 0.62f), Offset(w * 0.30f, w * 0.62f), stroke, StrokeCap.Round)
            val centre = Offset(w * 0.62f, w * 0.58f)
            val radius = w * 0.18f
            drawCircle(tint, radius = radius, center = centre, style = Stroke(width = stroke))
            val reach = radius * 0.7071f + stroke * 0.3f
            drawLine(tint, Offset(centre.x + reach, centre.y + reach), Offset(w * 0.92f, w * 0.90f), stroke, StrokeCap.Round)
        }
    }

    /** 書籤 on a saved card — a ribbon with a notch, filled once kept. */
    @Composable
    fun Bookmark(filled: Boolean, size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val h = this.size.height
            val stroke = w * 0.09f
            val path = Path().apply {
                moveTo(w * 0.24f, h * 0.10f)
                lineTo(w * 0.76f, h * 0.10f)
                lineTo(w * 0.76f, h * 0.90f)
                lineTo(w * 0.50f, h * 0.68f)
                lineTo(w * 0.24f, h * 0.90f)
                close()
            }
            if (filled) drawPath(path, tint)
            drawPath(path, tint, style = Stroke(width = stroke, join = StrokeJoin.Round))
        }
    }

    /** 紀錄. A clock face whose rim turns back on itself — iOS's `clock.arrow.circlepath`. */
    @Composable
    fun History(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.09f
            val centre = Offset(w * 0.5f, w * 0.5f)
            drawArc(
                tint, startAngle = 200f, sweepAngle = 300f, useCenter = false,
                topLeft = Offset(w * 0.12f, w * 0.12f), size = Size(w * 0.76f, w * 0.76f),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            val head = Path().apply {
                moveTo(w * 0.06f, w * 0.30f)
                lineTo(w * 0.16f, w * 0.40f)
                lineTo(w * 0.28f, w * 0.30f)
            }
            drawPath(head, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, centre, Offset(w * 0.5f, w * 0.30f), stroke, StrokeCap.Round)
            drawLine(tint, centre, Offset(w * 0.64f, w * 0.60f), stroke, StrokeCap.Round)
        }
    }

    /** 原句. A pair of opening quote marks. */
    @Composable
    fun Quote(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            listOf(0.12f, 0.54f).forEach { x ->
                drawCircle(tint, radius = w * 0.14f, center = Offset(w * (x + 0.16f), w * 0.58f))
                val tail = Path().apply {
                    moveTo(w * (x + 0.04f), w * 0.58f)
                    quadraticTo(w * (x + 0.04f), w * 0.26f, w * (x + 0.32f), w * 0.22f)
                    lineTo(w * (x + 0.32f), w * 0.32f)
                    quadraticTo(w * (x + 0.18f), w * 0.36f, w * (x + 0.20f), w * 0.58f)
                    close()
                }
                drawPath(tail, tint)
            }
        }
    }

    /** 點數明細. A card with its stripe. */
    @Composable
    fun CreditCard(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.09f
            drawRect(tint, topLeft = Offset(w * 0.08f, w * 0.20f), size = Size(w * 0.84f, w * 0.60f), style = Stroke(width = stroke))
            drawRect(tint, topLeft = Offset(w * 0.08f, w * 0.34f), size = Size(w * 0.84f, w * 0.12f))
            drawLine(tint, Offset(w * 0.20f, w * 0.64f), Offset(w * 0.40f, w * 0.64f), stroke, StrokeCap.Round)
        }
    }

    /** AI 語法. A closed book with a mark on its cover — iOS's `character.book.closed`. */
    @Composable
    fun GrammarBook(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.09f
            drawRect(tint, topLeft = Offset(w * 0.18f, w * 0.08f), size = Size(w * 0.64f, w * 0.84f), style = Stroke(width = stroke))
            drawLine(tint, Offset(w * 0.30f, w * 0.08f), Offset(w * 0.30f, w * 0.92f), stroke)
            // An "A" on the cover: the book is about how words go together.
            val letter = Path().apply {
                moveTo(w * 0.44f, w * 0.64f)
                lineTo(w * 0.56f, w * 0.30f)
                lineTo(w * 0.68f, w * 0.64f)
            }
            drawPath(letter, tint, style = Stroke(width = stroke * 0.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, Offset(w * 0.48f, w * 0.53f), Offset(w * 0.64f, w * 0.53f), stroke * 0.8f, StrokeCap.Round)
        }
    }

    /** 情境故事. A closed book with lines of text on its cover — iOS's `text.book.closed`. */
    @Composable
    fun StoryBook(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.09f
            drawRect(tint, topLeft = Offset(w * 0.18f, w * 0.08f), size = Size(w * 0.64f, w * 0.84f), style = Stroke(width = stroke))
            drawLine(tint, Offset(w * 0.30f, w * 0.08f), Offset(w * 0.30f, w * 0.92f), stroke)
            listOf(0.34f to 0.70f, 0.50f to 0.70f, 0.66f to 0.58f).forEach { (y, end) ->
                drawLine(tint, Offset(w * 0.42f, w * y), Offset(w * end, w * y), stroke * 0.8f, StrokeCap.Round)
            }
        }
    }

    /** 主題對話. Two speech bubbles, one answering the other — iOS's `bubble.left.and.text.bubble.right`. */
    @Composable
    fun ChatBubbles(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.08f
            val left = Path().apply {
                moveTo(w * 0.06f, w * 0.10f)
                lineTo(w * 0.58f, w * 0.10f)
                lineTo(w * 0.58f, w * 0.48f)
                lineTo(w * 0.24f, w * 0.48f)
                lineTo(w * 0.12f, w * 0.60f)
                lineTo(w * 0.14f, w * 0.48f)
                lineTo(w * 0.06f, w * 0.48f)
                close()
            }
            drawPath(left, tint, style = Stroke(width = stroke, join = StrokeJoin.Round))
            val right = Path().apply {
                moveTo(w * 0.40f, w * 0.40f)
                lineTo(w * 0.94f, w * 0.40f)
                lineTo(w * 0.94f, w * 0.78f)
                lineTo(w * 0.86f, w * 0.78f)
                lineTo(w * 0.88f, w * 0.92f)
                lineTo(w * 0.74f, w * 0.78f)
                lineTo(w * 0.40f, w * 0.78f)
                close()
            }
            drawPath(right, tint)
            listOf(0.54f, 0.64f).forEach { y ->
                drawLine(TujiColor.Paper, Offset(w * 0.50f, w * y), Offset(w * 0.84f, w * y), stroke * 0.8f, StrokeCap.Round)
            }
        }
    }

    /** 請再說一次. One empty speech bubble — iOS's `bubble.left`. */
    @Composable
    fun SpeechBubble(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            drawPath(bubble(this.size.width), tint, style = Stroke(this.size.width * 0.1f, join = StrokeJoin.Round))
        }
    }

    /** 字幕. The same bubble with two rows of words in it — iOS's `captions.bubble`. */
    @Composable
    fun Captions(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.1f
            drawPath(bubble(w), tint, style = Stroke(stroke, join = StrokeJoin.Round))
            fun word(from: Float, to: Float, y: Float) = drawLine(tint, Offset(w * from, w * y), Offset(w * to, w * y), stroke, StrokeCap.Round)
            word(0.26f, 0.40f, 0.36f)
            word(0.56f, 0.74f, 0.36f)
            word(0.26f, 0.50f, 0.56f)
            word(0.66f, 0.74f, 0.56f)
        }
    }

    /** A bubble in a square of side `w`, its tail at the lower left. */
    private fun bubble(w: Float) = Path().apply {
        moveTo(w * 0.07f, w * 0.14f)
        lineTo(w * 0.93f, w * 0.14f)
        lineTo(w * 0.93f, w * 0.76f)
        lineTo(w * 0.46f, w * 0.76f)
        lineTo(w * 0.24f, w * 0.94f)
        lineTo(w * 0.24f, w * 0.76f)
        lineTo(w * 0.07f, w * 0.76f)
        close()
    }

    /** 慢速. A tortoise: its shell, its head and two feet. */
    @Composable
    fun Tortoise(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val line = Stroke(w * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val shell = Path().apply {
                moveTo(w * 0.06f, w * 0.64f)
                cubicTo(w * 0.10f, w * 0.12f, w * 0.64f, w * 0.12f, w * 0.68f, w * 0.64f)
                close()
            }
            drawPath(shell, tint, style = line)
            val head = Path().apply {
                moveTo(w * 0.68f, w * 0.64f)
                cubicTo(w * 0.90f, w * 0.66f, w * 0.98f, w * 0.50f, w * 0.92f, w * 0.40f)
                cubicTo(w * 0.86f, w * 0.32f, w * 0.72f, w * 0.36f, w * 0.70f, w * 0.48f)
            }
            drawPath(head, tint, style = line)
            listOf(0.20f, 0.52f).forEach { x ->
                drawLine(tint, Offset(w * x, w * 0.66f), Offset(w * x, w * 0.80f), w * 0.13f, StrokeCap.Round)
            }
        }
    }

    /** 不用網路. An airliner seen from above, flying to the right. */
    @Composable
    fun Airplane(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            drawLine(tint, Offset(w * 0.12f, w * 0.5f), Offset(w * 0.90f, w * 0.5f), w * 0.15f, StrokeCap.Round)
            fun half(side: Float) = Path().apply {
                fun at(x: Float, out: Float) = Offset(w * x, w * (0.5f + side * out))
                listOf(at(0.64f, 0.02f), at(0.38f, 0.44f), at(0.27f, 0.44f), at(0.40f, 0.02f)).forEachIndexed { index, it ->
                    if (index == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y)
                }
                close()
                listOf(at(0.20f, 0.02f), at(0.09f, 0.20f), at(0.02f, 0.20f), at(0.07f, 0.02f)).forEachIndexed { index, it ->
                    if (index == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y)
                }
                close()
            }
            drawPath(half(-1f), tint)
            drawPath(half(1f), tint)
        }
    }

    /** 還沒下載. An arrow down to a line — iOS's `arrow.down.to.line`. */
    @Composable
    fun DownloadLine(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.11f
            drawLine(tint, Offset(w * 0.5f, w * 0.08f), Offset(w * 0.5f, w * 0.70f), stroke, StrokeCap.Round)
            val head = Path().apply {
                moveTo(w * 0.24f, w * 0.46f)
                lineTo(w * 0.5f, w * 0.71f)
                lineTo(w * 0.76f, w * 0.46f)
            }
            drawPath(head, tint, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, Offset(w * 0.14f, w * 0.92f), Offset(w * 0.86f, w * 0.92f), stroke, StrokeCap.Round)
        }
    }

    /** A screen standing on its end: a machine's, with nothing said over it. */
    @Composable
    fun Portrait(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            drawRect(tint, Offset(w * 0.22f, w * 0.07f), Size(w * 0.56f, w * 0.86f), style = Stroke(w * 0.11f, join = StrokeJoin.Round))
        }
    }

    /** 跟讀 / 語音輸入. A capsule microphone on its stand. */
    @Composable
    fun Mic(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.09f
            drawRoundRect(
                tint,
                topLeft = Offset(w * 0.36f, w * 0.06f),
                size = Size(w * 0.28f, w * 0.52f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.14f, w * 0.14f),
            )
            drawArc(
                tint, startAngle = 0f, sweepAngle = 180f, useCenter = false,
                topLeft = Offset(w * 0.22f, w * 0.26f), size = Size(w * 0.56f, w * 0.48f),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            drawLine(tint, Offset(w * 0.5f, w * 0.74f), Offset(w * 0.5f, w * 0.90f), stroke, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.34f, w * 0.92f), Offset(w * 0.66f, w * 0.92f), stroke, StrokeCap.Round)
        }
    }

    /** Stop: a filled square. */
    @Composable
    fun StopSquare(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            drawRect(tint, topLeft = Offset(w * 0.22f, w * 0.22f), size = Size(w * 0.56f, w * 0.56f))
        }
    }

    /**
     * 更換學習主題 on 今日's ink block — SF Symbols' `slider.horizontal.3`:
     * three rails, each with a knob at a different stop.
     */
    @Composable
    fun Sliders(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.09f
            val knob = w * 0.10f
            for ((y, x) in listOf(0.22f to 0.68f, 0.50f to 0.32f, 0.78f to 0.56f)) {
                drawLine(tint, Offset(w * 0.08f, w * y), Offset(w * 0.92f, w * y), stroke, StrokeCap.Round)
                drawCircle(tint, radius = knob, center = Offset(w * x, w * y))
            }
        }
    }

    /** 學習統計 — SF Symbols' `chart.line.uptrend.xyaxis`: two axes and a rising line. */
    @Composable
    fun TrendChart(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.09f
            val axes = Path().apply {
                moveTo(w * 0.10f, w * 0.08f)
                lineTo(w * 0.10f, w * 0.90f)
                lineTo(w * 0.92f, w * 0.90f)
            }
            drawPath(axes, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val line = Path().apply {
                moveTo(w * 0.24f, w * 0.70f)
                lineTo(w * 0.44f, w * 0.48f)
                lineTo(w * 0.60f, w * 0.60f)
                lineTo(w * 0.88f, w * 0.24f)
            }
            drawPath(line, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    /** 記憶曲線 — SF Symbols' `exclamationmark.circle`: a ring, a bar, a dot. */
    @Composable
    fun ExclamationCircle(size: Dp = 20.dp, tint: Color = TujiColor.Ink, modifier: Modifier = Modifier) {
        Canvas(modifier.then(Modifier.size(size))) {
            val w = this.size.width
            val stroke = w * 0.09f
            drawCircle(tint, radius = w * 0.42f, center = Offset(w * 0.5f, w * 0.5f), style = Stroke(width = stroke))
            drawLine(tint, Offset(w * 0.5f, w * 0.28f), Offset(w * 0.5f, w * 0.56f), stroke, StrokeCap.Round)
            drawCircle(tint, radius = stroke * 0.65f, center = Offset(w * 0.5f, w * 0.71f))
        }
    }

    private const val TEETH = 8

    private const val POINTS = 5
}
