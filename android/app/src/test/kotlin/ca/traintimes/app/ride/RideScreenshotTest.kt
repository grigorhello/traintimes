package ca.traintimes.app.ride

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ca.traintimes.app.autoride.AutoRideStripCard
import ca.traintimes.app.design.TTColor
import ca.traintimes.app.design.TTRadius
import ca.traintimes.app.design.TTSpace
import ca.traintimes.app.design.TrainTimesTheme
import ca.traintimes.app.design.WrongTrainCard
import ca.traintimes.app.design.WrongTrainCardSize
import ca.traintimes.app.support.RideFixtures
import ca.traintimes.app.support.RideFixtures.at
import ca.traintimes.app.support.TripDetailsFixtures
import ca.traintimes.app.tripdetails.TripDetailsContent
import ca.traintimes.app.tripdetails.TripDetailsViewModel
import ca.traintimes.app.ui.ReferencePhone
import ca.traintimes.app.ui.referencePhone
import ca.traintimes.app.welcome.LocalPlaysLaunchMotion
import ca.traintimes.shared.onboard.DemoRide
import ca.traintimes.shared.onboard.RefundSheet
import ca.traintimes.shared.onboard.RefundStrip
import org.junit.Rule
import org.junit.Test

/**
 * On board on Android (TT-314) against the Live view canvas's ride boards (D63, D87, D93, D103, D106, D130, D139, D155)
 * with TT-301's Android choices, on the demo's 5:13 PM from Union to Clarkson: riding, your stop next while late, at your
 * stop with the wish, "I'm on board" on Trip details, the first ride's location sheet, Schedule's ride and money back
 * strips and the money back sheet. Light and dark.
 */
class RideScreenshotTest {
    @get:Rule
    val paparazzi = referencePhone()

    private fun riding() = RideFixtures.moment(at(17, 34))
    private fun lateNext() = RideFixtures.moment(at(17, 57), late = true)
    private fun arrived() = RideFixtures.moment(at(17, 44), wish = "homeSafe")

    @Test fun ridingLight() = shoot(dark = false) { Ride(riding()) }
    @Test fun ridingDark() = shoot(dark = true) { Ride(riding()) }

    @Test fun lateYourStopNextLight() = shoot(dark = false) { Ride(lateNext()) }
    @Test fun lateYourStopNextDark() = shoot(dark = true) { Ride(lateNext()) }

    @Test fun atYourStopLight() = shoot(dark = false) { Ride(arrived()) }
    @Test fun atYourStopDark() = shoot(dark = true) { Ride(arrived()) }

    private fun onTime() = TripDetailsFixtures.model().state.value

    @Test fun onBoardButtonLight() = shoot(dark = false) { TripDetails(onTime()) }
    @Test fun onBoardButtonDark() = shoot(dark = true) { TripDetails(onTime()) }

    @Test fun locationSheetLight() = shoot(dark = false) { AtFoot { RideIntroContent(onAllow = {}, onLater = {}) } }
    @Test fun locationSheetDark() = shoot(dark = true) { AtFoot { RideIntroContent(onAllow = {}, onLater = {}) } }

    @Test fun stripsLight() = shoot(dark = false) { Strips() }
    @Test fun stripsDark() = shoot(dark = true) { Strips() }

    @Test fun moneyBackSheetLight() = shoot(dark = false) { MoneyBack() }
    @Test fun moneyBackSheetDark() = shoot(dark = true) { MoneyBack() }

    // Ride starts by itself (TT-316, D177): Not on it in End ride's place for 10 min, and the one-time strip after the ride.
    private fun startedByItself() = RideFixtures.moment(at(17, 34), undoable = true)

    @Test fun notOnItLight() = shoot(dark = false) { Ride(startedByItself()) }
    @Test fun notOnItDark() = shoot(dark = true) { Ride(startedByItself()) }

    @Test fun autoRideStripLight() = shoot(dark = false) { AutoRideStrip() }
    @Test fun autoRideStripDark() = shoot(dark = true) { AutoRideStrip() }

