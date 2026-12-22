package ca.traintimes.app.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import ca.traintimes.app.R
import ca.traintimes.app.alerts.NotificationPermission
import ca.traintimes.app.alerts.NotificationsOffCard
import ca.traintimes.app.alerts.openNotificationSettings
import ca.traintimes.app.design.AppSymbol
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LightColors
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.LocalTTDark
import ca.traintimes.app.design.PrimaryButton
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSize
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.monospacedDigit
import ca.traintimes.app.design.play
import ca.traintimes.app.direction.IntroSteps
import ca.traintimes.app.feedback.FeedbackButton
import ca.traintimes.app.feedback.FeedbackNudgeWhileStill
import ca.traintimes.app.feedback.FeedbackOpenSource
import ca.traintimes.app.feedback.LocalFeedback
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.onboard.DemoAutoRide
import ca.traintimes.shared.schedule.DemoTrains
import ca.traintimes.shared.schedule.MockLive

/**
 * The Settings tab (the iPhone's `SettingsView`, TT-262, D134, as far as Android has come, TT-307): the title with the
 * Feedback button, the "Notifications are off" card while alerts cannot reach the rider, Notifications and Send feedback,
 * the foot, and Testing under it in debug builds. Testing and Haptics are pages pushed over it, each with its back
 * button; Android's back closes one page at a time (D164 (f)).
 */
@Composable
fun SettingsScreen(model: SettingsViewModel, modifier: Modifier = Modifier) {
    val state by model.state.collectAsState()
    val haptics = LocalHaptics.current
    LaunchedEffect(Unit) { model.appeared() }
    BackHandler(enabled = state.page != SettingsViewModel.Page.MAIN) {
        haptics.play(HapticMoment.PRESS)
        model.back()
    }
    val plays = LocalPlaysLaunchMotion.current
    AnimatedContent(
        targetState = state.page,
        transitionSpec = {
            val forward = targetState.ordinal > initialState.ordinal
            val time = if (plays) 280 else 0
            (slideInHorizontally(tween(time)) { if (forward) it else -it / 3 } + fadeIn(tween(time)))
                .togetherWith(slideOutHorizontally(tween(time)) { if (forward) -it / 3 else it } + fadeOut(tween(time)))
        },
        modifier = modifier.fillMaxSize().background(TTColor.canvas),
        label = "settings.page",
    ) { page ->
        when (page) {
            SettingsViewModel.Page.MAIN -> SettingsMainPage(state, model)
            SettingsViewModel.Page.TESTING -> SettingsTestingPage(state, model)
            SettingsViewModel.Page.HAPTICS -> SettingsHapticsPage(onBack = model::back)
            SettingsViewModel.Page.LOCK_CARD -> SettingsLockCardPage(state, model)
            SettingsViewModel.Page.NEAREST_STATION -> SettingsNearestStationPage(state, model)
            SettingsViewModel.Page.AUTO_RIDE -> SettingsAutoRidePage(state, model)
        }
    }
}

