package app.tuji.android.travel

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.tuji.android.R
import app.tuji.android.atlas.MasteryScale
import app.tuji.android.community.PublicItemTile
import app.tuji.android.core.design.TujiBorder
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiGlyph
import app.tuji.android.core.design.TujiNavBar
import app.tuji.android.core.design.TujiPageLoading
import app.tuji.android.core.design.TujiProgressBar
import app.tuji.android.core.design.TujiRow
import app.tuji.android.core.design.TujiRowDivider
import app.tuji.android.core.design.TujiScreenTitle
import app.tuji.android.core.design.TujiSegmented
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.design.WordTile
import app.tuji.android.core.design.tujiClickable
import app.tuji.android.core.model.AtlasPublicItem
import app.tuji.android.core.model.StudyMode
import app.tuji.android.core.model.TravelCity
import app.tuji.android.core.model.TravelDecisions
import app.tuji.android.core.model.TravelDestination
import app.tuji.android.core.model.TravelMapShape
import app.tuji.android.core.model.TravelSpot
import app.tuji.android.core.model.TravelSpotAccess
import app.tuji.android.core.model.TravelSpotState
import app.tuji.android.core.model.Word
import app.tuji.android.wordlists.BlankState
import kotlinx.coroutines.launch

/**
 * The way into 跟著 Moira 去旅遊, at the top of 物見's 探索 shelf.
 *
 * Moira sits on 瞳黃 rather than on the ink: she is a black cat, and on the ink
 * block only her eyes would show.
 */
@Composable
fun TravelEntryBand(destination: TravelDestination, onOpen: () -> Unit) {
    val title = stringResource(R.string.travel_title)
    val subtitle = stringResource(R.string.travel_place_spots, destination.name, TravelDecisions.openSpotCount(destination))
    Row(
        Modifier
            .padding(horizontal = TujiSpace.S4)
            .padding(bottom = TujiSpace.S3)
            .fillMaxWidth()
            .height(112.dp)
            .tujiClickable(onClick = onOpen)
            .semantics(mergeDescendants = true) {},
    ) {
        Column(
            Modifier.weight(1f).fillMaxHeight().background(TujiColor.Ink).padding(TujiSpace.S3),
            verticalArrangement = Arrangement.spacedBy(TujiSpace.S1),
        ) {
            Text(title, style = TujiType.h3, color = TujiColor.Paper)
            Text(subtitle, style = TujiType.bodySm, color = TujiColor.Paper3)
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TujiSpace.S1)) {
                Text(stringResource(R.string.travel_see_map), style = TujiType.bodySmStrong, color = TujiColor.BrandPrimary)
                TujiGlyph.ArrowRight(size = 12.dp, tint = TujiColor.BrandPrimary)
            }
        }
        Box(Modifier.width(112.dp).fillMaxHeight().background(TujiColor.BrandPrimary), contentAlignment = Alignment.Center) {
            Image(
                painterResource(R.drawable.story_moira_check_map),
                contentDescription = null,
                modifier = Modifier.fillMaxSize().padding(TujiSpace.S1),
            )
        }
    }
}

@Composable
private fun TravelScaffold(
    onBack: () -> Unit,
    bottomPadding: Dp,
    scroll: ScrollState = rememberScrollState(),
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(TujiColor.Paper)) {
        TujiNavBar(onLeading = onBack, leadingLabel = stringResource(R.string.atlas_back))
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            content()
            Spacer(Modifier.height(bottomPadding + TujiSpace.S6))
        }
    }
}

/** What a travel screen shows when its place is not in the answer. */
@Composable
private fun TravelMissing(phase: TravelStore.Phase, onRetry: () -> Unit) {
    when (phase) {
        TravelStore.Phase.Failed -> BlankState(text = stringResource(R.string.load_failed), onRetry = onRetry)
        // The place closed while this screen was on the stack.
        TravelStore.Phase.Loaded -> BlankState(text = stringResource(R.string.travel_not_open_here))
        TravelStore.Phase.Idle, TravelStore.Phase.Loading -> TujiPageLoading(label = stringResource(R.string.atlas_loading))
    }
}

