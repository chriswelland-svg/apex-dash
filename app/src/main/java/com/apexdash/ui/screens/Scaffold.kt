package com.apexdash.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apexdash.core.Fmt
import com.apexdash.core.engine.DashState
import com.apexdash.core.engine.GpsStatus
import com.apexdash.service.Banner
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.Dot
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.controlShape
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.u
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// DRIVING keeps its name in code (saved screen state refers to it); the rail shows it as METRICS.
enum class Tab(val label: String) {
    DRIVE("DRIVE"), G("G-FORCE"), DRIVING("METRICS"), TRACK("TRACK"), TIMERS("TIMERS"), LOG("LOG"), SETUP("SETUP")
}

@Composable
fun DashScaffold(
    tab: Tab,
    onTab: (Tab) -> Unit,
    state: DashState,
    clock: StateFlow<Long>,
    banner: Banner?,
    message: String?,
    content: @Composable () -> Unit,
) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize().background(p.bg)) {
        Row(Modifier.fillMaxSize()) {
            Rail(tab, onTab, state, clock)
            Box(Modifier.weight(1f).fillMaxHeight().padding(top = 12.u, bottom = 12.u, end = 12.u)) { content() }
        }
        AnimatedVisibility(
            visible = banner != null,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 20.u, start = 132.u),
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
        ) {
            // Keep showing the last banner while it animates out.
            val last = remember { arrayOfNulls<Banner>(1) }
            if (banner != null) last[0] = banner
            last[0]?.let { BannerCard(it) }
        }
        if (message != null) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 26.u, start = 132.u)
                    .clip(RoundedCornerShape(5.u))
                    .background(p.tileHi)
                    .border(1.u, p.tileBorder, RoundedCornerShape(5.u))
                    .padding(horizontal = 24.u, vertical = 14.u),
            ) { DText(message, 22f, color = p.text, weight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun Rail(tab: Tab, onTab: (Tab) -> Unit, state: DashState, clock: StateFlow<Long>) {
    val p = LocalPalette.current
    Column(
        Modifier.width(132.u).fillMaxHeight().padding(start = 12.u, end = 10.u, top = 14.u, bottom = 14.u),
    ) {
        Wordmark()
        VSpace(22f)
        Tab.entries.forEach { t ->
            RailButton(t.label, t == tab) { onTab(t) }
            VSpace(8f)
        }
        Spacer(Modifier.weight(1f))
        StatusBlock(state, clock)
    }
}

@Composable
private fun Wordmark() {
    val p = LocalPalette.current
    Column {
        DText("APEX", 38f, color = p.text, weight = FontWeight.ExtraBold, tracking = 0.1f)
        VSpace(6f)
        Row {
            Box(Modifier.width(18.u).height(4.u).background(p.ledLow))
            HSpace(3f)
            Box(Modifier.width(18.u).height(4.u).background(p.ledMid))
            HSpace(3f)
            Box(Modifier.width(18.u).height(4.u).background(p.ledHigh))
        }
    }
}

@Composable
private fun RailButton(label: String, selected: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = controlShape()
    Row(
        Modifier
            .fillMaxWidth()
            .height(62.u)
            .clip(shape)
            .background(if (selected) p.tileHi else Color.Transparent)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(5.u).fillMaxHeight().background(if (selected) p.accent else Color.Transparent))
        HSpace(12f)
        DText(label, 23f, color = if (selected) p.text else p.label, weight = FontWeight.Bold, tracking = 0.08f)
    }
}

@Composable
private fun StatusBlock(state: DashState, clock: StateFlow<Long>) {
    val p = LocalPalette.current
    val gps = state.gps
    val (gpsColor, gpsText) = when {
        state.demo -> p.blue to "DEMO"
        gps.status == GpsStatus.FIX -> p.green to (if (gps.hz >= 0.5) "GPS ${gps.hz.roundToInt()} HZ" else "GPS")
        gps.status == GpsStatus.SEARCHING -> p.amber to "SEARCHING"
        gps.status == GpsStatus.NO_PERMISSION -> p.red to "NO ACCESS"
        else -> p.red to "GPS OFF"
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(gpsColor, 10f)
            HSpace(8f)
            Label(gpsText, color = p.textDim, size = 15f)
        }
        VSpace(10f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(if (state.recording) p.red else p.faint, 10f)
            HSpace(8f)
            Label(if (state.recording) "REC ${Fmt.duration(state.trip.durationMs).removePrefix("0:")}" else "READY", color = p.textDim, size = 15f)
        }
        VSpace(14f)
        Clock(state, clock)
    }
}

@Composable
private fun Clock(state: DashState, clock: StateFlow<Long>) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val tick by clock.collectAsStateWithLifecycle()
    val is24 = remember { android.text.format.DateFormat.is24HourFormat(context) }
    // GPS time when we have it (head unit clocks drift); otherwise the system clock, refreshed each second.
    val now = remember(tick / 1000, state.utcMs) { if (state.utcMs > 0) state.utcMs else System.currentTimeMillis() }
    val time = SimpleDateFormat(if (is24) "H:mm" else "h:mm", Locale.US).format(Date(now))
    Row(verticalAlignment = Alignment.Bottom) {
        Numeric(time, 34f, color = p.text)
        if (!is24) {
            HSpace(4f)
            DText(SimpleDateFormat("a", Locale.US).format(Date(now)), 16f, Modifier.padding(bottom = 3.u), p.label, FontWeight.SemiBold)
        }
    }
}

@Composable
private fun BannerCard(b: Banner) {
    val p = LocalPalette.current
    val tone = when (b.tone) {
        Banner.Tone.BEST -> p.purple
        Banner.Tone.GOOD -> p.green
        Banner.Tone.BAD -> p.red
        Banner.Tone.NEUTRAL -> p.amber
    }
    val shape = RoundedCornerShape(6.u)
    Row(
        Modifier
            .clip(shape)
            .background(p.tileHi)
            .border(1.u, tone.copy(alpha = 0.6f), shape)
            .height(96.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(8.u).fillMaxHeight().background(tone))
        HSpace(22f)
        Column {
            Label(b.title, color = p.label, size = 18f)
            VSpace(6f)
            Numeric(b.value, 48f, color = p.text)
        }
        if (b.detail != null) {
            HSpace(28f)
            DText(b.detail, 30f, color = tone, weight = FontWeight.Bold, tracking = 0.06f)
        }
        HSpace(26f)
    }
}