    // The wrong train warning (TT-317, D127): in the hero's place on the ride screen, and first in Schedule's strip slot.
    @Test fun wrongTrainLight() = shoot(dark = false) { Ride(RideFixtures.warned()) }
    @Test fun wrongTrainDark() = shoot(dark = true) { Ride(RideFixtures.warned()) }

    @Test fun wrongTrainStripLight() = shoot(dark = false) { WrongTrainStrip() }
    @Test fun wrongTrainStripDark() = shoot(dark = true) { WrongTrainStrip() }

    @Composable
    private fun WrongTrainStrip() {
        Box(Modifier.fillMaxSize().background(TTColor.canvas)) {
            WrongTrainCard(
                display = RideFixtures.wrongTrainDisplay(),
                onTrains = {},
                onFine = {},
                size = WrongTrainCardSize.STRIP,
                tag = "schedule.wrongTrain",
                modifier = Modifier.padding(top = 96.dp).padding(horizontal = TTSpace.s5),
            )
        }
    }

    @Composable
    private fun AutoRideStrip() {
        Box(Modifier.fillMaxSize().background(TTColor.canvas)) {
            AutoRideStripCard(onOk = {}, onTurnOff = {}, modifier = Modifier.padding(top = 96.dp).padding(horizontal = TTSpace.s5))
        }
    }

    private fun shoot(dark: Boolean, content: @Composable () -> Unit) {
        if (dark) paparazzi.unsafeUpdateConfig(deviceConfig = ReferencePhone.dark)
        paparazzi.snapshot {
            TrainTimesTheme {
                CompositionLocalProvider(LocalPlaysLaunchMotion provides false) { content() }
            }
        }
    }

    @Composable
    private fun Ride(moment: RideFixtures.Moment) = OnSheet {
        RideContent(
            details = moment.details,
            line = DemoRide.route.line,
            onClose = {},
            onEnd = {},
            onWishTap = {},
            onStopsToggled = { _, _ -> },
        )
    }

    /** Trip details on the fixture's 7:32 AM at 7:21 with "I'm on board" and the round My trains bell. */
    @Composable
    private fun TripDetails(state: TripDetailsViewModel.State) {
        OnSheet {
            TripDetailsContent(
                state = state,
                formatter = RideFixtures.formatter,
                onClose = {},
                onStopsToggled = { _, _ -> },
                onDirections = {},
                myTrain = TripDetailsViewModel.MyTrainControl.Add,
                onBoard = {},
            )
        }
    }

    /** The ride strip, then the money back strip, as Schedule's strip slot shows them (one at a time on the screen). */
    @Composable
    private fun Strips() {
        val strip = requireNotNull(RideFixtures.moment(at(17, 34)).strip)
        val late = RideFixtures.lateRide()
        Box(Modifier.fillMaxSize().background(TTColor.canvas)) {
            Column(Modifier.padding(top = 96.dp).padding(horizontal = TTSpace.s5), verticalArrangement = Arrangement.spacedBy(TTSpace.s5)) {
                RideStripCard(strip, onOpen = {})
                RefundStripCard(RefundStrip.of(late, late.arrived, RideFixtures.formatter), onSeeHow = {}, onNotNow = {})
            }
        }
    }

    @Composable
    private fun MoneyBack() = AtFoot {
        RefundSheetContent(RefundSheet.of(RideFixtures.lateRide(), RideFixtures.formatter), onClaim = {}, onCopy = {}, onClose = {})
    }

    /** A sheet's content on its canvas under the room Material keeps for the drag handle. */
    @Composable
    private fun OnSheet(content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))) {
            Box(
                Modifier
                    .padding(top = 48.dp)
                    .fillMaxSize()
                    .background(TTColor.canvas, RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet))
                    .padding(top = 22.dp),
            ) {
                content()
            }
        }
    }

    /** A short sheet's content at the foot of the screen. */
    @Composable
    private fun AtFoot(content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(TTColor.canvas, RoundedCornerShape(topStart = TTRadius.sheet, topEnd = TTRadius.sheet))
                    .padding(top = 22.dp, bottom = 34.dp),
            ) {
                content()
            }
        }
    }
}