/** The main page (boards 51 to 53, without the features Android does not have yet). */
@Composable
fun SettingsMainPage(state: SettingsViewModel.State, model: SettingsViewModel) {
    val context = LocalContext.current
    val feedback = LocalFeedback.current
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // The Feedback button on the title asks while the page is still (TT-252, D128).
    FeedbackNudgeWhileStill(still = true)
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = top + TTSpace.s3, start = TTSpace.s5, end = TTSpace.s5, bottom = TTSpace.s6)
            .testTag("settings.root"),
    ) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(bottom = TTSpace.s1), verticalAlignment = Alignment.Bottom) {
            Text(
                stringResource(R.string.tab_settings),
                style = TTFont.largeTitle.copy(letterSpacing = (-0.6).sp),
                color = TTColor.ink,
                modifier = Modifier.weight(1f).semantics { heading() }.testTag("settings.title"),
            )
            FeedbackButton(FeedbackOpenSource.SETTINGS_TAB, "settings.feedbackButton", compact = false)
        }
        Spacer(Modifier.height(TTSpace.s3))
        if (state.warnsNotificationsOff) {
            NotificationsOffCard(
                count = state.switchedOn,
                onTurnOn = { model.notificationsTapped { openNotificationSettings(context) } },
                cardTag = "settings.notificationsOff",
                buttonTag = "settings.turnOnInSettings",
                modifier = Modifier.padding(bottom = 18.dp),
            )
        }
        if (state.nearestStation != null || state.autoRide != null || state.lockCardOn != null) {
            // The features' rows (TT-262, D134): Nearest station first (TT-315), Ride starts by itself (TT-316) and the Lock
            // Screen card (TT-310) so far.
            SettingsCard {
                state.nearestStation?.let { nearest ->
                    SettingsRow(stringResource(R.string.settings_auto_direction), "settings.feature.nearest_station", onClick = model::openNearestStation) {
                        SettingsValue(stringResource(featureWord(nearest)))
                        RowGlyph(RowGlyphKind.CHEVRON)
                    }
                }
                state.autoRide?.let { autoRide ->
                    if (state.nearestStation != null) SettingsHairline()
                    SettingsRow(stringResource(R.string.settings_auto_ride), "settings.feature.auto_ride", onClick = model::openAutoRide) {
                        SettingsValue(stringResource(featureWord(autoRide)))
                        RowGlyph(RowGlyphKind.CHEVRON)
                    }
                }
                state.lockCardOn?.let { on ->
                    if (state.nearestStation != null || state.autoRide != null) SettingsHairline()
                    SettingsRow(stringResource(R.string.settings_lock_card), "settings.feature.lock_card", onClick = model::openLockCard) {
                        SettingsValue(stringResource(if (on) R.string.settings_state_on else R.string.settings_state_off))
                        RowGlyph(RowGlyphKind.CHEVRON)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }
        SettingsCard {
            SettingsRow(
                title = stringResource(R.string.settings_notifications),
                tag = "settings.notifications",
                onClick = { model.notificationsTapped { openNotificationSettings(context) } },
            ) {
                val dot = when (state.permission) {
                    NotificationPermission.ALLOWED -> TTColor.accent
                    NotificationPermission.OFF -> TTColor.cancelInk
                    NotificationPermission.NOT_ASKED -> TTColor.inkTertiary
                }
                Box(Modifier.size(8.dp).background(dot, CircleShape))
                SettingsValue(
                    stringResource(
                        if (state.permission == NotificationPermission.ALLOWED) R.string.settings_notifications_on else R.string.settings_notifications_off,
                    ),
                )
                RowGlyph(RowGlyphKind.EXTERNAL)
            }
            SettingsHairline()
            SettingsRow(
                title = stringResource(R.string.settings_support_feedback),
                tag = "settings.feedback",
                onClick = { feedback?.open(FeedbackOpenSource.SETTINGS) },
            ) {
                RowGlyph(RowGlyphKind.CHEVRON)
            }
        }
        Spacer(Modifier.height(TTSpace.s6))
        SettingsFoot(
            version = stringResource(R.string.settings_version_value, model.version, model.build),
            onLink = { link ->
                model.linkOpened(link)
                openLink(context, link)
            },
        )
        if (state.showsTesting) {
            Spacer(Modifier.height(TTSpace.s5))
            TestingRow(state, onClick = { model.open(SettingsViewModel.Page.TESTING) })
        }
    }
}

/**
 * The Lock Screen card's page (the iPhone's feature page, TT-264, D136, without the animated stage, which waits for
 * Settings' film, D172): the name with its On or Off badge, what the card does before departure, Turn on or Turn off,
 * and the quiet line. The ride's two steps join with the ride card (TT-314).
 */
@Composable
fun SettingsLockCardPage(state: SettingsViewModel.State, model: SettingsViewModel) {
    val on = state.lockCardOn ?: return
    SettingsPage(title = "", onBack = model::back) {
        Row(Modifier.fillMaxWidth().testTag("intro.lock_card"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.settings_lock_card), style = TTFont.introTitle, color = TTColor.ink, maxLines = 1, modifier = Modifier.semantics { heading() })
            Text(
                stringResource(if (on) R.string.settings_state_on else R.string.settings_state_off),
                style = TTFont.introBadge,
                color = if (on) TTColor.accent else TTColor.inkSecondary,
                modifier = Modifier
                    .background(if (on) TTColor.accentSoft else TTColor.surfaceRaised, CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("intro.badge"),
            )
        }
        Spacer(Modifier.height(TTSpace.s6))
        Column(Modifier.testTag("intro.caption.1"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.intro_lock_1_title), style = TTFont.introHeadline, color = TTColor.ink)
            Text(stringResource(R.string.intro_lock_1_detail), style = TTFont.introDetail, color = TTColor.inkSecondary)
        }
        Spacer(Modifier.height(TTSpace.s6))
        val label = stringResource(if (on) R.string.intro_turn_off else R.string.intro_turn_on)
        if (on) {
            TTButton(feel = null, onClick = model::tapLockCard, modifier = Modifier.fillMaxWidth().testTag("intro.button")) { pressed ->
                Box(
                    Modifier.background(if (pressed) TTColor.hairline else TTColor.surfaceRaised, CircleShape).heightIn(min = TTSize.targetMin + TTSpace.s1),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = TTFont.headline, color = TTColor.ink)
                }
            }
        } else {
            PrimaryButton(label, feel = null, onClick = model::tapLockCard, modifier = Modifier.fillMaxWidth().testTag("intro.button"))
        }
        Text(
            stringResource(R.string.intro_lock_notifications),
            style = TTFont.footnote,
            color = TTColor.inkSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = TTSpace.s3).testTag("intro.line"),
        )
    }
}

