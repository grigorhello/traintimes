# Google Play (TT-308)

The Android app on Google Play: the account, the signing, the closed test and the answers given in Play Console, so a
later session can keep them true. Store listing copy and graphics: `design/play-store/`
(`listing.md`, the 512 pt icon, the feature graphic and the phone screenshots, composed from the Paparazzi references).

## Account and app

- Play developer account "Train Times", personal, owner traintimes.dev@gmail.com (Lusine Hovhannisyan), account ID
  4884663679877036238; Grigor's Gmail is an Admin. Non-trader (switch once the app earns money).
- App "Train Times for GO trains", package `ca.traintimes.app` (permanent), default language English (Canada), free.
- A personal account created after Nov 13, 2023 must run a **closed test with at least 12 testers opted in for 14
  days in a row** before Production unlocks; then the production access form (recruiting, engagement, feedback,
  audience, expected installs, what changed, readiness), reviewed in about 7 days. Open testing unlocks with it.

## Signing and builds

- Play App Signing holds the app signing key (Google generated it). Bundles are signed with the **upload key**
  (`upload.jks`, alias `upload`), kept outside the repo. If it is lost, Play Console › Test and release › App integrity
  › Request upload key reset.
- SHA-256 fingerprints, both in `website/.well-known/assetlinks.json` so shared `/ride/` links open the app: app signing
  key `BB:C8:9E:9B:B1:2B:D7:C9:49:AD:EA:A9:50:B6:E6:02:4D:90:E9:40:F4:E8:99:32:85:0E:71:57:73:30:AC:A8` (Play's
  Digital Asset Links snippet, App signing page), upload key
  `AD:B1:37:67:77:9F:EB:E4:DA:C5:A8:94:C8:44:7F:AD:E0:37:7C:4C:FA:7B:F8:A7:50:94:A4:3F:B5:C1:FD:ED`.
- `android/app/build.gradle.kts` signs a release build when `TT_UPLOAD_KEYSTORE`, `TT_UPLOAD_STORE_PASSWORD`,
  `TT_UPLOAD_KEY_ALIAS` and `TT_UPLOAD_KEY_PASSWORD` are set, and takes the version code from `TT_VERSION_CODE`
  (default 1; version 1 was uploaded by hand).
- Actions › **Android release** › Run workflow builds a signed bundle from main (version code = run number + 100) and
  attaches it as `play-bundle`. It needs four repository secrets: `ANDROID_UPLOAD_KEYSTORE` (the keystore, base64),
  `ANDROID_UPLOAD_STORE_PASSWORD`, `ANDROID_UPLOAD_KEY_ALIAS`, `ANDROID_UPLOAD_KEY_PASSWORD`. Upload the bundle in
  Play Console › Test and release › Closed testing › Create new release. (An upload by the Play Publishing API, with
  a service account, can replace this step later; the API cannot make an app's first upload.)
- Firebase project `train-times-5b2b5` ("Train Times", Grigor's Google account, Spark plan, no Google Analytics) has
  the Android app; its `android/app/google-services.json` is in the repo. Push to Android phones also needs the
  Worker secret `FCM_SERVICE_ACCOUNT` (that project's service account key, TT-300).
- Release builds carry no `ACCESS_BACKGROUND_LOCATION` until its declaration is approved (TT-318,
  `docs/PLAY-BACKGROUND-LOCATION.md`), and no advertising ID permission.

## Closed test

- Track: Closed testing, all countries. Testers: the Google Group "Train Times testers",
  `traintimes-testers@googlegroups.com` (Grigor's Google account; anyone can join, members hidden, only managers
  post), added to the track once. A tester joins the group, then opts in with the Android or web
  link (`https://play.google.com/apps/testing/ca.traintimes.app`) using the same Google account, installs from Google
  Play and stays opted in for 14 days. The opt-in link works only once the release is published (reviewed).
- Never offer a rating or review in exchange for testing (Play's ratings policy). Ship at least one update during the
  test and keep a dated log of testers' feedback and what changed: the production form asks for both.

## App content answers

| Form | Answer |
|---|---|
| Privacy policy | https://traintimes.ca/privacy/ (its "On Android" section) |
| Sign in details (App access) | No part is restricted (no sign-in). The ride, Ride starts by itself and the wrong train check need the phone at a GO station or on a GO train |
| Ads | No ads |
| Content rating | Utility app; No to every question (no user communication, no location shared with others: Share my train sends a train's link, never the phone's position; no purchases) |
| Target audience | 13 and over; not designed for children |
| News app | No · Government app: No (independent, not affiliated with Metrolinx or GO Transit) |
| Financial features | None · Health: None · Advertising ID: No (not in the merged manifest) |
| Foreground service | Location, use case "Background location updates: Navigation". Runs (1) during a ride the rider starts ("I’m on board", or Yes on the departure card) until 2 min after their stop, End ride, a cancelled train or the phone leaving the line; (2) with Ride starts by itself on, after the rider opens the app from 30 min before a My trains train's time to 30 min after it: an ongoing "Ride starts by itself" notification while it watches for them leaving on it and for a wrong train, until the app decides: at most about 10 min after the train actually leaves, or 30 min after its time while the phone stays at the station (a missed train), then up to 6 min of the next train's movement, or until a wrong train warning is answered or expires; a ride that starts by itself then runs as in (1), until 2 min after their stop. Never started from the background in release builds. Video: the ride starting, Android's dialog, the ride notification with the phone locked. |
| Precise location | Live tracking and Navigation (the ride to the rider's stop), Area specific actions (Ride starts by itself, the wrong train warning), Personalization (Nearest station first). They need fixes within about 300 m of a station or the track; approximate location (about 3 km²) cannot tell two stations or trains apart, and the one-time location button cannot follow a ride. Mandatory from Jan 27, 2027. |

**Data safety** (collected means it leaves the phone; nothing is shared, sold or used for ads; all traffic is HTTPS;
deletion by email to support@traintimes.ca, or by deleting alerts in the app; "Delete data URL" https://traintimes.ca/privacy/#deleting; no accounts, no logins; "Shared" left off: Firebase and PostHog only process for us):

| Data type | Why | Optional |
|---|---|---|
| Device or other IDs: installation id, Firebase push token and installation id, PostHog's random id | App functionality (alerts), Analytics | No |
| App interactions: usage events, including the two stations of a route the rider picks | Analytics | No |
| App activity, Other actions: the trains and stations of saved alerts, and whether a ride started on that train | App functionality | No |
| App info and performance, Diagnostics: frame-timing and offline events; the app version, phone model and Android version with events and feedback | Analytics, App functionality | No |
| Approximate location: PostHog's rough area from the internet address | Analytics | No |
| Email address: only if typed into feedback | Developer communications | Yes |
| Other user-generated content: the feedback message | App functionality | Yes |

Precise location is not declared: no position ever leaves the phone (only yes/no ride outcomes, under Other actions). Crash logs are not declared: there is no crash reporter, and PostHog's exception capture is off.
