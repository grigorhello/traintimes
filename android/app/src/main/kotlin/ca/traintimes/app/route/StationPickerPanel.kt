package ca.traintimes.app.route

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.design.Hairline
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LineTile
import ca.traintimes.app.design.LocalTTDark
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSize
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.lineColor
import ca.traintimes.app.design.pinPath
import ca.traintimes.app.welcome.LaunchMotion
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.app.welcome.animateOn
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.rules.StationSuggestions
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The station list hanging under the route card as one surface with it (the iPhone's `StationPickerPanel`, D54, TT-200,
 * D83): Recent routes (Schedule only), Your stations with a clock, then the other field's lines from Union outward and
 * Other stations, or All stations; each row a 20 dp glyph, the name and its lines. A pick ticks, holds its press 120 ms,
 * then applies; a swipe down at the top cancels. Rows fall in with the picker's stagger.
 */
@Composable
fun StationPickerPanel(
    state: RouteForm.State,
    onPick: (Station) -> Unit,
    onPickRoute: (Route) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val plays = LocalPlaysLaunchMotion.current
    var revealed by remember { mutableStateOf(!plays) }
    LaunchedEffect(Unit) { revealed = true }
    var held by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun commit(id: String, pick: () -> Unit) {
        if (held != null) return
        held = id
        scope.launch {
            if (plays) delay(PICK_HOLD_MS)
            held = null
            pick()
        }
    }
    val cancelDistance = with(LocalDensity.current) { CANCEL_DISTANCE.toPx() }
    val pullToCancel = remember(onCancel) {
        object : NestedScrollConnection {
            var pulled = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0) {
                    pulled += available.y
                    if (pulled > cancelDistance) {
                        pulled = Float.NEGATIVE_INFINITY
                        onCancel()
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                pulled = 0f
                return Velocity.Zero
            }
        }
    }
    val shape = RoundedCornerShape(bottomStart = TTRadius.lg, bottomEnd = TTRadius.lg)
    Column(modifier.background(TTColor.surface, shape).clip(shape).testTag("stations.panel")) {
        // The seam with the card above, inset like the row separators.
        Hairline(Modifier.padding(start = INSET))
        // The other field crossfades its groups in 180 ms, with no second fall.
        AnimatedContent(
            targetState = state,
            transitionSpec = { (fadeIn(tween(180)) togetherWith fadeOut(tween(180))).using(null) },
            contentKey = { it.field },
            label = "field",
            modifier = Modifier.weight(1f, fill = false),
        ) { shown ->
            val entries = entries(shown)
            val list = rememberLazyListState()
            LaunchedEffect(shown.query) { if (list.firstVisibleItemIndex > 0) list.scrollToItem(0) }
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(bottom = TTSpace.s1 + TTSpace.s1 / 2),
                modifier = Modifier.fadesBottom(list.canScrollForward).nestedScroll(pullToCancel),
            ) {
                items(entries, key = { it.key }) { entry ->
                    Box(Modifier.fallsIn(entry.order, revealed)) {
                        when (entry) {
                            is Entry.Header -> Header(stringResource(entry.title))
                            is Entry.LineHeader -> LineHeader(entry.line)
                            is Entry.RouteRow -> RouteRow(entry.route, held == entry.key) { commit(entry.key) { onPickRoute(entry.route) } }
                            is Entry.StationRow -> StationRow(entry, shown.field, held == entry.key) {
                                commit(entry.key) { onPick(entry.row.station) }
                            }
                            Entry.None -> Text(
                                text = stringResource(R.string.stations_none),
                                style = TTFont.body,
                                color = TTColor.inkSecondary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = ROW_HEIGHT)
                                    .padding(horizontal = INSET, vertical = TTSpace.s4)
                                    .testTag("stations.none"),
                            )
                        }
                    }
                }
            }
        }
    }
}

private sealed interface Entry {
    val key: String
    val order: Int

    data class Header(val title: Int, override val order: Int) : Entry {
        override val key = "header.$title"
    }

    data class LineHeader(val line: Line, override val order: Int) : Entry {
        override val key = "stations.line.${line.id}"
    }

    data class RouteRow(val route: Route, override val order: Int) : Entry {
        override val key = "route.recent.${route.from.id}-${route.to.id}"
    }

    data class StationRow(
        val row: StationSuggestions.Row,
        val prefix: String,
        val clock: Boolean,
        val first: Boolean,
        override val order: Int,
    ) : Entry {
        override val key = prefix + row.station.id
    }

    data object None : Entry {
        override val key = "stations.none"
        override val order = 0
    }
}

