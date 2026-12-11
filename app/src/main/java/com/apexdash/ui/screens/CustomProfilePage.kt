package com.apexdash.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import com.apexdash.data.CustomLayouts
import com.apexdash.data.CustomProfile
import com.apexdash.data.PlacedWidget
import com.apexdash.data.WidgetCategory
import com.apexdash.data.WidgetGrid
import com.apexdash.data.WidgetType
import com.apexdash.ui.components.ButtonStyle
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.DashButton
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.LedBar
import com.apexdash.ui.components.LocalMotionFps
import com.apexdash.ui.components.Segmented
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.controlShape
import com.apexdash.ui.components.dashStyle
import com.apexdash.ui.components.panel
import com.apexdash.ui.theme.LocalDims
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.u
import kotlin.math.min
import kotlin.math.roundToInt

/** Cell positions in pixels for the 12 x 6 grid filling a [w] x [h] area. */
private class GridGeometry(w: Float, h: Float, val gap: Float) {
    val cw = (w - gap * (WidgetGrid.COLS - 1)) / WidgetGrid.COLS
    val ch = (h - gap * (WidgetGrid.ROWS - 1)) / WidgetGrid.ROWS
    val stepX = cw + gap
    val stepY = ch + gap

    fun rect(p: PlacedWidget) = Rect(p.col * stepX, p.row * stepY, p.col * stepX + p.w * cw + (p.w - 1) * gap, p.row * stepY + p.h * ch + (p.h - 1) * gap)

    fun cell(c: Int, r: Int) = Rect(c * stepX, r * stepY, c * stepX + cw, r * stepY + ch)
}

private enum class DragMode { MOVE, RESIZE }

/** What a drag in progress would do, for drawing it live. */
private class DragPreview(
    val id: Int,
    val mode: DragMode,
    val dx: Float,
    val dy: Float,
    val drop: WidgetGrid.Drop? = null,
    /** Where a moved widget would land (shown red when it can't). */
    val target: PlacedWidget? = null,
    val resized: PlacedWidget? = null,
)

private fun handleRect(r: Rect, size: Float) = Rect(r.right - size, r.bottom - size, r.right, r.bottom)
private fun chipCenter(r: Rect, radius: Float) = Offset(r.right - radius * 1.5f, r.top + radius * 1.5f)

/**
 * A DRIVE page: its widgets on the 12 x 6 grid, under a thin LED strip if it has one. Hold anywhere
 * on it to start editing. While [editing], a faint grid shows, every widget gets a dashed outline, and:
 * - drag a widget to move it; it snaps to the grid, the drop spot outlined orange (or red if it
 *   won't fit), and dropping it on another widget swaps the two when both fit;
 * - tap a widget to select it, then drag its orange corner to resize it (live, cell by cell) or
 *   tap its red cross to remove it.
 * Every change goes through [onLayout]; nothing can end up overlapping or off the edge.
 */
@Composable
fun CustomProfilePage(
    profile: CustomProfile,
    ctx: WidgetContext,
    editing: Boolean,
    selected: Int?,
    onSelect: (Int?) -> Unit,
    onLayout: (List<PlacedWidget>) -> Unit,
    onHold: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().then(if (editing) Modifier else Modifier.holdToEdit(onHold))) {
        if (profile.leds) {
            LedBar(ledLevel(ctx), Modifier.fillMaxWidth().height(LED_STRIP.u))
            VSpace(GRID_GAP)
        }
        WidgetGridArea(profile, ctx, editing, selected, onSelect, onLayout)
    }
}

/** How tall a page's LED strip is, as on the fixed screens before 2.0. */
private const val LED_STRIP = 18f

