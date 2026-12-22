package ca.traintimes.app.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import ca.traintimes.app.R
import ca.traintimes.app.welcome.LaunchMotion
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.app.welcome.animateOn

/** Which row of the route card. */
enum class RouteStop { FROM, TO }

/**
 * The tapped row as the search field (D54): its typed text, the current station as the grey hint (or "Choose …"), and
 * the X in the swap button's place.
 */
data class RouteCardPicking(
    val stop: RouteStop,
    val query: String,
    val current: String?,
    val placeholder: String,
    val cancelTag: String,
    val cancelLabel: String,
    val onQuery: (String) -> Unit,
    val onSubmit: () -> Unit,
    val onCancel: () -> Unit,
)

/**
 * The route card (the iPhone's `RouteCard`, D48): the ring, the dots and the pin beside From and To, each a name in
 * headline or its placeholder in body ink-tertiary, and the round corner button on the solid raised surface (no glass,
 * D164): the swap arrows, or the X while a station is picked or on the first launch's station step, when the card squares
 * its bottom corners for the list hanging under it. A tap on a name opens the picker on it; the swap plays `SwapMotion`
 * as the names trade (TT-165, D59).
 */
@Composable
fun RouteCard(
    from: String?,
    to: String?,
    fromPlaceholder: String,
    toPlaceholder: String,
    modifier: Modifier = Modifier,
    fromTag: String = "welcome.from",
    toTag: String = "welcome.to",
    onTap: ((RouteStop) -> Unit)? = null,
    picking: RouteCardPicking? = null,
    swapTag: String? = null,
    swapLabel: String? = null,
    canSwap: Boolean = true,
    onSwap: (() -> Unit)? = null,
    closeTag: String = "welcome.close",
    closeLabel: String? = null,
    onClose: (() -> Unit)? = null,
    /** False where the card already casts the union shadow with the list under it. */
    castsShadow: Boolean = true,
    /** Bumped when the route turned without the swap button (D116): the calm swap plays from the clock. */
    turnPlay: Int = 0,
    /** The From marker is the location arrow, not the ring: the app turned the route from the rider's place. */
    marksFrom: Boolean = false,
    /** AUTO under the swap arrows (TT-265, D135), popping once each time [autoMarkPops] is bumped. */
    autoMark: Boolean = false,
    autoMarkPops: Int = 0,
) {
    val plays = LocalPlaysLaunchMotion.current
    val showsClose = picking != null || onClose != null
    val bottomRadius by animateDpAsState(if (showsClose) 0.dp else TTRadius.lg, label = "corners")
    val shape = RoundedCornerShape(TTRadius.lg, TTRadius.lg, bottomRadius, bottomRadius)
    val shadow = if (LocalTTDark.current || showsClose || !castsShadow) Modifier else Modifier.dropShadow(
        shape,
        Shadow(radius = 2.dp, color = Color.Black.copy(alpha = 0.06f), offset = DpOffset(0.dp, 1.dp)),
    )

    // The swap from the tap's frame: the pose comes from the clock, the names having traded at once.
    var swapStart by remember { mutableLongStateOf(0L) }
    var calm by remember { mutableStateOf(false) }
    var elapsed by remember { mutableDoubleStateOf(SwapMotion.DURATION) }
    // A turn nobody tapped plays the calm form; one already played when the card first shows does not play again.
    var playedTurn by remember { mutableIntStateOf(turnPlay) }
    LaunchedEffect(turnPlay) {
        if (turnPlay == playedTurn) return@LaunchedEffect
        playedTurn = turnPlay
        if (!plays) return@LaunchedEffect
        calm = true
        swapStart = System.nanoTime()
    }
    LaunchedEffect(swapStart) {
        if (swapStart == 0L) return@LaunchedEffect
        val start = withFrameNanos { it }
        do {
            elapsed = (withFrameNanos { it } - start) / 1e9
        } while (elapsed < SwapMotion.DURATION)
    }
    val step = RouteCardSize.row.value + 1f / LocalDensity.current.density
    val pose = if (picking != null || elapsed >= SwapMotion.DURATION) SwapMotion.REST else SwapMotion.pose(elapsed, step, calm)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(shadow)
            .background(TTColor.surface, shape)
            .padding(start = TTSpace.s4, end = TTSpace.s2),
        horizontalArrangement = Arrangement.spacedBy(TTSpace.s3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RouteMarkers(
            Modifier.padding(top = (RouteCardSize.row - 12.dp) / 2).width(20.dp).height(RouteCardSize.row * 2),
            dotLights = pose.dotLights,
            pinScale = pose.pinScale,
            here = if (marksFrom) pose.marker else 0f,
        )
        // The names stay inside their column and the pill's 8 dp, so a name arcing sideways never covers the rail.
        Column(
            Modifier.weight(1f).drawWithContent {
                val inset = PILL_INSET.toPx()
                clipRect(-inset, 0f, size.width + inset, size.height) { this@drawWithContent.drawContent() }
            },
        ) {
            NameRow(RouteStop.FROM, from, fromPlaceholder, fromTag, pose.from, picking, onTap, Modifier.zIndex(2f))
            Hairline()
            NameRow(RouteStop.TO, to, toPlaceholder, toTag, pose.to, picking, onTap, Modifier.zIndex(1f))
        }
        if (showsClose || onSwap != null) {
            CornerButton(
                showsClose = showsClose,
                enabled = showsClose || canSwap,
                arrowDegrees = pose.arrowDegrees,
                scale = pose.buttonScale,
                autoMark = autoMark && !showsClose,
                autoMarkPops = autoMarkPops,
                tag = picking?.cancelTag ?: if (showsClose) closeTag else swapTag.orEmpty(),
                label = picking?.cancelLabel ?: if (showsClose) closeLabel else swapLabel,
                onClick = {
                    when {
                        picking != null -> picking.onCancel()
                        onClose != null -> onClose()
                        else -> {
                            if (plays) {
                                calm = false
                                swapStart = System.nanoTime()
                            }
                            onSwap?.invoke()
                        }
                    }
                },
            )
        }
    }
}