/**
 * One destination: the country's map, and its open cities listed underneath.
 *
 * The map is the real outline when the server sends one ([TravelCountryMap]):
 * a colour per region with somewhere to go and a card naming its cities, which
 * scrolls the list to them; the cities are grouped by region. An older server
 * sends only cells, drawn as the grid with one flat list.
 */
@Composable
fun TravelDestinationScreen(
    state: TravelStore.State,
    destinationId: String,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenCity: (String) -> Unit,
) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val sectionTops = remember { mutableStateMapOf<String, Int>() }
    TravelScaffold(onBack, bottomPadding, scroll) {
        val destination = state.destination(destinationId)
        if (destination == null) {
            TravelMissing(state.phase, onRetry)
            return@TravelScaffold
        }
        TujiScreenTitle(destination.name)
        val outline = destination.outline
        if (outline != null) {
            Text(
                stringResource(R.string.travel_cities_spots, destination.cities.size, TravelDecisions.openSpotCount(destination)),
                style = TujiType.bodySm,
                color = TujiColor.Ink2,
                modifier = Modifier.padding(horizontal = TujiSpace.S4).padding(bottom = TujiSpace.S3),
            )
            TravelCountryMap(destination, outline) { regionId ->
                sectionTops[regionId]?.let { top -> scope.launch { scroll.animateScrollTo(top) } }
            }
            RegionSections(destination, onOpenCity) { id, top -> sectionTops[id] = top }
            return@TravelScaffold
        }
        TravelGridMap(destination, Modifier.padding(horizontal = TujiSpace.S4).padding(bottom = TujiSpace.S4))
        val open = destination.regions.flatMap { region -> destination.openCities(region).map { region to it } }
        open.forEachIndexed { index, (region, city) ->
            if (index > 0) TujiRowDivider()
            TujiRow(
                onClick = { onOpenCity(city.id) },
                trailing = { TujiGlyph.ArrowRight(size = 14.dp, tint = TujiColor.Ink3) },
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).background(TujiColor.BrandPrimary).border(TujiBorder.Bw2, TujiColor.Ink))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(city.name, style = TujiType.bodyStrong, color = TujiColor.Ink)
                        Text(
                            stringResource(R.string.travel_place_spots, region.name, city.openSpots.size),
                            style = TujiType.bodySm,
                            color = TujiColor.Ink3,
                        )
                    }
                }
            }
        }
        if (destination.regions.any { destination.openCities(it).isEmpty() }) {
            if (open.isNotEmpty()) TujiRowDivider()
            TujiRow {
                Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).background(TujiColor.Paper3))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.travel_other_regions), style = TujiType.bodyStrong, color = TujiColor.Ink2)
                        Text(stringResource(R.string.travel_not_open), style = TujiType.bodySm, color = TujiColor.Ink3)
                    }
                }
            }
        }
    }
}

