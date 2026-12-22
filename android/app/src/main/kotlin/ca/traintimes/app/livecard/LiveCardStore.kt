package ca.traintimes.app.livecard

import android.content.SharedPreferences
import ca.traintimes.shared.alerts.HttpAlertServer
import ca.traintimes.shared.livecard.CardKey
import ca.traintimes.shared.livecard.ShownCard
import ca.traintimes.shared.models.ServiceDay

/**
 * What the departure card keeps on the phone (TT-310, D172): the rider's Lock Screen card "off" (`lockCard.off`, the
 * iPhone's `LockCardStore`, D136), the trains whose card the rider closed (swiped away or answered: it stays away that
 * day, D164 (j)) and the cards showing, with when their state was written and when they leave by themselves.
 */
class LiveCardStore(private val preferences: SharedPreferences) {
    var isOff: Boolean
        get() = preferences.getBoolean(OFF_KEY, false)
        set(value) {
            preferences.edit().putBoolean(OFF_KEY, value).apply()
        }

    fun isClosed(key: CardKey): Boolean = key.id in closed()

    /** Closed for good that day; ids of days before yesterday are let go. */
    fun close(key: CardKey, today: ServiceDay) {
        val oldest = today.adding(-1).gtfsDate
        val ids = (closed() + key.id).filter { (CardKey.parse(it)?.serviceDate ?: "") >= oldest }.distinct()
        preferences.edit().putString(CLOSED_KEY, HttpAlertServer.encodeIds(ids)).apply()
    }

    var shown: Map<String, ShownCard>
        get() = ShownCard.decode(preferences.getString(SHOWN_KEY, null))
        set(value) {
            preferences.edit().putString(SHOWN_KEY, ShownCard.encode(value)).apply()
        }

    private fun closed(): List<String> = preferences.getString(CLOSED_KEY, null)?.let(HttpAlertServer::decodeIds).orEmpty()

    companion object {
        /** The iPhone's key for the rider's "off" (TT-264). */
        const val OFF_KEY = "lockCard.off"
        const val CLOSED_KEY = "lockCard.closed"
        const val SHOWN_KEY = "lockCard.shown"
    }
}