object RouteCardSize {
    val row = 48.dp
}

private val PILL_INSET = 8.dp

/** The arrows over AUTO (board 26). */
private const val AUTO_ARROW_SCALE = 0.86f

@Composable
private fun NameRow(
    stop: RouteStop,
    name: String?,
    placeholder: String,
    tag: String,
    pose: SwapMotion.NamePose,
    picking: RouteCardPicking?,
    onTap: ((RouteStop) -> Unit)?,
    modifier: Modifier,
) {
    if (picking != null && picking.stop == stop) {
        StationField(picking, Modifier.fillMaxWidth().height(RouteCardSize.row).testTag(tag))
        return
    }
    val label = @Composable { RouteName(name, placeholder, pose) }
    if (onTap == null) {
        Box(modifier.fillMaxWidth().height(RouteCardSize.row).testTag(tag), contentAlignment = Alignment.CenterStart) { label() }
    } else {
        TTButton(
            feel = HapticMoment.PRESS,
            onClick = { onTap(stop) },
            pressScale = 1f,
            contentAlignment = Alignment.CenterStart,
            modifier = modifier.fillMaxWidth().height(RouteCardSize.row).testTag(tag),
        ) {
            // The button stretches its content to the row; the name keeps its own size, centred on the row's height.
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) { label() }
        }
    }
}

