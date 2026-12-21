# Build order

The 31 Train Times v1 tickets in the order to build them. Each row links to its GitHub issue; the Notion board "TrainTimes · Product board" mirrors it (Order = build step).

M0 and M1 need no network and no API key, so start there even while Metrolinx data access is being arranged.


## M0 · Foundations

Decisions, Xcode project, design tokens and components, app icon, app shell, Settings, the one time formatter (TT-100 to TT-106). README build step 1.

| # | Ticket | Issue | Priority | Size | Blocked by |
|---|---|---|---|---|---|
| 1 | TT-100 · Record the v1 build decisions and open questions | [#1](https://github.com/grigorhello/traintimes/issues/1) | P0 | 1 | — |
| 2 | TT-101 · Set up the iOS app project | [#2](https://github.com/grigorhello/traintimes/issues/2) | P0 | 2 | TT-100 (#1) |
| 3 | TT-102 · Port the design tokens and components to SwiftUI | [#3](https://github.com/grigorhello/traintimes/issues/3) | P0 | 3 | TT-101 (#2) |
| 4 | TT-103 · App icon and brand mark | [#4](https://github.com/grigorhello/traintimes/issues/4) | P1 | 1 | TT-101 (#2) |
| 5 | TT-104 · App shell with Schedule and Alerts tabs | [#5](https://github.com/grigorhello/traintimes/issues/5) | P0 | 2 | TT-102 (#3) |
| 6 | TT-106 · One time formatter and the GO service day | [#6](https://github.com/grigorhello/traintimes/issues/6) | P0 | 2 | TT-101 (#2) |
| 7 | TT-105 · Settings: appearance, time format, data and about | [#7](https://github.com/grigorhello/traintimes/issues/7) | P1 | 2 | TT-104 (#5), TT-106 (#6) |

## M1 · Timeline Alpha

The Schedule timeline on fixtures with every state, trip details, route form, station search and favourites. No network, no key (TT-110 to TT-122). README build steps 2 and 3.

| # | Ticket | Issue | Priority | Size | Blocked by |
|---|---|---|---|---|---|
| 8 | TT-110 · Schedule data model, fixtures and repository protocol | [#8](https://github.com/grigorhello/traintimes/issues/8) | P0 | 2 | TT-106 (#6) |
| 9 | TT-111 · Timeline layout engine | [#9](https://github.com/grigorhello/traintimes/issues/9) | P0 | 5 | TT-110 (#8) |
| 10 | TT-112 · Schedule screen: route header, day strip and freshness row | [#10](https://github.com/grigorhello/traintimes/issues/10) | P0 | 3 | TT-104 (#5), TT-110 (#8) |
| 11 | TT-113 · Timeline cards, markers and the next train | [#11](https://github.com/grigorhello/traintimes/issues/11) | P0 | 5 | TT-111 (#9), TT-112 (#10) |
| 12 | TT-114 · Delayed and cancelled trains on the timeline | [#12](https://github.com/grigorhello/traintimes/issues/12) | P0 | 3 | TT-113 (#11) |
| 13 | TT-115 · Offline, stale, loading, future day and empty states | [#13](https://github.com/grigorhello/traintimes/issues/13) | P0 | 3 | TT-113 (#11) |
| 14 | TT-116 · Compact phone, large text and dark appearance | [#14](https://github.com/grigorhello/traintimes/issues/14) | P1 | 3 | TT-114 (#12), TT-115 (#13) |
| 15 | TT-118 · Trip details sheet | [#15](https://github.com/grigorhello/traintimes/issues/15) | P0 | 3 | TT-113 (#11) |
| 16 | TT-120 · Route form and first use | [#16](https://github.com/grigorhello/traintimes/issues/16) | P0 | 3 | TT-104 (#5) |
| 17 | TT-121 · Station search | [#17](https://github.com/grigorhello/traintimes/issues/17) | P0 | 2 | TT-120 (#16) |
| 18 | TT-122 · Favourites and the saved route | [#18](https://github.com/grigorhello/traintimes/issues/18) | P1 | 3 | TT-120 (#16), TT-112 (#10) |

## M2 · Live Data

GO Transit GTFS static schedule on device, GTFS-realtime live status, line notices (TT-130 to TT-132). README build steps 4 and 5.

| # | Ticket | Issue | Priority | Size | Blocked by |
|---|---|---|---|---|---|
| 19 | TT-130 · Import the GO Transit GTFS static schedule | [#19](https://github.com/grigorhello/traintimes/issues/19) | P0 | 8 | TT-110 (#8), TT-100 (#1) |
| 20 | TT-131 · Live status from GTFS-realtime trip updates | [#20](https://github.com/grigorhello/traintimes/issues/20) | P0 | 5 | TT-130 (#19) |
| 21 | TT-132 · Line notices | [#21](https://github.com/grigorhello/traintimes/issues/21) | P1 | 2 | TT-131 (#20) |

## M3 · Alerts

Alert server with APNs, one-tap bell, alert setup and permission, Alerts tab, deep links and the watched-trip strip (TT-140 to TT-144). README build step 6.

| # | Ticket | Issue | Priority | Size | Blocked by |
|---|---|---|---|---|---|
| 22 | TT-140 · Alert server: rules, device tokens and APNs | [#22](https://github.com/grigorhello/traintimes/issues/22) | P0 | 8 | TT-131 (#20) |
| 23 | TT-141 · One-tap bell and alert toast | [#23](https://github.com/grigorhello/traintimes/issues/23) | P0 | 3 | TT-140 (#22), TT-113 (#11) |
| 24 | TT-142 · Alert setup sheet and notification permission | [#24](https://github.com/grigorhello/traintimes/issues/24) | P0 | 3 | TT-140 (#22) |
| 25 | TT-143 · Alerts tab | [#25](https://github.com/grigorhello/traintimes/issues/25) | P0 | 3 | TT-142 (#24) |
| 26 | TT-144 · Notification deep links and the watched-trip strip | [#26](https://github.com/grigorhello/traintimes/issues/26) | P1 | 3 | TT-140 (#22), TT-118 (#15) |

## M4 · V1 Launch

Accessibility pass, website and required pages, App Store listing, acceptance QA and release (TT-150 to TT-154). README build step 7.

| # | Ticket | Issue | Priority | Size | Blocked by |
|---|---|---|---|---|---|
| 27 | TT-150 · VoiceOver, Dynamic Type and motion pass | [#27](https://github.com/grigorhello/traintimes/issues/27) | P0 | 3 | TT-116 (#14), TT-143 (#25) |
| 28 | TT-151 · Website traintimes.ca with privacy, data and support pages | [#28](https://github.com/grigorhello/traintimes/issues/28) | P1 | 2 | TT-100 (#1) |
| 29 | TT-152 · App Store listing and screenshots | [#29](https://github.com/grigorhello/traintimes/issues/29) | P1 | 2 | TT-150 (#27) |
| 30 | TT-153 · Acceptance QA and the three-second test | [#30](https://github.com/grigorhello/traintimes/issues/30) | P0 | 2 | TT-150 (#27), TT-144 (#26) |
| 31 | TT-154 · Ship to TestFlight and the App Store | [#31](https://github.com/grigorhello/traintimes/issues/31) | P0 | 2 | TT-152 (#29), TT-153 (#30), TT-151 (#28) |

### On board (live mode)

Grigor approved the design on 2026-11-11 (canvas row "Live mode (Nov 10)", *Live-Spec* is the source of truth) and moved it into v1 the same night (D60). Order = build step; size in days. The order against other open tickets is up to each implementation thread.

| # | Ticket | Issue | Priority | Size | Blocked by |
|---|---|---|---|---|---|
| 48 | TT-171 · Ride engine: track shapes, position on the line, ride state, background location | [#95](https://github.com/grigorhello/traintimes/issues/95) | P1 | 1 | Nothing (TT-130 merged) |
| 49 | TT-172 · On board in Trip details: ride card, train on the rail, "I'm on board", ride strip and demo ride | [#96](https://github.com/grigorhello/traintimes/issues/96) | P1 | 1.5 | TT-171 (#95) |
| 50 | TT-173 · Arriving nudge: taps before your stop, sound and Time Sensitive notifications | [#97](https://github.com/grigorhello/traintimes/issues/97) | P1 | 0.5 | TT-171 (#95), TT-172 (#96) |
| 51 | TT-174 · Ride Live Activity and Dynamic Island (widget extension) | [#98](https://github.com/grigorhello/traintimes/issues/98) | P1 | 1 | TT-172 (#96) |
| 52 | TT-175 · Train detection in the app: match the phone to a train and ask | [#99](https://github.com/grigorhello/traintimes/issues/99) | P1 | 1 | TT-172 (#96) |
| 53 | TT-176 · Train detection in the background: "Detect my train" (Always) | [#100](https://github.com/grigorhello/traintimes/issues/100) | P2 | 1.5 | TT-175 (#99), TT-174 (#98) |
| 54 | TT-177 · Before departure in the app: countdown for an alerted train, platform, Boarding now | [#101](https://github.com/grigorhello/traintimes/issues/101) | P1 | 1 | TT-172 (#96) |
| 55 | TT-178 · Before-departure Live Activity started by the alert server (push-to-start) | [#102](https://github.com/grigorhello/traintimes/issues/102) | P1 | 1.5 | TT-174 (#98), TT-177 (#101) |
| 56 | TT-179 · Train positions endpoint on the alert server (GET /trains) | [#103](https://github.com/grigorhello/traintimes/issues/103) | P2 | 0.5 | The Metrolinx key (Q1) |
| 57 | TT-180 · On board: test on real GO rides | [#104](https://github.com/grigorhello/traintimes/issues/104) | P1 | 1 | Grigor on a GO train; first check after TT-172 (#96) |
| 65 | TT-188 · Directions link on Trip details: open Apple Maps to the departure station | [#116](https://github.com/grigorhello/traintimes/issues/116) | P2 | 1 | TT-163 (#83) |
| 66 | TT-189 · One alert per train card: one lookup for the bell, Trip details, the watched-trip strip and Live mode | [#125](https://github.com/grigorhello/traintimes/issues/125) | P1 | 2 | Nothing (TT-166, TT-172 merged) |
| 67 | TT-190 · Permission from the bell: iOS asks on the first tap, a refusal shows Notifications are off · Turn on | [#126](https://github.com/grigorhello/traintimes/issues/126) | P1 | 1.5 | TT-189 (#125) |
| 68 | TT-191 · Glass alert capsule and day panel on Schedule, with Repeat, Undo and Try again | [#127](https://github.com/grigorhello/traintimes/issues/127) | P1 | 3 | TT-189 (#125); in parallel with TT-190 |
| 69 | TT-192 · Trip details alert bar: Alert me turns on in place, Alert on with Repeat, day panel in the sheet | [#128](https://github.com/grigorhello/traintimes/issues/128) | P1 | 2 | TT-191 (#127), TT-190 (#126) |
| 70 | TT-193 · Alerts tab, simplified: rows that open in place, rows that need you, Recent and an empty state with the next trains | [#129](https://github.com/grigorhello/traintimes/issues/129) | P1 | 3 | TT-191 (#127) |
| 71 | TT-194 · Remove the old Alert setup sheet, its view model, tests, snapshots and strings | [#130](https://github.com/grigorhello/traintimes/issues/130) | P1 | 1 | TT-190, TT-191, TT-192, TT-193 |
| 72 | TT-195 · Mock live data in Settings › Testing, to test live states on a real iPhone before the Metrolinx key | [#136](https://github.com/grigorhello/traintimes/issues/136) | P1 | 1 | Nothing |
| 73 | TT-196 · Smooth swap-to-X motion when a station field opens the picker | [#137](https://github.com/grigorhello/traintimes/issues/137) | P1 | 0.5 | Nothing (TT-161, TT-165 merged) |
| 91 | TT-214 · Feel kit: Rail joint and the haptic set, a Haptics page in Testing, first on the bell, the switches and the train cards | [#177](https://github.com/grigorhello/traintimes/issues/177) | P1 | 1 | Nothing (Grigor approved the system 2026-11-15, D95) |

## Widgets (in v1 since D101)

Home Screen and Lock Screen widgets, approved 2026-11-11, moved into v1 on 2026-11-18 (D101). One after the other: each builds on the one before.

| # | Ticket | Issue | Priority | Size | Blocked by |
|---|---|---|---|---|---|
| 58 | TT-181 · Widgets foundation: App Group, placeholder Next train, docs (the extension and signing came with TT-174) | [#108](https://github.com/grigorhello/traintimes/issues/108) | P1 | 1 | TT-174 (#98), merged |
| 59 | TT-182 · Widget data: snapshot file, entry builder and traintimes:// links | [#109](https://github.com/grigorhello/traintimes/issues/109) | P1 | 3 | TT-181 merged (Grigor's App Group step only for TestFlight) |
| 60 | TT-183 · Next train and Departures widgets on the Home Screen and in StandBy | [#110](https://github.com/grigorhello/traintimes/issues/110) | P1 | 3.5 | TT-182 (#109) |
| 61 | TT-184 · Lock Screen widgets: rectangular, circular and inline Next train | [#111](https://github.com/grigorhello/traintimes/issues/111) | P1 | 1.5 | TT-183 (#110) |
| 62 | TT-185 · Widget device check on the iPhone 17 Pro simulator | [#112](https://github.com/grigorhello/traintimes/issues/112) | P1 | 1 | TT-183, TT-184 |
| 63 | TT-186 · Widget control (Control Center, Lock Screen, Action button) | [#113](https://github.com/grigorhello/traintimes/issues/113) | P2 | – | Backlog, v2 |
| 64 | TT-187 · Live status in widgets and iOS 26 widget push | [#114](https://github.com/grigorhello/traintimes/issues/114) | P2 | – | Backlog |

## TestFlight feedback tickets

Changes Grigor asks for after testing a TestFlight build. Each gets a GitHub issue and a Notion card (Order after 31) for visibility, and ships in a new TestFlight build.

| Order | Ticket | Issue | Priority | Pts | From |
|---|---|---|---|---|---|
| 32 | TT-155 · Route card, Settings tab and Recent routes | [#67](https://github.com/grigorhello/traintimes/issues/67) | P1 | 3 | TestFlight 1.0 (3), D48 |
| 33 | TT-156 · Schedule refresh | [#69](https://github.com/grigorhello/traintimes/issues/69) | P1 | 8 | TestFlight 1.0 (4), D49 |
| 34 | TT-157 · Departure card redesign | [#71](https://github.com/grigorhello/traintimes/issues/71) | P1 | 5 | TestFlight 1.0 (11), D50 |
| 35 | TT-158 · Settings › Testing: mock time | [#73](https://github.com/grigorhello/traintimes/issues/73) | P1 | 3 | Grigor, 2026-11-09, D51 |
| 36 | TT-159 · Schedule opens at Now and rolls over at midnight | [#74](https://github.com/grigorhello/traintimes/issues/74) | P0 | 3 | Grigor, 2026-11-09 |
| 37 | TT-160 · Day strip shows the previous 7 days | [#75](https://github.com/grigorhello/traintimes/issues/75) | P2 | 2 | Grigor, 2026-11-09 |
| 38 | TT-161 · Inline station picker and glass route form | [#78](https://github.com/grigorhello/traintimes/issues/78) | P1 | 5 | Grigor, 2026-11-10, D54 |
| 40 | TT-163 · Trip details sheet: journey card, stop list and floating alert button | [#83](https://github.com/grigorhello/traintimes/issues/83) | P1 | 5 | Grigor, 2026-11-10, D56 |
| 41 | TT-164 · Schedule motion: day-change glide, card cascade, Now pulse | [#89](https://github.com/grigorhello/traintimes/issues/89) | P1 | 2 | Grigor, 2026-11-10, D61 |
| 42 | TT-165 · Swap button animation: the station names trade places | [#91](https://github.com/grigorhello/traintimes/issues/91) | P1 | 2 | Grigor, 2026-11-10, D59 |
| 43 | TT-166 · Bell pop, toast spring and the Enable-alerts confirmation | [#92](https://github.com/grigorhello/traintimes/issues/92) | P2 | 1 | Grigor, 2026-11-10, D62 |
| 44 | TT-167 · Trip details: staged appearance of the journey card and stops | [#93](https://github.com/grigorhello/traintimes/issues/93) | P2 | 1 | Grigor, 2026-11-10, D65 |
| 45 | TT-168 · Settings redesign: five-row main view, glass switches, Notifications, About and Testing pages | [#85](https://github.com/grigorhello/traintimes/issues/85) | P1 | 8 | Grigor, 2026-11-10, D57 |
| 46 | TT-169 · Notifications-off warning: red dot on the Alerts tab and a fix card in Alerts | [#86](https://github.com/grigorhello/traintimes/issues/86) | P1 | 3 | Grigor, 2026-11-10, D58 |
| 83 | TT-206 · First launch: the Bloom splash, a welcome with the network picture, then your line and your station | [#165](https://github.com/grigorhello/traintimes/issues/165) | P1 | 5 | Grigor, 2026-11-15, D94 |
| 94 | TT-219 · Live view: whole minutes, no seconds ("15 min") | [#188](https://github.com/grigorhello/traintimes/issues/188) | P1 | 1 | Grigor, 2026-11-18, D97 |
| 96 | TT-221 · Ride screen: Done always closes it, and it closes itself when the ride ends at your stop | [#191](https://github.com/grigorhello/traintimes/issues/191) | P1 | 1 | Grigor, 2026-11-18, D98 |
| 101 | TT-226 · Weather tile on Schedule: the selected day's weather beside the day strip, with a small sheet | [#202](https://github.com/grigorhello/traintimes/issues/202) | P1 | 3 | Grigor, 2026-11-18, D105 |
| 102 | TT-228 · Feedback button asks: now and then the chat icon draws a question mark, then goes back | [#210](https://github.com/grigorhello/traintimes/issues/210) | P2 | 1 | Grigor, 2026-11-18, D112 |
| 126 | TT-252 · Feedback button asks on every open and every 2 minutes, drawn smoothly with a bounce | [#256](https://github.com/grigorhello/traintimes/issues/256) | P2 | 1 | Grigor, 2026-11-27, D128 |
| 106 | TT-231 · Departure question: the Live Activity card asks "On board?" when an alerted train leaves | [#216](https://github.com/grigorhello/traintimes/issues/216) | P1 | 3 | Grigor, 2026-11-18, D110 |
| 107 | TT-233 · Boarding at the platform: the card lights up while the train stands at your station, Departed only when it moves | [#219](https://github.com/grigorhello/traintimes/issues/219) | P1 | 5 | Grigor, 2026-11-19, D114 |
| 108 | TT-234 · Automatic direction, part 1: the route turns to leave from the station you’re closer to (the rule, the capsules, the Settings switch) | [#224](https://github.com/grigorhello/traintimes/issues/224) | P1 | 8 | Grigor, 2026-11-19, D116. Blocked by TT-233 (#219, merged) |
| 109 | TT-235 · Automatic direction, part 2: the turn in motion (the names trade places, an arrow marks From, the trains never go empty) | [#225](https://github.com/grigorhello/traintimes/issues/225) | P1 | 4 | Grigor, 2026-11-19, D116. Blocked by TT-234 (#224, merged) |
| 110 | TT-236 · Automatic direction, part 3: the one-time strip, and no capsule after the first 8 turns | [#226](https://github.com/grigorhello/traintimes/issues/226) | P1 | 2 | Grigor, 2026-11-19, D116. Blocked by TT-235 (#225, merged) |
| 116 | TT-242 · Rides start by themselves, part 1: the ride starts when you leave with your alerted train (the rule, the watch, the server's hold, the Testing demo; real trains off) | [#238](https://github.com/grigorhello/traintimes/issues/238) | P1 | 8 | Grigor, 2026-11-23, D120 |
| 117 | TT-243 · Rides start by themselves, part 2: on for real trains, Not on it, the switches, the app-closed tier; the any-train detection goes | [#239](https://github.com/grigorhello/traintimes/issues/239) | P1 | 7 | Grigor, 2026-11-23, D120. Blocked by TT-242 (#238) |
| 124 | TT-250 · Wrong train warning, part 1: the warning on the card, the ride screen and Schedule, with five buzzes, on the demo (real trains off) | [#254](https://github.com/grigorhello/traintimes/issues/254) | P1 | 5 | Grigor, 2026-11-26, D127 |
| 125 | TT-251 · Wrong train warning, part 2: the detection, on for real trains | [#255](https://github.com/grigorhello/traintimes/issues/255) | P1 | 5 | Grigor, 2026-11-26, D127. Blocked by TT-250 (#254) |
| 127 | TT-253 · Alerts tab as train cards: Schedule's card for each alert, the days row and See trains | [#258](https://github.com/grigorhello/traintimes/issues/258) | P1 | 5 | Grigor, 2026-11-27, D129 |
| 128 | TT-254 · Alert-first Trip details: the alert card on top (switch, round day marks, Remove alert) from every door | [#259](https://github.com/grigorhello/traintimes/issues/259) | P1 | 3 | Grigor, 2026-11-27, D129. Blocked by TT-253 (#258) |
| 129 | TT-255 · See trains lands on the alert's own card in Schedule, with one swell and the bell's pop | [#260](https://github.com/grigorhello/traintimes/issues/260) | P2 | 2 | Grigor, 2026-11-27, D129. Blocked by TT-254 (#259) |
| 133 | TT-259 · Rename the Alerts tab to "My trains" (tab, title, empty state, Settings row) | [#270](https://github.com/grigorhello/traintimes/issues/270) | P2 | 1 | Grigor, 2026-11-27, D133 (widget redesign, ticket C of three) |
| 134 | TT-262 · Settings redesign A: the film, calm rows, the foot, and a three-step page for each feature (Nearest station first, Ride starts by itself); Time format, the Notifications and About pages and Email us go | [#282](https://github.com/grigorhello/traintimes/issues/282) | P2 | 3 | Grigor, 2026-11-30, D134 (ticket A of three; TT-263 #283 and TT-264 #284 are blocked by it) |
| 135 | TT-263 · Settings redesign B: Widgets, a row with the placed count and three animated steps to add one | [#283](https://github.com/grigorhello/traintimes/issues/283) | P2 | 2 | Grigor, 2026-11-30, D134 part B. Blocked by TT-262 (#282, merged) |
| 136 | TT-264 · Settings redesign C: the Lock Screen card's row, film slide and page; off, no Live Activity starts and the alert server sends no push-to-start and follows no card | [#284](https://github.com/grigorhello/traintimes/issues/284) | P2 | 3 | Grigor, 2026-11-30, D136 (ticket C of three; after TT-262 #282) |
| 137 | TT-265 · Nearest station first: the first turn's three-step sheet and AUTO on the swap button (replaces the one-time strip) | [#286](https://github.com/grigorhello/traintimes/issues/286) | P2 | 2 | Grigor, 2026-11-30, D135. Blocked by TT-262 (#282, merged) |
| 138 | TT-266 · Schedule: line notices once, only for your stations, none older than 30 days, and the line name in full beside the Notice chip | [#292](https://github.com/grigorhello/traintimes/issues/292) | P1 | 2 | Pre-release regression on 1.0 (180), bugs 1 and 2; Grigor, 2026-12-03, D138 |

TT-234, TT-235 and TT-236 go into the same TestFlight build: no build with only one or two of them.

TT-242 and TT-243 go into the same TestFlight build. Real trains stay off behind `AutoRideWatch.isLive` until TT-243, so a build cut between the two merges is unchanged for riders.

TT-250 builds the wrong train warning with nothing that detects: only Settings › Testing's demo raises it, so a build cut between the TT-250 and TT-251 merges shows no warning for real trains.

## Android (D161)

The Android app, milestone Android: Kotlin and Jetpack Compose in `android/`, shared logic in `kmp/` (TT-297 to TT-318). TT-297 to TT-308 put it on Google Play (a closed test first); TT-309 onward bring the rest of the iPhone's features. TT-300 and TT-301 need nothing and run beside TT-297. Each issue's title starts "TT-NNN · Android ·".

| # | Ticket | Issue | Priority | Blocked by |
|---|---|---|---|---|
| A1 | TT-297 · Project, shared KMP module and CI | [#356](https://github.com/grigorhello/traintimes/issues/356) | P1 | — |
| A2 | TT-298 · Strings, design tokens and fixtures from one source | [#357](https://github.com/grigorhello/traintimes/issues/357) | P1 | TT-297 (#356) |
| A3 | TT-299 · Shared logic, part 1: timetable, live status and Boarding | [#358](https://github.com/grigorhello/traintimes/issues/358) | P1 | TT-297 (#356) |
| A4 | TT-300 · Alert server: Android installations and Firebase push | [#359](https://github.com/grigorhello/traintimes/issues/359) | P1 | — (Firebase project and its secret: Grigor) |
| A5 | TT-301 · Design pass: what changes on Android | [#360](https://github.com/grigorhello/traintimes/issues/360) | P1 | — |
| A6 | TT-302 · Welcome, first route, analytics and haptics plumbing | [#361](https://github.com/grigorhello/traintimes/issues/361) | P1 | TT-298 (#357), TT-299 (#358), TT-301 (#360) |
| A7 | TT-303 · Schedule header: route card, station picker, day strip, line notices | [#362](https://github.com/grigorhello/traintimes/issues/362) | P1 | TT-302 (#361) |
| A8 | TT-304 · Schedule timeline: cards, live status, platforms, Boarding, departed trains | [#363](https://github.com/grigorhello/traintimes/issues/363) | P1 | TT-303 (#362) |
| A9 | TT-305 · Trip details | [#364](https://github.com/grigorhello/traintimes/issues/364) | P1 | TT-304 (#363) |
| A10 | TT-306 · My trains: the bell, notification permission and push alerts | [#365](https://github.com/grigorhello/traintimes/issues/365) | P1 | TT-300 (#359), TT-304 (#363), TT-305 (#364) |
| A11 | TT-307 · Settings, feedback and the Testing page | [#366](https://github.com/grigorhello/traintimes/issues/366) | P1 | TT-304 (#363) |
| A12 | TT-308 · Google Play listing, release pipeline and closed test | [#367](https://github.com/grigorhello/traintimes/issues/367) | P1 | TT-302 to TT-307 (#361 to #366); the Play account and 12 testers: Grigor |
| A13 | TT-309 · Home Screen widgets | [#368](https://github.com/grigorhello/traintimes/issues/368) | P2 | TT-306 (#365) |
| A14 | TT-310 · Departure card as a Live Update | [#369](https://github.com/grigorhello/traintimes/issues/369) | P2 | TT-300 (#359), TT-306 (#365) |
| A15 | TT-311 · Share links, first train strip and rating prompt | [#370](https://github.com/grigorhello/traintimes/issues/370) | P2 | TT-306 (#365), TT-308 (#367) |
| A16 | TT-312 · Weather through the alert server | [#371](https://github.com/grigorhello/traintimes/issues/371) | P2 | TT-303 (#362); a WeatherKit key: Grigor |
| A17 | TT-313 · Shared logic, part 2: ride, auto ride, wrong train, direction, late ride | [#372](https://github.com/grigorhello/traintimes/issues/372) | P2 | TT-299 (#358) |
| A18 | TT-314 · Ride mode, arriving nudge, ride Live Update and money back | [#373](https://github.com/grigorhello/traintimes/issues/373) | P2 | TT-305 (#364), TT-310 (#369), TT-313 (#372) |
| A19 | TT-315 · Nearest station first | [#374](https://github.com/grigorhello/traintimes/issues/374) | P2 | TT-313 (#372), TT-307 (#366) |
| A20 | TT-316 · Ride starts by itself | [#375](https://github.com/grigorhello/traintimes/issues/375) | P2 | TT-314 (#373) |
| A21 | TT-317 · Wrong train warning | [#376](https://github.com/grigorhello/traintimes/issues/376) | P2 | TT-314 (#373) |
| A22 | TT-318 · Also when the app is closed | [#377](https://github.com/grigorhello/traintimes/issues/377) | P2 | TT-316 (#375) |
