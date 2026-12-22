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
import ca.traintimes.app.route.RouteStore
import ca.traintimes.app.widgets.WidgetConfigs
import ca.traintimes.app.widgets.WidgetFileWriter
import ca.traintimes.shared.alerts.HttpAlertServer
import kotlinx.coroutines.MainScope

/**
 * The app's process: the one alert rules store (the iPhone's `AlertRules`, made once in `RootView`), which the
 * activity's screens and FCM's service share, the notification channel, and the widget file's writer (TT-309), which
 * the app and Edit widget share.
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

    val widgetFile: WidgetFileWriter by lazy {
        WidgetFileWriter(this, { ScheduleDependencies.feed(this) }, RouteStore(preferences), alerts, WidgetConfigs(preferences))
    }

    override fun onCreate() {
        super.onCreate()
        FirebasePush.start(this)
        TrainNotifications.createChannels(this)
    }
}
