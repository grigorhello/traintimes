package ca.traintimes.app.analytics

import ca.traintimes.app.alerts.NotificationPermission
import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.onboard.AutoRideCheck
import ca.traintimes.shared.onboard.WrongTrainAnswer
import ca.traintimes.shared.onboard.WrongTrainShown
import ca.traintimes.shared.onboard.WrongTrainSurface
import ca.traintimes.shared.onboard.WrongTrainWarning

/**
 * One product analytics event (the iPhone's `AnalyticsEvent`, TT-208, D92): a snake_case name and flat properties, each
 * listed in `docs/ANALYTICS.md`. Anonymous: no name, email, token, installation id, location or typed text.
 */
data class AnalyticsEvent(val name: String, val properties: Map<String, Any> = emptyMap()) {
    /** Says the rider saw something (TT-285, D154): it goes only while the app is on screen. */
    val saysSeen: Boolean get() = name in SEEN_ON_SCREEN

    companion object {
        val SEEN_ON_SCREEN = setOf(
            "launch_splash_ended", "offline_shown", "boarding_shown", "train_departed", "weather_unavailable",
            "feedback_nudge_shown", "refund_strip_shown", "schedule_hitch", "first_train_strip_shown", "arrival_wish_shown",
        )

        /** A route shown on Schedule by the rider's choice; here the first one, from the welcome (TT-206). */
        fun routeSet(route: Route, isFirst: Boolean): AnalyticsEvent = AnalyticsEvent(
            "route_set",
            buildMap {
                put("from", route.from.id)
                put("to", route.to.id)
                put("is_first", isFirst)
                route.line?.let { put("line", it.id) }
            },
        )

        /** The swap button, on Schedule's route card and on the route form (no `auto` on Android yet: TT-315). */
        /** The swap button; on Schedule `auto` says what Nearest station first stood at: `on`, `held` or `off` (TT-315). */
        fun routeSwapped(auto: String? = null): AnalyticsEvent =
            AnalyticsEvent("route_swapped", auto?.let { mapOf("auto" to it) } ?: emptyMap())

        /** Another day picked on the day strip: `offset` days from today, -1 is yesterday (TT-160). */
        fun dayChanged(offset: Int): AnalyticsEvent = AnalyticsEvent("day_changed", mapOf("offset" to offset))

        /** The Bloom splash lifts over Schedule on a cold start with a saved route (TT-227). */
        fun launchSplashEnded(scheduleReady: Boolean, full: Boolean) =
            AnalyticsEvent("launch_splash_ended", mapOf("schedule_ready" to scheduleReady, "full" to full))

        /** Trip details opens; from Schedule, a card tapped (TT-304, TT-305). */
        fun tripOpened(source: String, isToday: Boolean) =
            AnalyticsEvent("trip_opened", mapOf("source" to source, "is_today" to isToday))

        /** Schedule's next train turned Departed on a minute tick or a poll (TT-233, D114): `moved`, `feed` or `clock`. */
        fun trainDeparted(source: String, secondsAfter: Int) =
            AnalyticsEvent("train_departed", mapOf("source" to source, "seconds_after" to secondsAfter))

        /**
         * A train first shows Boarding (TT-233, D114), once per train, from whichever screen has it first: `schedule` (its
         * card) or `trip` (Trip details); no station (D116).
         */
        fun boardingShown(minutesBefore: Int, surface: String) =
            AnalyticsEvent("boarding_shown", mapOf("minutes_before" to minutesBefore, "surface" to surface))

        /** Trip details' fold row opened every stop or folded them again (TT-274, TT-305); `stops` counts both ends. */
        fun tripStopsToggled(open: Boolean, stops: Int) =
            AnalyticsEvent("trip_stops_toggled", mapOf("open" to open, "stops" to stops))

        /**
         * Trip details' Directions button opened a maps app (TT-188): on Android the rider's default one (D164 (g)), so
         * `app` is `default` and nothing asks first.
         */
        fun directionsOpened() = AnalyticsEvent("directions_opened", mapOf("app" to "default", "asked" to false))

        /** A frame gap of 250 ms or more during an open's arrival or a scroll by hand (TT-293, D156); [turned]: the route turned by itself in this open (TT-315). */
        fun scheduleHitch(phase: String, ms: Int, cards: Int, turned: Boolean = false) =
            AnalyticsEvent("schedule_hitch", mapOf("phase" to phase, "ms" to ms, "turned" to turned, "cards" to cards))

        /** Schedule turns Offline (TT-217): `timetable` when the first timetable could not download, else `live`. */
        fun offlineShown(timetable: Boolean) =
            AnalyticsEvent("offline_shown", mapOf("kind" to if (timetable) "timetable" else "live"))

        /** Back to today at Now (TT-222): `reopen` after more than 10 min away, `tab` for the Schedule tab tapped again (TT-306). */
        fun backToNow(source: String) = AnalyticsEvent("back_to_now", mapOf("source" to source))

        /** An alert saved and kept (TT-306): turned on or off, its days changed, or a new one. */
        fun alertSaved(rule: AlertRule, isNew: Boolean) = AnalyticsEvent(
            "alert_saved",
            mapOf("is_on" to !rule.paused, "repeats" to (rule.kind == AlertRule.Kind.REPEATING), "days" to rule.weekdays.size, "is_new" to isNew),
        )

        /** An alert removed: `bell`, `alerts_tab` or `trip_details`. */
        fun alertRemoved(source: String) = AnalyticsEvent("alert_removed", mapOf("source" to source))

        /**
         * The rider's answer to Android's notification dialog (D72, D164 (h)): `allowed`, `denied`, or `unanswered` when
         * Android kept no answer. iOS's `granted`, `error` and `ms` are not sent.
         */
        fun notificationPermission(answer: NotificationPermission) = AnalyticsEvent(
            "notification_permission",
            mapOf(
                "result" to when (answer) {
                    NotificationPermission.ALLOWED -> "allowed"
                    NotificationPermission.OFF -> "denied"
                    NotificationPermission.NOT_ASKED -> "unanswered"
                },
            ),
        )

        /** The notifications-off sheet answered (TT-294, D157): `settings`, `not_now` or `dismissed`, and where. */
        fun notificationsSheetAnswered(answer: String, source: String, unanswered: Boolean) = AnalyticsEvent(
            "notifications_sheet_answered",
            mapOf("answer" to answer, "source" to source, "unanswered" to unanswered),
        )

        /** Trip details' My train sheet opened (TT-274): `add` (just added) or `saved`, from the `button` (the bell is TT-314's). */
        fun myTrainSheetOpened(source: String, form: String, repeats: Boolean) =
            AnalyticsEvent("my_train_sheet_opened", mapOf("source" to source, "form" to form, "repeats" to repeats))

        /** A My trains card's See trains (TT-253, D129): Schedule shows the alert's route and day. */
        fun alertShownInSchedule(isToday: Boolean, routeChanged: Boolean, isOn: Boolean) = AnalyticsEvent(
            "alert_shown_in_schedule",
            mapOf("is_today" to isToday, "route_changed" to routeChanged, "is_on" to isOn),
        )

        /**
         * A notification tapped (TT-144): an alert (`alert`) or the departure question (`departure`); the wrong train
         * warning's (`wrong_train`, TT-317) with `action` `open`, `trains` or `fine`.
         */
        fun notificationOpened(kind: String, action: String = "open") = AnalyticsEvent("notification_opened", mapOf("kind" to kind, "action" to action))

        /** Feedback or a question sent (TT-202, TT-307): `kind` `feedback` or `question`. */
        fun feedbackSent(kind: String, withEmail: Boolean) =
            AnalyticsEvent("feedback_sent", mapOf("kind" to kind, "with_email" to withEmail))

        /** The Feedback button started asking (TT-228, D112, TT-252, D128): which showing on the install, and why. */
        fun feedbackNudgeShown(count: Int, reason: String) =
            AnalyticsEvent("feedback_nudge_shown", mapOf("count" to count, "reason" to reason))

        /** The feedback sheet opened (TT-228): from where, within 60 s of the button asking, and the showings so far. */
        fun feedbackOpened(source: String, afterNudge: Boolean, nudgesSeen: Int) = AnalyticsEvent(
            "feedback_opened",
            mapOf("source" to source, "after_nudge" to afterNudge, "nudges_seen" to nudgesSeen),
        )

        /**
         * Settings opened a page outside the app (TT-262, D134; TT-307): `rate` (the Play listing), `privacy`,
         * `schedule_data`, or `android_notifications` (the app's notification settings in Android's Settings).
         */
        fun settingsLinkOpened(link: String) = AnalyticsEvent("settings_link_opened", mapOf("link" to link))

        /** Yes or No on the departure card's "On board?" (TT-231, D110; TT-310), once per train per day. */
        fun departureQuestionAnswered(yes: Boolean, surface: String) =
            AnalyticsEvent("departure_question_answered", mapOf("answer" to if (yes) "yes" else "no", "surface" to surface))

        /** A setting the rider's own tap changed; here the Lock Screen card from its page (`live_activity`, `from` `intro`). */
        fun settingChanged(setting: String, on: Boolean, fromIntro: Boolean) = AnalyticsEvent(
            "setting_changed",
            buildMap {
                put("setting", setting)
                put("value", if (on) "on" else "off")
                if (fromIntro) put("from", "intro")
            },
        )

        /** A feature's page in Settings opened, from its row (TT-262; on Android the Lock Screen card's, TT-310, and Nearest station first's, TT-315), or the first turn's sheet rose (`first_turn`). */
        fun featureIntroOpened(feature: String, source: String) =
            AnalyticsEvent("feature_intro_opened", mapOf("feature" to feature, "source" to source))

        /**
         * The page went: Android's pages show their steps' words at once, read with no tapping, so `steps_seen` is how
         * many it shows (1 on the Lock Screen card's, 3 on Nearest station first's, TT-315) and `by_hand` false.
         */
        fun featureIntroClosed(feature: String, seconds: Int, outcome: String, stepsSeen: Int = 1) = AnalyticsEvent(
            "feature_intro_closed",
            mapOf("feature" to feature, "steps_seen" to stepsSeen, "by_hand" to false, "seconds" to seconds, "outcome" to outcome),
        )

        /** A widget's tap opened the app (TT-183, TT-309): which widget, what it opened (`trip`, `route`, `alerts`) and its Show. */
        fun widgetOpened(widget: String, target: String, mode: String) =
            AnalyticsEvent("widget_opened", mapOf("widget" to widget, "target" to target, "mode" to mode))

        /**
         * The share button was tapped and Android's share sheet opens (TT-291, D160; TT-311). `riding`: a ride runs on the
         * phone (no ride on Android until TT-314). No station, line or trip.
         */
        fun trainShareOpened(surface: String, riding: Boolean) =
            AnalyticsEvent("train_share_opened", mapOf("surface" to surface, "riding" to riding))

        /** The share sheet said the train went to an app (Android names the target it picked); never which app. */
        fun trainShared(surface: String) = AnalyticsEvent("train_shared", mapOf("surface" to surface))

        /** A ride started (TT-171; TT-314): "I'm on board" or the departure card's Yes; the demo's too, with `demo`. */
        fun rideStarted(source: String, demo: Boolean, express: Boolean, skippedStations: Int) = AnalyticsEvent(
            "ride_started",
            mapOf("source" to source, "demo" to demo, "express" to express, "skipped_stations" to skippedStations),
        )

        /** A ride started by itself (TT-242, D120; TT-316, D177): `auto` with `seconds_after`, no `express` or `skipped_stations`. */
        fun rideStartedByItself(demo: Boolean, secondsAfter: Int) = AnalyticsEvent(
            "ride_started",
            mapOf("source" to "auto", "seconds_after" to secondsAfter, "demo" to demo),
        )

        /** A wrong train warning showed, once per warning (TT-250, D127; TT-317). No station, line, trip or place. */
        fun wrongTrainWarned(warning: WrongTrainWarning, shown: WrongTrainShown) = AnalyticsEvent(
            "wrong_train_warned",
            mapOf(
                "reason" to warning.reason.value,
                "evidence" to warning.evidence.value,
                "source" to warning.source.value,
                "shown" to shown.value,
                "seconds_after" to warning.secondsAfter,
                "demo" to warning.isDemo,
            ),
        )

        /** The first way a wrong train warning ended, once per warning; `surface` on `fine` and `trains` only. */
        fun wrongTrainAnswered(answer: WrongTrainAnswer, surface: WrongTrainSurface?, seconds: Int, demo: Boolean) = AnalyticsEvent(
            "wrong_train_answered",
            buildMap {
                put("answer", answer.value)
                if ((answer == WrongTrainAnswer.FINE || answer == WrongTrainAnswer.TRAINS) && surface != null) put("surface", surface.value)
                put("seconds", seconds)
                put("demo", demo)
            },
        )

        /** A wrong train check closed (TT-251, D127; TT-317), once per train and day; `seconds` on `warned` and `with_train`. */
        fun wrongTrainChecked(outcome: String, source: String, seconds: Int?) = AnalyticsEvent(
            "wrong_train_checked",
            buildMap {
                put("outcome", outcome)
                put("source", source)
                if ((outcome == "warned" || outcome == "with_train") && seconds != null) put("seconds", seconds)
            },
        )

        /** The automatic ride's watch on an alerted train finished, or a gate kept one from arming (TT-242, D120; TT-316). */
        fun autoRideChecked(check: AutoRideCheck, demo: Boolean) = AnalyticsEvent(
            "auto_ride_checked",
            buildMap {
                put("outcome", check.outcome.value)
                check.reason?.let { put("reason", it.value) }
                check.secondsAfter?.let { put("seconds_after", it) }
                check.armed?.let { put("armed", it.value) }
                put("demo", demo)
            },
        )

        /** A ride ended (TT-171; TT-314), with how long its screen was watched and how often it opened. */
        fun rideEnded(
            reason: String,
            atStop: Boolean,
            watchedSeconds: Int,
            opens: Int,
            autoOpens: Int,
            source: String?,
            surface: String? = null,
        ) = AnalyticsEvent(
            "ride_ended",
            buildMap {
                put("reason", reason)
                put("at_stop", atStop)
                put("watched_seconds", watchedSeconds)
                put("opens", opens)
                put("auto_opens", autoOpens)
                source?.let { put("source", it) }
                surface?.let { put("surface", it) }
            },
        )

        /** The arrival wish took "Now"'s place on the ride screen with the app on screen, once per ride (TT-223, D103). */
        fun arrivalWishShown(wish: String, period: String, demo: Boolean) =
            AnalyticsEvent("arrival_wish_shown", mapOf("wish" to wish, "period" to period, "demo" to demo))

        /** The first way the arrival wish left the screen, once per ride. */
        fun arrivalWishClosed(wish: String, close: String, seconds: Int, taps: Int, demo: Boolean) = AnalyticsEvent(
            "arrival_wish_closed",
            mapOf("wish" to wish, "close" to close, "seconds" to seconds, "taps" to taps, "demo" to demo),
        )

        /** The ride screen's folded stop card opened every stop or folded them again (TT-271, D139). */
        fun rideStopsToggled(open: Boolean, stops: Int) =
            AnalyticsEvent("ride_stops_toggled", mapOf("open" to open, "stops" to stops))

        /** A ride reached your stop 15 min or more late and was kept for the money back strip (TT-289, D155). */
        fun lateRideNoted(minutesLate: Int, demo: Boolean) =
            AnalyticsEvent("late_ride_noted", mapOf("minutes_late" to minutesLate, "demo" to demo))

        /** The money back strip showed on Schedule, once per arrival. */
        fun refundStripShown(demo: Boolean) = AnalyticsEvent("refund_strip_shown", mapOf("demo" to demo))

        /** The strip's See how (`see_how`) or Not now (`not_now`). */
        fun refundStripAnswered(answer: String, demo: Boolean) =
            AnalyticsEvent("refund_strip_answered", mapOf("answer" to answer, "demo" to demo))

        /** The sheet's "Claim on GO’s site" opened traintimes.ca/refund. */
        fun refundClaimOpened(demo: Boolean) = AnalyticsEvent("refund_claim_opened", mapOf("demo" to demo))

        /** The sheet's "Copy trip details" put the trip on the clipboard. */
        fun refundDetailsCopied(demo: Boolean) = AnalyticsEvent("refund_details_copied", mapOf("demo" to demo))

        /** The first train strip showed on Schedule, once per install (TT-288, D159; TT-311). */
        fun firstTrainStripShown() = AnalyticsEvent("first_train_strip_shown")

        /** The strip's answer: `show_me` (the first tap only), `not_now`, `saved` (a train kept after it showed). */
        fun firstTrainStripAnswered(answer: String) = AnalyticsEvent("first_train_strip_answered", mapOf("answer" to answer))

        /** Schedule asked for the rating prompt at a good moment (TT-287, D153; Play's In-App Review on Android, TT-311). */
        fun ratingPromptRequested(moment: String, daysUsed: Int, rides: Int) = AnalyticsEvent(
            "rating_prompt_requested",
            mapOf("moment" to moment, "days_used" to daysUsed, "rides" to rides),
        )

        /** The placed widgets, when their counts change (`WidgetsPlacedCount`); Android has no Lock Screen sizes, so `lock` is 0. */
        fun widgetsPlaced(nextTrain: Int, departures: Int, myTrains: Int, route: Int, large: Int, twoRoutes: Int) = AnalyticsEvent(
            "widgets_placed",
            mapOf(
                "next_train" to nextTrain, "departures" to departures, "lock" to 0, "my_trains" to myTrains, "route" to route,
                "large" to large, "two_routes" to twoRoutes,
            ),
        )
    }
}

