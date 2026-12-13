# App Store preview film: recording the takes

Branch `claude/project-thread-35q2w5` only. Never merged, no pull request, no ticket. The film is cut in the cloud thread
from what this records; the job on the Mac is to record seven takes of the real app and push them to this branch.

## What is here

- `Tests/UITests/FilmCapture.swift`: the takes. Each test launches the app on real GO data (no `TT_FIXTURES`) with Mock
  time on Monday 14 December 2026 and drives it: waits, taps, scrolls. It prints lines that start with `FILM`.
- `Sources/Core/OnBoard/FilmStaging.swift` and small edits (`DemoRide`, `DemoDeparture`, `DemoScheduleRepository`,
  `RootView.openDepartureFromActivity` and its Schedule `onOpenTrip`, `SettingsView`): launch arguments `-film.*` that
  move the app's demo ride and demo departure onto the story train's real times, place the demo train at its platform
  from 2 min before it leaves (Boarding now needs a position since TT-233), open the demo departure from a real tap on a
  train card, post a platform on every on-time train and leave out the Settings › Testing row. Without the arguments
  nothing changes.
- `scripts/film/build.sh <udid>`: builds once into `build/film-dd`.
- `scripts/film/record.sh <udid> <test> <status bar time> [norec]`: records one take into `film/takes/`.

## The story train (check this first)

`Film.storyTime`, `Film.demoMinutes` and `Film.demoPlatform` at the top of `FilmCapture.swift` name one real train from
Union Station GO to Clarkson GO: the all-stops train at 5:05 PM calling at Exhibition 5:12, Mimico 5:20, Long Branch
5:27, Port Credit 5:34, Clarkson 5:41 (from the November timetable). `testA_Setup` prints the evening's cards
(`FILM INFO card …`) and the train's Trip details (`FILM INFO trip text …`) and saves `A-schedule.png` and
`A-trip-details.png`. If the timetable differs:

- no 5:05 PM train, or it is an express: pick the all-stops Union to Clarkson train nearest 5 PM (six calls, the five
  stations above after Union), set `storyTime` to its departure as the card writes it and `demoMinutes` to its six times
  in minutes after 5:00 PM. A train before 5 PM cannot be used (the demo counts from 5:00 PM). Then every Mock time in
  the takes moves with it: take B starts 4 min 58 s before the train, take C 2 min 58 s before, take D 4 min before its
  Port Credit time, take G like take B.
- `demoPlatform` must be the platform number on the story train's Schedule card in `A-schedule.png`.

## Rules on this Mac

- Do not touch the clone at `~/Documents/Personal/TrainTimes` (Xcode is open on it) and never switch its branch. Work in a
  git worktree beside it: `git -C ~/Documents/Personal/TrainTimes fetch origin claude/project-thread-35q2w5` then
  `git -C ~/Documents/Personal/TrainTimes worktree add ../TrainTimes-film origin/claude/project-thread-35q2w5`
  (if `../TrainTimes-film` exists from an earlier run, use it and `git pull`/reset it to the branch).
- The simulator named "iPhone 17 Pro" is the owner's: never boot, change or erase it. Use the one named
  "TrainTimes iPhone 17 Pro" (create it from the iPhone 17 Pro device type on the newest installed iOS 26 runtime if it is
  gone). Run it headless (`xcrun simctl boot`), do not open Simulator.app windows over the owner's work.
- Delete nothing that this job did not create. Stop only processes this job started.
- No Xcode GUI, no change to any other branch, no pull request, no `git push --force`, no branch deletion.

## Steps

1. Worktree as above. `UDID=$(xcrun simctl list devices | grep "TrainTimes iPhone 17 Pro" | grep -oE "[0-9A-F-]{36}" | head -1)`.
   `xcrun simctl boot $UDID` (ignore "already booted"), `xcrun simctl bootstatus $UDID -b`,
   `xcrun simctl ui $UDID appearance light`.
2. `scripts/film/build.sh $UDID`. Warnings are errors in this project: if `FilmCapture.swift` or the staging does not
   compile, fix it in the worktree (keep the intent), and commit the fix.
3. `scripts/film/record.sh $UDID testA_Setup 4:55 norec`. Read its log and look at `film/takes/shots/A-schedule.png` and
   `A-trip-details.png`. Check the story train as described above; if you change the constants, build again and run
   `testA_Setup` again. The log must show the bell turning on ("Alert on for … train", capsule "In My trains · …") and
   left off at the end. If the capsule says it could not save, the alert server or the push token is the problem: say so
   in the report and carry on with the takes that do not need the bell (C, D, E, G).
4. The takes, in this order (each about 1 to 3 min):
   - `scripts/film/record.sh $UDID testB_TimelineAndBell 5:00`
   - `scripts/film/record.sh $UDID testC_DetailsBoardRide 5:02`
   - `scripts/film/record.sh $UDID testD_RideToYourStop 5:33`
   - `scripts/film/record.sh $UDID testE_FeaturePages 5:42`
   - `scripts/film/record.sh $UDID testF1_SaveMorningTrain 7:00 norec`
   - `scripts/film/record.sh $UDID testF2_MyTrains 7:00`
   - `scripts/film/record.sh $UDID testG_Welcome 5:00`
