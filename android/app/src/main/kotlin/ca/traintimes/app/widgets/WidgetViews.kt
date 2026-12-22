package ca.traintimes.app.widgets

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import ca.traintimes.app.MainActivity
import ca.traintimes.app.R
import ca.traintimes.app.design.DarkColors
import ca.traintimes.app.design.LightColors
import ca.traintimes.app.design.TTColors
import ca.traintimes.shared.models.GoLineColor
import ca.traintimes.shared.models.Line
import ca.traintimes.shared.widgets.DeparturesContent
import ca.traintimes.shared.widgets.LargeContent
import ca.traintimes.shared.widgets.NextTrainContent
import ca.traintimes.shared.widgets.WidgetClock
import ca.traintimes.shared.widgets.WidgetFile
import ca.traintimes.shared.widgets.WidgetHeaderContent
import ca.traintimes.shared.widgets.WidgetMessage
import ca.traintimes.shared.widgets.WidgetWhen
import androidx.compose.ui.text.font.FontWeight as ComposeWeight
import androidx.compose.ui.text.TextStyle as ComposeStyle
import ca.traintimes.app.design.TTFont

// The widgets' Glance views (TT-309; Android board 6 of the TT-301 canvas, D164 (l)): the iPhone's layouts in the
// launcher's rounded 2×2, 4×2 and 4×4 cells, our own colours in light and dark, no wallpaper tint. Widgets play no
// haptics (D147 lists them among the silent places), so their taps are Glance actions, not TTButton.

/** Our colours as the launcher resolves them, light or dark with the phone's theme. */
private object WidgetColors {
    private fun pick(of: (TTColors) -> Color) = ColorProvider(day = of(LightColors), night = of(DarkColors))

    val ground = pick { it.surface }
    val ink = pick { it.ink }
    val ink2 = pick { it.inkSecondary }
    val ink3 = pick { it.inkTertiary }
    val accent = pick { it.accent }
    val hairline = pick { it.hairline }
}

/** A text style from the app's token, in a colour; Glance has no semibold, so semibold is drawn medium. */
private fun style(token: ComposeStyle, color: ColorProvider, size: TextUnit = token.fontSize) = TextStyle(
    color = color,
    fontSize = size,
    fontWeight = when (token.fontWeight) {
        ComposeWeight.Bold -> FontWeight.Bold
        ComposeWeight.Normal, null -> FontWeight.Normal
        else -> FontWeight.Medium
    },
)

@Composable
private fun open(link: String): GlanceModifier {
    val context = LocalContext.current
    // As a notification's tap (TT-306): the open app takes the link in `onNewIntent` rather than a second copy of it.
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link)).setClass(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    return GlanceModifier.clickable(actionStartActivity(intent))
}

/** The widget's ground: the surface colour, the launcher's corner, and the tap that opens [link]. */
@Composable
private fun Ground(link: String, padding: Dp, content: @Composable () -> Unit) {
    Box(
        GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(WidgetColors.ground)
            .cornerRadius(28.dp)
            .then(open(link))
            .padding(padding),
    ) {
        content()
    }
}

