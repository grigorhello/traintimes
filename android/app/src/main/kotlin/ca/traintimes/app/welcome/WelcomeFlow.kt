package ca.traintimes.app.welcome

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsScreen
import ca.traintimes.app.design.AppSymbol
import ca.traintimes.app.design.Hairline
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LineTile
import ca.traintimes.app.design.LineTileSize
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.LocalTTDark
import ca.traintimes.app.design.PrimaryButton
import ca.traintimes.app.design.RouteCard
import ca.traintimes.app.design.RouteStop
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSize
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.TextButton
import ca.traintimes.app.design.lineColor
import ca.traintimes.app.route.RouteFormScreen
import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.Station
import ca.traintimes.shared.rules.StationSuggestions.Field
import kotlin.math.floor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * The first launch (the iPhone's `WelcomeFlowView`, TT-206, D94), against boards 1 to 6 of the Route and stations
 * canvas with TT-301's Android choices (D164): Bloom becomes the welcome (the network's picture, "Welcome to Train
 * Times", "Choose your line"), then step 1, your line, and step 2, your station, which is already Schedule's header. The
 * seven line tiles are the thread through it: drawn once above every step, they fly from the picture's tips to the
 * list's rows and the chosen one on to the line's seat. No tab bar, no permission, nothing disabled. Drawn edge to edge.
 *
 * `startsOnSplash` false draws the welcome at rest; with [LocalPlaysLaunchMotion] false nothing moves and the tiles sit
 * in their rows (screenshot tests, the UI test).
 */
@Composable
fun WelcomeFlow(
    model: WelcomeViewModel,
    onRoute: (Route) -> Unit,
    modifier: Modifier = Modifier,
    startsOnSplash: Boolean = LocalPlaysLaunchMotion.current,
    timing: LaunchMotion.Timing = LaunchMotion.Timing.QUICK,
    onBloomPlayed: () -> Unit = {},
) {
    val plays = LocalPlaysLaunchMotion.current
    val haptics = LocalHaptics.current
    val density = LocalDensity.current
    val step by model.step.collectAsState()

    // Bloom's clock, in seconds; past its end the picture is at rest.
    var bloomT by remember { mutableDoubleStateOf(if (startsOnSplash) 0.0 else Double.MAX_VALUE) }
    var onSplash by remember { mutableStateOf(startsOnSplash) }
    var wordsIn by remember { mutableStateOf(!startsOnSplash) }
    var glintFrom by remember { mutableStateOf<Long?>(null) }
    var frameNanos by remember { mutableLongStateOf(0L) }

    // Bloom (2.1 s on the first launches, 1.3 s after them, D102), then the picture glides down 64 dp as the mark eases
    // to 76 and the splash's name fades; the words rise 120 ms into the glide, then the button and the footnote. The
    // glint starts once it has all settled.
    LaunchedEffect(Unit) {
        if (!startsOnSplash) return@LaunchedEffect
        // One light transient as the first tiles pop, at Bloom's own pace (D100, D102).
        if (plays) haptics.play(HapticFeel.BLOOM, (timing.tileStart * 1000).toLong())
        val start = withFrameNanos { it }
        while (bloomT * 1000 < timing.bloomMs) {
            val now = withFrameNanos { it }
            bloomT = (now - start) / 1e9
        }
        bloomT = Double.MAX_VALUE
        onBloomPlayed()
        onSplash = false
        wordsIn = true
        delay(600)
        if (plays) glintFrom = withFrameNanos { it }
    }
    LaunchedEffect(glintFrom) {
        if (glintFrom == null) return@LaunchedEffect
        while (true) frameNanos = withFrameNanos { it }
    }

    val pose = if (bloomT == Double.MAX_VALUE) BloomPose.REST else BloomPose.at(bloomT, timing)
    val settle = animateOn(!onSplash, LaunchMotion.glide.spec())
    val nameShown = animateOn(onSplash, LaunchMotion.easeOut(0.18))
    val rowCenters = remember { mutableStateMapOf<String, Offset>() }
    var seatCenter by remember { mutableStateOf<Offset?>(null) }
    val tilesInPlace = !plays

    BoxWithConstraints(modifier.fillMaxSize().background(TTColor.canvas)) {
        val layout = WelcomeLayout(maxWidth.value, maxHeight.value)
        val insets = Insets(
            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
            bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
        )
        val pictureOffset = LaunchMotion.GLIDE * settle
        val splashGeometry = NetworkGeometry(layout.splashHub, layout.scale)
        fun welcomeTip(index: Int) = splashGeometry.tip(index) + Offset(0f, pictureOffset)
        fun report(id: String): Modifier = if (tilesInPlace) Modifier else Modifier.onGloballyPositioned {
            rowCenters[id] = it.boundsInRoot().center / density.density
        }

        Crossfade(targetState = step, animationSpec = if (plays) LaunchMotion.letGo<Float>() else snap<Float>(), label = "step") { shown ->
            when (shown) {
                WelcomeViewModel.Step.Welcome -> Box(Modifier.fillMaxSize()) {
                    BloomStage(
                        layout = layout,
                        pose = pose,
                        markSize = (96f - 20f * settle).dp,
                        pictureOffset = pictureOffset,
                        nameShown = nameShown,
                        glint = glintFrom?.let { glint(splashGeometry, it, frameNanos) },
                    )
                    if (!onSplash) {
                        // Each tile on the picture picks its line and skips the list; the line ticks in the model.
                        model.lines.forEachIndexed { index, entry ->
                            TTButton(
                                feel = null,
                                onClick = { model.pick(entry.id, fromMap = true) },
                                modifier = Modifier
                                    .centredAt(welcomeTip(index))
                                    .size(TTSize.targetMin)
                                    .testTag("welcome.map.${entry.id}")
                                    .semantics { contentDescription = entry.line.name },
                            ) {
                                if (tilesInPlace) LineTile(entry.line, Modifier.size(LineTileSize.size))
                            }
                        }
                    }
                    WelcomeWords(layout, wordsIn)
                    val buttonIn = animateOn(wordsIn, LaunchMotion.glide.spec(), delayMs = 240)
                    PrimaryButton(
                        text = stringResource(R.string.welcome_choose),
                        feel = HapticMoment.PRESS,
                        onClick = { if (wordsIn) model.chooseYourLine() },
                        minHeight = 52.dp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = TTSpace.s5)
                            .padding(bottom = insets.buttonBottom)
                            .fillMaxWidth()
                            .rises(buttonIn)
                            .testTag("welcome.choose"),
                    )
                    val footnoteIn = animateOn(wordsIn, LaunchMotion.easeOut(0.3), delayMs = 320)
                    WelcomeFootnote(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = insets.footnoteBottom)
                            .graphicsLayer { alpha = footnoteIn },
                    )
                }
                WelcomeViewModel.Step.Lines -> WelcomeLinesStep(
                    model = model,
                    insets = insets,
                    tilesInPlace = tilesInPlace,
                    report = ::report,
                )
                is WelcomeViewModel.Step.Station -> {
                    val line = GoNetwork.line(shown.lineId)
                    if (line != null) {
                        WelcomeStationStep(
                            line = line,
                            unionIsFirst = shown.unionIsFirst,
                            insets = insets,
                            tilesInPlace = tilesInPlace,
                            onSeat = { seatCenter = it.boundsInRoot().center / density.density },
                            onPick = { station -> model.route(station) },
                            onRoute = onRoute,
                            onBack = model::backToLines,
                            onSearch = model::search,
                        )
                    }
                }
                WelcomeViewModel.Step.Search -> {
                    val form by model.routeForm.collectAsState()
                    LaunchedEffect(Unit) { Analytics.screen(AnalyticsScreen.ROUTE_FORM) }
                    form?.let { RouteFormScreen(it, onShowTrains = onRoute, onBack = model::backFromSearch) }
                }
            }
        }

        if (!tilesInPlace) {
            model.lines.forEachIndexed { index, entry ->
                FlyingTile(
                    index = index,
                    entry = entry,
                    step = { step },
                    welcomeTip = { welcomeTip(index) },
                    rowCenter = { rowCenters[entry.id] },
                    seatCenter = { seatCenter },
                    pop = pose.tiles[index],
                )
            }
        }
    }
}