/** A location feature's row and badge word: On, Off or Needs your location. */
private fun featureWord(state: SettingsViewModel.FeatureState): Int = when (state) {
    SettingsViewModel.FeatureState.ON -> R.string.settings_state_on
    SettingsViewModel.FeatureState.OFF -> R.string.settings_state_off
    SettingsViewModel.FeatureState.NEEDS_LOCATION -> R.string.settings_state_needs_location
}

/**
 * Nearest station first's page (the iPhone's feature page, TT-262, D134; TT-315): the name with its badge, the three
 * steps in words (the animated stage waits for Settings' film, as the Lock Screen card's, D172), Turn on or Turn off,
 * and the quiet line: the location stays on the phone, or what Android still has to allow.
 */
@Composable
fun SettingsNearestStationPage(state: SettingsViewModel.State, model: SettingsViewModel) {
    val nearest = state.nearestStation ?: return
    val on = nearest == SettingsViewModel.FeatureState.ON
    SettingsPage(title = "", onBack = model::back) {
        FeatureTitle(stringResource(R.string.settings_auto_direction), stringResource(featureWord(nearest)), on, "intro.nearest_station")
        Spacer(Modifier.height(TTSpace.s6))
        IntroSteps(
            listOf(
                stringResource(R.string.intro_nearest_1_title) to stringResource(R.string.intro_nearest_1_detail),
                stringResource(R.string.intro_nearest_2_title) to stringResource(R.string.intro_nearest_2_detail),
                stringResource(R.string.intro_nearest_3_title) to stringResource(R.string.intro_nearest_3_detail),
            ),
        )
        Spacer(Modifier.height(TTSpace.s6))
        FeatureButton(on, onClick = model::tapNearestStation)
        Text(
            stringResource(
                when (state.nearestLine) {
                    SettingsViewModel.NearestLine.STAYS -> R.string.intro_location_stays
                    SettingsViewModel.NearestLine.NEEDS_LOCATION -> R.string.android_auto_direction_needs_location
                    SettingsViewModel.NearestLine.NEEDS_PRECISE -> R.string.android_auto_direction_needs_precise
                },
            ),
            style = TTFont.footnote,
            color = TTColor.inkSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = TTSpace.s3).testTag("intro.line"),
        )
    }
}

/**
 * Ride starts by itself's page (the iPhone's feature page, TT-262, D134; TT-316, D177): the name with its badge, the
 * three steps in words, "Also when the app is closed" while it reads on (TT-318), Turn on or Turn off, and the quiet
 * line: two Not on it turned it off, what Android still has to allow, or the location stays on the phone.
 */
@Composable
fun SettingsAutoRidePage(state: SettingsViewModel.State, model: SettingsViewModel) {
    val autoRide = state.autoRide ?: return
    val on = autoRide == SettingsViewModel.FeatureState.ON
    SettingsPage(title = "", onBack = model::back) {
        FeatureTitle(stringResource(R.string.settings_auto_ride), stringResource(featureWord(autoRide)), on, "intro.auto_ride")
        Spacer(Modifier.height(TTSpace.s6))
        IntroSteps(
            listOf(
                stringResource(R.string.intro_ride_1_title) to stringResource(R.string.intro_ride_1_detail),
                stringResource(R.string.intro_ride_2_title) to stringResource(R.string.intro_ride_2_detail),
                stringResource(R.string.intro_ride_3_title) to stringResource(R.string.intro_ride_3_detail),
            ),
        )
        Spacer(Modifier.height(TTSpace.s6))
        // "Also when the app is closed" over the button while it reads on (TT-318, D179), with its explanation sheet.
        state.autoRideClosed?.let { closed ->
            AppClosedSwitch(closed, onSelect = model::tapAutoRideClosed)
            Spacer(Modifier.height(TTSpace.s3))
        }
        if (state.closedExplains) AppClosedSheet(onContinue = model::continueAutoRideClosed, onLater = model::dismissAutoRideClosed)
        FeatureButton(on, onClick = model::tapAutoRide)
        Text(
            stringResource(
                when {
                    // As the iPhone's quietLine(for:): what Android still has to allow comes before the two Not on it.
                    state.autoRideLine == SettingsViewModel.NearestLine.NEEDS_LOCATION -> R.string.android_auto_direction_needs_location
                    state.autoRideLine == SettingsViewModel.NearestLine.NEEDS_PRECISE -> R.string.android_auto_direction_needs_precise
                    !on && state.autoRideTurnedOff -> R.string.settings_auto_ride_turned_off
                    else -> R.string.intro_location_stays
                },
            ),
            style = TTFont.footnote,
            color = TTColor.inkSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = TTSpace.s3).testTag("intro.line"),
        )
    }
}

