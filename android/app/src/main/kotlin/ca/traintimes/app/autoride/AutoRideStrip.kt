package ca.traintimes.app.autoride

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import ca.traintimes.app.R
import ca.traintimes.app.analytics.Analytics
import ca.traintimes.app.analytics.AnalyticsEvent
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.StripCard
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TrainGlyph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The automatic ride's one-time strip (the iPhone's `AutoRideStrip`, TT-243, D120; TT-316 on Android, D177): "Ride starts
 * by itself is on", due at the first ride that started by itself (the demo's too, so it can be checked at a desk), shown
 * on Schedule in the ride strip's slot once that ride is over, while Ride starts by itself reads on, until answered. OK
 * closes it for good; Turn off stores the "off" and sends `setting_changed` `auto_ride` `off`. Both play Undo's Tap (the
 * card plays it). One per app; the store is not observed, so [version] is bumped on every change.
 */
class AutoRideStrip(private val store: AutoRideStore?, private val readsOn: () -> Boolean) {
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    /** Due and not answered, while Ride starts by itself reads on. A running ride comes first in the slot. */
    val isShown: Boolean
        get() {
            val store = store ?: return false
            return store.stripDue && !store.stripAnswered && readsOn()
        }

    /** OK: closed for good. */
    fun ok() {
        store?.stripAnswered = true
        _version.value += 1
    }

    /** Turn off: Ride starts by itself off, as its Settings page turns it off. */
    fun turnOff() {
        val store = store ?: return
        store.stripAnswered = true
        if (!store.isOff) {
            store.isOff = true
            Analytics.track(AnalyticsEvent.settingChanged("auto_ride", on = false, fromIntro = false))
        }
        _version.value += 1
    }

    /** The store or the setting may have changed elsewhere (a ride started by itself, Settings): looked at again. */
    fun refresh() {
        _version.value += 1
    }
}

/** The app's one-time strip; null in screenshots of Schedule alone. */
val LocalAutoRideStrip = staticCompositionLocalOf<AutoRideStrip?> { null }

/** The strip's card (the iPhone's `DirectionStripCard.autoRide`): the accent train, OK and Turn off. */
@Composable
fun AutoRideStripCard(onOk: () -> Unit, onTurnOff: () -> Unit, modifier: Modifier = Modifier) {
    StripCard(
        title = stringResource(R.string.autoride_strip_title),
        line = stringResource(R.string.autoride_strip_body),
        ok = stringResource(R.string.direction_strip_ok),
        off = stringResource(R.string.direction_strip_off),
        tag = "autoride.strip",
        feel = HapticMoment.UNDO,
        onOk = onOk,
        onOff = onTurnOff,
        modifier = modifier,
    ) { TrainGlyph(TTColor.accent, it) }
}
