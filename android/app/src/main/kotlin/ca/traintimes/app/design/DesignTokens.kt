package ca.traintimes.app.design

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Train Times design tokens on Android (TT-298): the iPhone's Shared/DesignTokens.swift, number for number, with its
// points as dp and sp. Colours are in TTColor.kt. DesignTokensTest fails when a number here differs from the iPhone's
// or a token is missing on either side. The timeline's geometry (TTTimeline) goes with its layout in kmp/ (TT-299).

object TTSpace {
    val s1 = 4.dp
    val s2 = 8.dp
    val s3 = 12.dp
    val s4 = 16.dp
    val s5 = 20.dp
    val s6 = 24.dp
    val s8 = 32.dp
    val s12 = 48.dp
}

object TTRadius {
    val sm = 8.dp
    val md = 12.dp
    val lg = 18.dp
    val xl = 26.dp
    val sheet = 28.dp
    val question = 22.dp  // the question card on Schedule (TT-175)
}

object TTSize {
    val targetMin = 44.dp  // every tappable thing
    val iconMD = 22.dp
    val iconSM = 15.dp
    val iconButtonGlyph = 18.dp  // the glyph in IconButton (TT-116)
    val rowMin = 76.dp
    val appMark = 76.dp  // the app mark in Settings (TT-168)
}

/**
 * Text styles at the iPhone's sizes, in the phone's own font (Roboto on a Pixel; TT-301 decides the font). Fixed
 * sizes: [TrainTimesTheme] keeps the phone's font size setting out, so 17 sp is 17 dp on every phone (D23). Times add
 * [monospacedDigit], as the iPhone's time labels do.
 */
