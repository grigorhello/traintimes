package ca.traintimes.app.welcome

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.LinearOutSlowInEasing
import ca.traintimes.app.design.TTColor

/**
 * Bloom over Schedule on a cold start with a saved route (the iPhone's `LaunchSplash`, TT-206; after Android's own
 * splash, D164): the lines draw out of the mark with their tiles, then fold back as the mark fades and Schedule shows.
 * `onFold` comes as the mark begins to fade, `onFinish` once it has gone.
 */
@Composable
fun LaunchSplash(
    timing: LaunchMotion.Timing,
    onFold: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
    onBloomPlayed: () -> Unit = {},
) {
    // Seconds into Bloom, then seconds into the fold.
    var bloomT by remember { mutableDoubleStateOf(0.0) }
    var foldT by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (bloomT * 1000 < timing.bloomMs) bloomT = (withFrameNanos { it } - start) / 1e9
        onBloomPlayed()
        val foldStart = withFrameNanos { it }
        var folded = false
        while (true) {
            val t = (withFrameNanos { it } - foldStart) / 1e9
            foldT = t
            // Schedule's entrance starts as the mark begins to fade, when it can first be seen.
            if (!folded && t >= timing.markFadeDelay) {
                folded = true
                onFold()
            }
            if (t * 1000 >= timing.foldTotalMs) break
        }
        onFinish()
    }
    val fold = foldT
    val pose = if (fold == null) BloomPose.at(bloomT, timing) else BloomPose.folding(fold, timing)
    val gone = fold?.let { LaunchMotion.span(it, timing.markFadeDelay, timing.markFadeDuration, LinearOutSlowInEasing) } ?: 0f
    BoxWithConstraints(modifier.fillMaxSize().graphicsLayer { alpha = 1 - gone }.background(TTColor.canvas)) {
        BloomStage(layout = WelcomeLayout(maxWidth.value, maxHeight.value), pose = pose, drawsTiles = true)
    }
}