/** The line's tile (the app's `LineTile`): its code in white on its colour. */
@Composable
private fun Tile(line: WidgetFile.TrainLine?, size: Dp = 20.dp) {
    line ?: return
    val rgb = GoLineColor.rgb(Line(line.id, line.name, line.colorHex))
    val color = rgb?.let { ColorProvider(Color(0xFF000000 or it.toLong())) } ?: WidgetColors.ink2
    Box(
        GlanceModifier.size(size).background(color).cornerRadius(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(line.id, style = style(TTFont.lineCodeTiny, ColorProvider(Color.White)), maxLines = 1)
    }
}

@Composable
private fun Glyph(resource: Int, color: ColorProvider, size: Dp) {
    Image(ImageProvider(resource), contentDescription = null, modifier = GlanceModifier.size(size), colorFilter = ColorFilter.tint(color))
}

@Composable
private fun Message(message: WidgetMessage, large: Boolean) {
    Column {
        Text(
            message.title,
            style = style(if (large) TTFont.widgetTitle else TTFont.headline, WidgetColors.ink, if (large) 24.sp else TTFont.headline.fontSize),
            maxLines = 2,
        )
        message.detail?.let {
            Spacer(GlanceModifier.height(4.dp))
            Text(it.plain, style = style(if (large) TTFont.widgetLabel else TTFont.footnote, WidgetColors.ink2), maxLines = 3)
        }
    }
}

/** "in 11 min", "now", the day or the time, as the right of a row says it. */
@Composable
private fun When(value: WidgetWhen, lead: Boolean, token: ComposeStyle) {
    val color = if (lead && (value is WidgetWhen.Countdown || value == WidgetWhen.Now)) WidgetColors.accent else WidgetColors.ink2
    Text(value.text, style = style(token, color), maxLines = 1)
}

// Next train, 2×2

@Composable
fun NextTrainView(content: NextTrainContent) {
    Ground(content.link, 14.dp) {
        Column(GlanceModifier.fillMaxSize()) {
            content.header?.let { SmallHeader(it) }
            when (val body = content.body) {
                is NextTrainContent.Body.Message -> {
                    Spacer(GlanceModifier.height(12.dp))
                    Message(body.message, large = false)
                }
                is NextTrainContent.Body.Train -> SmallTrain(body.train)
            }
        }
    }
}

@Composable
private fun SmallHeader(header: WidgetHeaderContent) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Tile(header.line)
        Spacer(GlanceModifier.width(8.dp))
        Text(LocalContext.current.getString(R.string.widget_to), style = style(TTFont.widgetTo, WidgetColors.ink2), maxLines = 1)
        Spacer(GlanceModifier.width(4.dp))
        Text(header.to, style = style(TTFont.widgetStation, WidgetColors.ink), maxLines = 1)
    }
}

@Composable
private fun ColumnScope.SmallTrain(train: NextTrainContent.Train) {
    val context = LocalContext.current
    if (train.isYourTrain) {
        Spacer(GlanceModifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Glyph(R.drawable.ic_widget_bell, WidgetColors.accent, 11.dp)
            Spacer(GlanceModifier.width(4.dp))
            Text(context.getString(R.string.widget_your_train), style = style(TTFont.widgetYourTrain, WidgetColors.accent))
        }
    } else {
        Spacer(GlanceModifier.height(14.dp))
    }
    Row(verticalAlignment = Alignment.Bottom) {
        Text(train.time.digits, style = style(TTFont.timeLead, WidgetColors.ink, 34.sp).copy(fontWeight = FontWeight.Bold), maxLines = 1)
        train.time.period?.let {
            Text(" $it", style = style(TTFont.widgetPeriod, WidgetColors.ink, 17.sp), maxLines = 1, modifier = GlanceModifier.padding(bottom = 4.dp))
        }
        if (train.isExpress) {
            Spacer(GlanceModifier.width(4.dp))
            Box(GlanceModifier.padding(bottom = 8.dp)) { Glyph(R.drawable.ic_widget_bolt, WidgetColors.accent, 14.dp) }
        }
    }
    // "in 11 min", "now", the day, or "Last train · 32 min" (the iPhone's words, without "in"), the widest line, a size
    // down so it never ends in dots.
    val words = listOfNotNull(
        if (train.isLastTrain) context.getString(R.string.widget_last_train) else null,
        when {
            train.isLeavingNow -> context.getString(R.string.widget_now)
            train.countdown != null && train.isLastTrain -> train.countdown
            train.countdown != null -> "${context.getString(R.string.widget_in)} ${train.countdown}"
            else -> train.day
        },
    ).joinToString(" · ")
    if (words.isNotEmpty()) {
        val color = if (train.countdown != null || train.isLeavingNow) WidgetColors.accent else WidgetColors.ink2
        Text(words, style = style(TTFont.widgetCountdown, color, if (train.isLastTrain) 15.sp else TTFont.widgetCountdown.fontSize), maxLines = 1)
    }
    Spacer(GlanceModifier.defaultWeight())
    train.footer?.let { footer ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            val label = when (footer.label) {
                NextTrainContent.Footer.Label.THEN -> R.string.widget_then
                NextTrainContent.Footer.Label.EARLIER -> R.string.widget_earlier
                NextTrainContent.Footer.Label.FIRST -> R.string.widget_first
            }
            Text(context.getString(label), style = style(TTFont.footnote, WidgetColors.ink2))
            Spacer(GlanceModifier.width(4.dp))
            Text(footer.time, style = style(TTFont.widgetFooterTime, WidgetColors.ink), maxLines = 1)
            footer.mark?.let {
                Spacer(GlanceModifier.width(3.dp))
                Glyph(
                    if (it == NextTrainContent.Footer.Mark.ALERT) R.drawable.ic_widget_bell else R.drawable.ic_widget_bolt,
                    WidgetColors.accent,
                    10.dp,
                )
            }
        }
    }
}