object TTFont {
    val timeLead = style(34f, FontWeight.SemiBold)  // next train's time
    val timeRow = style(32f, FontWeight.SemiBold)  // other trains' time
    val timeArrival = style(17f, FontWeight.SemiBold)  // arrival times; also on timeline cards (D50)
    val largeTitle = style(34f, FontWeight.SemiBold)
    val route = style(22f, FontWeight.SemiBold)  // "Oakville to Union"
    val navTitle = style(17f, FontWeight.SemiBold)
    val headline = style(17f, FontWeight.SemiBold)
    val body = style(17f, FontWeight.Normal)
    val subhead = style(15f, FontWeight.Normal)
    val footnote = style(13f, FontWeight.Normal)
    val badge = style(13f, FontWeight.SemiBold)
    val badgeLarge = style(15f, FontWeight.SemiBold)  // status line on a timeline card (D50)
    val lineName = style(26f, FontWeight.Bold)  // the line above the route card
    val appTitle = style(26f, FontWeight.Bold)  // "Train Times" on Settings › About (TT-168)
    val lineCode = style(13f, FontWeight.Bold)  // the code in the line tile
    val lineCodeSmall = style(10f, FontWeight.Bold)  // the code in the picker's 26 pt line tile (D54)
    val recentRoute = style(15f, FontWeight.SemiBold)  // origin and destination in the picker's Recent rows (D54)
    val rideMinutes = style(64f, FontWeight.Bold)  // the minutes to your stop on the ride screen (TT-204, D87)
    val rideKicker = style(26f, FontWeight.SemiBold)  // "Clarkson in" over them
    val rideWish = style(32f, FontWeight.Bold)  // the arrival wish in "Now"'s place (TT-223, D103)
    val rideStatus = style(17f, FontWeight.Medium)  // "5 min late" under them, the page's status line (TT-277, D145)
    val question = style(20f, FontWeight.Bold)  // "On the train to Clarkson?" (TT-175, TT-205)
    val wrongTitle = style(26f, FontWeight.Bold)  // "Wrong train?" on the ride screen (TT-250, D127)
    val stripMinutes = style(22f, FontWeight.Bold)  // the minutes on Schedule's ride strip (TT-205)
    val departLine = style(22f, FontWeight.SemiBold)  // "5:13 PM departs in" over the minutes (TT-205)
    val tripDisplay = style(56f, FontWeight.Bold)  // Trip details' top card: "11 min", "1:02 PM" (TT-274, D142)
    val caption = style(13f, FontWeight.Medium)  // Trip details' fact lines, "26 min ride", "Platform"
    val dayMark = style(10f, FontWeight.Bold)  // the 19 pt day circles on the My trains button
    val lineCodeTiny = style(9f, FontWeight.Bold)  // the code in the Next train widget's 20 pt tile (TT-183)
    val widgetTime = style(28f, FontWeight.Bold)  // Departures: the departure time
    val widgetLabel = style(15f, FontWeight.Medium)  // Departures: message text
    val widgetStrong = style(15f, FontWeight.SemiBold)  // Departures: the route, the minutes
    val widgetTitle = style(28f, FontWeight.SemiBold)  // Departures: a message's first line
    val widgetRowArrival = style(20f, FontWeight.Medium)  // Departures' rows: the arrival time (TT-257)
    val widgetLargeTitle = style(15f, FontWeight.Bold)  // the large: "My trains" (TT-258, D132)
    val widgetRouteMarks = style(13f, FontWeight.SemiBold)  // the large: a route's names between its marks
    val widgetRouteTime = style(24f, FontWeight.Bold)  // the large: a route's departure times
    val widgetDays = style(13f, FontWeight.Medium)  // the large: a saved train's days, "Lakeshore East, Sat"
    val widgetPeriod = style(19f, FontWeight.SemiBold)  // Next train: "AM" beside the 34 pt time
    val widgetCountdown = style(16f, FontWeight.SemiBold)  // Next train: "in 11 min"
    val widgetDay = style(16f, FontWeight.Normal)  // Next train: "Monday" in the countdown's place (TT-257)
    val widgetTo = style(14f, FontWeight.Normal)  // Next train: "to"
    val widgetStation = style(14f, FontWeight.SemiBold)  // Next train: "Union"
    val widgetFooterTime = style(13f, FontWeight.SemiBold)  // Next train: the footer's and a message's time
    val widgetYourTrain = style(12f, FontWeight.SemiBold)  // Next train: "Your train"
    val lockTime = style(22f, FontWeight.Bold)  // rectangular: the time, "No trains"
    val lockPeriod = style(14f, FontWeight.SemiBold)  // rectangular: "AM", "tonight"
    val lockNumber = style(24f, FontWeight.Bold)  // circular: the minutes, "now"
    val lockUnit = style(11f, FontWeight.SemiBold)  // circular: "min", the time under "now"
    val weatherTemperature = style(48f, FontWeight.SemiBold)  // the weather sheet's temperature (TT-226)
    val introTitle = style(30f, FontWeight.Bold)  // a feature's page: "Nearest station first" (TT-262, D134)
    val introHeadline = style(21f, FontWeight.Bold)  // a step's headline, "The route turns itself"
    val introDetail = style(16f, FontWeight.Normal)  // the line under it
    val introBadge = style(12f, FontWeight.SemiBold)  // the "On" badge beside the name
    val introClock = style(52f, FontWeight.Light)  // the Lock Screen's clock in a scene
    val introSheetTitle = style(22f, FontWeight.Bold)  // the first turn's sheet: "Nearest station first" (TT-265, D135)
    val introPill = style(15f, FontWeight.Bold)  // a station's pill on its stage, "Union closest"
    val introCardName = style(18f, FontWeight.SemiBold)  // a name on the stage's route card
    val autoMark = style(7.5f, FontWeight.ExtraBold)  // "AUTO" under the swap button's arrows
    val filmName = style(16f, FontWeight.SemiBold)  // the film's feature name on Settings
    val footName = style(15f, FontWeight.SemiBold)  // "Train Times" in Settings' foot
    val introMini = style(11f, FontWeight.SemiBold)  // the small widget's words in the Widgets scene (TT-263)
    val refundCoin = style(14f, FontWeight.ExtraBold)  // the "$" in the money back strip's coin (TT-289, D155)
}

/** Tabular digits, so times and minutes never shift as they change: the iPhone's `.monospacedDigit()`. */
fun TextStyle.monospacedDigit(): TextStyle = copy(fontFeatureSettings = "tnum")

private fun style(size: Float, weight: FontWeight) =
    TextStyle(fontFamily = FontFamily.Default, fontSize = size.sp, fontWeight = weight)
