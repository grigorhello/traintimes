package ca.traintimes.app.direction

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.alerts.CAPSULE_FONT
import ca.traintimes.app.alerts.CAPSULE_HEIGHT
import ca.traintimes.app.alerts.CAPSULE_RADIUS
import ca.traintimes.app.alerts.GLYPH
import ca.traintimes.app.design.LocalTTDark
import ca.traintimes.app.design.LocationGlyph
import ca.traintimes.app.design.PrimaryButton
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSize
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.welcome.LaunchMotion
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.formatter.TimeFormatter
import kotlin.time.Instant

/** Automatic direction's look, from the activity; null in screenshots and where Schedule is drawn alone. */
val LocalDirectionLook = staticCompositionLocalOf<DirectionLook?> { null }

/**
 * Where the direction capsule comes and goes (the bell capsule's stage, D71): at the bottom of Schedule's space, rising
 * 12 dp as it fades in and leaving 8 dp down, while no bell's capsule is up (the look takes its own away then).
 */
@Composable
fun DirectionCapsuleStage(
    capsule: DirectionCapsule?,
    onAction: () -> Unit,
    onHold: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val plays = LocalPlaysLaunchMotion.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val rise = with(density) { 12.dp.roundToPx() }
    val fall = with(density) { 8.dp.roundToPx() }
    AnimatedContent(
        targetState = capsule,
        contentKey = { it?.id },
        transitionSpec = {
            if (!plays) {
                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            } else if (initialState == null) {
                (fadeIn(tween(150)) + slideInVertically(LaunchMotion.Spring(0.45, 0.68).spec()) { rise } + scaleIn(initialScale = 0.94f)) togetherWith fadeOut(tween(0))
            } else if (targetState == null) {
                fadeIn(tween(0)) togetherWith (fadeOut(tween(160)) + slideOutVertically(tween(160)) { fall })
            } else {
                fadeIn(tween(180, delayMillis = 60)) togetherWith fadeOut(tween(120))
            }
        },
        contentAlignment = Alignment.BottomCenter,
        modifier = modifier,
        label = "direction.capsule",
    ) { shown ->
        if (shown != null) DirectionCapsuleView(shown, onAction, Modifier.pointerInput(shown.id) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                onHold(true)
                waitForUpOrCancellation()
                onHold(false)
            }
        })
    }
}

/**
 * The direction capsule (the iPhone's `AlertCapsuleView(nameLine:)`, D116; D164 (b): the solid raised surface, no
 * glass): the location arrow, "Now from Union" with Undo, "Trains from Union?" with Switch, or "Won’t switch by itself
 * for an hour" alone. Only the station's name is cut short when the line is too long.
 */