@Composable
private fun ColumnScope.WidgetGridArea(
    profile: CustomProfile,
    ctx: WidgetContext,
    editing: Boolean,
    selected: Int?,
    onSelect: (Int?) -> Unit,
    onLayout: (List<PlacedWidget>) -> Unit,
) {
    val p = LocalPalette.current
    val density = LocalDensity.current
    var drag by remember(profile.id) { mutableStateOf<DragPreview?>(null) }
    val gapDp = GRID_GAP.u
    val handleDp = 44.u
    val chipDp = 19.u
    val strokeDp = 2.u
    val cornerDp = 7.u
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val geo = with(density) { GridGeometry(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(), gapDp.toPx()) }
        val widgets = profile.widgets
        val d = drag

        if (editing) {
            // The grid shows only in free cells (and where a lifted widget came from), marking
            // where things can go without cluttering the widgets themselves.
            val occupied = BooleanArray(WidgetGrid.COLS * WidgetGrid.ROWS)
            for (w in widgets) {
                if (d != null && d.mode == DragMode.MOVE && d.id == w.id) continue
                val shown = if (d != null && d.mode == DragMode.RESIZE && d.id == w.id) d.resized ?: w else w
                for (r in shown.row until shown.bottom) for (c in shown.col until shown.right) occupied[r * WidgetGrid.COLS + c] = true
            }
            Canvas(Modifier.fillMaxSize()) {
                val corner = CornerRadius(cornerDp.toPx())
                for (r in 0 until WidgetGrid.ROWS) for (c in 0 until WidgetGrid.COLS) {
                    if (occupied[r * WidgetGrid.COLS + c]) continue
                    val cell = geo.cell(c, r)
                    drawRoundRect(p.faint.copy(alpha = 0.55f), cell.topLeft, cell.size, corner)
                }
            }
        }

        for (w in widgets) {
            key(w.id) {
                val shown = if (d != null && d.mode == DragMode.RESIZE && d.id == w.id) d.resized ?: w else w
                val r = geo.rect(shown)
                val lifted = d != null && d.mode == DragMode.MOVE && d.id == w.id
                val tx = if (lifted) d!!.dx else 0f
                val ty = if (lifted) d!!.dy else 0f
                Box(
                    Modifier
                        .offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
                        .size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() })
                        .zIndex(if (lifted) 2f else 0f)
                        .graphicsLayer {
                            translationX = tx
                            translationY = ty
                            if (lifted) {
                                scaleX = 1.03f
                                scaleY = 1.03f
                                alpha = 0.9f
                            }
                        },
                ) { DashWidget(w.type, ctx, Modifier.fillMaxSize()) }
            }
        }

        if (editing) {
            if (widgets.isEmpty()) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    DText("An empty page", 40f, color = p.text)
                    VSpace(10f)
                    DText("Tap + ADD on the left to put your first widget here.", 22f, color = p.textDim, weight = FontWeight.Medium)
                }
            }
            Canvas(Modifier.fillMaxSize().zIndex(1f)) { drawEditChrome(widgets, selected, d, geo, strokeDp.toPx(), cornerDp.toPx(), handleDp.toPx(), chipDp.toPx(), p) }
            EditGestures(widgets, selected, geo, handleDp, chipDp, onSelect, onLayout) { drag = it }
        }
    }
}

/** Dashed outlines, the selected widget's handle and cross, and where a drag would land. */
private fun DrawScope.drawEditChrome(
    widgets: List<PlacedWidget>,
    selected: Int?,
    d: DragPreview?,
    geo: GridGeometry,
    sw: Float,
    cornerPx: Float,
    hs: Float,
    cr: Float,
    p: com.apexdash.ui.theme.Palette,
) {
    val corner = CornerRadius(cornerPx)
    val dash = PathEffect.dashPathEffect(floatArrayOf(sw * 5f, sw * 3.5f))
    fun ghost(r: Rect, color: Color, dashed: Boolean = false) {
        drawRoundRect(color.copy(alpha = 0.14f), r.topLeft, r.size, corner)
        drawRoundRect(color, r.topLeft, r.size, corner, style = Stroke(sw * 1.6f, pathEffect = if (dashed) dash else null))
    }
    for (w in widgets) {
        if (w.id == selected || (d != null && d.id == w.id)) continue
        val r = geo.rect(w)
        drawRoundRect(p.label.copy(alpha = 0.8f), r.topLeft, r.size, corner, style = Stroke(sw, pathEffect = dash))
    }
    if (d != null && d.mode == DragMode.MOVE) {
        when (val drop = d.drop) {
            is WidgetGrid.Drop.Move -> ghost(geo.rect(drop.moved), p.accent)
            is WidgetGrid.Drop.Swap -> {
                ghost(geo.rect(drop.moved), p.accent)
                ghost(geo.rect(drop.other), p.accent, dashed = true)
            }
            else -> d.target?.let { ghost(geo.rect(it), p.red) }
        }
        return
    }
    val sel = widgets.firstOrNull { it.id == selected } ?: return
    val shown = if (d != null && d.mode == DragMode.RESIZE && d.id == sel.id) d.resized ?: sel else sel
    val r = geo.rect(shown)
    drawRoundRect(p.accent, r.topLeft, r.size, corner, style = Stroke(sw * 1.8f))
    // Resize grip in the bottom-right corner.
    val hr = handleRect(r, hs)
    drawRoundRect(p.accent, hr.topLeft, hr.size, CornerRadius(hs * 0.28f))
    for (k in 1..3) {
        val o = hs * 0.2f * k
        drawLine(p.onAccent, Offset(hr.right - hs * 0.14f - o, hr.bottom - hs * 0.14f), Offset(hr.right - hs * 0.14f, hr.bottom - hs * 0.14f - o), sw * 1.1f, StrokeCap.Round)
    }
    // Remove cross in the top-right corner.
    val cc = chipCenter(r, cr)
    drawCircle(p.tileHi, cr, cc)
    drawCircle(p.red, cr, cc, style = Stroke(sw * 1.2f))
    val x = cr * 0.42f
    drawLine(p.red, cc + Offset(-x, -x), cc + Offset(x, x), sw * 1.4f, StrokeCap.Round)
    drawLine(p.red, cc + Offset(-x, x), cc + Offset(x, -x), sw * 1.4f, StrokeCap.Round)
}

