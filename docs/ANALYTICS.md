# Analytics

Product analytics for Train Times (TT-208, D92). Read this before querying PostHog: it is the dictionary of every event the
app sends and what each property means.

## Where the data is

- **PostHog Cloud (US)**, free plan: 1M events and 1M feature-flag requests a month, data kept one year, one project.
- Only **Release builds** send: TestFlight and the App Store. Debug builds, Xcode previews, unit and UI tests send nothing.
  A build sends only when `POSTHOG_PROJECT_TOKEN` in `Config/App.xcconfig` is set (the token is public by design: it can
  only send events).
- Every event but `Application Installed` (which every build so far sends without it) carries `channel` (`testflight`
  or `appstore`) and PostHog's own device properties (app version and build, iOS version, iPhone model, locale, a random
  anonymous id per install).
- **Android** (TT-302, D165) sends to the same project, from release builds only (debug builds, previews, Paparazzi and
  unit tests send nothing), through the PostHog Android SDK behind `Analytics.track` (`android/app/.../analytics`). Every
  Android event carries `platform: android` and `channel` (`play` when Google Play installed it, else `sideload`) as super
  properties, with the same event names and properties as the iPhone's below; an iPhone event has no `platform`, so
  `platform is_not android` is the iPhone. **To split by platform use PostHog's own `$os_name`** (`Android`, `iOS`,
  `iPadOS`), not `platform`: `Application Installed` arrives without `platform` and `channel` on Android too (TT-321). So far Android sends `Application Installed`/`Opened`/`Backgrounded`, `$screen`
  (`welcome`, `schedule`, `route_form`, `line_notices`), `route_set` (also from the station picker, a Recent row and the
  route form, TT-303), `route_swapped` (with `auto` from Schedule since TT-315), `day_changed`,
  `launch_splash_ended`, and from Schedule's timeline (TT-304, D167) `trip_opened` (`source` `schedule`), `train_departed`,
  `boarding_shown` (`surface` `schedule`), `offline_shown`, `back_to_now` (`reopen`) and `schedule_hitch` (`turned` since TT-315), and from Trip details (TT-305, D168) `$screen`
  `trip_details`, `trip_stops_toggled`, `directions_opened` (`app` `default`, `asked` false: Android opens the default
  maps app) and `boarding_shown` (`surface` `trip`), and from My trains (TT-306, D169) `$screen` `alerts`, `alert_saved`,
  `alert_removed` (`bell`, `trip_details`: Android sends `trip_details` from Trip details however it opened),
  `alert_shown_in_schedule`, `my_train_sheet_opened` (`form` `button` only), `notification_permission` (Android's dialog:
  `allowed`, `denied`, or `unanswered` when Android will still ask; no iOS reply fields), `notifications_sheet_answered`,
  `notification_opened` (`kind` `alert`, `action` `open`), `trip_opened` (`source` `alerts`, `notification`) and
  `back_to_now` (`tab`), and from Settings and feedback (TT-307, D170) `$screen` `settings`, `settings_link_opened`
  (`rate`, `privacy`, `schedule_data`, and `android_notifications` in `ios_notifications`' place), `feedback_opened`,
  `feedback_nudge_shown` and `feedback_sent`, and from the departure card (TT-310, D172) `trip_opened` (`source`
  `departure`), `departure_question_answered` (`surface` `card`), `setting_changed` (`live_activity`, `from` `intro`) and
  `feature_intro_opened`/`feature_intro_closed` (`lock_card`, `source` `row`; `steps_seen` 1, the page shows one step),
  and from TT-311 (D173) `train_share_opened` (`surface` `trip`, `riding` false; ride mode's comes with TT-314),
  `train_shared` (when Android's share sheet reports an app chosen), `trip_opened` (`source` `shared_link`),
  `first_train_strip_shown`, `first_train_strip_answered`, `feature_intro_opened`/`closed` (`lock_card`, `source`
  `first_train`) and `rating_prompt_requested` (`moment` `my_train`, `testing`, and `ride` since TT-314; Google Play's
  In-App Review, which says nothing back), and from the ride (TT-314, D175) `ride_started` (`source` `on_board` or
  `departure`; `demo`, `express`, `skipped_stations`), `ride_ended` (every reason Android has so far, with
  `watched_seconds`, `opens`, `auto_opens`, `source`), `arrival_wish_shown`/`arrival_wish_closed`, `ride_stops_toggled`,
  `trip_opened` (`source` `ride`: the strip or the ride's card), `late_ride_noted`, `refund_strip_shown`,
  `refund_strip_answered`, `refund_claim_opened` and `refund_details_copied`; the ride screen's share button is not
  built yet; and from Nearest station first (TT-315, D176) `setting_changed` (`auto_direction`, `from` `intro`) and
  `feature_intro_opened`/`feature_intro_closed` (`nearest_station`, `source` `row` or `first_turn`; `steps_seen` 3, the
  page and the sheet show all three steps' words), with no event when the route turns by itself, is undone or asks,
  and from Ride starts by itself (TT-316, D177) `ride_started` (`source` `auto`, with `seconds_after` and `demo`),
  `auto_ride_checked` (`armed` `open`, and since TT-318 (D179) `wake` and `card` with the app closed), `ride_ended`
  (`not_on_it`, `auto_undone`), `setting_changed` (`auto_ride`, `from` `intro`, or none from the one-time strip's Turn
  off; `auto_ride_closed`, `from` `intro`, since TT-318, not when Continue only opens Android's Settings) and
  `feature_intro_opened`/`feature_intro_closed` (`auto_ride`, `source` `row`, `steps_seen` 3), and from the wrong train
  warning (TT-317, D178) `wrong_train_warned` (`shown` `card` is the ride's card taken over), `wrong_train_answered`
  (`surface` `card` from the ride card's actions, `notification` from the warning's own notification's),
  `wrong_train_checked` and `notification_opened` (`kind` `wrong_train`, `action` `open`, `trains`, `fine`).
  Only while on screen, as below: the activity's `onStart`/`onStop`.
- Claude reads it through PostHog's MCP connector (`https://mcp.posthog.com/mcp`, TT-210), signed in as Grigor in
  claude.ai, so any project thread can query it: project **737150** ("Default project"), timezone UTC.

## Only while on screen

An event that says the rider saw something goes only while the app is on screen, its scene in the foreground (TT-285):
`$screen`, `launch_splash_ended`, `offline_shown`, `boarding_shown`, `train_departed`, `weather_unavailable`,
`feedback_nudge_shown`, `refund_strip_shown` (TT-289), `schedule_hitch` and `first_train_strip_shown` (TT-288). iOS starts the app unseen (a push, a location wake, an update), and such a launch sends none of
them; nothing is kept to send later. Coming on screen names the screen on top, so a cold start's first `$screen` comes
as the app appears. Work the app does unseen (`auto_ride_checked`, `ride_started` with `auto`, `ride_ended`, the
arrival wish on the Lock Screen) goes as before. Data from before the build with TT-285 still has the unseen launches:
`$screen` and `launch_splash_ended` with no `Application Opened` around them.

## Privacy rules

- **Anonymous.** No `identify`, no person profiles, no session replay, no autocapture, no IDFA. The anonymous id is
  PostHog's own and is never linked to the alert server's installation id.
- **Never in an event:** a name, email, push token, installation id, location or GPS fix, or anything the rider typed
  (feedback text, search text).
- Station and line ids (`OA`, `UN`, `LW`) are allowed on an event the rider caused: they are GO's public ids, not the
  rider's position.
- **Automatic direction (TT-234, D116):** the app turns the route to leave from the station the rider is at, so there
  the From station says where the rider is. No event is sent when the route turns by itself (at an open, on a return or
  after a ride), when that turn is undone, or when the capsule asks, is left or is answered with Switch: each would say
  "this rider is at their station now". No event the rider did not cause carries a station id, because there a station
  id is the rider's position, and no event carries where the rider is.
- **Automatic ride (TT-242, D120):** a ride that starts by itself says the rider just left with a train, so
  `ride_started` (`auto`), `ride_ended` and `auto_ride_checked` carry no station, line, trip or place: outcomes and
  seconds only.
- **Wrong train warning (TT-250, D127):** a warning says the rider just left their station in another train, so
  `wrong_train_warned`, `wrong_train_answered` and `wrong_train_checked` (TT-251) carry no station, line, trip or place.
  "Trains from …" is the rider's tap, so its `route_set` carries its stations like any route they pick. The share of
  `fine` answers is the false-alarm gauge, and `wrong_train_checked` its denominator.
- **Money back reminder (TT-289, D155):** a late ride is kept on the phone only, so `late_ride_noted` and the
  `refund_*` events carry no station, line, trip or time: the minutes late and whether it was the demo.
- App Store privacy label: Identifiers › Device ID and Usage Data › Product Interaction, for Analytics, not linked to the
  user, not used for tracking, so no tracking prompt (`docs/APP-STORE.md`). A new kind of data needs a new label entry.

## Events

Names are snake_case, `object_action`. PostHog's lifecycle events come from the SDK. An event or value marked retired is
no longer sent; its row stays because older data has it.

| Event | When | Properties |
|---|---|---|
| `Application Installed` / `Application Updated` / `Application Opened` / `Application Backgrounded` | SDK lifecycle | `version`, `build`, `from_background` (Opened) |
| `$screen` | A screen comes on top | `$screen_name`: `schedule`, `welcome` (first launch: the welcome, your line, your station; TT-206), `route_form` (first launch's "Search stations"), `alerts`, `settings`, `trip_details`, `line_notices`, `detect_offer` (Detect my train's offer; retired in TT-243) |
| `route_set` | A route shows on Schedule by the rider's choice: first use, the station picker, a Recent row, the route form's "Show trains" (also after a swap there), or a link that opens another route. Never Schedule's swap button (`route_swapped`), and never when the route turns by itself, by the capsule's Undo or by Switch (TT-234, D116) | `from`, `to` (station ids), `line` (line id, when known), `is_first` (the first route on this install); `restored` (true only on the launch count below) |
| `route_set` at launch (TT-217) | Once per install: a route saved on device before this install sent any `route_set` (an install from before analytics) is counted at the first launch with analytics, so it shows as activated. Any `route_set` from the app marks the install, so neither sends twice | as above, with `is_first: true` and `restored: true` |
| `offline_shown` | Schedule turns to Offline (TT-217): once each time it turns into that state, never on each poll; a Try again that fails again counts again | `kind`: `live` (live status unreachable, the timetable shows marked Offline), `timetable` (the first timetable could not download: "Couldn’t load the timetable") |
| `launch_splash_ended` | The Bloom splash lifts over Schedule on a cold start with a saved route (TT-227), as its mark begins to fade | `schedule_ready` (Schedule had its trains, or a final state, not "Loading timetable"), `full` (the slower pace of the first 8 launches) |
| `route_swapped` | The swap button: on the route form, and on Schedule's route card (since TT-234; it sent nothing there before), also when that swap back counts as Undo. Never when the route turns by itself, by the capsule's Undo or by Switch (D116) | `auto` on Schedule only (TT-265, D135): what Nearest station first stood at, `on` (it could turn the route), `held` (a route chosen by hand or the Undo hour holds it), `off` (switched off, or no location) |
| `back_to_now` | Back to today, at Now: the Schedule tab tapped again, or Schedule back after more than 10 min out of view (TT-222; TT-246: also when its tab comes back from another) | `source`: `tab`, `reopen` (the app was in the background meanwhile), `other_tab` (on another tab with the app in front all along) |
| `day_changed` | Another day picked on the day strip | `offset` (days from today, -1 is yesterday) |
| `boarding_shown` | A train first shows Boarding: it stands at the From station with its platform posted (TT-233, D114). Once per train per day, from whichever screen has it first: Schedule (any Boarding train on Today's timeline, in view or not) or its Trip details | `minutes_before` (whole minutes before its scheduled time, negative once past it), `surface`: `schedule` (its card), `trip` (Trip details). No station id since TT-234 (D116): Schedule sends it with no tap, and after a turn the From station is where the rider is |
| `train_departed` | Schedule's next train turned Departed on a minute tick or a 30 s poll with Schedule loaded (TT-233, D114). Once per train per app run; not on launch, the first tick or poll after coming back, or pull to refresh; a departure only the clock decided counts within 60 s of its time | `source`: `moved` (its position left the station), `feed` (the station dropped out of GO's updates), `clock` (its time came, with no position); `seconds_after` (whole seconds after its scheduled time; negative, down to -60, when the feed said so just before it) |
| `weather_opened` | The weather sheet opens from the tile beside the day strip (TT-226) | `day_offset` (days from today, 0 is Today), `cue`: `rain`, `snow`, `cold`, `wind`, `none` (the sheet's first line) |
| `weather_unavailable` | The weather tile shows grey, at most once per Schedule visit, and only once a refresh of that visit has finished (TT-226; TT-284: a tile waiting for its first answer is the skeleton and never counts) | `reason`: `past` (a day before today), `range` (more than 10 days ahead), `offline`, `failed` (the request failed, or the station has no place) |
| `schedule_hitch` | A frame on Schedule came 250 ms or more after the one before it, during an open's arrival (from its motion's start to its end) or a scroll by hand, at most once per app open (TT-293, D156) | `phase`: `arrival`, `scroll`; `ms` (the gap, rounded to 50); `turned` (the route turned by itself in that arrival); `cards` (the trains the day shows). No station, route, line or place |
| `trip_opened` | Trip details opens | `source`: `schedule` (a card), `notification` (an alert), `ride` (the ride strip), `departure` (the countdown strip or the Live Activity before departure), `detection` (the background question; retired in TT-243), `link` (a `traintimes://trip` link: a widget's train, TT-182), `alerts` (a card on the Alerts tab, TT-253), `shared_link` (a shared train's traintimes.ca link opened by a friend who has the app, TT-291); `is_today` |
| `alert_saved` | An alert saved and kept (bell, "Alert me" until TT-274, "Add to My trains" and the My train sheet's day circles since, Repeat days, an Alerts card's bell) | `is_on`, `repeats`, `days` (weekdays picked), `is_new` |
| `alert_shown_in_schedule` | An Alerts card's "See trains" opened Schedule on the alert's route and its train's day (TT-253, D129) | `is_today` (that day is today), `route_changed` (Schedule showed another route before), `is_on` (the alert is switched on) |
| `alert_removed` | An alert removed by the rider | `source`: `bell` (a one-day alert turned off), `alerts_tab` (Remove alert in Trip details opened from the Alerts tab), `trip_details` (Remove alert in Trip details opened from Schedule, a notification, a widget or the Live Activity; TT-254) |
| `notification_permission` | The app asked iOS for notification permission and it answered | `result`: `allowed`, `denied`, `unanswered` (iOS kept no answer: still not asked after the ask; TT-294, D157; so far only on Apple's review and test phones, iOS 27.2.1 and 27.3, TT-296); iOS's own reply (TT-296): `granted` (what `requestAuthorization` returned), `error` (`domain code` when it threw, such as `UNErrorDomain 1`), `ms` (whole milliseconds the ask took: a few means iOS showed no dialog) |
| `notifications_sheet_answered` | The notifications-off sheet closed (TT-294, D157): a bell or "Add to My trains" refused while notifications are off, not right after the rider's own Don't Allow | `answer`: `settings` (Turn on in iOS Settings), `not_now`, `dismissed` (swiped down); `source`: `schedule`, `alerts_tab`, `trip_details`; `unanswered` (the sheet came after iOS kept no answer) |
| `notification_opened` | A notification tapped | `kind`: `alert`, `detection` (retired in TT-243), `departure` (the departure question, TT-231), `other` (ride notifications); `action`: `open`, `start` and `not_me` (on `detection`, retired), and `yes`, `no` on the departure question; `wrong_train` (the wrong train warning, TT-250, D127) with `action`: `open`, `trains` ("Trains from …"), `fine` ("I’m fine") |
| `ride_started` | A ride started | `source`: `on_board` ("I'm on board"), `detection` (Yes on Schedule's question; retired in TT-243), `notification` (Start On board on the background question; retired in TT-243), `departure` (Yes on the departure question, any surface; TT-231), `auto` (it started by itself once the phone left the station with an alerted train; TT-242, D120), with `seconds_after` (whole seconds from the train leaving to the start) on `auto` only; `demo`; `express` (the trip has the express tag between your two stations); `skipped_stations` (how many stations it passes without stopping on your ride, 0 on a train that stops everywhere) (TT-232); `auto` carries no `express` or `skipped_stations` |
| `ride_ended` | A ride ended | `reason`: `by_rider`, `arrived`, `left_the_line`, `cancelled`, `not_on_it` ("Not on it" in the first 10 min of an automatic ride; TT-243, D120) with `surface`: `card` (the Live Activity) or `ride` (the ride screen), `auto_undone` (the app ended an automatic ride by itself in its first 10 min; no sub-reason, since stayed, off the line or falling behind would say where the rider is; TT-243), `wrong_train` ("Trains from …" on the wrong train warning, or the warning ran out unanswered; TT-250, D127); `at_stop` (the train was at your stop: Done there, or the end 2 min after it, TT-221, D103); `watched_seconds` (whole seconds the ride screen was on screen with the app active during the ride) and `opens` (times it was opened; both since TT-224, D106, and counted again after a relaunch); `auto_opens` (how many of those opens the app made by itself: on opening or coming back to the app with the ride running, Schedule in front with nothing over it, TT-256, D130, and a ride that started by itself, TT-242); `source` (how the ride started, as `ride_started`, kept across a relaunch: `on_board`, `departure`, `auto`; `detection` and `notification`, retired in TT-243; TT-242) |
| `arrival_wish_shown` | The arrival wish took "Now"'s place on the ride screen with the app active, once per ride (TT-223, D103) | `wish` (its id: `goodDay`, `greatDay`, `goodOne`, `enjoyDay`, `goodAfternoon`, `enjoyAfternoon`, `haveGoodOne`, `takeCare`, `enjoyEvening`, `goodEvening`, `restWell`, `goodNight`, `homeSafe`, `sleepWell`, `enjoyWeekend`, `happyFriday`), `period` (`morning`, `midday`, `evening`, `night`), `demo` |
| `arrival_wish_closed` | The first way the arrival wish left the screen, once per ride | `wish`, `close` (`done` Done tapped, `dismissed` chevron or swipe, `left_app` the app went to the background, `auto` the screen closed itself 2 min after your stop), `seconds` (whole seconds on screen, 120 at most), `taps` (taps on the wish), `demo` |
| `my_train_sheet_opened` | The My train sheet opened in Trip details (TT-274, D142): right after Add saved the train, or from the green bell or "In My trains" | `source`: `add` (Add or the empty bell saved it first), `saved` (it was in My trains); `form`: `bell` (the round bell beside "I’m on board"), `button` (the wide button); `repeats` (the train repeats on days as the sheet opens) |
| `trip_stops_toggled` | A tap on Trip details' fold row ("3 more stops" or "Hide stops") opened every stop or folded them again (TT-274) | `open` (true when the tap opened the stops), `stops` (the stations on the trip, both ends included) |
| `ride_stops_toggled` | A tap on the ride screen's folded stop card, on a ride too long to show whole (more than seven rows), opened every stop or folded them again (TT-271, D139) | `open` (true when the tap opened the stops), `stops` (how many rows the fold hides) |
| `departure_question_answered` | Yes or No on "On board?" after an alerted train left (TT-231, D110). Each answer once per train per day, whichever surface it came from (TT-285: iOS ran the card's No twice for one tap) | `answer`: `yes`, `no`; `surface`: `card` (the Live Activity), `notification`, `schedule` (Schedule's strip) |
| `auto_ride_checked` | The automatic ride's watch on an alerted train finished (TT-242, D120), once per train per day (today's trains kept on device). `not_armed` goes when an alerted train in its window, with the app in front, is kept from arming by a gate (Automatic ride turned off, location, Precise Location, no track, a ride under 8 min, Mock time or a demo), or when a wake with the app closed comes after the train's deadline with no watch for it (TT-243), never for another watch or a running ride | `outcome`: `started`, `not_on_board`, `unsure`, `answered` (Yes, No or "I’m on board" came first), `wrong_train` (the wrong train check warned for the watch's train, TT-251, D127), `stopped` (the alert went, location or Precise Location went, or Mock time or a demo came on), `not_armed`; `reason` on `unsure` only: `no_feed`, `no_station`, `rival`, `weak_fixes`, `short`; `seconds_after` (whole seconds from the train leaving, when it had left); `armed` (how the watch armed, TT-243): `open` (with the app in front, TT-242's arming), `wake` (a significant-change wake with the app closed, under "When the app is closed"; on Android the geofence round the train's station, TT-318, D179), `card` (the train's departure card arriving with the app in the background); `demo` |
| `wrong_train_warned` | A wrong train warning showed, once per warning (TT-250, D127; for real trains since TT-251: `evidence` `track` on a ride's wrong way with no feed, `source` `alert` before a ride) | `reason`: `wrong_way`, `skips_stop`, `other_line`; `evidence`: `feed`, `track`; `source`: `on_board`, `departure` (how the ride started), `alert` (no ride yet); `shown`: `app` (in front: Alarm once), `card` (five buzzes on the Live Activity), `notification`; `seconds_after` (whole seconds from the first moving fix; 0 on the demo); `demo` |
| `wrong_train_answered` | The first way a wrong train warning ended, once per warning (TT-250, D127) | `answer`: `fine`, `trains`, `end_ride`, `expired`, `withdrawn` (the ride ended otherwise, or the check took it back when the phone moved with the rider's train, TT-251); `surface` on `fine` and `trains` only: `card` (Lock Screen or island), `ride`, `schedule`, `notification`; `seconds` (whole seconds it was up); `demo` |
| `wrong_train_checked` | A wrong train check closed, once per train per day (TT-251, D127; today's trains kept on device as trip ids, no place); a check that closed for a gate, an automatic start on another train, a declined or cancelled train or a watch that stopped sends nothing (an automatic start on the rider’s own train closes it as `with_train`) | `outcome`: `warned`, `with_train` (the phone moved with the rider's train), `no_match` (it moved, and no other train was proven), `stayed` (it never left the station: walked away, or the time ran out at it); `source`: `alert`, `on_board`, `departure`; `seconds` (whole seconds from the phone's first moving fix to the verdict, on `warned` and `with_train`) |
| `arrival_wish_lock_screen` | The arrival wish went onto the Live Activity at your stop (Lock Screen and expanded island), once per ride (TT-229, D108); `arrival_wish_shown` stays the ride screen's | `wish`, `period`, `demo` |
| `late_ride_noted` | A ride ended at your stop 15 min or more after its scheduled arrival there, by the ride's own measure, and was kept for the money back strip (TT-289, D155) | `minutes_late` (rounded down), `demo` (the demo ride with Settings › Testing › Arrives late) |
| `refund_strip_shown` | The money back strip showed on Schedule, once per arrival it shows on (TT-289) | `demo` |
| `refund_strip_answered` | The strip's See how or Not now (TT-289) | `answer`: `see_how` (opens the sheet), `not_now` (hides it 3 days; the second one ends it); `demo` |
| `first_train_strip_shown` | The first train strip ("Got a usual train?") showed on Schedule, once per install (TT-288, D159) | — |
| `first_train_strip_answered` | The first train strip's answer (TT-288) | `answer`: `show_me` (the first tap only; the strip stays), `not_now` (ends it), `saved` (the first train kept in My trains after the strip had shown) |
| `refund_claim_opened` | The sheet's "Claim on GO’s site" opened traintimes.ca/refund, which forwards to GO's claim page (TT-289) | `demo` |
| `refund_details_copied` | The sheet's "Copy trip details" put the trip on the pasteboard (TT-289) | `demo` |
| `train_share_opened` | The share button on Trip details or the ride screen was tapped and iOS's share sheet opens (TT-291) | `surface`: `trip` or `ride`; `riding`: a ride runs on the phone (always `true` on `ride`). No station, line or trip |
| `train_shared` | The share sheet reported the train was sent (TT-291) | `surface`: `trip` or `ride`. Not the app it went with |
| `detection_asked` | Retired in TT-243 (D120). Train detection asked "On the train to Clarkson?" (TT-230) | `where`: `app` (Schedule's question), `background` (the notification); `evidence`: `stops` (stopped with the train at stations), `moving` (moved with it on a stretch with no stop between) |
| `detection_answered` | Retired in TT-243 (D120). Yes or No on Schedule's "On the 5:13 PM train?" | `answer`: `yes`, `no` |
| `directions_opened` | The Directions button in Trip details opened a maps app (TT-188; `app` and `asked` since TT-276, D144) | `app`: `apple`, `google`, `waze`, or `default` on Android (its default maps app, D168); `asked` (true when "Open directions in" showed first; always false on Android) |
| `maps_app_chosen` | A maps app chosen in "Open directions in" (TT-276, D144), kept for Directions | `app`: `apple`, `google`, `waze`; `source`: `directions` (the dialog after a Directions tap), `settings` (Settings › Maps app) |
| `widget_opened` | A tap on a widget opened the app (TT-183; the Lock Screen sizes, TT-184) | `widget`: `next_train`, `departures`, `large` (Departures' large size, TT-258), `lock_rectangular`, `lock_circular`, `lock_inline` (Next train's Lock Screen sizes); `target`: `trip` (a train: Trip details), `route` (the header, a message, a Lock Screen size or anywhere else: Schedule), `alerts` (a My trains Departures outside its trains: the Alerts tab, TT-257); `mode`: `my_trains` or `route`, the widget's Show in Edit widget (TT-257; a My trains widget with no saved train still sends `my_trains`; a link from before TT-257 reads `route`). `trip_opened` with `source: link` follows a `trip`. Android sends it too (TT-309, D171: `next_train`, `departures`, `large` only) |
| `widgets_placed` | The app came to the front and the number of placed widgets differs from the last one sent (kept on device; an install that never placed one sends nothing) | `next_train`, `departures` (how many of each are on the Home Screen), `lock` (how many Lock Screen sizes of Next train are placed, TT-184), `my_trains`, `route` (how many of all those show My trains and A route, TT-257; the first foreground after the update sends once, since the counts are new), `large` (how many large Departures, not counted in `departures`), `two_routes` (how many medium or large widgets show a second route, the way back or another, TT-258). Android sends it too (TT-309, D171), with `lock` always 0 |
| `feedback_sent` | Feedback or a question sent | `kind`: `feedback`, `question`; `with_email` |
| `feedback_nudge_shown` | Schedule's Feedback button started asking: the bubble draws a question mark and goes back (TT-228, D112; every open and every 2 min since TT-252, D128) | `count` (which showing on the install; before build 169, TT-252, Settings › Testing's play started it again, so `count` 1 came twice and `feedback_opened` could say `nudges_seen` 0 after a showing); `reason`: `open` (first of an app open), `repeat` (2 min after the last), `testing` |
| `feedback_opened` | The feedback sheet opened (TT-228) | `source`: `schedule`, `settings` (the Send feedback row), `alerts_tab`, `settings_tab` (the button on those titles, TT-252); `after_nudge` (within 60 s of the button asking); `nudges_seen` (showings so far) |
| `setting_changed` | A setting changed | `setting`: `time_format` (retired in TT-262, D134: times follow the iPhone's setting), with `value`: `device`, `twelveHour`, `twentyFourHour`; `auto_direction` (Nearest station first, TT-234, D116), with `value`: `on`, `off`, sent only when the rider's own tap leaves the feature changed: not when iOS refuses, not when the tap only opens iOS Settings, and never when the permission alone changes it; also sent, the same, by Turn off on its one-time strip on Schedule (TT-236), with no `from`; `auto_ride` (Ride starts by itself, and Turn off on its one-time strip on Schedule) and `auto_ride_closed` (Also when the app is closed) (TT-243, D120), with `value`: `on`, `off`, under `auto_direction`'s rule, and not when two "Not on it" turn Ride starts by itself off; `live_activity` (the Lock Screen card, TT-264, D136), with `value`: `on`, `off`, under the same rule (not when Turn on only opens iOS Settings because Live Activities are off there); `from`: `intro` when the button or the switch on the feature's page in Settings made the change (TT-262, D134), absent from the strips |
| `feature_intro_opened` | A feature's three-step page in Settings opened (TT-262, D134), once per visit; or the first turn's sheet on Schedule rose (TT-265, D135) | `feature`: `nearest_station`, `auto_ride`, `lock_card` (the Lock Screen card, TT-264), `widgets` (TT-263); `source`: `film` (a tap on Settings' film), `row` (the feature's row), `first_turn` (the sheet after the first turn by itself), `first_train` (the first train strip's Show me, TT-288, `lock_card`); `placed` on `widgets` only: how many widgets are placed (Home Screen, Lock Screen and StandBy), absent while WidgetKit has not said |
| `feature_intro_closed` | The page went (back, the edge swipe, another tab), or the sheet closed, once per visit | `feature`; `steps_seen` (how many of the three steps showed, 1 to 3); `by_hand` (the rider tapped the stage to move a step); `seconds` (whole seconds open); `outcome`: `turned_on`, `turned_off` (what the page's button did last), `got_it` (Widgets' "Got it", a page with nothing to turn on, TT-263; the sheet's Got it), `pick_my_train` (the first train strip's sheet, TT-288), `back` (none of those), `dismissed` (the sheet swiped down, a tap on the dimmed screen, or it went with Schedule covered or the setting off) |
| `settings_link_opened` | Settings opened a page outside the app (TT-262, D134) | `link`: `rate` (the foot's Rate Train Times, the App Store's write-a-review page, TT-287, D153), `privacy`, `schedule_data` (the foot's links), `ios_notifications` (the Notifications row, or "Turn on in Settings" on the Notifications are off card, opening the app's page in iOS Settings), `ios_location` (a feature's Turn on while iOS keeps location, or Precise Location, from the app), `ios_live_activities` (the Lock Screen card's Turn on while Live Activities are off for the app in iOS Settings, TT-264), `android_notifications` (Android's twin of `ios_notifications`: the app's notification page in Android Settings, TT-307, D170) |
| `rating_prompt_requested` | Schedule asked iOS for its rating prompt at a good moment, after 2 s at rest (TT-287, D153). iOS says neither whether it showed the prompt (it shows it at most 3 times a year, never in TestFlight) nor what was rated | `moment`: `ride` (the next arrival after a ride that reached your stop less than 5 min late), `my_train` (a switched-on My train today on time), `testing` (Settings › Testing › Rating prompt); `days_used` (different days the app came to the front); `rides` (real rides that reached your stop) |
| `interest_tapped` | Text that is not a button tapped (TT-209): the rider wanted to know more. Taps on the same element, each within 2 s of the one before, are one event, sent once the run is over | `element` (below), `screen` (the `$screen_name` on top), `count` (taps in the run; 3 or more is a rage tap) |

### Interest elements (`interest_tapped.element`)

A tap on a card's time, status or platform also opens Trip details, as the card always did; the element says which part
was tapped.

| Element | What was tapped |
|---|---|
| `schedule.card.time` | A Schedule card's departure time |
| `schedule.card.scheduled` | A late train's scheduled time, struck after its departure time (TT-273, D141) |
| `schedule.card.status` | A card's status line (On time, 5 min late, Departed, Cancelled) |
| `schedule.card.platform` | A card's "Platform" and pill |
| `schedule.freshness` | The freshness line under the day strip (Live, Offline, updated …) |
| `schedule.line` | The line name over the route card |
| `trip.line` | The line name in Trip details' header |
| `trip.time` | The top card's time and kicker in Trip details ("8:21 AM departs in") |
| `trip.scheduled` | A struck scheduled time in Trip details: the top card's kicker or a late stop's time (TT-274) |
| `trip.express` | Trip details' "Express" fact line (TT-274) |
| `trip.accessibleCoach` | Trip details' "Accessible coach: 5th from the locomotive" fact line (TT-274) |
| `trip.bikes` | Trip details' "Bikes allowed" or "No bikes" on the first fact line (TT-275) |
| `trip.stepFree` | A station row in Trip details' stops card that says "No step-free access" (TT-275; such a row sends this instead of `trip.stop`) |
| `trip.skips` | A "Skips 4 stations" row in Trip details' stops card (TT-274) |
| `trip.length` | The ride length ("26 min ride") over Trip details' stops card |
| `trip.stop` | A stop row in Trip details |
| `ride.minutes` | The ride screen's minutes to your stop |
| `ride.stops` | The ride screen's stop rail, on a ride of seven rows or fewer (nothing folded); a longer ride's card opens on a tap and sends `ride_stops_toggled` instead (TT-271) |
| `ride.scheduled` | A row of the ride screen's stop rail whose struck scheduled time shows, on a late train (TT-277); on a ride that does not fold it is counted instead of `ride.stops` |
| `note.<key>` | A Settings note, by its string key: `note.settings.testing.footnote`, `note.haptics.footnote` (the notes on the main view and the Automatic card went with TT-262, D134) |
| `about.tagline`, `about.version` | Retired in TT-262 (D134): the About page is gone |

Demo rides (Settings › Testing) only exist in TestFlight and Debug builds, and their rides say `demo: true`; filter
`channel = appstore` for real riders.

## Website (traintimes.ca, TT-280, D148)

The site sends to the same project 737150 through posthog-js (`website/site.js`), only from traintimes.ca, loaded once
the page is idle. Its rules differ from the app's on purpose:

- **Cookieless:** `persistence: 'memory'`, so nothing is stored in the browser and no banner is needed. Each page load
  is a new anonymous id: count visits, not returning visitors. `person_profiles: 'never'`, no `identify`.
- **On:** `$pageview` and `$pageleave` (scroll depth: `$prev_pageview_max_scroll_percentage`), web vitals
  (`$web_vitals`), session replay (inputs and the whole "Say hello" form masked), heatmaps and JS errors
  (`$exception`). Autocapture is off: the events below say what was tapped.
- **A shared train's page** (`/ride/`, TT-290, D158): its link names a train, a day and two stations, so there every
  address an event carries loses its query (`before_send` in `site.js`), and no replay, heatmap or web vitals are
  taken.
- **Never on an event:** the form's message or email. Every event carries `device` (`ios`: iPhone and iPad, `android`,
  `desktop`) and `site: web` (super properties); PostHog's `$lib` is `web`, so the app's dashboards are unchanged.

| Event | When | Properties |
|---|---|---|
| `web_cta_clicked` | The App Store badge (or, on Android, "Android is on the way", which opens the form with the Android box ticked), the top bar's button, or, before launch, the line "Want a note on launch day? Say hello below." under a badge (TT-281, D149: it opens the form with the launch box ticked) | `device`; `place`: `hero`, `bar`, `arrive`, and `hero_note`, `arrive_note` for the line; `live` (false while the app is not on the App Store yet: the badge then shows "Coming soon" again instead of opening it) |
| `web_stop_viewed` | A part of the home page comes into view, once per page load | `stop`: `bell`, `lock`, `platform`, `ride` (the four stops on the rail), `film`, `arrive` (the "This is your stop" section with the button) |
| `web_film_played` | The 30 s film starts (again after it finished) | none |
| `web_film_finished` | The film reached its end | none |
| `web_feedback_sent` | The "Say hello" form was stored by the alert server | `has_email`, `android_news` ("Email me when Android is ready" ticked), `launch_news` ("Email me when Train Times is on the App Store" ticked: an iPhone or a computer before launch, TT-281) |
| `web_qr_shown` | A computer's QR code came into view, once per page load | none |
| `web_ride_opened` | A shared train's page (traintimes.ca/ride, TT-290, D158) showed its first answer, once per page load | `state`: `scheduled`, `on_the_way`, `arrived`, `cancelled` (the alert server's), `finished` (an old, unknown or broken link), `unavailable` (the alert server could not be reached); `line`: the GO line's id (`LW`), only with a train. Never the trip, day or stations |
| `web_ride_cta_clicked` | A button on a shared train's page that leads to the app | `place`: `bar` (the top bar's Get the app), `card` (the App Store badge), `android` ("Android is on the way"); `device` |
| `web_refund_opened` | traintimes.ca/refund opened, the app's "Claim on GO’s site" (TT-289, D155); analytics start at once there and the page goes on to GO's claim page once the event is sent, 1.5 s at most | none |

Dashboard: [Train Times · Website](https://us.posthog.com/project/737150/dashboard/2498068). Insights: `efeC1J6a`
visitors a day by system (`$pageview` on traintimes.ca, unique, by `$os`), `X5TDnYwq` button taps by `device`,
`tiCXzb0i` how far down visitors get (home page `$pageview`, then `web_stop_viewed` bell → lock → platform → ride →
film → arrive, within an hour), `aZDdNeIk` film plays and finishes.

## Adding an event

1. Add a factory to `AnalyticsEvent` in `Sources/Core/Analytics/Analytics.swift` and call `Analytics.track` where the
   rider's action happens (a view model or rule, never a view's body).
2. Add its row here, in the same PR.
3. If it collects a new kind of data, update the privacy label notes and the privacy policy.

## Useful questions (for TT-210's dashboard)

- Activation: of installs, how many reach `route_set` with `is_first`, then `trip_opened`, then `alert_saved`?
- Retention: riders with `Application Opened` on day 1, 7 and 30 after `Application Installed`.
- Which lines and stations (`route_set.line`, `from`, `to`) riders use most.
- What riders want to know more about: `interest_tapped` by `element`, and rage taps (`count` 3 or more).
- Where riders give up: `notification_permission` denied, `alert_removed` soon after `alert_saved`, `ride_ended` with
  `by_rider` and `at_stop` false (Done at your stop is `at_stop` true).

## Dashboard: Train Times · Health (TT-210)

[Train Times · Health](https://us.posthog.com/project/737150/dashboard/2357010), pinned in PostHog. Read it with the
connector's `dashboard-get` / `insight-query` (insight ids below), or answer a new question with `query-trends`,
`query-funnel` or `execute-sql` after checking the event exists (`read-data-schema`). All tiles count every channel;
add `channel` `appstore` or `play` to see store installs only. Google Play's test devices are left out by the dashboard's
own filter (the rule under **Google's test devices** below), so a tile read alone with `insight-query` still has them,
except the three tiles split by platform, which carry the rule themselves (TT-321).

| Insight | Id | Shows |
|---|---|---|
| Riders who set a route, last 7 days | `xN0Mez8k` | Unique installs with `route_set` in the last 7 days, against the 7 days before |
| Daily and weekly riders | `31YL0cpo` | Unique installs with `Application Opened` per day, and over a rolling week, 30 days, iPhone and Android apart |
| Activation: install → route → trip → alert | `j38322Z7` | Funnel `Application Installed` → `route_set` (`is_first`) → `trip_opened` → `alert_saved`, 14-day window, iPhone and Android apart |
| Retention after install (day 1, 7, 30) | `qjN8pG7a` | Share of installs that open the app again N days after installing (read days 1, 7 and 30), by `$os_name` |
| Top screens | `FXtEnTvy` | `$screen` by `$screen_name`, last 7 days |
| Routes set by line | `YyeHODYY` | Riders with `route_set` by `line`, last 7 days |
| Notification permission answers | `FS1vafrf` | `notification_permission` by `result` (allowed, denied), per week |
| Interest taps by element | `tkrLa7Sg` | Riders with `interest_tapped` by `element`, last 7 days |
| Rage taps by element | `1PEakxMp` | `interest_tapped` with `count` 3 or more, by `element` |
| Offline views by kind | `crbax7Nq` | `offline_shown` per day by `kind` (`live`, `timetable`), last 30 days (TT-217) |
| Arrival wishes by wish | `0TxOyHVT` | SQL table, last 90 days, `demo` false: per `wish` times shown, median `seconds`, share kept 3 s or more or tapped, share of each `close`, taps per wish (TT-223) |

`route_set` with `restored` is a route from before analytics, counted once at launch: it counts toward activation like a
first route.

## Dashboard: Train Times · Launch (TT-286)

[Train Times · Launch](https://us.posthog.com/project/737150/dashboard/2528617), pinned. It counts real riders only,
iPhone and Android apart (TT-321; the 1,000 is for both together), for
the launch push (from Mon Jan 4, 2027) and its day-90 gate on **Mar 22, 2027: 1,000 weekly riders, 40 % of activated
riders still riding in week 4, 50 ratings at 4.5 or better**. Ratings are read in App Store Connect by hand; they are not
in PostHog.

**Definitions** (Grigor's first-riders plan, 2026-12-18):

- **Real riders:** App Store and Google Play installs outside the cohort
  [Internal installs](https://us.posthog.com/project/737150/cohorts/838359) (`838359`, static): Grigor's phones, App
  Review's and every TestFlight install. Every app tile filters `cohort 838359 not_in`, `channel is_not testflight,
  sideload` and Google's test devices (next line). `Application Installed` arrives without `channel`, so on that event
  `is_not` keeps it and the cohort is what leaves a TestFlight install out.
- **Google's test devices** (TT-321): Google Play runs each uploaded build on its own devices, which install it with
  `channel` `play`. They are left out by a rule, never added to the cohort one by one: an Android emulator, or an Android
  device with a US address and no city. As a HogQL filter: `NOT (coalesce(properties.$os_name, '') = 'Android' AND
  (coalesce(toString(properties.$is_emulator), '') = 'true' OR (coalesce(properties.$geoip_country_code, '') = 'US' AND
  coalesce(properties.$geoip_city_name, '') = '')))`. On Dec 28 it left out exactly the six Android installs seen so far
  (four OnePlus 8 Pro, two emulators) and no iPhone. A Google device that gets past it is named in the morning check and
  the rule is widened.
- **iPhone or Android:** `if(properties.$os_name = 'Android', 'Android', 'iPhone')`, the breakdown of every app tile. An
  Android line shows once there is a rider on it.
- **Android riders before the public launch are testers:** the closed test (TT-308) installs from Google Play like anyone
  else, so nothing in the data tells its testers from later riders.
- **Weekly riders:** installs with `Application Opened` in the last 7 days.
- **Activated:** an install with `notification_permission` `allowed` and `alert_saved` `is_on` both within 24 h of its
  first `Application Installed`. iOS asks on the first bell tap and the alert is saved right after, so in the funnel the
  permission comes first.
- **Still riding in week 4:** an activated install with `Application Opened` 21 to 28 days after installing (the fourth
  week, install day being day 1). Counted only for installs 28 days old or more.

| Insight | Id | Shows |
|---|---|---|
| Launch gate: weekly riders and week-4 retention | `pJdCpKZq` | SQL, one row each for `iPhone`, `Android` and `Both` (the goal of 1,000 is on `Both`): weekly riders (last 7 days), activated installs whose week 4 is over, how many still rode in it, and the share against 40 % (empty until the first activated install is 28 days old) |
| Weekly riders against the 1,000 line | `9re94pi3` | `Application Opened`, weekly active, per day since Dec 14, iPhone and Android stacked, with a goal line at 1,000 |
| New installs per day | `SQvg39ah` | Unique installs with `Application Installed` per day |
| Install to first saved train with notifications, within 24 h | `4BTsRLkI` | Funnel `Application Installed` → `route_set` (`is_first`) → `notification_permission` (`allowed`) → `alert_saved` (`is_on`), ordered, 24 h window |
| Week-4 retention of activated riders, by install week | `Sb3b4AuE` | SQL table per install week (Monday) and platform: installs, activated and its share, activated past week 4, still riding in week 4 and its share |
| Rides per week | `j6Nank8t` | `ride_started` (`demo` not true): rides and riders who rode, per week |
| traintimes.ca: App Store button taps | `JMmCd8nO` | `web_cta_clicked` per day by `device`. The site is cookieless, so this tile cannot leave our own visits out |

**Internal installs:** when Grigor reinstalls, a new test phone appears or App Review installs again, add the install
to the cohort (`cohorts-partial-update` on `838359` with a `query` selecting its `person_id` by `distinct_id`). The
morning check names an install that looks internal (Grigor's iPhone model and town, or App Review's San Jose) so it can be
added. Apple's review and test phones also come with a US address and the clock on GMT or Asia/Shanghai, minutes after a
submission or tapping every 2 s or so, and iOS never shows them its notification dialog (TT-296). Added on Dec 18: App
Review `01a270b9-3596…`, `01a270b9-3ccb…` (Dec 13), Grigor `01a27648-e526…` (Dec 14), `01a28b08-5693…` (his reinstall
on Dec 18), and the three TestFlight installs. Added on Dec 21: Apple `01a287a4-c4bf…` (Dec 18) and `01a29642-b56b…`
(1.0.1's review, Dec 21). Added on Dec 26 (Grigor confirmed): his second install `01a28f7c-254b…` (iPhone16,2,
App Store build 191, Toronto, from Dec 19) and Apple's iPad and iPhone `01a2a08b-4f93…`, `01a2a08b-4f4e…` (Singapore,
clocks on Los Angeles time, Dec 22).

**Still to come:** the share (TT-290, TT-291) and money-back (TT-289) tickets add their events' tiles here in their own
PRs.

## Morning check (TT-210)

A scheduled task wakes the TT-210 project thread every day at 8:13 AM Toronto time. It reads yesterday (the Toronto
calendar day) with this dictionary, mostly through `execute-sql` on `events`, and looks for behaviour nobody expected:

1. **Taps that do nothing:** `interest_tapped` with `count` 3 or more, or one install tapping the same `element` 3 or more
   times in the day.
2. **Flows left halfway:** `welcome` or `route_form` shown with no `route_set` after it; a bell turned on and off again on
   the same train within a minute, or an `alert_saved` removed within 2 minutes; `notification_permission` denied.
3. **Odd endings:** `ride_ended` as `left_the_line` or `cancelled`, or `by_rider` within 5 minutes of `ride_started`; a
   ride with no `ride_ended` within 3 hours; `ride_ended` as `not_on_it` or `auto_undone`.
4. **Offline:** `offline_shown` by `kind`; any `timetable` is worth a line.
5. **Arrival wishes (TT-223):** the leading wish, the one with the highest share of `arrival_wish_closed` with `taps` 1 or
   more or `seconds` 3 or more (`demo` false), among wishes shown 30 times or more, counted over all time, not only yesterday; "not enough data yet" until one has.
   One line, not a finding, unless a wish is clearly ahead or behind.
6. **Feedback button (TT-228):** `feedback_opened` with `after_nudge` true, against installs that saw
   `feedback_nudge_shown`, and against opens with `nudges_seen` 0. One line; with today's number of testers it is a hint,
   not proof.
7. **Data health:** `$exception` events; an event or property not in this dictionary, or one missing a property it should
   carry (`$screen` without `$screen_name`, `route_set` without `from`/`to`); an event seen every day that stopped.
8. **Schedule hitches (TT-293):** `schedule_hitch` by `phase`, with the installs, the largest `ms` and its `cards`; a
   hitch of 500 ms or more, or one install sending it on most opens, is worth a line.

Rides with `demo: true` are left out. It posts in that thread: one line of totals (installs, opens), iPhone and
Android apart, without the cohort and Google's test devices (TT-321), then up to three
findings, each with the number behind it, how many installs it comes from and a proposed ticket (title and one line), or
"Nothing unusual yesterday". A finding already posted in the last 7 days comes back only if it grew. On Mondays it adds the
week: riders, routes set, activation and day 1/7/30 retention against the week before, per platform. On Mondays it also
opens with the launch gate in one line, from `pJdCpKZq` (TT-286, TT-321): "Gate: N weekly riders of 1,000 (iPhone A,
Android B) · week 4: X of Y activated still riding (Z %, goal 40 %; per platform once both have some) · ratings: read in
App Store Connect", and names any new install of the week that looks internal (see
Internal installs above). With fewer than 20 installs a finding is one person's behaviour, so it names it as such and
gives no rates. It files and fixes nothing: Grigor says yes to a proposal and a ticket thread takes it.
