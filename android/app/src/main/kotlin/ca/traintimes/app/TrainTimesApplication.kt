package ca.traintimes.app

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.text.format.DateFormat
import ca.traintimes.app.alerts.AlertRules
import ca.traintimes.app.alerts.AndroidNotificationPermissions
import ca.traintimes.app.app.ScheduleDependencies
import ca.traintimes.app.push.FirebasePush
import ca.traintimes.app.push.FirebasePushTokens
import ca.traintimes.app.push.TrainNotifications
import ca.traintimes.shared.alerts.HttpAlertServer
import kotlinx.coroutines.MainScope

/**
 * The app's process: the one alert rules store (the iPhone's `AlertRules`, made once in `RootView`), which the
 * activity's screens and FCM's service share, and the notification channel.
 */
class TrainTimesApplication : Application() {
    val preferences: SharedPreferences by lazy { getSharedPreferences("traintimes", Context.MODE_PRIVATE) }
    val permissions: AndroidNotificationPermissions by lazy { AndroidNotificationPermissions(this, preferences) }
    val alerts: AlertRules by lazy {
        AlertRules(
            server = HttpAlertServer(ScheduleDependencies.Http),
            push = FirebasePushTokens(this),
            permissions = permissions,
            scope = MainScope(),
            preferences = preferences,
            usesTwentyFourHour = { DateFormat.is24HourFormat(this) },
        )
    }

    override fun onCreate() {
        super.onCreate()
        FirebasePush.start(this)
        TrainNotifications.createChannels(this)
    }
}
