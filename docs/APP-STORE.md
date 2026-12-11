# App Store listing (TT-152, D42; #31)

What is entered in App Store Connect for Train Times 1.0 (app 6832124777), as saved on 11 December 2026. Voice rules as before: plain words, Canadian spelling, states never promises, no "real-time" claims. App Store Connect is the source of truth; update this file when a field there changes.

## App Information (Apple: App Store › App Information)

| Field | Value |
|---|---|
| Name (30 max) | Train Times for GO trains (Grigor, 2026-12-04: GO in the name; fallback "Train Times: Ontario commuter" if review objects) |
| Subtitle (30 max) | Schedule, delays and platforms |
| Bundle ID | ca.traintimes.TrainTimes |
| Primary language | English (Canada) |
| SKU | traintimes-ios |
| Primary category | Travel |
| Secondary category | Navigation |
| Content rights | Contains third-party content (Metrolinx open data), with the rights to use it |
| Age rating | None / No to every question, giving 4+ |
| Privacy Policy URL | https://traintimes.ca/privacy/ |
| Price | Free |
| Availability | 174 countries and regions: all but China mainland (Grigor, 2026-12-03: newcomers can install it before they arrive). iPhone only: Mac and Apple Vision Pro unticked |

## Version 1.0 page

| Field | Value |
|---|---|
| Promotional text (170 max) | Your next direct GO trains on one timeline, platforms once posted, delays as they are reported, and a Lock Screen countdown to your train. No account, no ads. |
| Keywords (100 max) | transit,toronto,hamilton,niagara,kitchener,barrie,union,lakeshore,commuter,timetable,departures,rail |
| Support URL | https://traintimes.ca/support/ |
| Marketing URL | https://traintimes.ca/ |
| Copyright | 2026 Lusine Hovhannisyan (the account holder) |
| Release | Manually release this version |
| App Review sign-in | Not required |
| App Review contact | Grigor Grigoryan, support@traintimes.ca (the phone is entered in App Store Connect only) |

### Description

```
Independent app, not affiliated with GO Transit or Metrolinx.

Train Times shows the direct GO trains between your two stations on one timeline: when the next one leaves, its platform once it is posted, and delays as they are reported. Tap the bell on the train you take, and the app tells you when it changes and can count it down on your Lock Screen.

YOUR TRAINS AT A GLANCE
• Choose your line and station once. The app opens on your route.
• Trains are drawn to scale with a Now line, so the gap to the next one is easy to see.
• Each train shows its time, status, arrival, ride length and platform once posted. Express trains are marked.
• See when your train is boarding at its platform.
• Look ahead to any day in the published timetable.
• Weather at your station, today and the next 9 days.

DELAYS, SAID PLAINLY
• A late train shows when it is now expected and how many minutes late it is.
• Cancelled trains and skipped stops are marked.
• When GO posts a notice for your line or your stations, an amber warning sign beside the line’s name opens it.
• Offline, the saved timetable still works, and the screen says so.

MY TRAINS
• Tap the bell on a train you take, and repeat it on the days you choose.
• My trains lists each one with its next departure.
• You’re told when it is 3 min late or more, cancelled, skipping your stop or back on time, and again when its delay changes by 5 min or more.
• Updates start 1 hour before departure. Delivery is best effort.

ON THE LOCK SCREEN
• From 30 min before a train in My trains, a Lock Screen card can count down the minutes, with the platform and any delay. It shows in the Dynamic Island too.
• The card tells you “Time to board” when boarding starts, or 5 min before.
• Next train and Departures widgets put your trains on the Home Screen. Next train also fits the Lock Screen.

ON BOARD
• Tap “I’m on board” to see the minutes to your stop and the stops ahead.
• “Your stop is next” comes about a minute before your stop.
• Ride starts by itself: with Precise Location on, a ride can start once you leave the station with a train in My trains. When it can’t tell, it asks “On board?”
• Wrong train warning: if you leave on a train that doesn’t go to your stop, the app can tell you and show trains from its next stop.
• Nearest station first: your route can turn to leave from the station you’re closer to.

NO ACCOUNT, NO ADS
• Your location, if you allow it, is used on your iPhone only.
• Alerts use an anonymous installation id, never your name or Apple ID.

Data used in this product or service is provided with the permission of Metrolinx. Times may differ from station displays. For official service updates, check GO Transit.
```

## Screenshots