/** The status and navigation bars' room, and the welcome's bottom places: 78 and 44 dp up as on the iPhone, or more. */
internal data class Insets(val top: Dp, val bottom: Dp) {
    val footnoteBottom: Dp get() = max(44.dp, bottom + 12.dp)
    val buttonBottom: Dp get() = footnoteBottom + 34.dp
}

/** The glint's line and head now: a 16 dp white dash runs from a tip to the hub every 1.3 s, 2.4 s after settling. */
private fun glint(geometry: NetworkGeometry, from: Long, now: Long): Pair<Int, Float>? {
    val elapsed = (now - from) / 1e9 - LaunchMotion.GLINT_FIRST
    if (elapsed <= 0) return null
    val cycle = floor(elapsed / LaunchMotion.GLINT_EVERY).toInt()
    val index = cycle % PictureLines.size
    val within = elapsed - cycle * LaunchMotion.GLINT_EVERY
    if (within >= LaunchMotion.GLINT_DURATION) return null
    val dash = LaunchMotion.GLINT_LENGTH / geometry.length(index).coerceAtLeast(1f)
    return index to (1 - within / LaunchMotion.GLINT_DURATION * (1 + dash)).toFloat()
}

/** Rises 10 dp and fades in as `value` goes from 0 to 1. */
private fun Modifier.rises(value: Float): Modifier = graphicsLayer {
    alpha = value.coerceIn(0f, 1f)
    translationY = (1 - value) * 10.dp.toPx()
}

