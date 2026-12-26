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
- `android/app/build.gradle.kts` signs a release build when `TT_UPLOAD_KEYSTORE`, `TT_UPLOAD_STORE_PASSWORD`,
  `TT_UPLOAD_KEY_ALIAS` and `TT_UPLOAD_KEY_PASSWORD` are set, and takes the version code from `TT_VERSION_CODE`
  (default 1; version 1 was uploaded by hand).
- Actions › **Android release** › Run workflow builds a signed bundle from main (version code = run number + 100) and
  attaches it as `play-bundle`. It needs four repository secrets: `ANDROID_UPLOAD_KEYSTORE` (the keystore, base64),
  `ANDROID_UPLOAD_STORE_PASSWORD`, `ANDROID_UPLOAD_KEY_ALIAS`, `ANDROID_UPLOAD_KEY_PASSWORD`. Upload the bundle in
  Play Console › Test and release › Closed testing › Create new release. (An upload by the Play Publishing API, with
  a service account, can replace this step later; the API cannot make an app's first upload.)
- Release builds carry no `ACCESS_BACKGROUND_LOCATION` until its declaration is approved (TT-318,
  `docs/PLAY-BACKGROUND-LOCATION.md`), and no advertising ID permission.

## Closed test

- Track: Closed testing, all countries. Testers: the Google Group that anyone can join (owned by
  traintimes.dev@gmail.com), added to the track once. A tester joins the group, then opts in with the Android or web
  link (`https://play.google.com/apps/testing/ca.traintimes.app`) using the same Google account, installs from Google
  Play and stays opted in for 14 days. The opt-in link works only once the release is published (reviewed).
- Never offer a rating or review in exchange for testing (Play's ratings policy). Ship at least one update during the
  test and keep a dated log of testers' feedback and what changed: the production form asks for both.

## App content answers

| Form | Answer |
|---|---|
| Privacy policy | https://traintimes.ca/privacy/ (its "On Android" section) |
| App access | All functionality is available without special access (no sign-in) |
| Ads | No ads |
| Content rating | No to every question (no user communication, no location shared with others, no purchases) |
| Target audience | 13 and over; not designed for children |
| News app | No · Government app: No (independent, not affiliated with Metrolinx or GO Transit) |
| Financial features | None · Health: None · Advertising ID: No (not in the merged manifest) |
| Foreground service | Location: the ride the rider starts ("I’m on board"), so the minutes to their stop and "Your stop is next" keep updating with the phone locked; stops at their stop or End ride. Use case: navigation / ride tracking. Needs a video of the ride starting. |
| Precise location | Live tracking: the ride and its boarding and wrong train checks need fixes within a few hundred metres of a station and the track; approximate location (3 km or more) cannot tell which station or train. Mandatory from Jan 27, 2027. |

**Data safety** (collected means it leaves the phone; nothing is shared, sold or used for ads; all traffic is HTTPS;
deletion by email to support@traintimes.ca, or by deleting alerts in the app):

| Data type | Why | Optional |
|---|---|---|
| Device or other IDs: installation id, Firebase push token and installation id, PostHog's random id | App functionality (alerts), Analytics | No |
| App interactions: usage events | Analytics | No |
| App activity, other actions: the trains and stations of saved alerts | App functionality | No |
| Approximate location: PostHog's rough area from the internet address | Analytics | No |
| Email address: only if typed into feedback | Developer communications | Yes |
| Other user-generated content: the feedback message | App functionality | Yes |

Precise location is not declared: it never leaves the phone.
