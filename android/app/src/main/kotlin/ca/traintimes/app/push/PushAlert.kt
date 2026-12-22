package ca.traintimes.app.push

import android.content.Intent
import ca.traintimes.shared.models.ServiceDay
import ca.traintimes.shared.models.TripKey

/**
 * One `type: alert` data message from the alert server (TT-300, `server/src/fcm.ts`): the words to show and where a tap
 * goes, a train (its trip, day and stations) or the My trains tab (a rule whose usual train changed).
 */
data class PushAlert(
    val title: String,
    val body: String,
    val category: String?,
    val kind: String?,
    val link: NotificationLink?,
) {
    /** A later change to the same train replaces the notification before it. */
    val notificationId: Int
        get() = when (link) {
            is NotificationLink.Train -> "${link.key.tripId}|${link.key.serviceDay}".hashCode()
            is NotificationLink.Alerts -> "rule|${link.ruleId}".hashCode()
            null -> title.hashCode()
        }

    /** The departure question ("On board?") waits for ride mode on Android (TT-314): no notification until then. */
    val isDepartureQuestion: Boolean get() = kind == "departure" || category == "depart.question"

    companion object {
        fun of(data: Map<String, String>): PushAlert? {
            if (data["type"] != "alert") return null
            val title = data["title"].orEmpty()
            if (title.isEmpty()) return null
            return PushAlert(title, data["body"].orEmpty(), data["category"], data["kind"], NotificationLink.of(data))
        }
    }
}

/** Where a notification tap goes (the iPhone's `NotificationLink`, TT-144, D39). */
sealed interface NotificationLink {
    data class Train(val key: TripKey, val originId: String, val destinationId: String, val kind: String?) : NotificationLink
    data class Alerts(val ruleId: String) : NotificationLink

    fun into(intent: Intent): Intent = when (this) {
        is Train -> intent.putExtra(TRIP, key.tripId).putExtra(DATE, key.serviceDay.gtfsDate).putExtra(ORIGIN, originId)
            .putExtra(DESTINATION, destinationId).putExtra(KIND, kind)
        is Alerts -> intent.putExtra(RULE, ruleId)
    }.putExtra(OPENS, true)

    companion object {
        private const val OPENS = "traintimes.notification"
        private const val TRIP = "tripId"
        private const val DATE = "serviceDate"
        private const val ORIGIN = "originId"
        private const val DESTINATION = "destinationId"
        private const val KIND = "kind"
        private const val RULE = "ruleId"

        fun of(data: Map<String, String>): NotificationLink? {
            val tripId = data[TRIP]
            val day = data[DATE]?.toIntOrNull()?.let(ServiceDay::fromDateKey)
            val origin = data[ORIGIN]
            val destination = data[DESTINATION]
            if (!tripId.isNullOrEmpty() && day != null && !origin.isNullOrEmpty() && !destination.isNullOrEmpty()) {
                return Train(TripKey(day, tripId), origin, destination, data[KIND])
            }
            return data[RULE]?.takeIf { it.isNotEmpty() }?.let(::Alerts)
        }

        /** The link a notification's tap carried into the activity; null for any other start. */
        fun of(intent: Intent?): NotificationLink? {
            if (intent?.getBooleanExtra(OPENS, false) != true) return null
            val keys = listOf(TRIP, DATE, ORIGIN, DESTINATION, KIND, RULE)
            return of(keys.mapNotNull { key -> intent.getStringExtra(key)?.let { key to it } }.toMap())
        }

        /** Clears the link once handled, so a rotation does not open it again. */
        fun consume(intent: Intent?) {
            intent?.removeExtra(OPENS)
        }
    }
}