/** One tile above every step: on the picture it rides the glide, between steps it flies 24 ms after the one before. */
@Composable
private fun FlyingTile(
    index: Int,
    entry: GoNetwork.LineStations,
    step: () -> WelcomeViewModel.Step,
    welcomeTip: () -> Offset,
    rowCenter: () -> Offset?,
    seatCenter: () -> Offset?,
    pop: Float,
) {
    val place = remember { Animatable(welcomeTip(), Offset.VectorConverter) }
    var ridesPicture by remember { mutableStateOf(true) }
    val onWelcome = step() == WelcomeViewModel.Step.Welcome
    LaunchedEffect(onWelcome) {
        if (onWelcome) {
            if (!ridesPicture) {
                delay(24L * index)
                place.animateTo(welcomeTip(), LaunchMotion.glide.spec())
                ridesPicture = true
            }
            return@LaunchedEffect
        }
        if (ridesPicture) {
            place.snapTo(welcomeTip())
            ridesPicture = false
            delay(24L * index)
        }
        snapshotFlow {
            when (val now = step()) {
                is WelcomeViewModel.Step.Station ->
                    if (now.lineId == entry.id) seatCenter() ?: rowCenter() else rowCenter()
                else -> rowCenter()
            } ?: welcomeTip()
        }.collectLatest { place.animateTo(it, LaunchMotion.glide.spec()) }
    }
    val shown = when (val now = step()) {
        is WelcomeViewModel.Step.Station -> now.lineId == entry.id
        WelcomeViewModel.Step.Search -> false
        else -> true
    }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, LaunchMotion.letGo(), label = "tile")
    LineTile(
        entry.line,
        Modifier
            .centredAt(if (ridesPicture) welcomeTip() else place.value)
            .graphicsLayer {
                val scale = 0.6f + 0.4f * pop
                scaleX = scale
                scaleY = scale
                this.alpha = alpha * pop.coerceIn(0f, 1f)
            },
    )
}

/** "Welcome to / Train Times" and the promise, centred from 58 dp under the welcome's hub. */
@Composable
private fun WelcomeWords(layout: WelcomeLayout, wordsIn: Boolean) {
    val words = animateOn(wordsIn, LaunchMotion.glide.spec(), delayMs = 120)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = (layout.welcomeHub.y + 58f).dp)
            .padding(horizontal = TTSpace.s5)
            .rises(words),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TTSpace.s2),
    ) {
        Text(
            text = stringResource(R.string.welcome_title),
            style = TTFont.largeTitle.copy(letterSpacing = (-0.6).sp),
            color = TTColor.ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() }.testTag("welcome.title"),
        )
        Text(
            text = stringResource(R.string.welcome_tagline),
            style = TTFont.body,
            color = TTColor.inkSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

/** "Independent app. No account, no ads." at the bottom of the welcome and step 1. */
@Composable
private fun WelcomeFootnote(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.welcome_footnote),
        style = TTFont.footnote,
        color = TTColor.inkTertiary,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(horizontal = TTSpace.s5),
    )
}

/** Step 1 or 2 of 2: two 18 × 4 dp segments, 4 dp apart, the first in accent and the second too on step 2. */
@Composable
private fun WelcomeStepMark(step: Int, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.welcome_step, step)
    Row(
        modifier.testTag("welcome.step").semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        StepSegment(isOn = true)
        StepSegment(isOn = step >= 2)
    }
}

@Composable
private fun StepSegment(isOn: Boolean) {
    Box(
        Modifier
            .size(width = 18.dp, height = 4.dp)
            .background(if (isOn) TTColor.accent else TTColor.inkTertiary.copy(alpha = 0.34f), CircleShape),
    )
}