// Departures, 4×2

@Composable
fun DeparturesView(content: DeparturesContent) {
    Ground(content.link, 16.dp) {
        when (val body = content.body) {
            is DeparturesContent.Body.Message -> Column(GlanceModifier.fillMaxSize()) {
                content.header?.let { RouteHeader(it, isSaved = false, trailing = null) }
                Spacer(GlanceModifier.height(10.dp))
                Message(body.message, large = true)
            }
            is DeparturesContent.Body.Rows -> Column(GlanceModifier.fillMaxSize()) {
                MediumRow(body.first)
                Spacer(GlanceModifier.defaultWeight())
                Box(GlanceModifier.fillMaxWidth().height(1.dp).background(WidgetColors.hairline)) {}
                Spacer(GlanceModifier.defaultWeight())
                when (val second = body.second) {
                    is DeparturesContent.Second.Row -> MediumRow(second.row)
                    is DeparturesContent.Second.Next -> Later(R.string.widget_next, second.trains.map { it.time to it.link })
                    is DeparturesContent.Second.First -> Later(R.string.widget_first, listOf(second.train.time to second.train.link))
                    null -> Spacer(GlanceModifier.height(1.dp))
                }
            }
        }
    }
}

@Composable
private fun RouteHeader(header: WidgetHeaderContent, isSaved: Boolean, trailing: (@Composable () -> Unit)?) {
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Tile(header.line)
        Spacer(GlanceModifier.width(8.dp))
        Text("${header.from} → ${header.to}", style = style(TTFont.widgetStrong, WidgetColors.ink), maxLines = 1)
        if (isSaved) {
            Spacer(GlanceModifier.width(5.dp))
            Glyph(R.drawable.ic_widget_bell, WidgetColors.accent, 11.dp)
        }
        Spacer(GlanceModifier.defaultWeight())
        trailing?.invoke()
    }
}

@Composable
private fun MediumRow(row: DeparturesContent.Row) {
    Column(GlanceModifier.fillMaxWidth().then(open(row.link))) {
        RouteHeader(row.header, row.isSaved) { When(row.`when`, row.isLead, TTFont.widgetStrong) }
        Spacer(GlanceModifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Clock(row.time, TTFont.widgetTime, TTFont.widgetStrong)
            if (row.isExpress) {
                Spacer(GlanceModifier.width(4.dp))
                Box(GlanceModifier.padding(bottom = 6.dp)) { Glyph(R.drawable.ic_widget_bolt, WidgetColors.accent, 13.dp) }
            }
            val after = if (row.nextTimes.isEmpty()) "  → ${row.arrival}" else "  " + row.nextTimes.joinToString("  ")
            Text(after, style = style(TTFont.widgetRowArrival, WidgetColors.ink2), maxLines = 1, modifier = GlanceModifier.padding(bottom = 2.dp))
        }
    }
}

@Composable
private fun Clock(time: WidgetClock, digits: ComposeStyle, period: ComposeStyle) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(time.digits, style = style(digits, WidgetColors.ink), maxLines = 1)
        time.period?.let {
            Text(" $it", style = style(period, WidgetColors.ink), maxLines = 1, modifier = GlanceModifier.padding(bottom = 4.dp))
        }
    }
}