/** All the touch handling while editing; the widgets underneath don't respond until DONE. */
@Composable
private fun EditGestures(
    widgets: List<PlacedWidget>,
    selected: Int?,
    geo: GridGeometry,
    handleDp: androidx.compose.ui.unit.Dp,
    chipDp: androidx.compose.ui.unit.Dp,
    onSelect: (Int?) -> Unit,
    onLayout: (List<PlacedWidget>) -> Unit,
    onDrag: (DragPreview?) -> Unit,
) {
    val currentWidgets by rememberUpdatedState(widgets)
    val currentSelected by rememberUpdatedState(selected)
    val currentGeo by rememberUpdatedState(geo)
    val select by rememberUpdatedState(onSelect)
    val commit by rememberUpdatedState(onLayout)
    val preview by rememberUpdatedState(onDrag)
    Box(
        Modifier.fillMaxSize().zIndex(3f).pointerInput(Unit) {
            val hs = handleDp.toPx()
            val cr = chipDp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                val ws = currentWidgets
                val g = currentGeo
                val pos = down.position
                val sel = ws.firstOrNull { it.id == currentSelected }
                if (sel != null && (pos - chipCenter(g.rect(sel), cr)).getDistance() <= cr * 1.7f) {
                    down.consume()
                    if (waitForUpOrCancellation() != null) {
                        select(null)
                        commit(WidgetGrid.remove(ws, sel.id))
                    }
                    return@awaitEachGesture
                }
                val onHandle = sel != null && handleRect(g.rect(sel), hs).inflate(hs * 0.35f).contains(pos)
                val target = if (onHandle) sel else ws.lastOrNull { g.rect(it).contains(pos) }
                if (target == null) {
                    select(null)
                    return@awaitEachGesture
                }
                if (target.id != currentSelected) select(target.id)
                val mode = if (onHandle) DragMode.RESIZE else DragMode.MOVE
                var moved = false
                var last: DragPreview? = null
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val delta = change.position - pos
                    if (!moved && delta.getDistance() > viewConfiguration.touchSlop) moved = true
                    if (!moved) continue
                    change.consume()
                    val dc = (delta.x / g.stepX).roundToInt()
                    val dr = (delta.y / g.stepY).roundToInt()
                    last = if (mode == DragMode.MOVE) {
                        val landing = target.copy(
                            col = (target.col + dc).coerceIn(0, WidgetGrid.COLS - target.w),
                            row = (target.row + dr).coerceIn(0, WidgetGrid.ROWS - target.h),
                        )
                        DragPreview(target.id, mode, delta.x, delta.y, drop = WidgetGrid.planMove(ws, target.id, target.col + dc, target.row + dr), target = landing)
                    } else {
                        DragPreview(target.id, mode, delta.x, delta.y, resized = WidgetGrid.planResize(ws, target.id, target.w + dc, target.h + dr))
                    }
                    preview(last)
                }
                preview(null)
                val fin = last ?: return@awaitEachGesture
                if (fin.mode == DragMode.MOVE) {
                    val drop = fin.drop
                    if (drop != null && drop != WidgetGrid.Drop.Blocked) commit(WidgetGrid.apply(ws, drop))
                } else {
                    fin.resized?.let { nw -> commit(ws.map { if (it.id == nw.id) nw else it }) }
                }
            }
        },
    )
}