/** A pressed row: the ink at 6 % in light, white at 8 % in dark, as the picker's rows. */
@Composable
private fun rowPress(pressed: Boolean): Color = when {
    !pressed -> Color.Transparent
    LocalTTDark.current -> Color.White.copy(alpha = 0.08f)
    else -> TTColor.ink.copy(alpha = 0.06f)
}

/** The sheet card (the iPhone's `ttSheetCard`): the surface, a soft drop in light, a 0.5 dp white 8 % edge in dark. */
private fun Modifier.sheetCard(radius: Dp, surface: Color, dark: Boolean): Modifier {
    val shape = RoundedCornerShape(radius)
    return if (dark) {
        background(surface, shape).border(0.5.dp, Color.White.copy(alpha = 0.08f), shape)
    } else {
        dropShadow(shape, Shadow(radius = 2.dp, color = Color.Black.copy(alpha = 0.06f), offset = DpOffset(0.dp, 1.dp)))
            .background(surface, shape)
    }
}

// Step 1

/**
 * Step 1 of 2, board 4: the name (back to the welcome), "Which GO line is yours?", one card of the seven lines and the
 * footnote. The rows hold room for their tiles, which fly in from the picture above them. "Search stations" under the
 * card opens the route form with its station picker (TT-303).
 */
@Composable
private fun WelcomeLinesStep(
    model: WelcomeViewModel,
    insets: Insets,
    tilesInPlace: Boolean,
    report: (String) -> Modifier,
) {
    var appeared by remember { mutableStateOf(tilesInPlace) }
    LaunchedEffect(Unit) { appeared = true }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = insets.top + TTSpace.s3)
                .padding(horizontal = TTSpace.s5),
        ) {
            val headerIn = animateOn(appeared, LaunchMotion.easeOut(0.24, 0.12))
            Row(
                Modifier.fillMaxWidth().height(LineTileSize.size).padding(start = 2.dp).graphicsLayer { alpha = headerIn },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TTButton(
                    feel = HapticMoment.PRESS,
                    onClick = model::backToWelcome,
                    modifier = Modifier.requiredHeight(TTSize.targetMin).testTag("welcome.home"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TTSpace.s2)) {
                        Box(Modifier.size(width = 20.dp, height = 24.dp), contentAlignment = Alignment.Center) {
                            AppSymbol(31.dp, TTColor.accent, Modifier.requiredSize(31.dp).offset(y = (-1.7).dp))
                        }
                        Text(
                            text = stringResource(R.string.app_name),
                            style = TTFont.headline.copy(letterSpacing = (-0.4).sp),
                            color = TTColor.ink,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                WelcomeStepMark(1)
            }
            val question = animateOn(appeared, LaunchMotion.glide.spec(), delayMs = 140)
            Text(
                text = stringResource(R.string.welcome_which_line),
                style = TTFont.largeTitle.copy(letterSpacing = (-0.6).sp),
                color = TTColor.ink,
                modifier = Modifier.padding(top = 14.dp, start = 2.dp).rises(question).semantics { heading() },
            )
            LinesCard(model, appeared, tilesInPlace, report, Modifier.padding(top = 22.dp))
            // The station search for riders who would rather type (TT-303).
            val searchIn = animateOn(appeared, LaunchMotion.easeOut(0.3), delayMs = 440)
            TextButton(
                text = stringResource(R.string.welcome_search),
                feel = HapticMoment.PRESS,
                onClick = model::searchStations,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = TTSpace.s3)
                    .graphicsLayer { alpha = searchIn }
                    .testTag("welcome.search"),
            )
        }
        WelcomeFootnote(Modifier.align(Alignment.BottomCenter).padding(bottom = insets.footnoteBottom))
    }
}

