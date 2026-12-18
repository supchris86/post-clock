package com.williamsfyi.clock.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import java.time.Instant
import java.time.ZoneId

/** Phone time in ms, ticking every frame (for clocks that sweep) or every second. */
@Composable
fun rememberNow(smooth: Boolean = false): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(smooth) {
        while (true) {
            if (smooth) withFrameMillis { now = System.currentTimeMillis() }
            else {
                now = System.currentTimeMillis()
                kotlinx.coroutines.delay(1000 - now % 1000)
            }
        }
    }
    return now
}

/**
 * Clock's face, as on clock.williamsfyi.com: a railway-style dial in a soft metal rim, bold black hour bars and
 * minute ticks, tapered black hands and a thin red seconds hand. [night] gives the dark face the world clock uses
 * between 6 PM and 6 AM.
 */
@Composable
fun RailwayClock(time: Long, zone: ZoneId, size: Dp, modifier: Modifier = Modifier, night: Boolean = false, seconds: Boolean = true, sweep: Boolean = true) {
    Canvas(modifier.size(size)) { drawRailway(time, zone, night, seconds, sweep) }
}

fun DrawScope.drawRailway(time: Long, zone: ZoneId, night: Boolean, showSeconds: Boolean, sweep: Boolean) {
    val t = Instant.ofEpochMilli(time).atZone(zone)
    val ms = t.nano / 1_000_000
    val sec = t.second + if (sweep) ms / 1000f else 0f
    val min = t.minute + sec / 60f
    val hour = (t.hour % 12) + min / 60f
    val ink = if (night) ClockColors.nightInk else ClockColors.ink
    val u = size.minDimension / 100f
    translate(size.width / 2f, size.height / 2f) {
        scale(u, u, pivot = Offset.Zero) {
            drawCircle(Brush.verticalGradient(if (night) ClockColors.nightRim else ClockColors.faceRim, startY = -44f, endY = 44f), radius = 44f, center = Offset.Zero)
            drawCircle(if (night) ClockColors.nightFace else ClockColors.face, radius = 40.5f, center = Offset.Zero)
            for (i in 0 until 60) {
                rotate(i * 6f, pivot = Offset.Zero) {
                    if (i % 5 == 0) drawRect(ink, topLeft = Offset(-1.3f, -39f), size = androidx.compose.ui.geometry.Size(2.6f, 9f))
                    else drawRect(ink, topLeft = Offset(-0.5f, -39f), size = androidx.compose.ui.geometry.Size(1f, 3.2f))
                }
            }
            rotate(hour * 30f, pivot = Offset.Zero) { drawPath(hand(-2.4f, 6f, -1.8f, -23f), ink) }
            rotate(min * 6f, pivot = Offset.Zero) { drawPath(hand(-1.9f, 7f, -1.3f, -34f), ink) }
            if (showSeconds) rotate(sec * 6f, pivot = Offset.Zero) { drawPath(hand(-0.55f, 11f, -0.45f, -35f), ClockColors.seconds) }
            drawCircle(ink, radius = 2.2f, center = Offset.Zero)
            if (showSeconds) drawCircle(ClockColors.seconds, radius = 1f, center = Offset.Zero)
        }
    }
}

/** A tapered hand from (x0, y0) at the hub to (x1, y1) at the tip, mirrored. */
private fun hand(x0: Float, y0: Float, x1: Float, y1: Float) = Path().apply {
    moveTo(x0, y0); lineTo(x1, y1); lineTo(-x1, y1); lineTo(-x0, y0); close()
}

/** True between 6 PM and 6 AM in [zone]. */
fun isNight(time: Long, zone: ZoneId): Boolean = Instant.ofEpochMilli(time).atZone(zone).hour.let { it < 6 || it >= 18 }

@Suppress("unused")
private val transparent = Color.Transparent