/** The name, moved, pushed aside and lifted on a raised pill while it trades rows; the row itself stays put. */
@Composable
private fun RouteName(name: String?, placeholder: String, pose: SwapMotion.NamePose) {
    val dark = LocalTTDark.current
    val pillShape = RoundedCornerShape(10.dp)
    val pill = if (pose.pill <= 0f) Modifier else Modifier
        .dropShadow(
            pillShape,
            Shadow(
                radius = 7.dp,
                color = if (dark) Color.Black.copy(alpha = 0.5f) else TTColor.ink.copy(alpha = 0.14f),
                offset = DpOffset(0.dp, 6.dp),
                alpha = pose.pill,
            ),
        )
        .background(TTColor.surfaceRaised.copy(alpha = TTColor.surfaceRaised.alpha * pose.pill), pillShape)
    // The pill reaches 8 dp left of the name, so the name itself lines up with the hairline under it.
    Box(
        Modifier
            .offset(x = -PILL_INSET)
            .graphicsLayer {
                translationX = pose.x.dp.toPx()
                translationY = pose.y.dp.toPx()
                scaleX = pose.scale
                scaleY = pose.scale
                transformOrigin = TransformOrigin(0.5f, 0.5f)
            }
            .then(pill)
            .padding(horizontal = PILL_INSET, vertical = 2.dp),
    ) {
        if (name != null) {
            Text(name, style = TTFont.headline, color = TTColor.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            Text(placeholder, style = TTFont.body, color = TTColor.inkTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The tapped row as the search field: the current station as its grey hint in headline, else "Choose …" in body. */
@Composable
private fun StationField(picking: RouteCardPicking, modifier: Modifier) {
    val focus = remember { FocusRequester() }
    val plays = LocalPlaysLaunchMotion.current
    // A new field starts empty; what is typed goes to the model, which lists the matches.
    val text = remember(picking.stop) { TextFieldState(picking.query) }
    val onQuery by rememberUpdatedState(picking.onQuery)
    LaunchedEffect(text) { snapshotFlow { text.text.toString() }.collect { onQuery(it) } }
    LaunchedEffect(picking.stop) { if (plays) focus.requestFocus() }
    BasicTextField(
        state = text,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = TTFont.headline.copy(color = TTColor.ink),
        cursorBrush = SolidColor(TTColor.accent),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Words,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Search,
        ),
        onKeyboardAction = { picking.onSubmit() },
        modifier = modifier.focusRequester(focus),
        decorator = { field ->
            Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                if (text.text.isEmpty()) {
                    Text(
                        text = picking.current ?: picking.placeholder,
                        style = if (picking.current != null) TTFont.headline else TTFont.body,
                        color = TTColor.inkTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                field()
            }
        },
    )
}

/**
 * The round corner button on the raised surface: the swap arrows in accent, or the X in ink. The disc stays and only its
 * glyph turns (D54): the arrows leave to +90° at half size, the X comes in from -135°, and back.
 */
@Composable
private fun CornerButton(
    showsClose: Boolean,
    enabled: Boolean,
    arrowDegrees: Float,
    scale: Float,
    tag: String,
    label: String?,
    onClick: () -> Unit,
    autoMark: Boolean = false,
    autoMarkPops: Int = 0,
) {
    val plays = LocalPlaysLaunchMotion.current
    // AUTO (TT-265, D135): the arrows a little smaller and 5 dp higher over it, easing over 200 ms; a pop when earned.
    val auto by animateFloatAsState(if (autoMark) 1f else 0f, if (plays) tween(200, easing = LinearOutSlowInEasing) else snap(), label = "auto")
    val pop = remember { Animatable(1f) }
    var poppedAt by remember { mutableIntStateOf(autoMarkPops) }
    LaunchedEffect(autoMarkPops) {
        if (autoMarkPops == poppedAt) return@LaunchedEffect
        poppedAt = autoMarkPops
        if (!plays) return@LaunchedEffect
        pop.snapTo(0f)
        pop.animateTo(1f, TTMotion.pop.spec())
    }
    val autoLabel = stringResource(R.string.route_swap_auto)
    val close = animateOn(showsClose, if (showsClose) LaunchMotion.Spring(0.46, 0.82).spec() else LaunchMotion.close())
    // The swap plays its Tap as the names land, in the model (`HapticMoment.SWAP`); the X taps at once.
    TTButton(
        feel = if (showsClose) HapticMoment.PRESS else null,
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(TTSize.targetMin)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .testTag(tag)
            .semantics {
                label?.let { contentDescription = it }
                if (autoMark) stateDescription = autoLabel
            },
    ) {
        Box(Modifier.background(TTColor.surfaceRaised, CircleShape), contentAlignment = Alignment.Center) {
            val arrows = if (enabled) TTColor.accent else TTColor.inkTertiary.copy(alpha = 0.55f)
            if (close < 1f) {
                SwapGlyph(
                    arrows,
                    Modifier.size(TTSize.iconButtonGlyph).graphicsLayer {
                        alpha = 1 - close
                        rotationZ = arrowDegrees + 90 * close
                        val half = (1 - 0.5f * close) * (1 - (1 - AUTO_ARROW_SCALE) * auto)
                        scaleX = half
                        scaleY = half
                        translationY = -5.dp.toPx() * auto
                    },
                )
                if (auto > 0f) {
                    Text(
                        autoLabel,
                        style = TTFont.autoMark.copy(letterSpacing = 0.5.sp),
                        color = TTColor.accent,
                        maxLines = 1,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 6.dp)
                            .graphicsLayer {
                                alpha = auto * (1 - close)
                                scaleX = pop.value
                                scaleY = pop.value
                            }
                            .clearAndSetSemantics { },
                    )
                }
            }
            if (close > 0f) {
                CloseGlyph(
                    TTColor.ink,
                    Modifier.size(TTSize.iconButtonGlyph).graphicsLayer {
                        alpha = close
                        rotationZ = -135 * (1 - close)
                        val half = 0.5f + 0.5f * close
                        scaleX = half
                        scaleY = half
                    },
                )
            }
        }
    }
}

/**
 * The ring, three dots and the pin (the iPhone's `RouteMarkers`, regular size), 6 dp apart. The swap lights the dots
 * (accent, 1.8 times their size) and pops the pin from near its tip. [here] cross-fades the ring into the accent
 * location arrow (TT-235, D116): the app turned the route to leave from the rider's place.
 */
@Composable
fun RouteMarkers(modifier: Modifier = Modifier, dotLights: List<Float> = emptyList(), pinScale: Float = 1f, here: Float = 0f) {
    val ring = TTColor.inkSecondary
    val dot = TTColor.inkTertiary
    val pin = TTColor.accent
    Canvas(modifier) {
        val x = size.width / 2
        val gap = 6.dp.toPx()
        var y = 6.dp.toPx()
        if (here < 1f) {
            drawCircle(ring.copy(alpha = ring.alpha * (1 - here)), radius = (12.dp.toPx() - 2.5.dp.toPx()) / 2, center = Offset(x, y), style = Stroke(2.5.dp.toPx()))
        }
        if (here > 0f) {
            val arrow = 13.dp.toPx()
            drawPath(locationArrowPath(Offset(x - arrow / 2, y - arrow / 2), arrow), pin.copy(alpha = pin.alpha * here))
        }
        y += 6.dp.toPx() + gap
        repeat(3) { index ->
            val light = dotLights.getOrElse(index) { 0f }
            val color = if (light > 0f) androidx.compose.ui.graphics.lerp(dot, pin, light) else dot
            drawCircle(color, radius = 1.5.dp.toPx() * (1 + 0.8f * light), center = Offset(x, y + 1.5.dp.toPx()))
            y += 3.dp.toPx() + gap
        }
        val unit = 20.dp.toPx() / 24
        val origin = Offset(x - 10.dp.toPx(), y)
        val path = pinPath(origin, unit)
        scale(pinScale, pivot = origin + Offset(12f * unit, 20f * unit)) { drawPath(path, pin) }
    }
}

/**
 * The location arrow (the iPhone's `location.fill`), the app's own glyph (D164): an arrowhead pointing up and right with
 * its notch, in a square of [size] from [origin].
 */
internal fun locationArrowPath(origin: Offset, size: Float): Path {
    fun p(px: Float, py: Float) = Offset(origin.x + px * size / 24f, origin.y + py * size / 24f)
    return Path().apply {
        moveTo(p(21f, 3f).x, p(21f, 3f).y)
        lineTo(p(13.4f, 21f).x, p(13.4f, 21f).y)
        lineTo(p(11.2f, 12.8f).x, p(11.2f, 12.8f).y)
        lineTo(p(3f, 10.6f).x, p(3f, 10.6f).y)
        close()
    }
}

/** The location arrow alone, in [tint]: Automatic direction's capsule (TT-315). */
@Composable
fun LocationGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) { drawPath(locationArrowPath(Offset.Zero, size.minDimension), tint) }
}

/** The pin (the iPhone's `RoutePin`) on a 24-unit grid from `origin`: a drop with a hole, even-odd filled. */
internal fun pinPath(origin: Offset, unit: Float): Path {
    fun p(px: Float, py: Float) = Offset(origin.x + px * unit, origin.y + py * unit)
    return Path().apply {
        fillType = PathFillType.EvenOdd
        moveTo(p(12f, 22.5f).x, p(12f, 22.5f).y)
        cubicTo(p(12f, 22.5f).x, p(12f, 22.5f).y, p(19.5f, 15.9f).x, p(19.5f, 15.9f).y, p(19.5f, 9.8f).x, p(19.5f, 9.8f).y)
        arcTo(Rect(p(4.5f, 2.3f), Size(15f * unit, 15f * unit)), 0f, -180f, false)
        cubicTo(p(4.5f, 15.9f).x, p(4.5f, 15.9f).y, p(12f, 22.5f).x, p(12f, 22.5f).y, p(12f, 22.5f).x, p(12f, 22.5f).y)
        close()
        addOval(Rect(p(9.2f, 7f), Size(5.6f * unit, 5.6f * unit)))
    }
}

/** The X (the iPhone's `xmark`, semibold): two strokes corner to corner, the app's own glyph (D164). */
@Composable
fun CloseGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val inset = size.minDimension * 0.18f
        val stroke = Stroke(size.minDimension * 0.13f, cap = StrokeCap.Round)
        val path = Path().apply {
            moveTo(inset, inset)
            lineTo(size.width - inset, size.height - inset)
            moveTo(size.width - inset, inset)
            lineTo(inset, size.height - inset)
        }
        drawPath(path, tint, style = stroke)
    }
}

/** The swap arrows (the iPhone's `arrow.up.arrow.down`, semibold): up on the left, down on the right (D164). */
@Composable
fun SwapGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(size.minDimension * 0.11f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        val head = w * 0.17f
        val up = w * 0.3f
        val down = w * 0.7f
        val top = h * 0.1f
        val bottom = h * 0.9f
        val path = Path().apply {
            moveTo(up, bottom)
            lineTo(up, top)
            moveTo(up - head, top + head)
            lineTo(up, top)
            lineTo(up + head, top + head)
            moveTo(down, top)
            lineTo(down, bottom)
            moveTo(down - head, bottom - head)
            lineTo(down, bottom)
            lineTo(down + head, bottom - head)
        }
        drawPath(path, tint, style = stroke)
    }
}