/** Each region with an open city: its colour and name, then its cities, then one row for the rest. */
@Composable
private fun RegionSections(destination: TravelDestination, onOpenCity: (String) -> Unit, onSectionTop: (String, Int) -> Unit) {
    destination.regions.filter { destination.openCities(it).isNotEmpty() }.forEach { region ->
        val cities = destination.openCities(region)
        Row(
            Modifier
                .onGloballyPositioned { onSectionTop(region.id, it.positionInParent().y.toInt()) }
                .padding(horizontal = TujiSpace.S4)
                .padding(top = TujiSpace.S4, bottom = TujiSpace.S1)
                .semantics(mergeDescendants = true) { heading() },
            horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(12.dp)
                    .background(TujiColor.mapTone(region.tone), CircleShape)
                    .border(1.5.dp, TujiColor.Ink, CircleShape),
            )
            Text(region.name, style = TujiType.h3, color = TujiColor.Ink)
            Text(stringResource(R.string.travel_cities, cities.size), style = TujiType.bodySm, color = TujiColor.Ink3)
        }
        cities.forEachIndexed { index, city ->
            if (index > 0) TujiRowDivider()
            TujiRow(
                onClick = { onOpenCity(city.id) },
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.travel_spots, city.openSpots.size), style = TujiType.body, color = TujiColor.Ink2)
                        TujiGlyph.ArrowRight(size = 14.dp, tint = TujiColor.Ink3)
                    }
                },
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3), verticalAlignment = Alignment.CenterVertically) {
                    TravelStamp(TravelDecisions.stampMark(city.name), TujiColor.mapTone(region.tone))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(city.name, style = TujiType.h3, color = TujiColor.Ink)
                        Text(
                            TravelDecisions.spotPreview(city),
                            style = TujiType.bodySm,
                            color = TujiColor.Ink3,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
    val closed = TravelDecisions.closedRegions(destination)
    if (closed.isNotEmpty()) {
        Spacer(Modifier.height(TujiSpace.S4))
        TujiRowDivider()
        TujiRow {
            Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).background(TujiColor.Paper3, CircleShape).border(TujiBorder.Bw2, TujiColor.Ink3, CircleShape))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(closed.joinToString("・") { it.name }, style = TujiType.bodyStrong, color = TujiColor.Ink2)
                    Text(stringResource(R.string.travel_not_open), style = TujiType.bodySm, color = TujiColor.Ink3)
                }
            }
        }
    }
}