@Composable
private fun LinesCard(
    model: WelcomeViewModel,
    appeared: Boolean,
    tilesInPlace: Boolean,
    report: (String) -> Modifier,
    modifier: Modifier = Modifier,
) {
    val cardIn = animateOn(appeared, LaunchMotion.easeOut(0.26, 0.16))
    val dividersIn = animateOn(appeared, LaunchMotion.easeOut(0.2, 0.32))
    Box(modifier.fillMaxWidth()) {
        // The card's surface fades in under the tiles as they land.
        val dark = LocalTTDark.current
        val surface = TTColor.surface
        Box(Modifier.matchParentSize().graphicsLayer { alpha = cardIn }.sheetCard(TTRadius.xl, surface, dark))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(TTRadius.xl))) {
            model.lines.forEachIndexed { index, entry ->
                if (index > 0) {
                    Hairline(Modifier.padding(start = 60.dp).graphicsLayer { alpha = dividersIn })
                }
                val nameIn = animateOn(appeared, LaunchMotion.easeOut(0.3), delayMs = (280 + 24 * index).toLong())
                // A line ticks in the model (`pick`).
                TTButton(
                    feel = null,
                    onClick = { model.pick(entry.id) },
                    pressScale = 1f,
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier.fillMaxWidth().height(60.dp).testTag("welcome.line.${entry.id}"),
                ) { pressed ->
                    Row(
                        Modifier.background(rowPress(pressed)).padding(horizontal = TTSpace.s4),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(TTSpace.s3),
                    ) {
                        Box(Modifier.size(LineTileSize.size).then(report(entry.id))) {
                            if (tilesInPlace) LineTile(entry.line)
                        }
                        Text(
                            text = entry.line.name,
                            style = TTFont.headline,
                            color = TTColor.ink,
                            modifier = Modifier.graphicsLayer { alpha = nameIn },
                        )
                    }
                }
            }
        }
    }
}

// Step 2

/**
 * Step 2 of 2, board 5: Schedule's own header (the line's seat and name, the route card with Union filled in and "Your
 * station" in the other row, the X going back) with the line's stations hanging under the card, from Union outward. A
 * station's row keeps its press for a moment, the list folds into the card, then Schedule takes over.
 */
@Composable
private fun WelcomeStationStep(
    line: GoNetwork.LineStations,
    unionIsFirst: Boolean,
    insets: Insets,
    tilesInPlace: Boolean,
    onSeat: (androidx.compose.ui.layout.LayoutCoordinates) -> Unit,
    onPick: (Station) -> Route?,
    onRoute: (Route) -> Unit,
    onBack: () -> Unit,
    onSearch: (Field) -> Unit,
) {
    val plays = LocalPlaysLaunchMotion.current
    var picked by remember { mutableStateOf<Station?>(null) }
    LaunchedEffect(picked) {
        val station = picked ?: return@LaunchedEffect
        val route = onPick(station) ?: return@LaunchedEffect
        if (plays) delay(240)
        onRoute(route)
    }
    val stepMark = animateOn(picked == null, LaunchMotion.close())
    Column(
        Modifier
            .fillMaxSize()
            .padding(top = insets.top + TTSpace.s3)
            .padding(horizontal = TTSpace.s5),
    ) {
        Row(
            Modifier.fillMaxWidth().height(LineTileSize.size).padding(start = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(LineTileSize.size).onGloballyPositioned(onSeat)) {
                if (tilesInPlace) LineTile(line.line)
            }
            Text(
                text = line.line.name,
                style = TTFont.lineName.copy(letterSpacing = (-0.6).sp),
                color = TTColor.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() }.testTag("welcome.lineName"),
            )
            WelcomeStepMark(2, Modifier.graphicsLayer { alpha = stepMark })
        }
        val union = GoNetwork.union.name
        val stackShape = RoundedCornerShape(TTRadius.lg)
        val shadow = if (LocalTTDark.current) Color.Black.copy(alpha = 0.55f) else TTColor.ink.copy(alpha = 0.14f)
        val shadowIn = animateOn(picked == null, LaunchMotion.close())
        // The card and the list under it are one surface and cast one shadow (the iPhone's `ttAttachedPanel`).
        Column(
            Modifier
                .padding(top = 10.dp)
                .weight(1f, fill = false)
                .padding(bottom = TTSpace.s3 + insets.bottom)
                .dropShadow(stackShape, Shadow(radius = 44.dp, color = shadow, offset = DpOffset(0.dp, 16.dp), alpha = shadowIn)),
        ) {
            RouteCard(
                from = if (unionIsFirst) union else picked?.name,
                to = if (unionIsFirst) picked?.name else union,
                fromPlaceholder = stringResource(if (unionIsFirst) R.string.route_choose_from else R.string.welcome_your_station),
                toPlaceholder = stringResource(if (unionIsFirst) R.string.welcome_your_station else R.string.route_choose_to),
                // A name opens the station search on its row, Union kept where it was (TT-303).
                onTap = if (picked == null) {
                    { onSearch(if (it == RouteStop.FROM) Field.FROM else Field.TO) }
                } else {
                    null
                },
                closeLabel = stringResource(R.string.button_cancel),
                onClose = if (picked == null) onBack else null,
            )
            AnimatedVisibility(
                visible = picked == null,
                enter = EnterTransition.None,
                exit = if (plays) {
                    shrinkVertically(LaunchMotion.close<IntSize>(), shrinkTowards = Alignment.Top) + fadeOut(tween(88, delayMillis = 132))
                } else {
                    ExitTransition.None
                },
                modifier = Modifier.weight(1f, fill = false),
            ) {
                StationsPanel(line, onPick = { if (picked == null) picked = it })
            }
        }
    }
}