/** A feature page's name with its On or Off badge. */
@Composable
private fun FeatureTitle(name: String, badge: String, on: Boolean, tag: String) {
    Row(Modifier.fillMaxWidth().testTag(tag), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // A long badge ("Needs your location") wraps the name rather than cut it.
        Text(name, style = TTFont.introTitle, color = TTColor.ink, maxLines = 2, modifier = Modifier.weight(1f, fill = false).semantics { heading() })
        Text(
            badge,
            style = TTFont.introBadge,
            color = if (on) TTColor.accent else TTColor.inkSecondary,
            maxLines = 1,
            modifier = Modifier
                .background(if (on) TTColor.accentSoft else TTColor.surfaceRaised, CircleShape)
                .padding(horizontal = 10.dp, vertical = 4.dp)
                .testTag("intro.badge"),
        )
    }
}

/** A feature page's button: Turn on in the accent, Turn off on the raised surface. Its feel is the model's. */
@Composable
private fun FeatureButton(on: Boolean, onClick: () -> Unit) {
    val label = stringResource(if (on) R.string.intro_turn_off else R.string.intro_turn_on)
    if (on) {
        TTButton(feel = null, onClick = onClick, modifier = Modifier.fillMaxWidth().testTag("intro.button")) { pressed ->
            Box(
                Modifier.background(if (pressed) TTColor.hairline else TTColor.surfaceRaised, CircleShape).heightIn(min = TTSize.targetMin + TTSpace.s1),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = TTFont.headline, color = TTColor.ink)
            }
        }
    } else {
        PrimaryButton(label, feel = null, onClick = onClick, modifier = Modifier.fillMaxWidth().testTag("intro.button"))
    }
}

/** The mark, the name and the version; "Not affiliated…"; Rate, Privacy and Schedule data. */
@Composable
private fun SettingsFoot(version: String, onLink: (SettingsLink) -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TTSpace.s2)) {
            Box(Modifier.size(22.dp).background(LightColors.accent, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                AppSymbol(22.dp, LightColors.onAccent)
            }
            Text(stringResource(R.string.app_name), style = TTFont.footName, color = TTColor.ink)
            Text(version, style = TTFont.subhead.monospacedDigit(), color = TTColor.inkSecondary, modifier = Modifier.testTag("settings.version"))
        }
        Text(
            stringResource(R.string.settings_foot_independent),
            style = TTFont.footnote,
            color = TTColor.inkTertiary,
            textAlign = TextAlign.Center,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TTSpace.s2)) {
            FootLink(stringResource(R.string.settings_rate), "settings.rate") { onLink(SettingsLink.RATE) }
            FootDot()
            FootLink(stringResource(R.string.settings_privacy), "settings.privacy") { onLink(SettingsLink.PRIVACY) }
            FootDot()
            FootLink(stringResource(R.string.settings_schedule_data), "settings.scheduleData") { onLink(SettingsLink.SCHEDULE_DATA) }
        }
    }
}

@Composable
private fun FootLink(title: String, tag: String, onClick: () -> Unit) {
    TTButton(feel = HapticMoment.PRESS, onClick = onClick, modifier = Modifier.heightIn(min = TTSize.targetMin).testTag(tag)) {
        Box(contentAlignment = Alignment.Center) {
            Text(title, style = TTFont.badge, color = TTColor.inkSecondary)
        }
    }
}

@Composable
private fun FootDot() = Box(Modifier.size(3.dp).background(TTColor.inkTertiary, CircleShape))