/**
 * Holding a finger still on a custom page (a little longer than a normal long press) starts
 * editing. It only watches; taps, buttons and swipes underneath work as usual. Once it fires, the
 * rest of that touch is used up so nothing underneath is pressed too.
 */
@Composable
private fun Modifier.holdToEdit(onHold: () -> Unit): Modifier {
    val callback by rememberUpdatedState(onHold)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val slop = viewConfiguration.touchSlop
            val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis + HOLD_EXTRA_MS) {
                var done = false
                while (!done) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val c = e.changes.firstOrNull { it.id == down.id }
                    if (c == null || !c.pressed || (c.position - down.position).getDistance() > slop) done = true
                }
                true
            }
            if (released == null) {
                callback()
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val c = e.changes.firstOrNull { it.id == down.id } ?: break
                    c.consume()
                    if (!c.pressed) break
                }
            }
        }
    }
}

private const val HOLD_EXTRA_MS = 300L

/**
 * While editing, the rail becomes the editing toolbar: big buttons where the tabs were, so the
 * page itself stays exactly as it looks when driving. LEDS puts the thin LED strip across the top
 * of the page, or takes it away.
 */
@Composable
fun ColumnScope.EditRail(
    name: String,
    canUndo: Boolean,
    leds: Boolean,
    onAdd: () -> Unit,
    onUndo: () -> Unit,
    onLeds: () -> Unit,
    onRename: () -> Unit,
    onReset: () -> Unit,
    onDone: () -> Unit,
) {
    val p = LocalPalette.current
    Label("EDITING", color = p.accent, size = 15f)
    VSpace(4f)
    // A long single word shrinks to fit the rail rather than breaking in two.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val longest = name.split(' ').maxOf { it.length }.coerceAtLeast(1)
        DText(name, min(21f, maxWidth.value / LocalDims.current.scale / (longest * 0.56f)), color = p.text, weight = FontWeight.Bold, maxLines = 2)
    }
    VSpace(16f)
    RailAction("+ ADD", onAdd, accentText = true)
    VSpace(8f)
    RailAction("UNDO", onUndo, enabled = canUndo)
    VSpace(8f)
    RailAction(if (leds) "LEDS ON" else "LEDS OFF", onLeds, accentText = leds, size = 18f)
    VSpace(8f)
    RailAction("NAME", onRename)
    VSpace(8f)
    RailAction("RESET", onReset)
    Spacer(Modifier.weight(1f))
    RailAction("DONE", onDone, filled = true)
}