@Composable
private fun Later(label: Int, trains: List<Pair<String, String>>) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(LocalContext.current.getString(label), style = style(TTFont.subhead, WidgetColors.ink2, 14.sp))
        trains.forEach { (time, link) ->
            Spacer(GlanceModifier.width(10.dp))
            Text(time, style = style(TTFont.widgetStrong, WidgetColors.ink, 14.sp), maxLines = 1, modifier = open(link))
        }
    }
}

// The large, 4×4

@Composable
fun LargeView(content: LargeContent) {
    Ground(content.link, 16.dp) {
        when (val body = content.body) {
            is LargeContent.Body.Message -> Column(GlanceModifier.fillMaxSize()) {
                body.header?.let { RouteHeader(it, isSaved = false, trailing = null) }
                Spacer(GlanceModifier.height(10.dp))
                Message(body.message, large = true)
            }
            // Glance keeps at most ten children in a row or column: each section is a column of its own.
            is LargeContent.Body.Sections -> Column(GlanceModifier.fillMaxSize()) {
                if (body.title) {
                    Row(GlanceModifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Glyph(R.drawable.ic_widget_bell, WidgetColors.accent, 12.dp)
                        Spacer(GlanceModifier.width(6.dp))
                        Text(LocalContext.current.getString(R.string.widget_large_title), style = style(TTFont.widgetLargeTitle, WidgetColors.ink))
                    }
                }
                body.sections.forEachIndexed { index, section ->
                    Column(GlanceModifier.fillMaxWidth().padding(top = if (index > 0) 14.dp else 0.dp)) {
                        SectionHeader(section.header)
                        section.rows.forEach { LargeRow(it) }
                    }
                }
                body.more?.let { more ->
                    Spacer(GlanceModifier.defaultWeight())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(more.count, style = style(TTFont.widgetDays, WidgetColors.ink))
                        more.detail?.let {
                            Spacer(GlanceModifier.width(6.dp))
                            Text(it, style = style(TTFont.widgetDays, WidgetColors.ink2), maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(header: WidgetHeaderContent) {
    Row(GlanceModifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${header.from} ··· ${header.to}", style = style(TTFont.widgetRouteMarks, WidgetColors.ink2), maxLines = 1)
        Spacer(GlanceModifier.defaultWeight())
        Tile(header.line)
    }
}

@Composable
private fun LargeRow(row: LargeContent.Row) {
    Column(GlanceModifier.fillMaxWidth().padding(top = 8.dp).then(open(row.link))) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Clock(row.time, if (row.days == null) TTFont.widgetRouteTime else TTFont.widgetTime, TTFont.widgetStrong)
            if (row.isExpress) {
                Spacer(GlanceModifier.width(4.dp))
                Box(GlanceModifier.padding(bottom = 6.dp)) { Glyph(R.drawable.ic_widget_bolt, WidgetColors.accent, 12.dp) }
            }
            Text("  → ${row.arrival}", style = style(TTFont.widgetStrong, WidgetColors.ink2, 17.sp), maxLines = 1, modifier = GlanceModifier.padding(bottom = 2.dp))
            Spacer(GlanceModifier.defaultWeight())
            Box(GlanceModifier.padding(bottom = 3.dp)) { When(row.`when`, row.isLead, TTFont.subhead.copy(fontSize = 14.sp)) }
        }
        row.days?.let { days ->
            // Seven dots from Monday, lit in the accent (a one-day alert's own day a ring), then the words.
            Row(GlanceModifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(GlanceModifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    days.dots.forEach { dot ->
                        Box(GlanceModifier.padding(end = 3.dp)) {
                            Glyph(
                                if (dot == LargeContent.Days.Dot.RING) R.drawable.ic_widget_ring else R.drawable.ic_widget_dot,
                                if (dot == LargeContent.Days.Dot.OFF) WidgetColors.hairline else WidgetColors.accent,
                                7.dp,
                            )
                        }
                    }
                }
                Text(days.words, style = style(TTFont.widgetDays, WidgetColors.ink2), maxLines = 1)
            }
        }
    }
}