/** The country, one square per cell. */
@Composable
private fun TravelGridMap(destination: TravelDestination, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.travel_map_of, destination.name)
    val gap = 2.dp
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        // Wider than this and the cells stop reading as a map of anything.
        BoxWithConstraints(Modifier.widthIn(max = 360.dp).fillMaxWidth().clearAndSetSemantics { contentDescription = label }) {
            val side = TravelDecisions.cellSide(maxWidth.value, destination.grid.columns, gap.value).dp
            val height = side * destination.grid.rows + gap * (destination.grid.rows - 1).coerceAtLeast(0)
            fun at(index: Float): Dp = TravelDecisions.cellOffset(index, side.value, gap.value).dp
            Box(Modifier.fillMaxWidth().height(height)) {
                destination.regions.forEach { region ->
                    val lit = destination.openCities(region).isNotEmpty()
                    region.tiles.forEach { tile ->
                        Box(
                            Modifier
                                .offset(x = at(tile.x), y = at(tile.y))
                                .size(side)
                                .background(if (lit) TujiColor.BrandPrimary else TujiColor.Paper3)
                                .then(if (lit) Modifier.border(TujiBorder.Bw2, TujiColor.Ink) else Modifier),
                        )
                    }
                    CenteredAt(at(region.nameAt.x), at(region.nameAt.y)) {
                        Text(
                            region.name,
                            style = if (lit) TujiType.bodySmStrong else TujiType.label,
                            color = if (lit) TujiColor.Ink else TujiColor.Ink2,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                // The lower right of the grid is open sea on every map drawn
                // so far, which is where Moira stands.
                Image(
                    painterResource(R.drawable.story_moira_point),
                    contentDescription = null,
                    modifier = Modifier.align(Alignment.BottomEnd).size(side * 4.5f),
                )
            }
        }
    }
}

/** Places `content` so its centre is at (`x`, `y`) of the parent, whatever its own size. */
@Composable
internal fun CenteredAt(x: Dp, y: Dp, content: @Composable () -> Unit) {
    val (px, py) = with(LocalDensity.current) { x.roundToPx() to y.roundToPx() }
    Layout(content) { measurables, constraints ->
        val placeable = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(0, 0) { placeable.place(px - placeable.width / 2, py - placeable.height / 2) }
    }
}

/**
 * One city: a schematic map with its 景點 on it, and the same spots as a list.
 *
 * The map is not for finding the way: it says roughly where each spot is
 * relative to things a visitor already recognises.
 */
@Composable
fun TravelCityScreen(
    state: TravelStore.State,
    cityId: String,
    destinationId: String,
    scores: Map<String, Int>,
    studyable: List<String>?,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenSpot: (String) -> Unit,
    /** Spots where this account has tagged a 自製圖鑑 card — marked 拍過. */
    photographed: Set<String> = emptySet(),
    /** The catalogue by id: each spot's card shows its first word's picture. */
    words: Map<String, Word> = emptyMap(),
) {
    TravelScaffold(onBack, bottomPadding) {
        val city = state.city(cityId, destinationId)
        if (city == null) {
            TravelMissing(state.phase, onRetry)
            return@TravelScaffold
        }
        TujiScreenTitle(city.name)
        if (city.hasTaggedMap) {
            val region = state.destination(destinationId)?.region(city.regionId)
            val tone = TujiColor.mapTone(region?.tone)
            if (region != null) {
                Text(
                    stringResource(R.string.travel_place_spots, region.name, city.openSpots.size),
                    style = TujiType.bodySm,
                    color = TujiColor.Ink2,
                    modifier = Modifier.padding(horizontal = TujiSpace.S4).padding(bottom = TujiSpace.S3),
                )
            }
            TravelCityTagMap(city, tone, photographed, onOpenSpot)
            Spacer(Modifier.height(TujiSpace.S3))
            Column(Modifier.padding(horizontal = TujiSpace.S4), verticalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
                city.spots.withIndex().chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
                        pair.forEach { (index, spot) ->
                            TravelSpotCard(
                                spot = spot,
                                number = index + 1,
                                tone = tone,
                                cover = spot.wordIds.firstOrNull()?.let(words::get),
                                access = TravelDecisions.access(spot, studyable),
                                gated = studyable != null,
                                studied = TravelDecisions.studiedCount(spot, scores),
                                photographed = spot.id in photographed,
                                onOpen = if (spot.open) ({ onOpenSpot(spot.id) }) else null,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            return@TravelScaffold
        }
        TravelCityMap(city, photographed, onOpenSpot)
        Spacer(Modifier.height(TujiSpace.S3))
        city.spots.forEachIndexed { index, spot ->
            if (index > 0) TujiRowDivider()
            TujiRow(
                onClick = if (spot.open) ({ onOpenSpot(spot.id) }) else null,
                trailing = { SpotRowTrailing(spot, scores, studyable) },
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3), verticalAlignment = Alignment.CenterVertically) {
                    SpotMarker(index + 1, spot.open, spot.id in photographed)
                    Text(spot.name, style = TujiType.bodyStrong, color = if (spot.open) TujiColor.Ink else TujiColor.Ink3)
                }
            }
        }
    }
}

@Composable
private fun SpotRowTrailing(spot: TravelSpot, scores: Map<String, Int>, studyable: List<String>?) {
    if (!spot.open) {
        Text(stringResource(R.string.travel_not_open), style = TujiType.bodySm, color = TujiColor.Ink3)
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2), verticalAlignment = Alignment.CenterVertically) {
        if (TravelDecisions.access(spot, studyable) == TravelSpotAccess.NeedsMembership) {
            val locked = stringResource(R.string.travel_spot_locked)
            TujiGlyph.Lock(size = 11.dp, tint = TujiColor.Ink3, modifier = Modifier.semantics { contentDescription = locked })
        } else if (studyable != null) {
            // Only a gated account is told a spot is free — to a member every
            // spot is, and the word would be noise.
            Text(
                stringResource(R.string.travel_free),
                style = TujiType.label,
                color = TujiColor.Ink2,
                modifier = Modifier.background(TujiColor.Paper2).padding(horizontal = TujiSpace.S2, vertical = TujiSpace.S1),
            )
        }
        val studied = TravelDecisions.studiedCount(spot, scores)
        if (studied > 0) {
            Text(
                stringResource(R.string.travel_studied_of, studied, spot.wordIds.size),
                style = TujiType.bodySmStrong,
                color = TujiColor.AccumulationDeep,
            )
        }
        TujiGlyph.ArrowRight(size = 14.dp, tint = TujiColor.Ink3)
    }
}

/**
 * The numbered square that stands for a spot, on the map and in the list. A
 * small camera on its corner says this account has tagged a card there.
 */
@Composable
private fun SpotMarker(number: Int, open: Boolean, photographed: Boolean = false) {
    Box(Modifier.size(28.dp).clearAndSetSemantics {}) {
        Box(
            Modifier.fillMaxSize().background(if (open) TujiColor.Ink else TujiColor.Paper3),
            contentAlignment = Alignment.Center,
        ) {
            Text(number.toString(), style = TujiType.bodySmStrong, color = if (open) TujiColor.Paper else TujiColor.Ink3)
        }
        if (photographed) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 6.dp, y = (-6).dp)
                    .size(16.dp)
                    .background(TujiColor.BrandPrimary, CircleShape),
                contentAlignment = Alignment.Center,
            ) { TujiGlyph.Camera(size = 9.dp, tint = TujiColor.Ink) }
        }
    }
}