@Composable
private fun RailAction(label: String, onClick: () -> Unit, enabled: Boolean = true, filled: Boolean = false, accentText: Boolean = false, size: Float = 21f) {
    val p = LocalPalette.current
    val shape = controlShape()
    Box(
        Modifier
            .fillMaxWidth()
            .height(58.u)
            .clip(shape)
            .background(if (filled) p.accent else p.tileHi)
            .border(1.u, if (filled) p.accent else p.tileBorder, shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        DText(
            label, size, weight = FontWeight.Bold, tracking = 0.08f,
            color = when {
                filled -> p.onAccent
                !enabled -> p.faint
                accentText -> p.accent
                else -> p.text
            },
        )
    }
}

/** Every widget as a live miniature at its usual size. Tap one to add it to the page. [startAt] scrolls to one, for the renders. */
@Composable
fun WidgetLibrary(ctx: WidgetContext, onPick: (WidgetType) -> Unit, onClose: () -> Unit, initial: WidgetCategory = WidgetCategory.G_FORCE, startAt: Int = 0) {
    val p = LocalPalette.current
    var category by rememberSaveable { mutableStateOf(initial) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
    ) {
        Column(
            Modifier
                .padding(start = 144.u, top = 18.u, end = 18.u, bottom = 18.u)
                .fillMaxSize()
                .panel(borderColor = p.accent)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(18.u),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    DText("Add a widget", 34f, color = p.text)
                    VSpace(6f)
                    DText("It goes in the first space that fits. Then drag it into place and pull its corner to resize it.", 19f, color = p.textDim, weight = FontWeight.Medium)
                }
                DashButton("CLOSE", onClose, style = ButtonStyle.GHOST, height = 54f)
            }
            VSpace(14f)
            // One tab per kind of widget, so the list stays short enough to take in at a glance.
            Segmented(
                WidgetCategory.entries.map { it.title }, category.ordinal, { category = WidgetCategory.entries[it] },
                Modifier.fillMaxWidth(), height = 56f, size = 19f,
            )
            VSpace(14f)
            key(category) {
                LazyVerticalGrid(
                    GridCells.Fixed(4),
                    Modifier.weight(1f),
                    state = rememberLazyGridState(if (category == initial) startAt else 0),
                    horizontalArrangement = Arrangement.spacedBy(10.u),
                    verticalArrangement = Arrangement.spacedBy(10.u),
                ) {
                    items(WidgetType.offered(category), key = { it.name }) { type ->
                        // Several moving gauges can be on show at once here: slower frames keep the list smooth.
                        CompositionLocalProvider(LocalMotionFps provides 12, LocalWidgetSample provides true) { WidgetCard(type, ctx) { onPick(type) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetCard(type: WidgetType, ctx: WidgetContext, onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = controlShape()
    Column(
        Modifier
            .clip(shape)
            .background(p.tileHi)
            .border(1.u, p.tileBorder, shape)
            .clickable(onClick = onClick)
            .padding(10.u),
    ) {
        WidgetMiniature(type, ctx, Modifier.fillMaxWidth().height(116.u).clip(RoundedCornerShape(4.u)).background(p.bg))
        VSpace(10f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            DText(type.title, 21f, Modifier.weight(1f), p.text, FontWeight.Bold, tracking = 0.04f)
            if (type.isNew) Label("NEW", color = p.accent, size = 14f)
        }
        VSpace(3f)
        DText(type.summary, 16f, color = p.textDim, weight = FontWeight.Medium)
    }
}

/**
 * Typing a short name: a custom profile's (in capitals, as it shows on the dash), or yours for the
 * greeting (as typed, so the voice reads it as a name). The head unit's keyboard opens straight away.
 */
@Composable
fun RenameDialog(
    current: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    title: String = "Name this profile",
    hint: String = "Up to ${CustomLayouts.MAX_NAME} letters. It shows in the DRIVE menu and as you switch to it.",
    maxLength: Int = CustomLayouts.MAX_NAME,
    capitals: Boolean = true,
) {
    val p = LocalPalette.current
    fun clean(s: String) = (if (capitals) s.uppercase() else s).take(maxLength)
    var text by remember { mutableStateOf(current) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val save = { onSave(clean(text.trim())) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.TopCenter,
    ) {
        Tile(Modifier.padding(top = 70.u).width(640.u).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}, padH = 28f, padV = 24f) {
            DText(title, 36f, color = p.text)
            VSpace(6f)
            DText(hint, 19f, color = p.textDim, weight = FontWeight.Medium)
            VSpace(16f)
            val shape = controlShape()
            BasicTextField(
                value = text,
                onValueChange = { text = clean(it) },
                singleLine = true,
                textStyle = dashStyle(40f, p.text, FontWeight.Bold, tracking = 0.06f),
                cursorBrush = SolidColor(p.accent),
                keyboardOptions = KeyboardOptions(
                    capitalization = if (capitals) KeyboardCapitalization.Characters else KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
                    .clip(shape)
                    .background(p.tileHi)
                    .border(2.u, p.accent, shape)
                    .padding(horizontal = 18.u, vertical = 14.u),
            )
            VSpace(22f)
            Row(horizontalArrangement = Arrangement.spacedBy(12.u)) {
                DashButton("CANCEL", onDismiss, Modifier.weight(1f))
                DashButton("SAVE", save, Modifier.weight(1f), ButtonStyle.PRIMARY)
            }
        }
    }
}