/** The groups in order, each header sharing its first row's place in the fall. */
private fun entries(state: RouteForm.State): List<Entry> {
    val lists = state.lists
    val result = mutableListOf<Entry>()
    var order = 0
    fun stations(rows: List<StationSuggestions.Row>, prefix: String, clock: Boolean) {
        rows.forEachIndexed { index, row -> result += Entry.StationRow(row, prefix, clock, index == 0, order++) }
    }
    if (lists.suggestedRoutes.isNotEmpty()) {
        result += Entry.Header(R.string.route_recent, order)
        lists.suggestedRoutes.forEach { result += Entry.RouteRow(it, order++) }
    }
    if (lists.yourStations.isNotEmpty()) {
        result += Entry.Header(R.string.stations_yours, order)
        stations(lists.yourStations, "station.yours.", clock = true)
    }
    for (section in lists.lineSections) {
        result += Entry.LineHeader(section.line, order)
        stations(section.rows, "station.", clock = false)
    }
    if (lists.allStations.isNotEmpty()) {
        val title = when {
            lists.lineSections.isNotEmpty() -> R.string.stations_other
            state.query.isBlank() || lists.yourStations.isNotEmpty() -> R.string.stations_all
            else -> R.string.stations_results
        }
        result += Entry.Header(title, order)
        stations(lists.allStations, "station.", clock = false)
    }
    if (lists.hasNoMatch) result += Entry.None
    return result
}

@Composable
private fun Header(title: String) {
    Text(
        text = title,
        style = TTFont.footnote,
        color = TTColor.inkSecondary,
        modifier = Modifier.padding(start = INSET, end = INSET, top = TTSpace.s3, bottom = TTSpace.s1),
    )
}

@Composable
private fun LineHeader(line: Line) {
    Row(
        Modifier.padding(start = INSET, end = INSET, top = TTSpace.s3, bottom = TTSpace.s1).testTag("stations.line.${line.id}"),
        horizontalArrangement = Arrangement.spacedBy(TTSpace.s3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(GLYPH_COLUMN), contentAlignment = Alignment.Center) {
            Box(Modifier.size(10.dp).background(lineColor(line), CircleShape))
        }
        Text(text = line.name, style = TTFont.footnote.copy(fontWeight = FontWeight.SemiBold), color = TTColor.inkSecondary)
    }
}

