package com.apexdash.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember

/**
 * The start-up sweep, like an instrument cluster at ignition: LEDs, meters and needles run up to
 * full and back. [level] goes 0 -> 1 -> 0 (how far everything is swept); [phase] runs 0 -> 1 once
 * (used to send the G dot round the dial). Gauges blend towards full scale by [level].
 */
@Immutable
class Ignition(val level: Float, val phase: Float) {
    val active: Boolean get() = level > 0.001f

    companion object {
        val OFF = Ignition(0f, 1f)
        const val DURATION_MS = 1_800

        /** Up over the first 40%, a short hold at full, then back down. Smooth at both ends. */
        fun levelAt(phase: Float): Float = when {
            phase <= 0f || phase >= 1f -> 0f
            phase < 0.4f -> ease(phase / 0.4f)
            phase < 0.55f -> 1f
            else -> 1f - ease((phase - 0.55f) / 0.45f)
        }

        private fun ease(x: Float): Float = x * x * (3 - 2 * x)
    }
}

val LocalIgnition = compositionLocalOf { Ignition.OFF }

/**
 * Runs the sweep each time [trigger] goes up (0: not yet); between sweeps it's [Ignition.OFF].
 * A trigger that comes mid-sweep lets that sweep carry on rather than starting it again.
 */
@Composable
fun rememberIgnition(trigger: Int): Ignition {
    val phase = remember { Animatable(if (trigger > 0) 0f else 1f) }
    LaunchedEffect(trigger) {
        if (trigger <= 0) return@LaunchedEffect
        if (phase.value >= 1f) phase.snapTo(0f)
        val left = ((1f - phase.value) * Ignition.DURATION_MS).toInt()
        phase.animateTo(1f, tween(left, easing = LinearEasing))
    }
    val p = phase.value
    return if (p >= 1f) Ignition.OFF else Ignition(Ignition.levelAt(p), p)
}