@Composable
fun DirectionCapsuleView(capsule: DirectionCapsule, onAction: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(CAPSULE_RADIUS)
    val dark = LocalTTDark.current
    val shadow = Shadow(radius = 15.dp, color = if (dark) Color.Black.copy(alpha = 0.45f) else TTColor.ink.copy(alpha = 0.14f), offset = DpOffset(0.dp, 10.dp))
    val (format, name, action) = when (val kind = capsule.kind) {
        is DirectionCapsule.Kind.Turned -> Triple(stringResource(R.string.direction_capsule_turned, "\u0000"), kind.station, R.string.button_undo)
        is DirectionCapsule.Kind.Asks -> Triple(stringResource(R.string.direction_capsule_ask, "\u0000"), kind.station, R.string.direction_capsule_switch)
        DirectionCapsule.Kind.Kept -> Triple(stringResource(R.string.direction_capsule_kept), "", null)
    }
    val before = format.substringBefore('\u0000')
    val after = if ('\u0000' in format) format.substringAfter('\u0000') else ""
    Box(
        modifier
            .dropShadow(shape, shadow)
            .background(TTColor.surface, shape)
            .background(TTColor.capsuleGlass, shape)
            .testTag("direction.capsule"),
    ) {
        Row(
            Modifier.height(CAPSULE_HEIGHT).padding(start = 18.dp, end = if (action == null) 18.dp else TTSpace.s1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LocationGlyph(TTColor.accent, Modifier.padding(end = TTSpace.s2).size(GLYPH - 2.dp))
            if (before.isNotEmpty()) Text(before, style = CAPSULE_FONT, color = TTColor.ink, maxLines = 1)
            if (name.isNotEmpty()) {
                Text(name, style = CAPSULE_FONT, color = TTColor.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            }
            if (after.isNotEmpty()) Text(after, style = CAPSULE_FONT, color = TTColor.ink, maxLines = 1)
            if (action != null) {
                // Undo and Switch play their own feel in the look (Tap; Switch's as the names land).
                TTButton(
                    feel = null,
                    onClick = onAction,
                    modifier = Modifier.padding(start = TTSpace.s3).height(TTSize.targetMin).testTag("direction.capsule.action"),
                ) {
                    Box(Modifier.background(TTColor.capsulePill, CircleShape).padding(horizontal = TTSpace.s4), contentAlignment = Alignment.Center) {
                        Text(stringResource(action), style = CAPSULE_FONT, color = TTColor.accent, maxLines = 1)
                    }
                }
            }
        }
    }
}

/**
 * The first turn's sheet (the iPhone's `DirectionIntroSheet`, TT-265, D135; Route and stations canvas boards 21 to 26):
 * "Nearest station first", its three steps' words at once (the animated stage waits for Settings' film, as the Lock
 * Screen card's page, D172), Got it, and the next train's line under it. A swipe down or a tap outside closes it as Got it
 * does, with "Now from …" rising after.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DirectionIntroSheet(look: DirectionLook, intro: DirectionIntro, formatter: TimeFormatter, now: Instant) {
    val sheet = rememberBottomSheetState(SheetValue.Expanded, setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(
        // The look plays the close's Tap.
        onDismissRequest = { look.closeIntro(gotIt = false) },
        sheetState = sheet,
        shape = RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet),
        containerColor = TTColor.canvas,
    ) {
        DirectionIntroContent(intro, formatter, now, onGotIt = { look.closeIntro(gotIt = true) })
    }
}

/** The sheet's content, drawn alone in screenshot tests. */
@Composable
fun DirectionIntroContent(intro: DirectionIntro, formatter: TimeFormatter, now: Instant, onGotIt: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = TTSpace.s5)
            .navigationBarsPadding()
            .padding(bottom = TTSpace.s5)
            .testTag("direction.intro"),
    ) {
        Text(
            stringResource(R.string.settings_auto_direction),
            style = TTFont.introSheetTitle.copy(letterSpacing = (-0.5).sp),
            color = TTColor.ink,
            modifier = Modifier.padding(top = TTSpace.s2).semantics { heading() },
        )
        Spacer(Modifier.height(TTSpace.s5))
        val steps = listOf(
            stringResource(R.string.direction_intro_1_title, intro.near) to stringResource(R.string.direction_intro_1_detail),
            stringResource(R.string.direction_intro_2_title, intro.near) to stringResource(R.string.direction_intro_2_detail),
            stringResource(R.string.direction_intro_3_title) to stringResource(R.string.direction_intro_3_detail),
        )
        IntroSteps(steps)
        Spacer(Modifier.height(TTSpace.s6))
        // The look plays Got it's Tap.
        PrimaryButton(
            text = stringResource(R.string.direction_intro_got_it),
            feel = null,
            onClick = onGotIt,
            modifier = Modifier.fillMaxWidth().testTag("direction.intro.gotIt"),
        )
        intro.next?.let { next ->
            val minutes = TimeFormatter.minutes(next.departs, now).coerceAtLeast(0)
            Text(
                stringResource(R.string.direction_intro_next, next.station, formatter.time(next.departs), TimeFormatter.duration(minutes)),
                style = TTFont.footnote.copy(fontFeatureSettings = "tnum"),
                color = TTColor.inkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = TTSpace.s3).testTag("direction.intro.next"),
            )
        }
    }
}

/** A feature's steps in words, numbered, each its headline over its detail (`intro.caption.N`). */
@Composable
fun IntroSteps(steps: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(TTSpace.s4)) {
        steps.forEachIndexed { index, (title, detail) ->
            Row(Modifier.testTag("intro.caption.${index + 1}"), horizontalArrangement = Arrangement.spacedBy(TTSpace.s3)) {
                Box(Modifier.padding(top = 2.dp).size(22.dp).background(TTColor.accentSoft, CircleShape), contentAlignment = Alignment.Center) {
                    Text("${index + 1}", style = TTFont.footnote, color = TTColor.accent)
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = TTFont.introHeadline, color = TTColor.ink)
                    Text(detail, style = TTFont.introDetail, color = TTColor.inkSecondary)
                }
            }
        }
    }
}