/** Under the foot, in a dashed outline with no shadow: "Off", or in amber with a dot what is on, "Delays · Mock time". */
@Composable
private fun TestingRow(state: SettingsViewModel.State, onClick: () -> Unit) {
    val active = state.isTestingActive
    val border = TTColor.controlBorder
    val parts = buildList {
        when (state.demoTrains) {
            DemoTrains.OFF -> Unit
            DemoTrains.DELAYS -> add(stringResource(R.string.settings_demo_trains_delays))
            DemoTrains.OFFLINE -> add(stringResource(R.string.settings_demo_trains_offline))
            DemoTrains.AWAITING_PLATFORM -> add(stringResource(R.string.settings_demo_trains_platform))
        }
        if (state.mockLive != MockLive.OFF) add(stringResource(R.string.settings_live_data_value, stringResource(mockLiveLabel(state.mockLive))))
        if (state.mockTimeStart != null) add(stringResource(R.string.settings_mock_time))
        if (state.demoAutoRide != null && state.demoAutoRide != DemoAutoRide.OFF) add(stringResource(R.string.settings_demo_auto_ride))
    }
    val value = parts.ifEmpty { listOf(stringResource(R.string.settings_testing_off)) }.joinToString(" · ")
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(TTSpace.s2)) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(TTRadius.xl))
                .drawBehind {
                    val width = 1.5.dp.toPx()
                    drawRoundRect(
                        border,
                        topLeft = Offset(width / 2, width / 2),
                        size = size.copy(width = size.width - width, height = size.height - width),
                        cornerRadius = CornerRadius(TTRadius.xl.toPx() - width / 2),
                        style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
                    )
                },
        ) {
            SettingsRow(stringResource(R.string.settings_testing), "settings.testing", onClick) {
                if (active) Box(Modifier.size(8.dp).background(TTColor.delayInk, CircleShape))
                Text(
                    value,
                    style = TTFont.body,
                    color = if (active) TTColor.delayInk else TTColor.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                RowGlyph(RowGlyphKind.CHEVRON)
            }
        }
        Text(stringResource(R.string.android_settings_testing_caption), style = TTFont.footnote, color = TTColor.inkTertiary)
    }
}

/** The word Live data's switch shows for a mode. */
internal fun mockLiveLabel(mode: MockLive): Int = when (mode) {
    MockLive.OFF -> R.string.settings_live_data_off
    MockLive.ON_TIME -> R.string.settings_live_data_on_time
    MockLive.MIXED -> R.string.settings_live_data_mixed
    MockLive.CHANGING -> R.string.settings_live_data_changing
    MockLive.STALE -> R.string.settings_live_data_stale
    MockLive.BOARDING -> R.string.settings_live_data_boarding
}

