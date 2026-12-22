package ca.traintimes.app.settings

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ca.traintimes.app.R
import ca.traintimes.app.design.HapticFeel
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.LocalHaptics
import ca.traintimes.app.design.SegmentedSwitch
import ca.traintimes.app.design.SwitchOption
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTFont
import ca.traintimes.app.design.TTSize
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.monospacedDigit
import ca.traintimes.app.design.play
import ca.traintimes.app.direction.DirectionLook
import ca.traintimes.app.wrongtrain.WrongTrainCheckResult
import ca.traintimes.shared.formatter.TimeFormat
import ca.traintimes.shared.formatter.TimeFormatter
import ca.traintimes.shared.models.StationNames
import ca.traintimes.shared.onboard.AutoRideCheck
import ca.traintimes.shared.onboard.DemoAutoRide
import ca.traintimes.shared.onboard.WrongTrainReason
import ca.traintimes.shared.onboard.WrongTrainSource
import ca.traintimes.shared.rules.DirectionRule
import ca.traintimes.shared.schedule.DemoTrains
import ca.traintimes.shared.schedule.MockLive
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * Settings › Testing (the iPhone's `SettingsTestingPage`, TT-158, TT-195, TT-214), in debug builds only: Demo trains and
 * Live data as switches with the chosen mode's line under each, Mock time with its date, time and quick choices, the note,
 * then the Haptics page, the Feedback animation and the demo departure card (TT-310). Reset shows while anything is on.
 */
@Composable
fun SettingsTestingPage(state: SettingsViewModel.State, model: SettingsViewModel) {
    SettingsPage(
        title = stringResource(R.string.settings_testing),
        onBack = model::back,
        trailing = {
            if (state.isTestingActive) {
                TTButton(feel = HapticMoment.PRESS, onClick = model::resetTesting, modifier = Modifier.heightIn(min = TTSize.targetMin).testTag("settings.testing.reset")) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.settings_testing_reset), style = TTFont.body, color = TTColor.accent, modifier = Modifier.padding(horizontal = TTSpace.s2))
                    }
                }
            }
        },
    ) {
        SettingsHeader(stringResource(R.string.settings_demo_trains))
        SwitchCard(
            selected = state.demoTrains,
            options = listOf(
                SwitchOption(DemoTrains.OFF, stringResource(R.string.settings_demo_trains_off), "settings.demoTrains.off"),
                SwitchOption(DemoTrains.DELAYS, stringResource(R.string.settings_demo_trains_delays), "settings.demoTrains.delays"),
                SwitchOption(DemoTrains.OFFLINE, stringResource(R.string.settings_demo_trains_offline), "settings.demoTrains.offline"),
                SwitchOption(DemoTrains.AWAITING_PLATFORM, stringResource(R.string.settings_demo_trains_platform), "settings.demoTrains.platform"),
            ),
            onSelect = model::setDemoTrains,
            detail = { mode ->
                when (mode) {
                    DemoTrains.OFF -> R.string.settings_demo_trains_off_detail
                    DemoTrains.DELAYS -> R.string.settings_demo_trains_delays_detail
                    DemoTrains.OFFLINE -> R.string.settings_demo_trains_offline_detail
                    DemoTrains.AWAITING_PLATFORM -> R.string.settings_demo_trains_platform_detail
                }
            },
        )
        state.demoAutoRide?.let { mode ->
            // Automatic ride (TT-242, D120; TT-316, D177), under Demo trains as on the iPhone: the demo train from 5:14 PM,
            // watched on the chosen phone, and how the last watch ended.
            SettingsHeader(stringResource(R.string.settings_demo_auto_ride))
            SwitchCard(
                selected = mode,
                options = DemoAutoRide.entries.map { SwitchOption(it, stringResource(demoAutoRideLabel(it)), "settings.demoAutoRide.${it.key}") },
                onSelect = model::setDemoAutoRide,
                detail = ::demoAutoRideDetail,
            )
            Spacer(Modifier.height(TTSpace.s3))
            SettingsCard {
                if (mode != DemoAutoRide.OFF) {
                    SettingsRow(stringResource(R.string.android_settings_demo_auto_ride_play), "settings.demoAutoRide.play", onClick = model::playDemoAutoRide) {
                        Text(stringResource(R.string.android_settings_demo_card_play), style = TTFont.body, color = TTColor.accent, maxLines = 1)
                    }
                    SettingsHairline()
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = TTSize.targetMin + TTSpace.s1).padding(horizontal = TTSpace.s4, vertical = TTSpace.s2).testTag("settings.lastCheck"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TTSpace.s3),
                ) {
                    Text(stringResource(R.string.settings_last_check), style = TTFont.body, color = TTColor.ink)
                    Text(
                        lastCheckText(state.lastCheck),
                        style = TTFont.subhead,
                        color = TTColor.inkSecondary,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        SettingsHeader(stringResource(R.string.settings_live_data))
        SwitchCard(
            selected = state.mockLive,
            options = MockLive.entries.map { SwitchOption(it, stringResource(mockLiveLabel(it)), "settings.liveData.${it.key}") },
            onSelect = model::setMockLive,
            detail = { mode ->
                when (mode) {
                    MockLive.OFF -> R.string.settings_live_data_off_detail
                    MockLive.ON_TIME -> R.string.settings_live_data_on_time_detail
                    MockLive.MIXED -> R.string.settings_live_data_mixed_detail
                    MockLive.CHANGING -> R.string.settings_live_data_changing_detail
                    MockLive.STALE -> R.string.settings_live_data_stale_detail
                    MockLive.BOARDING -> R.string.settings_live_data_boarding_detail
                }
            },
        )
        if (state.demoPlaces.isNotEmpty()) {
            // Demo place (TT-234, D116; TT-315): one of the route's two stations, read as the phone standing there.
            SettingsHeader(stringResource(R.string.settings_demo_place))
            SettingsCard {
                Column(Modifier.padding(TTSpace.s3), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SegmentedSwitch(
                        selected = state.demoPlace,
                        options = listOf(SwitchOption<String?>(null, stringResource(R.string.settings_demo_place_off), "settings.demoPlace.off")) +
                            state.demoPlaces.map { SwitchOption<String?>(it.id, StationNames.short(it.name), "settings.demoPlace.${it.id}") },
                        onSelect = model::setDemoPlace,
                    )
                    Text(
                        stringResource(R.string.settings_demo_place_detail),
                        style = TTFont.footnote,
                        color = TTColor.inkSecondary,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    )
                }
            }
        }
        if (state.hasLook) {
            Spacer(Modifier.height(TTSpace.s3))
            SettingsCard {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = TTSize.targetMin + TTSpace.s1).padding(horizontal = TTSpace.s4, vertical = TTSpace.s2).testTag("settings.lastLook"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TTSpace.s3),
                ) {
                    Text(stringResource(R.string.settings_last_look), style = TTFont.body, color = TTColor.ink)
                    Text(
                        lastLookText(state.lastLook),
                        style = TTFont.subhead,
                        color = TTColor.inkSecondary,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f),
                    )
                }
                state.firstTurnIntroQueued?.let { queued ->
                    SettingsHairline()
                    SettingsRow(stringResource(R.string.settings_first_turn_intro), "settings.firstTurnIntro", onClick = model::showFirstTurnIntro) {
                        QueuedValue(queued, R.string.settings_first_turn_intro_play, R.string.settings_first_turn_intro_queued)
                    }
                }
            }
        }
        SettingsHeader(stringResource(R.string.settings_testing_time))
        MockTimeCard(state.mockTimeStart, model)
        Text(
            stringResource(R.string.android_settings_testing_footnote),
            style = TTFont.footnote,
            color = TTColor.inkSecondary,
            modifier = Modifier.padding(start = TTSpace.s4, end = TTSpace.s4, top = TTSpace.s2),
        )
        Spacer(Modifier.height(TTSpace.s5))
        SettingsCard {
            SettingsRow(stringResource(R.string.haptics_title), "settings.haptics", onClick = { model.open(SettingsViewModel.Page.HAPTICS) }) {
                RowGlyph(RowGlyphKind.CHEVRON)
            }
        }
        Spacer(Modifier.height(TTSpace.s3))
        SettingsCard {
            SettingsRow(stringResource(R.string.settings_feedback_nudge), "settings.feedbackNudge", onClick = model::playFeedbackNudge) {
                Text(
                    stringResource(if (state.nudgeQueued) R.string.settings_feedback_nudge_queued else R.string.settings_feedback_nudge_play),
                    style = TTFont.body,
                    color = if (state.nudgeQueued) TTColor.inkSecondary else TTColor.accent,
                    maxLines = 1,
                )
            }
        }
        state.firstTrainQueued?.let { queued ->
            Spacer(Modifier.height(TTSpace.s3))
            SettingsCard {
                SettingsRow(stringResource(R.string.settings_first_train_strip), "settings.firstTrainStrip", onClick = model::showFirstTrainStrip) {
                    QueuedValue(queued, R.string.settings_first_train_strip_play, R.string.settings_first_train_strip_queued)
                }
            }
        }
        state.ratingQueued?.let { queued ->
            Spacer(Modifier.height(TTSpace.s3))
            SettingsCard {
                SettingsRow(stringResource(R.string.settings_rating_prompt), "settings.ratingPrompt", onClick = model::askForRating) {
                    QueuedValue(queued, R.string.settings_rating_prompt_play, R.string.settings_rating_prompt_queued)
                }
            }
        }
        state.demoLate?.let { late ->
            Spacer(Modifier.height(TTSpace.s3))
            SettingsCard {
                SettingsRow(stringResource(R.string.android_settings_demo_ride), "settings.demoRide", onClick = model::playDemoRide) {
                    Text(stringResource(R.string.android_settings_demo_card_play), style = TTFont.body, color = TTColor.accent, maxLines = 1)
                }
                SettingsHairline()
                SettingsRow(stringResource(R.string.settings_demo_late), "settings.demoLate", onClick = model::toggleDemoLate) {
                    SettingsValue(stringResource(if (late) R.string.settings_state_on else R.string.settings_state_off))
                }
                state.demoWrongTrain?.let { wrong ->
                    SettingsHairline()
                    SettingsRow(stringResource(R.string.settings_demo_wrong_train), "settings.demoWrongTrain", onClick = model::toggleDemoWrongTrain) {
                        SettingsValue(stringResource(if (wrong) R.string.settings_state_on else R.string.settings_state_off))
                    }
                }
            }
            if (state.demoWrongTrain == true) {
                Text(
                    stringResource(R.string.settings_demo_wrong_train_detail),
                    style = TTFont.footnote,
                    color = TTColor.inkSecondary,
                    modifier = Modifier.padding(start = TTSpace.s4, end = TTSpace.s4, top = TTSpace.s2),
                )
            }
        }
        if (state.hasWrongCheck) {
            Spacer(Modifier.height(TTSpace.s3))
            SettingsCard {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = TTSize.targetMin + TTSpace.s1).padding(horizontal = TTSpace.s4, vertical = TTSpace.s2).testTag("settings.lastWrong"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TTSpace.s3),
                ) {
                    Text(stringResource(R.string.settings_last_wrong), style = TTFont.body, color = TTColor.ink)
                    Text(
                        lastWrongText(state.lastWrong),
                        style = TTFont.subhead,
                        color = TTColor.inkSecondary,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        if (state.hasDemoCard) {
            Spacer(Modifier.height(TTSpace.s3))
            SettingsCard {
                SettingsRow(stringResource(R.string.android_settings_demo_card), "settings.demoCard", onClick = model::playDemoCard) {
                    Text(stringResource(R.string.android_settings_demo_card_play), style = TTFont.body, color = TTColor.accent, maxLines = 1)
                }
            }
        }
    }
}

/** A look in words (the iPhone's `lastLookText`): the seconds it waited, one decimal, and what it did. Never a place. */
@Composable
private fun lastLookText(last: DirectionLook.LastLook?): String {
    last ?: return stringResource(R.string.settings_last_look_none)
    val seconds = String.format(Locale.US, "%.1f", last.waited)
    return when (val outcome = last.outcome) {
        DirectionRule.Outcome.Turn -> stringResource(R.string.settings_last_look_turn, seconds)
        DirectionRule.Outcome.Ask -> stringResource(R.string.settings_last_look_ask, seconds)
        is DirectionRule.Outcome.Nothing -> stringResource(R.string.settings_last_look_nothing, seconds, stringResource(reasonWords(outcome.reason)))
    }
}

private fun reasonWords(reason: DirectionRule.Reason): Int = when (reason) {
    DirectionRule.Reason.ALREADY_CLOSER -> R.string.settings_last_look_reason_alreadyCloser
    DirectionRule.Reason.IN_BETWEEN -> R.string.settings_last_look_reason_inBetween
    DirectionRule.Reason.NO_READING -> R.string.settings_last_look_reason_noReading
    DirectionRule.Reason.COVERED -> R.string.settings_last_look_reason_covered
    DirectionRule.Reason.NO_PLACES -> R.string.settings_last_look_reason_noPlaces
    DirectionRule.Reason.LEFT -> R.string.settings_last_look_reason_left
    DirectionRule.Reason.OFF -> R.string.settings_last_look_reason_off
    DirectionRule.Reason.RIDING -> R.string.settings_last_look_reason_riding
    DirectionRule.Reason.CHOSEN_BY_HAND -> R.string.settings_last_look_reason_chosenByHand
    DirectionRule.Reason.CHOSEN_BY_LINK -> R.string.settings_last_look_reason_chosenByLink
    DirectionRule.Reason.UNDONE -> R.string.settings_last_look_reason_undone
    DirectionRule.Reason.NO_ROUTE -> R.string.settings_last_look_reason_noRoute
    DirectionRule.Reason.RESTARTED -> R.string.settings_last_look_reason_restarted
    DirectionRule.Reason.RIDE_PROOF -> R.string.settings_last_look_reason_rideProof
}

private fun demoAutoRideLabel(mode: DemoAutoRide): Int = when (mode) {
    DemoAutoRide.OFF -> R.string.settings_demo_auto_ride_off
    DemoAutoRide.BOARDS -> R.string.settings_demo_auto_ride_boards
    DemoAutoRide.STAYS -> R.string.settings_demo_auto_ride_stays
    DemoAutoRide.NO_FEED -> R.string.settings_demo_auto_ride_no_feed
}

private fun demoAutoRideDetail(mode: DemoAutoRide): Int = when (mode) {
    DemoAutoRide.OFF -> R.string.settings_demo_auto_ride_off_detail
    DemoAutoRide.BOARDS -> R.string.settings_demo_auto_ride_boards_detail
    DemoAutoRide.STAYS -> R.string.settings_demo_auto_ride_stays_detail
    DemoAutoRide.NO_FEED -> R.string.settings_demo_auto_ride_no_feed_detail
}

/**
 * A check in words (the iPhone's `lastCheckText`): the outcome, with the whole seconds after the train left (0 when it had
 * not left) and, when it could not tell, the reason; then when the hold reached the server. Never a place.
 */
@Composable
private fun lastCheckText(check: AutoRideCheck?): String {
    check ?: return stringResource(R.string.settings_last_check_none)
    val seconds = (check.secondsAfter ?: 0).toString()
    val text = when (check.outcome) {
        AutoRideCheck.Outcome.STARTED -> stringResource(R.string.settings_last_check_started, seconds)
        AutoRideCheck.Outcome.NOT_ON_BOARD -> stringResource(R.string.settings_last_check_not_on_board, seconds)
        AutoRideCheck.Outcome.UNSURE -> check.reason?.let { stringResource(R.string.settings_last_check_unsure, seconds, stringResource(checkReasonWords(it))) }
            ?: stringResource(R.string.settings_last_check_unsure_plain, seconds)
        AutoRideCheck.Outcome.ANSWERED -> stringResource(R.string.settings_last_check_answered)
        AutoRideCheck.Outcome.STOPPED -> stringResource(R.string.settings_last_check_stopped)
        AutoRideCheck.Outcome.NOT_ARMED -> stringResource(R.string.settings_last_check_not_armed)
        AutoRideCheck.Outcome.WRONG_TRAIN -> stringResource(R.string.settings_last_check_wrong_train, seconds)
    }
    val hold = check.holdReachedAt ?: return text
    val context = LocalContext.current
    val formatter = TimeFormatter(TimeFormat.DEVICE, deviceUsesTwentyFourHour = runCatching { DateFormat.is24HourFormat(context) }.getOrDefault(false))
    return text + "\n" + stringResource(R.string.settings_last_check_hold, formatter.time(hold))
}

/**
 * A wrong train check in words (the iPhone's `lastWrongText`, TT-317): what it decided, after how many whole seconds from
 * the first moving fix, and why, then what it was tied to. Never a place.
 */
@Composable
private fun lastWrongText(result: WrongTrainCheckResult?): String {
    result ?: return stringResource(R.string.settings_last_wrong_none)
    val seconds = (result.seconds ?: 0).toString()
    val text = when (result.outcome) {
        WrongTrainCheckResult.Outcome.WARNED -> stringResource(
            R.string.settings_last_wrong_warned,
            seconds,
            stringResource(
                when (result.reason ?: WrongTrainReason.SKIPS_STOP) {
                    WrongTrainReason.WRONG_WAY -> R.string.settings_last_wrong_reason_wrong_way
                    WrongTrainReason.SKIPS_STOP -> R.string.settings_last_wrong_reason_skips_stop
                    WrongTrainReason.OTHER_LINE -> R.string.settings_last_wrong_reason_other_line
                },
            ),
        )
        WrongTrainCheckResult.Outcome.WITH_TRAIN -> stringResource(R.string.settings_last_wrong_with_train, seconds)
        WrongTrainCheckResult.Outcome.NO_MATCH, WrongTrainCheckResult.Outcome.STAYED -> {
            val why = stringResource(
                when (result.why ?: WrongTrainCheckResult.Why.LIMIT) {
                    WrongTrainCheckResult.Why.WALKED_AWAY -> R.string.settings_last_wrong_why_walked_away
                    WrongTrainCheckResult.Why.LIMIT -> R.string.settings_last_wrong_why_limit
                    WrongTrainCheckResult.Why.RIDE_ENDED -> R.string.settings_last_wrong_why_ride_ended
                    WrongTrainCheckResult.Why.ARRIVED -> R.string.settings_last_wrong_why_arrived
                },
            )
            stringResource(
                if (result.outcome == WrongTrainCheckResult.Outcome.NO_MATCH) R.string.settings_last_wrong_no_match else R.string.settings_last_wrong_stayed,
                why,
            )
        }
    }
    val source = stringResource(
        when (result.source) {
            WrongTrainSource.ALERT -> R.string.settings_last_wrong_source_alert
            WrongTrainSource.ON_BOARD -> R.string.settings_last_wrong_source_on_board
            WrongTrainSource.DEPARTURE -> R.string.settings_last_wrong_source_departure
        },
    )
    return text + "\n" + source
}

private fun checkReasonWords(reason: AutoRideCheck.Reason): Int = when (reason) {
    AutoRideCheck.Reason.SHORT -> R.string.settings_last_check_reason_short
    AutoRideCheck.Reason.NO_STATION -> R.string.settings_last_check_reason_no_station
    AutoRideCheck.Reason.WEAK_FIXES -> R.string.settings_last_check_reason_weak_fixes
    AutoRideCheck.Reason.NO_FEED -> R.string.settings_last_check_reason_no_feed
    AutoRideCheck.Reason.RIVAL -> R.string.settings_last_check_reason_rival
}

/** A Testing row's value: the action in the accent, or what it waits for in grey once tapped. */
@Composable
private fun QueuedValue(queued: Boolean, play: Int, waiting: Int) {
    Text(
        stringResource(if (queued) waiting else play),
        style = TTFont.body,
        color = if (queued) TTColor.inkSecondary else TTColor.accent,
        maxLines = 1,
    )
}

/** A switch in its card with the chosen mode's line under it, cross-faded. */
@Composable
private fun <T> SwitchCard(selected: T, options: List<SwitchOption<T>>, onSelect: (T) -> Unit, detail: (T) -> Int) {
    SettingsCard {
        Column(Modifier.padding(TTSpace.s3), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SegmentedSwitch(selected, options, onSelect)
            Crossfade(selected, animationSpec = tween(150), label = "detail") { mode ->
                Text(
                    stringResource(detail(mode)),
                    style = TTFont.footnote,
                    color = TTColor.inkSecondary,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                )
            }
        }
    }
}

/** Mock time: its switch, then while on the date and the time, each stepped by its arrows, and the quick choices. */
@Composable
private fun MockTimeCard(start: Instant?, model: SettingsViewModel) {
    val context = LocalContext.current
    val formatter = remember(context) {
        TimeFormatter(TimeFormat.DEVICE, deviceUsesTwentyFourHour = runCatching { DateFormat.is24HourFormat(context) }.getOrDefault(false))
    }
    SettingsCard {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = TTSpace.s4, end = TTSpace.s2).testTag("settings.mockTime"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.settings_mock_time), style = TTFont.body, color = TTColor.ink, modifier = Modifier.weight(1f))
            SegmentedSwitch(
                selected = start != null,
                options = listOf(
                    SwitchOption(false, stringResource(R.string.settings_state_off), "settings.mockTime.off"),
                    SwitchOption(true, stringResource(R.string.settings_state_on), "settings.mockTime.on"),
                ),
                onSelect = model::setMockTime,
                modifier = Modifier.width(132.dp),
            )
        }
        AnimatedVisibility(visible = start != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            val shown = start ?: return@AnimatedVisibility
            Column {
                SettingsHairline()
                StepRow(stringResource(R.string.android_settings_mock_time_date), dateWords(shown), "settings.mockTime.date", 1.days, model::stepMockTime)
                SettingsHairline()
                StepRow(stringResource(R.string.android_settings_mock_time_time), formatter.time(shown), "settings.mockTime.time", 15.minutes, model::stepMockTime)
                SettingsHairline()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = TTSpace.s4),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TTSpace.s2),
                ) {
                    MockTimePreset.entries.forEach { preset ->
                        TTButton(feel = HapticMoment.CHOICE, onClick = { model.chooseMockTime(preset) }, modifier = Modifier.testTag(preset.tag)) {
                            Box(contentAlignment = Alignment.Center) {
                                Box(
                                    Modifier.height(34.dp).background(TTColor.accentSoft, CircleShape).padding(horizontal = 11.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        stringResource(
                                            when (preset) {
                                                MockTimePreset.EARLY -> R.string.settings_mock_time_early
                                                MockTimePreset.LATE -> R.string.settings_mock_time_late
                                                MockTimePreset.DAY_CHANGE -> R.string.settings_mock_time_day_change
                                            },
                                        ),
                                        style = TTFont.badge,
                                        color = TTColor.accent,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A row with its value between an earlier and a later arrow, each stepping [step]. */
@Composable
private fun StepRow(title: String, value: String, tag: String, step: Duration, onStep: (Duration) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = TTSpace.s4, end = TTSpace.s2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = TTFont.body, color = TTColor.ink, modifier = Modifier.weight(1f))
        StepButton(RowGlyphKind.BACK, stringResource(R.string.android_settings_mock_time_earlier), "$tag.earlier") { onStep(-step) }
        Text(value, style = TTFont.body.monospacedDigit(), color = TTColor.ink, modifier = Modifier.testTag(tag))
        StepButton(RowGlyphKind.CHEVRON, stringResource(R.string.android_settings_mock_time_later), "$tag.later") { onStep(step) }
    }
}

@Composable
private fun StepButton(glyph: RowGlyphKind, label: String, tag: String, onClick: () -> Unit) {
    TTButton(
        feel = HapticMoment.CHOICE,
        onClick = onClick,
        modifier = Modifier.size(TTSize.targetMin).testTag(tag).semantics { contentDescription = label },
    ) {
        Box(contentAlignment = Alignment.Center) { RowGlyph(glyph, TTColor.accent, Modifier.size(14.dp)) }
    }
}

/** "Mon, Dec 22", Toronto time. */
private fun dateWords(instant: Instant): String =
    java.time.Instant.ofEpochSecond(instant.epochSeconds).atZone(ZoneId.of("America/Toronto"))
        .format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.CANADA))

/**
 * Settings › Testing › Haptics (the iPhone's `SettingsHapticsPage`, TT-214, D95, D100): a row for each feel and each
 * moment, which plays it, so a feel can be checked on the phone. Each row's tap is its feel alone.
 */
@Composable
fun SettingsHapticsPage(onBack: () -> Unit) {
    val haptics = LocalHaptics.current
    SettingsPage(title = stringResource(R.string.haptics_title), onBack = onBack) {
        SettingsHeader(stringResource(R.string.haptics_feels))
        SettingsCard {
            FEELS.forEachIndexed { index, (feel, name, detail, key) ->
                if (index > 0) SettingsHairline()
                PlayRow(stringResource(name), stringResource(detail), "haptics.feel.$key") { haptics.play(feel) }
            }
        }
        SettingsHeader(stringResource(R.string.haptics_moments))
        SettingsCard {
            MOMENTS.forEachIndexed { index, (moment, name, detail, key) ->
                if (index > 0) SettingsHairline()
                PlayRow(stringResource(name), stringResource(detail), "haptics.moment.$key") { haptics.play(moment) }
            }
        }
        Text(
            stringResource(R.string.android_haptics_footnote),
            style = TTFont.footnote,
            color = TTColor.inkSecondary,
            modifier = Modifier.padding(start = TTSpace.s4, end = TTSpace.s4, top = TTSpace.s3),
        )
    }
}

/** A row that plays its feel: no Tap of its own (`feel = null`), so only the feel is felt. */
@Composable
private fun PlayRow(title: String, detail: String, tag: String, onPlay: () -> Unit) {
    TTButton(feel = null, onClick = onPlay, pressScale = 1f, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(tag)) {
        Row(Modifier.padding(horizontal = TTSpace.s4), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = TTFont.body, color = TTColor.ink, maxLines = 1, modifier = Modifier.weight(1f))
            Text(detail, style = TTFont.subhead, color = TTColor.inkSecondary, maxLines = 1)
        }
    }
}

private data class Feel(val feel: HapticFeel, val name: Int, val detail: Int, val key: String)
private data class Moment(val moment: HapticMoment, val name: Int, val detail: Int, val key: String)

private val FEELS = listOf(
    Feel(HapticFeel.TICK, R.string.haptics_feel_tick, R.string.haptics_feel_tick_detail, "tick"),
    Feel(HapticFeel.TAP, R.string.haptics_feel_tap, R.string.haptics_feel_tap_detail, "tap"),
    Feel(HapticFeel.CLICK, R.string.haptics_feel_click, R.string.haptics_feel_click_detail, "click"),
    Feel(HapticFeel.DROP, R.string.haptics_feel_drop, R.string.haptics_feel_drop_detail, "drop"),
    Feel(HapticFeel.RAIL_JOINT, R.string.haptics_feel_railJoint, R.string.haptics_feel_railJoint_detail, "railJoint"),
    Feel(HapticFeel.DONE, R.string.haptics_feel_done, R.string.haptics_feel_done_detail, "done"),
    Feel(HapticFeel.WARNING, R.string.haptics_feel_warning, R.string.haptics_feel_warning_detail, "warning"),
    Feel(HapticFeel.FAIL, R.string.haptics_feel_fail, R.string.haptics_feel_fail_detail, "fail"),
    Feel(HapticFeel.ARRIVING, R.string.haptics_feel_arriving, R.string.haptics_feel_arriving_detail, "arriving"),
    Feel(HapticFeel.ALARM, R.string.haptics_feel_alarm, R.string.haptics_feel_alarm_detail, "alarm"),
)

private val MOMENTS = listOf(
    Moment(HapticMoment.TAB, R.string.haptics_moment_tab, R.string.haptics_moment_tab_detail, "tab"),
    Moment(HapticMoment.DAY, R.string.haptics_moment_day, R.string.haptics_moment_day_detail, "day"),
    Moment(HapticMoment.SWAP, R.string.haptics_moment_swap, R.string.haptics_moment_swap_detail, "swap"),
    Moment(HapticMoment.REMOVE, R.string.haptics_moment_remove, R.string.haptics_moment_remove_detail, "remove"),
    Moment(HapticMoment.UNDO, R.string.haptics_moment_undo, R.string.haptics_moment_undo_detail, "undo"),
    Moment(HapticMoment.CONFIRMED, R.string.haptics_moment_confirmed, R.string.haptics_moment_confirmed_detail, "confirmed"),
    Moment(HapticMoment.LATE, R.string.haptics_moment_late, R.string.haptics_moment_late_detail, "late"),
    Moment(HapticMoment.BOARDING, R.string.haptics_moment_boarding, R.string.haptics_moment_boarding_detail, "boarding"),
    Moment(HapticMoment.TILES, R.string.haptics_moment_tiles, R.string.haptics_moment_tiles_detail, "tiles"),
    Moment(HapticMoment.PRESS, R.string.haptics_moment_press, R.string.haptics_moment_press_detail, "press"),
    Moment(HapticMoment.CHOICE, R.string.haptics_moment_choice, R.string.haptics_moment_choice_detail, "choice"),
)