Not uploaded yet: the gallery (#29) waits for Grigor's approval. iPhone only. App Store Connect takes 1320 × 2868 (6.9-inch) and 1206 × 2622. No GO Transit or Metrolinx marks in any screenshot.

## App Privacy (published 11 December 2026)

No tracking. Location is not declared: it is used on the phone and never leaves it (D60, D116, D120, D127).

| Data type | Purpose | Linked to the user |
|---|---|---|
| Email Address, Customer Support (feedback, D85) | App Functionality | Yes |
| Other User Content (alert rules on the alert server) | App Functionality | Yes |
| Device ID (the installation id the alert server keeps with the push token) | App Functionality, Analytics | Yes |
| Product Interaction, Other Diagnostic Data (D92) | Analytics, App Functionality | Yes |
| Other Usage Data | Analytics | No |
| Coarse Location (PostHog's city from the IP address) | Analytics | No |

Events are listed in `docs/ANALYTICS.md`; a change there, on the alert server or in what leaves the phone means checking this label and `website/privacy/` together.

## App Review notes

```
WHAT IT IS
An independent timetable app for GO train riders around Toronto, Canada, not affiliated with GO Transit or Metrolinx. Free; no sign-in, ads or in-app purchases.

DATA
- Schedule: GO's public GTFS feed from Metrolinx's open data program, under its GTFS Access and Use Agreement. Settings > Schedule data opens traintimes.ca/data with the Metrolinx legend.
- Live status, notices, train positions and platforms: Metrolinx's Open Data API, same program. The app ships no key: our server, alerts.traintimes.ca (a Cloudflare Worker), holds it and relays the feeds.
- Weather: Apple WeatherKit, for the station's coordinates; its mark and legal link are on the sheet the temperature tile opens.
- Anonymous usage analytics: PostHog. No IDFA, no tracking.

TRYING IT
Live data works from anywhere; trains run about 5 AM to 1 AM Toronto time. On first open tap Choose your line, pick a line and a station.
- Tap a bell to set an alert (the app calls these My trains); iOS asks for notifications then.
- Set an alert on a train leaving within 30 min: its Lock Screen card (Live Activity) starts while the app is open.
- In Trip details, from 20 min before a train leaves, I'm on board starts ride mode. With location allowed, away from the line it ends a few minutes after departure.

RIDE MODE WITHOUT RIDING
If Settings > Testing shows (TestFlight and App Review builds only, never App Store: made-up trips that show ride features), allow notifications (the app's Settings tab > Notifications), then open Testing > Demo trains. Keep the app open while a demo plays: its clock runs on while the phone is locked. Pull down Notification Center for the Lock Screen card.
- Ride: plays the 5:13 PM train from Union to Clarkson at 6x. Tap the ride strip on Schedule. About 10 s before Clarkson the arriving taps and chime play (the "Your stop is next" notification is for a locked phone). Ride's Wrong train switch shows the warning about 10 s in.
- Depart: plays the minutes before the 5:13 PM train leaves Union at 10x, with an alert on it. Tap the Lock Screen card to open the train. Once it leaves, Schedule asks "On board?"; Yes starts the ride. Set Automatic ride (Ride starts by itself) under Depart to Boards.
Set Demo trains to Off for real trains.

BACKGROUND LOCATION
Used in the background only for trains: during a ride, and around an alerted train's departure, to tell whether the rider is on it or on a train that does not go to their stop (then it warns them). A ride starts with I'm on board, Yes on "On board?", or by itself on an alerted train once the phone leaves the station with it (Settings > Ride starts by itself, needs Precise Location; Not on it undoes it). If the app was open in the 30 min before an alerted train leaves, location runs until the app decides: at most 10 min after departure, or 30 min while the phone stays at the station (a missed train), then up to 6 min of the next train's movement, or until a warning is answered or expires. The location indicator shows. With Also when the app is closed (Ride starts by itself page, off by default, needs Always), a significant-change wake starts GPS only near an alerted train's line or station in its window, and the train's Lock Screen card arriving starts it in that window, until the app decides. When the app opens on Schedule with location allowed (While Using, Precise), a look of up to 10 s shows trains from the closer of the rider's two stations (Settings > Nearest station first). Readings are compared on the phone, never kept or sent. Location is asked only when a ride starts or the rider turns one of these on, never at launch.

NOTIFICATIONS
Only about alerted trains (delays, cancellations, skipped stops, back on time, a repeating alert's train changed in the timetable, On board?; Time to board is on the Lock Screen card) or the rider's ride (Your stop is next, the wrong train warning: local, Time Sensitive). No marketing. Asked only after the rider's tap.
```

## TestFlight builds (TT-154, D47)

One-time setup, done by the account holder or an Admin in App Store Connect and GitHub:

1. App Store Connect › Users and Access › Integrations › App Store Connect API › Team Keys: generate a key named "GitHub TestFlight" with the **Admin** role (it creates a signing certificate for each build). Download the `.p8` file (it can be downloaded only once) and note the Key ID and the Issuer ID shown above the list.
2. GitHub › grigorhello/traintimes › Settings › Secrets and variables › Actions › New repository secret, three times: `ASC_KEY_ID` (the Key ID), `ASC_ISSUER_ID` (the Issuer ID) and `ASC_KEY_P8` (the whole `.p8` file opened in a text editor, including the BEGIN and END lines).
3. App Store Connect › Train Times › TestFlight › Internal Testing: create a group and add yourself, so each processed build reaches the TestFlight app on your iPhone.

Each build: GitHub › Actions › TestFlight › Run workflow (branch `main`). It uploads 1.0 (run number) and finishes once TestFlight has processed it, about 15 to 30 minutes in all. Apple may email the account holder about the certificate each run creates and revokes. The build needs no Metrolinx key: live data comes through the alert server (D88).
