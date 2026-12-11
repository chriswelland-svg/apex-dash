package com.apexdash.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import com.apexdash.data.CustomProfile
import com.apexdash.data.DriveProfile
import com.apexdash.data.DriveProfiles
import com.apexdash.data.WidgetGrid
import com.apexdash.data.WidgetType
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.controlShape
import com.apexdash.ui.components.panel
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.Palette
import com.apexdash.ui.theme.u
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * The DRIVE tab: whichever profile is selected, sliding sideways when it changes (the way the
 * swipe or step went), with the profile's name flashing up for a moment. Nothing on the dash
 * itself switches profiles, so each page stays as clean as its own screen.
 */
@Composable
fun DriveProfileTab(
    profileId: String,
    direction: Int,
    swipe: Boolean,
    onSwipe: (Int) -> Unit,
    flashTrigger: Int,
    flashName: String,
    count: Int,
    index: Int,
    page: @Composable (String) -> Unit,
) {
    Box(Modifier.fillMaxSize().profileSwipe(swipe, onSwipe)) {
        AnimatedContent(
            targetState = profileId,
            transitionSpec = {
                val dir = if (direction < 0) -1 else 1
                (slideInHorizontally(tween(240)) { it * dir / 8 } + fadeIn(tween(240))) togetherWith
                    (slideOutHorizontally(tween(200)) { -it * dir / 8 } + fadeOut(tween(160)))
            },
            label = "profile",
        ) { id -> page(id) }
        ProfileFlash(flashTrigger, flashName, count, index)
    }
}

/**
 * Sideways swipe anywhere on the dash: +1 for the next profile (swipe left), -1 for the previous.
 * It only watches the touch until it's clearly a horizontal swipe, so taps on buttons still work;
 * once it fires, the rest of that touch is used up so it can't also press a button.
 */
@Composable
fun Modifier.profileSwipe(enabled: Boolean, onSwipe: (Int) -> Unit): Modifier {
    val callback by rememberUpdatedState(onSwipe)
    if (!enabled) return this
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val threshold = size.width * SWIPE_FRACTION
            var fired = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (fired) change.consume()
                if (!change.pressed) break
                val dx = change.position.x - down.position.x
                val dy = change.position.y - down.position.y
                if (!fired && abs(dx) > threshold && abs(dx) > abs(dy) * 2f) {
                    fired = true
                    change.consume()
                    callback(if (dx < 0) 1 else -1)
                }
            }
        }
    }
}

/** How far (as a share of the dash's width) a finger must travel sideways to count as a swipe. */
private const val SWIPE_FRACTION = 0.12f

/** One dot per profile, the current one lit in the skin's highlight colour. */
@Composable
fun ProfileDots(count: Int, current: Int, size: Float) {
    val p = LocalPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy((size * 0.75f).u)) {
        repeat(count) { i ->
            Box(Modifier.width(size.u).height(size.u).clip(RoundedCornerShape(50)).background(if (i == current) p.accent else p.label.copy(alpha = 0.35f)))
        }
    }
}