/**
 * The line's stations under the route card as one surface with it, each row with a ring on the line's own rail in its
 * colour; the rows fall in with the picker's stagger. A long line scrolls.
 */
@Composable
private fun StationsPanel(line: GoNetwork.LineStations, onPick: (Station) -> Unit) {
    val ink = lineColor(line.line, if (LocalTTDark.current) 0.42 else 0.0)
    val surface = TTColor.surface
    val plays = LocalPlaysLaunchMotion.current
    var revealed by remember { mutableStateOf(!plays) }
    LaunchedEffect(Unit) { revealed = true }
    val railIn = animateOn(revealed, LaunchMotion.easeOut(0.3, 0.1))
    val shape = RoundedCornerShape(bottomStart = TTRadius.lg, bottomEnd = TTRadius.lg)
    val scroll = rememberScrollState()
    Column(
        Modifier
            .background(TTColor.surface, shape)
            .clip(shape)
            .testTag("welcome.stations"),
    ) {
        Hairline(Modifier.padding(start = PANEL_INSET))
        Column(
            Modifier
                .fadesBottom(scroll.canScrollForward)
                .verticalScroll(scroll)
                .padding(bottom = TTSpace.s1)
                .drawBehind {
                    // The rail from the first ring to the last, behind them.
                    val x = (PANEL_INSET + GLYPH_COLUMN / 2).toPx()
                    val row = ROW_HEIGHT.toPx()
                    drawRect(
                        ink,
                        topLeft = Offset(x - RAIL.toPx() / 2, row / 2),
                        size = Size(RAIL.toPx(), row * (line.stations.size - 1).coerceAtLeast(0)),
                        alpha = railIn,
                    )
                },
        ) {
            line.stations.forEachIndexed { index, station ->
                StationRow(station, index, ink, surface, revealed) { onPick(station) }
            }
        }
    }
}

@Composable
private fun StationRow(station: Station, index: Int, ink: Color, surface: Color, revealed: Boolean, onPick: () -> Unit) {
    val delayMs = (LaunchMotion.rowDelay(index) * 1000).toLong()
    val fade = animateOn(revealed, tween(140, easing = androidx.compose.animation.core.LinearOutSlowInEasing), delayMs)
    val fall = animateOn(revealed, LaunchMotion.rowFall.spec(), delayMs)
    Box(
        Modifier.graphicsLayer {
            alpha = fade
            val scale = 0.92f + 0.08f * fall
            scaleX = scale
            scaleY = scale
            translationY = (1 - fall) * (-28).dp.toPx()
        },
    ) {
        // Silent at the tap: Rail joint answers 260 ms later, as the first trains land (HapticMoment.FIRST_TRAINS, D100).
        TTButton(
            feel = null,
            onClick = onPick,
            pressScale = 1f,
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier.fillMaxWidth().height(ROW_HEIGHT).testTag("welcome.station.${station.id}"),
        ) { pressed ->
            Row(
                Modifier.background(rowPress(pressed)).padding(horizontal = PANEL_INSET),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TTSpace.s3),
            ) {
                Box(Modifier.width(GLYPH_COLUMN), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(RING)) {
                        drawCircle(surface)
                        drawCircle(ink, radius = (size.minDimension - RAIL.toPx()) / 2, style = Stroke(RAIL.toPx()))
                    }
                }
                Text(text = station.name, style = TTFont.headline, color = TTColor.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (index > 0) {
            Hairline(Modifier.padding(start = 48.dp))
        }
    }
}

/** A long line's list fades out over its last 28 dp while more rows are below, as the iPhone's does. */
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

private val ROW_HEIGHT = 52.dp
private val PANEL_INSET = TTSpace.s4
private val GLYPH_COLUMN = 20.dp
private val RING = 13.dp
private val RAIL = 3.dp