/** The screens `$screen` names, as the iPhone names them. */
enum class AnalyticsScreen(val id: String) {
    SCHEDULE("schedule"),
    /** The first launch (TT-206, D94): the welcome and its two steps. */
    WELCOME("welcome"),
    ROUTE_FORM("route_form"),
    ALERTS("alerts"),
    SETTINGS("settings"),
    TRIP_DETAILS("trip_details"),
    LINE_NOTICES("line_notices"),
}

/** Where the analytics go: PostHog in release builds ([PostHogAnalytics]), a recorder in tests, nothing elsewhere. */
interface AnalyticsTracking {
    fun track(event: AnalyticsEvent)
    fun screen(screen: AnalyticsScreen)
}

/**
 * The one tracker for the app (the iPhone's `Analytics`), silent until the app starts PostHog. Only while on screen
 * (TT-285, D154): `$screen` and every event that says the rider saw something go only while the activity is started;
 * nothing is kept to send later. Called on the main thread.
 */
object Analytics {
    /** Set by hand (tests) it follows no screen, so everything goes; [start] follows the activity. */
    var tracker: AnalyticsTracking? = null
        set(value) {
            field = value
            sceneOnScreen = null
            screenSent = null
        }

    /** The screen on top, as last named by [screen]. */
    var currentScreen: AnalyticsScreen? = null
        private set

    private var sceneOnScreen: Boolean? = null
    private var screenSent: AnalyticsScreen? = null

    /** The rider can see the app: true where nothing is followed. */
    val isOnScreen: Boolean get() = sceneOnScreen ?: true

    /** The launch's tracker, following the activity: nothing is on screen until it starts. */
    fun start(tracker: AnalyticsTracking) {
        this.tracker = tracker
        sceneOnScreen = false
    }

    fun track(event: AnalyticsEvent) {
        if (!isOnScreen && event.saysSeen) return
        tracker?.track(event)
    }

    fun screen(screen: AnalyticsScreen) {
        currentScreen = screen
        if (!isOnScreen) return
        screenSent = screen
        tracker?.screen(screen)
    }

    /**
     * The activity started or stopped. Coming on screen names the screen on top unless it was the last one sent, so a
     * return to the same screen names nothing, as on the iPhone.
     */
    fun sceneChanged(onScreen: Boolean) {
        if (sceneOnScreen == null) return
        sceneOnScreen = onScreen
        val current = currentScreen
        if (onScreen && current != null && current != screenSent) screen(current)
    }

    /** Back to a fresh launch, for tests. */
    fun reset() {
        tracker = null
        currentScreen = null
    }
}