/** The profile's name, big in the middle of the dash for under a second after a switch. */
@Composable
fun ProfileFlash(trigger: Int, name: String, count: Int, index: Int, forceVisible: Boolean = false) {
    val p = LocalPalette.current
    var visible by remember { mutableStateOf(forceVisible) }
    // Only flash for switches made while this is showing, not when coming back to DRIVE.
    val shownAt = remember { trigger }
    LaunchedEffect(trigger) {
        if (trigger > 0 && trigger != shownAt) {
            visible = true
            delay(FLASH_MS)
            visible = false
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AnimatedVisibility(visible, enter = fadeIn(tween(110)) + scaleIn(tween(160), initialScale = 0.94f), exit = fadeOut(tween(320))) {
            Column(
                Modifier.panel(borderColor = p.accent).padding(horizontal = 44.u, vertical = 22.u),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                DText(name, 64f, color = p.text, weight = FontWeight.ExtraBold, tracking = 0.12f)
                if (count > 1) {
                    VSpace(14f)
                    ProfileDots(count, index, 12f)
                }
            }
        }
    }
}

private const val FLASH_MS = 900L

/**
 * Holding DRIVE opens this beside the rail: every page with a sketch of its layout, drawn from its
 * actual widgets, and an EDIT button. Tap one to jump to it; tap anywhere else (or Back) to close.
 */
@Composable
fun ProfileMenu(
    profiles: List<DriveProfile>,
    currentId: String,
    swipe: Boolean,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
    pages: List<CustomProfile>,
    onEdit: (String) -> Unit,
) {
    val p = LocalPalette.current
    val current = DriveProfiles.indexOf(profiles, currentId)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
    ) {
        Column(
            Modifier
                .padding(start = 138.u, top = 64.u)
                .width(560.u)
                .panel(borderColor = p.accent)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(horizontal = 14.u, vertical = 14.u),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.u), verticalAlignment = Alignment.CenterVertically) {
                Label("DRIVE PROFILES", Modifier.weight(1f), size = 16f)
                Label("${current + 1} OF ${profiles.size}", color = p.textDim, size = 15f)
            }
            VSpace(10f)
            profiles.forEachIndexed { i, profile ->
                if (i > 0) VSpace(8f)
                ProfileRow(profile, i == current, pages.firstOrNull { it.id == profile.id }, { onEdit(profile.id) }) { onPick(profile.id) }
            }
            VSpace(12f)
            DText(
                if (swipe) "Tap DRIVE to step through them, or swipe the dash." else "Tap DRIVE to step through them.",
                17f, Modifier.padding(horizontal = 4.u), p.textDim, FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun ProfileRow(profile: DriveProfile, selected: Boolean, page: CustomProfile?, onEdit: () -> Unit, onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = controlShape()
    Row(
        Modifier
            .fillMaxWidth()
            .height(80.u)
            .clip(shape)
            .background(if (selected) p.tileHi else Color.Transparent)
            .border(if (selected) 2.u else 1.u, if (selected) p.accent else p.tileBorder, shape)
            .clickable(onClick = onClick)
            .padding(start = 14.u, end = 10.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val sketch = if (selected) p.accent else p.label
        Canvas(Modifier.width(96.u).height(56.u)) {
            if (page != null) layoutSketch(page, sketch, p)
        }
        HSpace(16f)
        Column(Modifier.weight(1f)) {
            DText(profile.name, 26f, color = if (selected) p.text else p.textDim, weight = FontWeight.Bold, tracking = 0.06f)
            VSpace(4f)
            DText(profile.summary, 16f, color = p.textDim, weight = FontWeight.Medium)
        }
        if (selected) {
            Label("SHOWING", color = p.accent, size = 14f)
            HSpace(10f)
        }
        Box(
            Modifier
                .height(52.u)
                .clip(shape)
                .background(p.tileHi)
                .border(1.u, p.accent, shape)
                .clickable(onClick = onEdit)
                .padding(horizontal = 16.u),
            contentAlignment = Alignment.Center,
        ) { DText("EDIT", 19f, color = p.accent, weight = FontWeight.Bold, tracking = 0.08f) }
    }
}

/**
 * A thumbnail of a page: its LED strip, if it has one, and each widget as a box, with the G ball as
 * a circle, speed as a block and an LED bar lit.
 */
private fun DrawScope.layoutSketch(page: CustomProfile, ink: Color, p: Palette) {
    val inset = size.height / 40f
    val outline = p.label.copy(alpha = 0.55f)
    val r = CornerRadius(size.height / 24f)
    val top = if (page.leds) size.height * 0.12f else 0f
    if (page.leds) {
        drawRoundRect(ink.copy(alpha = 0.8f), Offset(0f, 0f), Size(size.width * 0.55f, size.height * 0.06f), r)
        drawRoundRect(outline, Offset(size.width * 0.57f, 0f), Size(size.width * 0.43f, size.height * 0.06f), r)
    }
    val cw = size.width / WidgetGrid.COLS
    val ch = (size.height - top) / WidgetGrid.ROWS
    for (w in page.widgets) {
        val x = w.col * cw + inset
        val y = top + w.row * ch + inset
        val ww = w.w * cw - 2 * inset
        val hh = w.h * ch - 2 * inset
        when (w.type) {
            WidgetType.LED_BAR -> drawRoundRect(ink.copy(alpha = 0.8f), Offset(x, y + hh * 0.3f), Size(ww, hh * 0.4f), r)
            else -> drawRoundRect(outline, Offset(x, y), Size(ww, hh), r, style = Stroke(inset * 1.5f))
        }
        when (w.type) {
            WidgetType.G_BALL -> drawCircle(ink, minOf(ww, hh) * 0.36f, Offset(x + ww / 2, y + hh / 2), style = Stroke(inset * 2f))
            WidgetType.SPEED -> drawRoundRect(ink, Offset(x + ww * 0.28f, y + hh * 0.3f), Size(ww * 0.44f, hh * 0.4f), r)
            else -> Unit
        }
    }
}
