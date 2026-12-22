package ca.traintimes.app.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.shared.onboard.WrongTrainDisplay

/** Where the warning stands: the ride screen, at the ride's sizes, or Schedule's strip, at the strips'. */
enum class WrongTrainCardSize { RIDE, STRIP }

/**
 * The wrong train warning in the app (the iPhone's `WrongTrainCard`, TT-250, D127; TT-317 on Android, unchanged by D164):
 * "Wrong train?" in the Delay ink on the Delay fill, why in one line, X's next stop and its time, then "Trains from
 * Oakville" filled in the accent and "I’m fine" outlined. On the ride screen it stands in the hero's place (26 and 17 sp);
 * on Schedule in the strip's place (20 and 15 sp). [tag] names it; its buttons add `.trains` and `.fine`, and both play
 * their Tap in their models.
 */
@Composable
fun WrongTrainCard(
    display: WrongTrainDisplay,
    onTrains: () -> Unit,
    onFine: () -> Unit,
    modifier: Modifier = Modifier,
    size: WrongTrainCardSize = WrongTrainCardSize.RIDE,
    tag: String = "trip.wrongTrain",
) {
    val ride = size == WrongTrainCardSize.RIDE
    val emphasis = if (ride) TTFont.headline else TTFont.badgeLarge
    val next = buildAnnotatedString {
        append(display.next)
        val start = display.next.indexOf(display.nextStop)
        if (start >= 0) addStyle(SpanStyle(fontWeight = emphasis.fontWeight), start, start + display.nextStop.length)
    }
    Column(
        modifier
            .fillMaxWidth()
            .background(TTColor.delayFill, RoundedCornerShape(if (ride) TTRadius.xl else TTRadius.question))
            .padding(
                if (ride) {
                    PaddingValues(start = TTSpace.s5, end = TTSpace.s5, top = 16.dp, bottom = 18.dp)
                } else {
                    PaddingValues(start = TTSpace.s4, end = TTSpace.s4, top = 14.dp, bottom = TTSpace.s4)
                },
            )
            .testTag(tag),
    ) {
        Text(
            stringResource(R.string.wrong_title),
            style = (if (ride) TTFont.wrongTitle else TTFont.question).copy(letterSpacing = (if (ride) -0.6 else -0.45).sp),
            color = TTColor.delayInk,
            maxLines = 1,
            modifier = Modifier.semantics { heading() },
        )
        ScaledLine(
            AnnotatedString(display.reason),
            style = emphasis.copy(letterSpacing = (if (ride) -0.4 else -0.2).sp, color = TTColor.ink),
            modifier = Modifier.padding(top = if (ride) 6.dp else 4.dp),
        )
        ScaledLine(
            next,
            style = (if (ride) TTFont.body else TTFont.subhead).copy(letterSpacing = (if (ride) -0.4 else -0.2).sp, color = TTColor.ink).monospacedDigit(),
            modifier = Modifier.padding(top = if (ride) 2.dp else 0.dp),
        )
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TTButton(feel = null, onClick = onTrains, modifier = Modifier.weight(1f).height(BUTTON_HEIGHT).testTag("$tag.trains")) { pressed ->
                Box(Modifier.background(if (pressed) TTColor.accentPressed else TTColor.accent, CircleShape), contentAlignment = Alignment.Center) {
                    Text(
                        display.trains,
                        style = TTFont.headline.copy(letterSpacing = (-0.4).sp),
                        color = TTColor.onAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = TTSpace.s4),
                    )
                }
            }
            TTButton(feel = null, onClick = onFine, modifier = Modifier.width(FINE_WIDTH).height(BUTTON_HEIGHT).testTag("$tag.fine")) {
                Box(Modifier.border(1.dp, TTColor.controlBorder, CircleShape), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.wrong_fine), style = TTFont.headline.copy(letterSpacing = (-0.4).sp), color = TTColor.ink, maxLines = 1)
                }
            }
        }
    }
}

/** One line that shrinks to 80 % of [style]'s size before it is cut, as the iPhone's `minimumScaleFactor(0.8)`. */
@Composable
private fun ScaledLine(text: AnnotatedString, style: TextStyle, modifier: Modifier = Modifier) {
    val size = style.fontSize
    BasicText(
        text,
        modifier = modifier.fillMaxWidth(),
        style = style,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = size * MIN_SCALE, maxFontSize = size, stepSize = 0.5.sp),
    )
}

private const val MIN_SCALE = 0.8f

/** The boards' 48 dp answers, and the 104 dp "I’m fine". */
private val BUTTON_HEIGHT = 48.dp
private val FINE_WIDTH = 104.dp