@Composable
private fun StationRow(entry: Entry.StationRow, field: StationSuggestions.Field, held: Boolean, onPick: () -> Unit) {
    val row = entry.row
    val lines = if (row.isAllLines) stringResource(R.string.stations_all_lines) else row.lines.joinToString(", ")
    val detail = when {
        !row.isDisabled -> lines
        field == StationSuggestions.Field.FROM -> stringResource(R.string.stations_same_as_to, lines)
        else -> stringResource(R.string.stations_same_as_from, lines)
    }
    Column {
        if (!entry.first) Hairline(Modifier.padding(start = INSET))
        // The pick ticks at the tap, as the iPhone's selection feedback.
        TTButton(
            feel = HapticMoment.CHOICE,
            onClick = onPick,
            enabled = !row.isDisabled,
            pressScale = 1f,
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = ROW_HEIGHT).testTag(entry.key),
        ) { pressed ->
            Row(
                Modifier.background(rowPress(pressed || held)).padding(horizontal = INSET, vertical = TTSpace.s2),
                horizontalArrangement = Arrangement.spacedBy(TTSpace.s3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val tint = if (row.isDisabled) TTColor.inkTertiary else TTColor.inkSecondary
                Box(Modifier.width(GLYPH_COLUMN), contentAlignment = Alignment.Center) {
                    when {
                        entry.clock -> ClockGlyph(tint, Modifier.size(TTSize.iconSM))
                        field == StationSuggestions.Field.FROM -> RingGlyph(tint, Modifier.size(12.dp))
                        else -> PinGlyph(tint, Modifier.size(18.dp))
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = row.station.name,
                        style = TTFont.headline,
                        color = if (row.isDisabled) TTColor.inkTertiary else TTColor.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(text = detail, style = TTFont.footnote, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun RouteRow(route: Route, held: Boolean, onPick: () -> Unit) {
    TTButton(
        feel = HapticMoment.CHOICE,
        onClick = onPick,
        pressScale = 1f,
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = ROW_HEIGHT)
            .testTag("route.recent.${route.from.id}-${route.to.id}"),
    ) { pressed ->
        Row(
            Modifier.background(rowPress(pressed || held)).padding(horizontal = INSET, vertical = TTSpace.s2),
            horizontalArrangement = Arrangement.spacedBy(TTSpace.s3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiniRouteMarkers(Modifier.width(GLYPH_COLUMN).height(37.dp))
            Column(Modifier.weight(1f)) {
                val style = TTFont.recentRoute.copy(letterSpacing = (-0.2).sp)
                Text(route.from.name, style = style, color = TTColor.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(route.to.name, style = style, color = TTColor.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            route.line?.let { LineTile(it, small = true) }
        }
    }
}

/** A pressed or held row: the ink at 6 % in light, white at 8 % in dark. */
@Composable
private fun rowPress(pressed: Boolean): Color = when {
    !pressed -> Color.Transparent
    LocalTTDark.current -> Color.White.copy(alpha = 0.08f)
    else -> TTColor.ink.copy(alpha = 0.06f)
}

/** A row's place in the fall (the iPhone's `fallsIn`): fading, rising 28 dp and growing from 0.92, staggered. */
@Composable
private fun Modifier.fallsIn(order: Int, revealed: Boolean): Modifier {
    val delayMs = (LaunchMotion.rowDelay(order) * 1000).toLong()
    val fade = animateOn(revealed, tween(140, easing = LinearOutSlowInEasing), delayMs)
    val fall = animateOn(revealed, LaunchMotion.rowFall.spec(), delayMs)
    return graphicsLayer {
        alpha = fade
        val scale = 0.92f + 0.08f * fall
        scaleX = scale
        scaleY = scale
        translationY = (1 - fall) * (-28).dp.toPx()
    }
}

/** A long list fades out over its last 28 dp while more rows are below. */
private fun Modifier.fadesBottom(fades: Boolean): Modifier = if (!fades) this else this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = 28.dp.toPx()
        drawRect(
            Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - fade, endY = size.height),
            topLeft = Offset(0f, size.height - fade),
            size = Size(size.width, fade),
            blendMode = BlendMode.DstIn,
        )
    }

/** The clock beside Your stations (the iPhone's `clock`): a ring with its hands at ten past. */
@Composable
private fun ClockGlyph(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val stroke = size.minDimension * 0.1f
        val radius = (size.minDimension - stroke) / 2
        drawCircle(tint, radius = radius, style = Stroke(stroke))
        val c = center
        drawLine(tint, c, Offset(c.x, c.y - radius * 0.6f), stroke, StrokeCap.Round)
        drawLine(tint, c, Offset(c.x + radius * 0.45f, c.y + radius * 0.25f), stroke, StrokeCap.Round)
    }
}

/** The From ring. */
@Composable
private fun RingGlyph(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val stroke = 2.5.dp.toPx()
        drawCircle(tint, radius = (size.minDimension - stroke) / 2, style = Stroke(stroke))
    }
}

/** The To pin. */
@Composable
private fun PinGlyph(tint: Color, modifier: Modifier) {
    Canvas(modifier) { drawPath(pinPath(Offset.Zero, size.minDimension / 24), tint) }
}

/** The Recent rows' mini markers: a 10 dp ring, two dots, a 14 dp pin, 3 dp apart. */
@Composable
private fun MiniRouteMarkers(modifier: Modifier) {
    val ring = TTColor.inkSecondary
    val dot = TTColor.inkTertiary
    val pin = TTColor.accent
    Canvas(modifier) {
        val x = size.width / 2
        val gap = 3.dp.toPx()
        var y = 5.dp.toPx()
        drawCircle(ring, radius = (10.dp.toPx() - 2.dp.toPx()) / 2, center = Offset(x, y), style = Stroke(2.dp.toPx()))
        y += 5.dp.toPx() + gap
        repeat(2) {
            drawCircle(dot, radius = 1.dp.toPx(), center = Offset(x, y + 1.dp.toPx()))
            y += 2.dp.toPx() + gap
        }
        drawPath(pinPath(Offset(x - 7.dp.toPx(), y), 14.dp.toPx() / 24), pin)
    }
}

/** The card and the list are one surface casting one shadow (the iPhone's `ttAttachedPanel`): 0 16 22, ink 14 % light. */
@Composable
fun Modifier.attachedShadow(): Modifier {
    val dark = LocalTTDark.current
    return dropShadow(
        RoundedCornerShape(bottomStart = TTRadius.lg, bottomEnd = TTRadius.lg),
        Shadow(
            radius = 44.dp,
            color = if (dark) Color.Black.copy(alpha = 0.55f) else TTColor.ink.copy(alpha = 0.14f),
            offset = DpOffset(0.dp, 16.dp),
        ),
    )
}

private val ROW_HEIGHT = 56.dp
private val INSET = TTSpace.s4
private val GLYPH_COLUMN = 20.dp
private val CANCEL_DISTANCE = 60.dp
private const val PICK_HOLD_MS = 120L