5. Check each take from its log (no `FILM MISSING`, the test passed) and its stills, against "What each take must show".
   Fix and record again where one is off (a wait too short, an element named differently, a label that does not match).
   Keep the takes natural: no test dialogs, no debug overlays, no Simulator chrome (the recording is the screen only).
6. `scripts/film/record.sh $UDID testZ_Cleanup 4:55 norec`: its log must end with the empty tab showing. The saved trains
   are real alert rules on the production alert server for this simulator's install, so they must not stay.
7. Put the simulator back: `xcrun simctl status_bar $UDID clear`, `xcrun simctl ui $UDID appearance dark`,
   `xcrun simctl shutdown $UDID`.
8. Commit `film/takes/` (videos, `.start`, `.log`, `shots/`) and any fixes, and push:
   `git push origin HEAD:claude/project-thread-35q2w5`. If a video is over 90 MB, split it with
   `split -b 45m` and say so. Commit messages must not contain CI skip markers.
9. Report: the story train's time, calls and platform as recorded, each take's file with its length and size, anything
   that differs from "What each take must show", what was fixed in the code, the cleanup's result, and the pushed commit.

## What each take must show

Light appearance, status bar clock as given, the route card reading Union Station GO to Clarkson GO (takes F: Clarkson GO
to Union Station GO), every train "On time" with a platform number.

- **B** `testB_TimelineAndBell`: the app opens on Schedule (launch splash, the cards arrive, Now plays). The story train
  is the next train and reads "in 4 min" from the first frame to the end of the day panel (the take must reach
  `FILM MARK bell-finished` within 55 s of `FILM MARK launch`; if not, shorten the hold after `settled`). Bell tap: the
  bell turns on and the capsule "In My trains · 5:05 PM" with Repeat comes; Repeat grows it into the day panel with Mon to
  Fri on; the tick closes it. Then two slow scrolls to later trains and the Schedule tab brings the list back to Now.
  Stills: `B-schedule`, `B-day-panel`, `B-bell-on`.
- **C** `testC_DetailsBoardRide`: Schedule with the story train "in 2 min" and its bell on; the Trip details sheet rises
  from a real tap on the story train's card, reading "5:05 PM departs in" over "2 min", the platform pill with
  `demoPlatform`, "On time"; about 2 s after the sheet is up it turns to "Boarding now" (the minutes go to 1 at the same
  moment); "I'm on board" is tapped about 2 to 3 s after that and the ride takes the sheet's place ("You're on the
  5:05 PM", "Clarkson in", the six stops with the story train's times); about 14 s later the train leaves Union on the
  rail. If the sheet is already "Boarding now" when it stops rising, or still "On time" 4 s later, change
  `-film.demoLead` (seconds before the train's time at which the sheet opens; 10 more = 1 s more of "On time").
  Stills: `C-details`, `C-ride-start`, `C-ride-moving`.
- **D** `testD_RideToYourStop`: the ride sheet opens by itself, "Clarkson in 11 min" with the train between Long Branch
  and Port Credit; about 47 s in it leaves Port Credit and the hero turns to "Clarkson is next" in green; about 110 s in
  it arrives, then the arrival wish rolls in; the sheet closes itself about 20 s later. No iOS notification banner should
  cover the top; if one does, say when. Stills: `D-ride-0`, `D-ride-50`, `D-ride-110`, `D-ride-120`.
- **E** `testE_FeaturePages`: the Settings tab, then the pages Lock Screen card (a full loop of its three steps), Widgets,
  Ride starts by itself, Nearest station first, each opened from its row and closed with the back button.
  Stills: `E-settings`, `E-lock_card`, `E-widgets`, `E-auto_ride`, `E-nearest_station`.
- **F1** `testF1_SaveMorningTrain` (not recorded): a morning train from Clarkson to Union saved Mon to Fri.
  Still: `F1-morning-saved`.
- **F2** `testF2_MyTrains`: Schedule in the morning direction, the My trains tab with two saved trains (the morning one
  with its minutes and platform, the 5:05 PM one), then See trains on the first card lands on that train in Schedule
  (the card swells once). Stills: `F-my-trains`, `F-landed`.
- **G** `testG_Welcome`: a first launch: the welcome with its picture of the lines drawing itself, "Choose your line",
  the list of lines, Lakeshore West, the stations, Clarkson, and Schedule opens on Union Station GO to Clarkson GO.
  Stills: `G-welcome`, `G-lines`, `G-stations`.

## The App Store screenshots' stills (take S)

`testS_StoreStills` saves the stills the App Store screenshots are made from (`film/takes/shots/S-*.png`), with no video:
`scripts/film/record.sh $UDID testZ_Cleanup 4:55 norec`, then `scripts/film/record.sh $UDID testS_StoreStills 5:00 norec`,
then `testZ_Cleanup` again (the take saves the story train and a morning train on the alert server). It launches the app
five times with `-film.stationPlatforms YES` (`FilmStaging.stationPlatforms`): Union posts pairs on Schedule and My
trains too, the story train's "7/8" as on its Lock Screen card and Trip details; any other station posts 2. The take
sets the status bar's clock itself (`FILM CLOCK` lines), so each still's clock is the moment its screen tells.
