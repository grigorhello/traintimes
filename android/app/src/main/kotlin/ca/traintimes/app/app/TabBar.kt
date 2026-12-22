package ca.traintimes.app.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.traintimes.app.R
import ca.traintimes.app.design.AppSymbol
import ca.traintimes.app.design.BellGlyph
import ca.traintimes.app.design.HapticMoment
import ca.traintimes.app.design.TTButton
import ca.traintimes.app.design.TTColor

/**
 * The tab bar (D164 (c), board 1): solid surface with a hairline top edge, each tab's glyph over its name, the selected
 * one in accent, no Material pill; a tap ticks (D100). My trains carries the red dot while notifications are off and a
 * switched-on alert cannot reach the rider (D58). Settings comes with TT-307.
 */
@Composable
fun TabBar(selected: Tab, onTab: (Tab) -> Unit, warns: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().background(TTColor.surface)) {
        Box(Modifier.fillMaxWidth().height(Dp.Hairline).background(TTColor.hairline))
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(BAR_HEIGHT)) {
            TabItem(Tab.SCHEDULE, stringResource(R.string.tab_schedule), selected, onTab, "tab.schedule") { tint ->
                AppSymbol(GLYPH, tint)
            }
            TabItem(Tab.ALERTS, stringResource(R.string.tab_alerts), selected, onTab, "tab.alerts", dot = if (warns) TTColor.cancelInk else null) { tint ->
                BellGlyph(tint, filled = true, modifier = Modifier.size(GLYPH))
            }
        }
    }
}

@Composable
private fun RowScope.TabItem(
    tab: Tab,
    label: String,
    selected: Tab,
    onTab: (Tab) -> Unit,
    tag: String,
    dot: Color? = null,
    glyph: @Composable (Color) -> Unit,
) {
    val isSelected = tab == selected
    val tint = if (isSelected) TTColor.accent else TTColor.inkSecondary
    TTButton(
        feel = HapticMoment.TAB,
        onClick = { onTab(tab) },
        pressScale = 1f,
        role = Role.Tab,
        modifier = Modifier.weight(1f).fillMaxHeight().testTag(tag).semantics { this.selected = isSelected },
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
            Box {
                glyph(tint)
                dot?.let { Box(Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-2).dp).size(9.dp).background(it, CircleShape)) }
            }
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = tint, maxLines = 1)
        }
    }
}

private val BAR_HEIGHT = 64.dp
private val GLYPH = 24.dp