@Composable
private fun TravelCityMap(city: TravelCity, photographed: Set<String>, onOpenSpot: (String) -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().aspectRatio(city.aspect).background(TujiColor.Paper2).clipToBounds(),
    ) {
        val width = maxWidth
        val height = maxHeight
        Canvas(Modifier.fillMaxSize()) { city.shapes.forEach { drawShape(it) } }
        city.shapes.forEach { shape ->
            if (shape.kind in DRAWN_KINDS) {
                CenteredAt(width * shape.nameAt.x, height * shape.nameAt.y) {
                    Text(
                        shape.name,
                        style = TujiType.label,
                        color = if (shape.isWater) TujiColor.AccumulationDeep else TujiColor.Ink2,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
            }
        }
        city.spots.forEachIndexed { index, spot ->
            SpotPin(spot, index + 1, width * spot.at.x, height * spot.at.y, spot.id in photographed, onOpenSpot)
        }
    }
}

/**
 * A marker with its name hanging off one side. The square stays centred on the
 * spot's position whichever side that is, so the layout measures the name
 * separately instead of centring the pair.
 */
@Composable
private fun SpotPin(spot: TravelSpot, number: Int, x: Dp, y: Dp, photographed: Boolean, onOpenSpot: (String) -> Unit) {
    val closed = stringResource(R.string.travel_spot_closed, spot.name)
    val named = if (photographed) stringResource(R.string.travel_spot_photographed, spot.name) else spot.name
    val (px, py) = with(LocalDensity.current) { x.roundToPx() to y.roundToPx() }
    val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
    Layout(
        content = {
            Box(
                Modifier
                    .size(44.dp)
                    .then(if (spot.open) Modifier.tujiClickable { onOpenSpot(spot.id) } else Modifier)
                    .clearAndSetSemantics { contentDescription = if (spot.open) named else closed },
                contentAlignment = Alignment.Center,
            ) { SpotMarker(number, spot.open, photographed) }
            Text(
                spot.name,
                style = TujiType.bodySmStrong,
                color = if (spot.open) TujiColor.Ink else TujiColor.Ink3,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.clearAndSetSemantics {},
            )
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val target = measurables[0].measure(loose)
        val name = measurables[1].measure(loose)
        // The visible square is 28dp inside the 44dp target.
        val square = target.width * 28 / 44
        layout(0, 0) {
            target.place(px - target.width / 2, py - target.height / 2)
            val nameX = if (spot.labelOnLeft) px - square / 2 - gap - name.width else px + square / 2 + gap
            name.place(nameX, py - name.height / 2)
        }
    }
}

private val DRAWN_KINDS = setOf(TravelMapShape.KIND_RING, TravelMapShape.KIND_RIVER, TravelMapShape.KIND_WATER)

private fun DrawScope.drawShape(shape: TravelMapShape) {
    fun place(x: Float, y: Float) = Offset(x * size.width, y * size.height)
    when (shape.kind) {
        TravelMapShape.KIND_WATER -> {
            val first = shape.points.firstOrNull() ?: return
            val path = Path().apply {
                moveTo(first.x * size.width, first.y * size.height)
                shape.points.drop(1).forEach { lineTo(it.x * size.width, it.y * size.height) }
                close()
            }
            drawPath(path, TujiColor.AccumulationSoft)
        }
        TravelMapShape.KIND_RIVER -> {
            val first = shape.points.firstOrNull() ?: return
            // A smooth line through the points: each one is the end of a curve
            // whose control point is the point before it.
            var previous = place(first.x, first.y)
            val path = Path().apply {
                moveTo(previous.x, previous.y)
                shape.points.drop(1).forEach { point ->
                    val next = place(point.x, point.y)
                    quadraticTo(previous.x, previous.y, (previous.x + next.x) / 2, (previous.y + next.y) / 2)
                    previous = next
                }
                lineTo(previous.x, previous.y)
            }
            drawPath(
                path,
                TujiColor.AccumulationSoft,
                style = Stroke(width = size.width * 0.036f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        TravelMapShape.KIND_RING -> {
            val center = shape.center ?: return
            val radius = shape.radius ?: return
            drawOval(
                TujiColor.Ink,
                topLeft = place(center.x - radius.x, center.y - radius.y),
                size = Size(radius.x * size.width * 2, radius.y * size.height * 2),
                style = Stroke(
                    width = TujiBorder.Bw2.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 4.dp.toPx())),
                ),
            )
        }
        // A kind this build does not know: not drawn, not named.
        else -> Unit
    }
}

/**
 * One 景點: how far through its words this account is, a way to study them,
 * and the words themselves. Browsing is never gated; studying follows the spot.
 */
@Composable
fun TravelSpotScreen(
    state: TravelStore.State,
    spotId: String,
    spotState: (TravelSpot) -> TravelSpotState,
    score: (String) -> Int?,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenWord: (String) -> Unit,
    onStudy: (StudyMode) -> Unit,
    onNeedsMembership: () -> Unit,
    /** This account's own cards tagged here, in word shape (`atlas:<itemId>`). */
    ownWords: List<Word> = emptyList(),
    /** 「大家拍的」, already without this account's own and blocked authors. */
    shared: List<AtlasPublicItem> = emptyList(),
    onOpenShared: (String) -> Unit = {},
    onOpenAuthor: (String) -> Unit = {},
    /** 去拍照, and whether it was 「大家在這裡拍的」 that asked. */
    onCapture: (publish: Boolean) -> Unit = {},
) {
    TravelScaffold(onBack, bottomPadding) {
        val spot = state.spot(spotId)
        if (spot == null) {
            TravelMissing(state.phase, onRetry)
            return@TravelScaffold
        }
        val s = spotState(spot)
        Column(
            Modifier.padding(horizontal = TujiSpace.S4).fillMaxWidth().background(TujiColor.Ink).padding(TujiSpace.S3),
            verticalArrangement = Arrangement.spacedBy(TujiSpace.S3),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(TujiSpace.S1)) {
                Text(spot.name, style = TujiType.h1, color = TujiColor.Paper, modifier = Modifier.semantics { heading() })
                Text("${spot.native} · ${spot.reading}", style = TujiType.bodySm, color = TujiColor.Paper3)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3)) {
                TujiProgressBar(
                    progress = s.progress.toDouble(),
                    modifier = Modifier.weight(1f).height(6.dp),
                    track = TujiColor.Ink2,
                    fill = TujiColor.AccumulationSoft,
                )
                Text(stringResource(R.string.travel_words_of, s.studied, s.total), style = TujiType.bodySmStrong, color = TujiColor.Paper)
            }
            SpotActions(s, onStudy, onNeedsMembership)
        }
        // What the page lists under its hero: the spot's words, or the
        // 自製圖鑑 cards taken here — one at a time, as iOS's filter has it.
        var shelf by rememberSaveable(spotId) { mutableStateOf(SpotShelf.Words) }
        TujiSegmented(
            options = listOf(
                SpotShelf.Words to stringResource(R.string.travel_seen_here),
                SpotShelf.Own to stringResource(R.string.travel_shot_here_mine),
                SpotShelf.Shared to stringResource(R.string.travel_shot_here_others),
            ),
            selected = shelf,
            onSelect = { shelf = it },
            textStyle = TujiType.bodyStrong,
            modifier = Modifier.padding(top = TujiSpace.S4, bottom = TujiSpace.S3),
        )
        if (shelf != SpotShelf.Words) {
            Row(
                Modifier
                    .padding(horizontal = TujiSpace.S4)
                    .padding(bottom = TujiSpace.S3)
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(TujiColor.Paper2)
                    .tujiClickable { onCapture(shelf == SpotShelf.Shared) },
                horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TujiGlyph.Camera(size = 16.dp, tint = TujiColor.Ink)
                Text(stringResource(R.string.travel_take_photo), style = TujiType.bodySmStrong, color = TujiColor.Ink)
            }
        }
        when (shelf) {
            SpotShelf.Words -> SpotWordGrid(s.words, score, onOpenWord)
            SpotShelf.Own ->
                if (ownWords.isEmpty()) {
                    SpotEmptyLine(stringResource(R.string.travel_spot_mine_empty))
                } else {
                    SpotWordGrid(ownWords, score, onOpenWord)
                }
            SpotShelf.Shared ->
                if (shared.isEmpty()) {
                    SpotEmptyLine(stringResource(R.string.travel_spot_others_empty))
                } else {
                    Column(Modifier.padding(horizontal = TujiSpace.S4), verticalArrangement = Arrangement.spacedBy(TujiSpace.S3)) {
                        shared.chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
                                row.forEach { item ->
                                    PublicItemTile(
                                        item = item,
                                        enabled = true,
                                        onOpen = { onOpenShared(item.slug) },
                                        onOpenAuthor = item.author?.let { author -> { onOpenAuthor(author.handle) } },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
        }
    }
}

/** What the spot page lists under its hero. */
private enum class SpotShelf { Words, Own, Shared }

/**
 * Three to a row, laid out by hand: the page already scrolls, and a lazy grid
 * inside a scrolling column has no height to measure against.
 */
@Composable
private fun SpotWordGrid(words: List<Word>, score: (String) -> Int?, onOpenWord: (String) -> Unit) {
    Column(Modifier.padding(horizontal = TujiSpace.S4), verticalArrangement = Arrangement.spacedBy(TujiSpace.S3)) {
        words.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
                row.forEach { word ->
                    WordTile(
                        word = word,
                        modifier = Modifier.weight(1f).tujiClickable { onOpenWord(word.id) },
                        badge = { MasteryScale(score(word.id)) },
                    )
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** One short line where a shelf has nothing yet. */
@Composable
private fun SpotEmptyLine(text: String) {
    Text(
        text,
        style = TujiType.bodySm,
        color = TujiColor.Ink3,
        modifier = Modifier.padding(horizontal = TujiSpace.S4).padding(top = TujiSpace.S2),
    )
}

@Composable
private fun SpotActions(state: TravelSpotState, onStudy: (StudyMode) -> Unit, onNeedsMembership: () -> Unit) {
    when {
        state.access == TravelSpotAccess.NeedsMembership -> Row(
            Modifier.fillMaxWidth().height(48.dp).background(TujiColor.BrandPrimary).tujiClickable(onClick = onNeedsMembership),
            horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TujiGlyph.Lock(size = 13.dp, tint = TujiColor.Ink)
            Text(stringResource(R.string.travel_spot_needs_membership), style = TujiType.bodySmStrong, color = TujiColor.Ink)
        }

        state.studyModes.isEmpty() -> Text(
            stringResource(if (state.total == 0) R.string.travel_words_on_the_way else R.string.travel_all_studied),
            style = TujiType.bodySm,
            color = TujiColor.Paper3,
        )

        else -> Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3)) {
            state.studyModes.forEach { mode ->
                Text(
                    stringResource(if (mode == StudyMode.New) R.string.travel_study_here else R.string.study_review_label),
                    style = TujiType.bodySmStrong,
                    color = TujiColor.Ink,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .background(if (mode == StudyMode.New) TujiColor.Current else TujiColor.Paper2)
                        .tujiClickable { onStudy(mode) }
                        .padding(vertical = TujiSpace.S3),
                )
            }
        }
    }
}