/** Opens a link outside the app: Privacy and Schedule data in the browser, Rate on the app's Play listing. */
private fun openLink(context: Context, link: SettingsLink) {
    val url = when (link) {
        SettingsLink.PRIVACY -> SettingsViewModel.PRIVACY_URL
        SettingsLink.SCHEDULE_DATA -> SettingsViewModel.DATA_URL
        SettingsLink.RATE -> SettingsViewModel.RATE_MARKET
        SettingsLink.NOTIFICATIONS -> return openNotificationSettings(context)
    }
    val open = { address: String -> context.startActivity(Intent(Intent.ACTION_VIEW, address.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    try {
        open(url)
    } catch (_: ActivityNotFoundException) {
        // No Play Store on the phone: the listing on the web.
        if (link == SettingsLink.RATE) {
            try {
                open(SettingsViewModel.RATE_WEB)
            } catch (_: ActivityNotFoundException) {
                // No browser either: nothing to open.
            }
        }
    }
}

// Shared pieces of the Settings pages (the iPhone's `SettingsComponents`).

/** A card of 56 dp rows split by hairlines: the surface in a 26 dp radius, a soft shadow in light, a hairline edge in dark. */
@Composable
fun SettingsCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(TTRadius.xl)
    val edged = if (LocalTTDark.current) {
        Modifier.border(0.5.dp, Color.White.copy(alpha = 0.08f), shape)
    } else {
        Modifier.dropShadow(shape, Shadow(radius = 2.dp, color = Color.Black.copy(alpha = 0.06f), offset = DpOffset(0.dp, 1.dp)))
    }
    Column(modifier.fillMaxWidth().then(edged).background(TTColor.surface, shape).clip(shape), content = content)
}

/** The line between two rows, inset 16 dp on the left. */
@Composable
fun SettingsHairline() = Box(Modifier.fillMaxWidth().padding(start = TTSpace.s4).height(1.dp).background(TTColor.hairline))

/** A 56 dp row: the title in body ink, the trailing pieces at its end; a tap tints it (ink 6 %, white 8 % in dark). */
@Composable
fun SettingsRow(title: String, tag: String, onClick: () -> Unit, trailing: @Composable RowScope.() -> Unit) {
    val dark = LocalTTDark.current
    val tint = if (dark) Color.White.copy(alpha = 0.08f) else TTColor.ink.copy(alpha = 0.06f)
    TTButton(feel = HapticMoment.PRESS, onClick = onClick, pressScale = 1f, modifier = Modifier.fillMaxWidth().heightIn(min = ROW).testTag(tag)) { pressed ->
        Row(
            Modifier.background(if (pressed) tint else Color.Transparent).padding(horizontal = TTSpace.s4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TTSpace.s2),
        ) {
            Text(title, style = TTFont.body, color = TTColor.ink, maxLines = 1, modifier = Modifier.weight(1f))
            trailing()
        }
    }
}

/** A row's value, ink-secondary. */
@Composable
fun SettingsValue(text: String) = Text(text, style = TTFont.body, color = TTColor.inkSecondary, maxLines = 1)

enum class RowGlyphKind { CHEVRON, EXTERNAL, BACK }

/** The row's chevron, the arrow of a row that opens something outside the app, or the back chevron; 13 dp, ink-tertiary. */
@Composable
fun RowGlyph(kind: RowGlyphKind, tint: Color = TTColor.inkTertiary, modifier: Modifier = Modifier.size(13.dp)) {
    Canvas(modifier) {
        val w = size.width
        val stroke = 1.8.dp.toPx()
        when (kind) {
            RowGlyphKind.CHEVRON -> {
                drawLine(tint, Offset(w * 0.32f, w * 0.12f), Offset(w * 0.7f, w * 0.5f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.7f, w * 0.5f), Offset(w * 0.32f, w * 0.88f), stroke, StrokeCap.Round)
            }
            RowGlyphKind.BACK -> {
                drawLine(tint, Offset(w * 0.68f, w * 0.1f), Offset(w * 0.28f, w * 0.5f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.28f, w * 0.5f), Offset(w * 0.68f, w * 0.9f), stroke, StrokeCap.Round)
            }
            RowGlyphKind.EXTERNAL -> {
                drawLine(tint, Offset(w * 0.18f, w * 0.82f), Offset(w * 0.82f, w * 0.18f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.32f, w * 0.18f), Offset(w * 0.82f, w * 0.18f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.82f, w * 0.18f), Offset(w * 0.82f, w * 0.68f), stroke, StrokeCap.Round)
            }
        }
    }
}

/**
 * A pushed page (the iPhone's settings page scaffold): a 44 dp row of its own with the back button, the centred title
 * and an optional trailing action, over the scrolling content.
 */
@Composable
fun SettingsPage(
    title: String,
    onBack: () -> Unit,
    trailing: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Column(Modifier.fillMaxSize().padding(top = top)) {
        Box(Modifier.fillMaxWidth().height(TTSize.targetMin + TTSpace.s2).padding(horizontal = TTSpace.s3)) {
            val label = stringResource(R.string.button_back)
            TTButton(
                feel = HapticMoment.PRESS,
                onClick = onBack,
                modifier = Modifier.align(Alignment.CenterStart).size(TTSize.targetMin).testTag("settings.back").semantics { contentDescription = label },
            ) {
                Box(Modifier.background(TTColor.surfaceRaised, CircleShape), contentAlignment = Alignment.Center) {
                    RowGlyph(RowGlyphKind.BACK, TTColor.ink, Modifier.size(16.dp))
                }
            }
            Text(
                title,
                style = TTFont.navTitle,
                color = TTColor.ink,
                modifier = Modifier.align(Alignment.Center).semantics { heading() },
            )
            Box(Modifier.align(Alignment.CenterEnd)) { trailing() }
        }
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(start = TTSpace.s5, end = TTSpace.s5, top = TTSpace.s3, bottom = TTSpace.s6),
            content = content,
        )
    }
}

/** A footnote header over a card, 16 dp in. */
@Composable
fun SettingsHeader(text: String) {
    Text(text, style = TTFont.footnote, color = TTColor.inkSecondary, modifier = Modifier.padding(start = TTSpace.s4, bottom = TTSpace.s2, top = TTSpace.s5))
}

private val ROW = 56.dp
