# Google Play: location in the background (TT-318, D179)

"Also when the app is closed" needs Android's location all the time (`ACCESS_BACKGROUND_LOCATION`). Google Play reviews
every app that asks for it, so release builds leave it out until Grigor sends this declaration. Do it after TT-308 (the
app on Google Play, closed test).

## Steps (Grigor)

1. In a PR, set `traintimes.appClosedRide=true` in `android/gradle.properties` and merge it. The next release build has
   the permission, the switch and the explanation.
2. Upload that build to the closed test.
3. Play Console › App content › Sensitive app permissions › Location permissions: fill in the form with the text and
   the video below, then send it for review.
4. Store listing: add the line under "Store listing" below.
5. Google approves: close #377. Google refuses: set the flag back to `false` in a PR (the switch hides again) and close
   #377 with that note.

## The form

**Which feature uses location in the background?** Ride starts by itself, also when the app is closed.

**Describe it:**

> Train Times starts a rider's ride by itself when they leave the station on a train they saved in My trains. With
> "Also when the app is closed" turned on in Settings, Android tells the app when the phone comes near that train's
> station in the half hour before it leaves; the app then reads location for up to about 40 minutes to see that the
> phone left with the train, and shows the ride with the minutes to the rider's stop. Location never leaves the phone.

**Why does it need location in the background?** Riders rarely open the app on the platform: the ride must start while
the phone is in a pocket. Without it, a ride starts by itself only with the app open.

## The video (under 30 s, one take on a phone)

1. Settings › Ride starts by itself. Tap **On** beside "Also when the app is closed": the app's explanation slides up
   ("Use your location when the app is closed?"). Hold it on screen for 3 s.
2. Tap **Continue**: Android's location page for Train Times opens. Choose **Allow all the time**, go back. The switch
   reads On.
3. The feature: lock the phone near a saved train's station before it leaves, so Ride starts by itself's notification
   shows, then the ride's card once the train has left with the phone. A real trip is best.

Upload it to YouTube as unlisted and paste the link in the form.

## Store listing

Add to the full description:

> With "Also when the app is closed" on, Train Times uses your location in the background around your saved train's
> departure to start your ride by itself.
