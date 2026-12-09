package com.apexdash.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.zIndex
import com.apexdash.ui.theme.LocalDims
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.LocalSkin
import com.apexdash.ui.theme.TileStyle
import com.apexdash.ui.theme.u

/** Text style in the current skin's typeface. [size] is in design units before the skin's size correction. */
@Composable
fun dashStyle(size: Float, color: Color, weight: FontWeight, tracking: Float = 0f, align: TextAlign = TextAlign.Start): TextStyle {
    val d = LocalDims.current
    val skin = LocalSkin.current
    val s = size * skin.sizeScale
    return TextStyle(
        color = color,
        fontSize = d.sp(s),
        fontFamily = skin.font,
        fontWeight = weight,
        fontStyle = if (skin.italic) FontStyle.Italic else FontStyle.Normal,
        letterSpacing = tracking.em,
        textAlign = align,
        lineHeight = d.sp(s),
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
    )
}

/** Single-line dashboard text in the skin's typeface. */
@Composable
fun DText(
    text: String,
    size: Float,
    modifier: Modifier = Modifier,
    color: Color = LocalPalette.current.text,
    weight: FontWeight = FontWeight.Bold,
    tracking: Float = 0f,
    align: TextAlign = TextAlign.Start,
    maxLines: Int = 1,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = dashStyle(size, color, weight, tracking, align).let {
            if (maxLines > 1) it.copy(lineHeight = LocalDims.current.sp(size * LocalSkin.current.sizeScale * 1.25f), lineHeightStyle = null) else it
        },
        maxLines = maxLines,
        softWrap = maxLines > 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Small caps label used on every tile: "LATERAL", "HEADING". */
@Composable
fun Label(text: String, modifier: Modifier = Modifier, color: Color = LocalPalette.current.label, size: Float = 16f) {
    DText(text.uppercase(), size, modifier, color, FontWeight.SemiBold, tracking = 0.14f)
}

/**
 * Numbers with fixed-width digits so readouts never jiggle sideways as they change.
 * Each digit sits in a cell as wide as the widest digit of the font.
 */
@Composable
fun Numeric(
    text: String,
    size: Float,
    modifier: Modifier = Modifier,
    color: Color = LocalPalette.current.text,
    weight: FontWeight = FontWeight.Bold,
    /** Seven-segment digits: always on the Retro skin, and on gauges that are digital whatever the skin. */
    segments: Boolean = LocalSkin.current.segments,
) {
    val style = dashStyle(size, color, weight)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val cell = remember(style.fontSize, style.fontFamily, style.fontStyle, weight, density) {
        val w = "0123456789".maxOf { measurer.measure(it.toString(), style).size.width }
        with(density) { w.toDp() }
    }
    if (segments) {
        SegmentNumeric(text, size, cell, style, color, modifier)
        return
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        for (ch in text) {
            if (ch.isDigit()) {
                Box(Modifier.width(cell), contentAlignment = Alignment.Center) { BasicText(ch.toString(), style = style) }
            } else {
                BasicText(ch.toString(), style = style)
            }
        }
    }
}

/**
 * Seven-segment numbers for the Retro skin, in the same cells (and so the same layout) as the
 * font's digits. Unlit segments show faintly, lit ones glow, and during the start-up sweep every
 * segment lights, like a digital dash's lamp test. Characters a segment display can't show fall
 * back to the label font.
 */
@Composable
private fun SegmentNumeric(text: String, size: Float, cell: Dp, style: TextStyle, color: Color, modifier: Modifier) {
    val p = LocalPalette.current
    val lineH = (size * LocalSkin.current.sizeScale).u
    val lamp = LocalIgnition.current.level > 0.85f
    // Dark digits (on a coloured sector box) need a lighter hint of the unlit segments.
    val ghost = if (color.luminance() < 0.12f) color.copy(alpha = 0.10f) else p.faint
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        for (ch in text) {
            val mask = SEGMENTS[ch]
            when {
                mask != null -> Canvas(Modifier.width(cell).height(lineH)) { drawSegments(if (lamp) 0x7F else mask, color, ghost) }
                ch == '.' || ch == ':' -> Canvas(Modifier.width(cell * 0.36f).height(lineH)) { drawPunct(ch == ':', color) }
                else -> BasicText(ch.toString(), style = style)
            }
        }
    }
}

/** Segment bits: a=1 (top), b=2 (top right), c=4 (bottom right), d=8 (bottom), e=16, f=32, g=64 (middle). */
private val SEGMENTS: Map<Char, Int> = mapOf(
    '0' to 63, '1' to 6, '2' to 91, '3' to 79, '4' to 102, '5' to 109, '6' to 125, '7' to 7, '8' to 127, '9' to 111,
    '-' to 64, '−' to 64, '—' to 64, ' ' to 0,
)

private const val SEG_SLANT = 0.09f

/** Digit geometry inside a cell: figure height like a font's, slanted a touch like an 80s dash. */
private class SegBox(w: Float, h: Float) {
    val dh = h * 0.74f
    val top = (h - dh) / 2f
    val dw = w * 0.78f
    val left = (w - dw) / 2f
    val t = dh * 0.12f
    val mid = top + dh / 2f
    fun sx(x: Float, y: Float) = x + (mid - y) * SEG_SLANT
}

private fun DrawScope.drawSegments(mask: Int, on: Color, off: Color) {
    val b = SegBox(size.width, size.height)
    val t = b.t
    val gap = t * 0.2f
    val x0 = b.left
    val x1 = b.left + b.dw
    val y0 = b.top
    val y1 = b.top + b.dh
    fun hSeg(y: Float) = Path().apply {
        val xa = x0 + t / 2 + gap
        val xb = x1 - t / 2 - gap
        moveTo(b.sx(xa, y), y)
        lineTo(b.sx(xa + t / 2, y - t / 2), y - t / 2)
        lineTo(b.sx(xb - t / 2, y - t / 2), y - t / 2)
        lineTo(b.sx(xb, y), y)
        lineTo(b.sx(xb - t / 2, y + t / 2), y + t / 2)
        lineTo(b.sx(xa + t / 2, y + t / 2), y + t / 2)
        close()
    }
    fun vSeg(x: Float, ya: Float, yb: Float) = Path().apply {
        moveTo(b.sx(x, ya), ya)
        lineTo(b.sx(x + t / 2, ya + t / 2), ya + t / 2)
        lineTo(b.sx(x + t / 2, yb - t / 2), yb - t / 2)
        lineTo(b.sx(x, yb), yb)
        lineTo(b.sx(x - t / 2, yb - t / 2), yb - t / 2)
        lineTo(b.sx(x - t / 2, ya + t / 2), ya + t / 2)
        close()
    }
    val segs = arrayOf(
        hSeg(y0 + t / 2),                                   // a
        vSeg(x1 - t / 2, y0 + t / 2 + gap, b.mid - gap),    // b
        vSeg(x1 - t / 2, b.mid + gap, y1 - t / 2 - gap),    // c
        hSeg(y1 - t / 2),                                   // d
        vSeg(x0 + t / 2, b.mid + gap, y1 - t / 2 - gap),    // e
        vSeg(x0 + t / 2, y0 + t / 2 + gap, b.mid - gap),    // f
        hSeg(b.mid),                                        // g
    )
    val glow = Stroke(t * 0.38f + 1.5f, join = StrokeJoin.Round)
    for (i in segs.indices) if (mask and (1 shl i) == 0) drawPath(segs[i], off)
    for (i in segs.indices) {
        if (mask and (1 shl i) == 0) continue
        drawPath(segs[i], on.copy(alpha = 0.2f), style = glow)
        drawPath(segs[i], on)
    }
}

private fun DrawScope.drawPunct(colon: Boolean, on: Color) {
    val b = SegBox(size.width / 0.36f, size.height)
    val r = b.t * 0.62f
    val cx = size.width / 2f
    val ys = if (colon) listOf(b.top + b.dh * 0.3f, b.top + b.dh * 0.72f) else listOf(b.top + b.dh - r)
    for (y in ys) {
        val c = Offset(cx + (b.mid - y) * SEG_SLANT, y)
        drawCircle(on.copy(alpha = 0.22f), r * 1.6f, c)
        drawRect(on, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r))
    }
}

/** Panel outline for the current skin: rounded, cut like a rally plate, or a rounded GT bezel. */
@Composable
fun tileShape(): Shape {
    val skin = LocalSkin.current
    return when (skin.tileStyle) {
        TileStyle.RALLY -> CutCornerShape(topStart = 0.u, topEnd = 16.u, bottomEnd = 0.u, bottomStart = 16.u)
        else -> RoundedCornerShape(skin.radius.u)
    }
}

/** Buttons and switches: same family as the panels, a little tighter. */
@Composable
fun controlShape(): Shape {
    val skin = LocalSkin.current
    return when (skin.tileStyle) {
        TileStyle.RALLY -> CutCornerShape(topStart = 0.u, topEnd = 10.u, bottomEnd = 0.u, bottomStart = 10.u)
        TileStyle.BEVEL -> RoundedCornerShape(7.u)
        TileStyle.FLAT, TileStyle.VFD -> RoundedCornerShape(skin.radius.u)
    }
}

/** Panel background and border for the current skin (shared by tiles and special cards). */
@Composable
fun Modifier.panel(shape: Shape = tileShape(), borderColor: Color? = null): Modifier {
    val p = LocalPalette.current
    val skin = LocalSkin.current
    val fill = if (p.tileTop == p.tile) Modifier.background(p.tile) else Modifier.background(Brush.verticalGradient(listOf(p.tileTop, p.tile)))
    val edge = when {
        borderColor != null -> Modifier.border(1.u, borderColor, shape)
        skin.tileStyle == TileStyle.BEVEL -> Modifier.border(1.5.u, Brush.verticalGradient(listOf(p.bevelHi, p.bevelLo)), shape)
        else -> Modifier.border(1.u, p.tileBorder, shape)
    }
    return this.clip(shape).then(fill).then(edge)
}

/**
 * The basic dashboard panel with a small label on top. [onLabelRight] turns the right-hand label
 * into a small button (used for RESET). [scene] is drawn across the whole panel, behind the label.
 */
@Composable
fun Tile(
    modifier: Modifier = Modifier,
    label: String? = null,
    labelRight: String? = null,
    labelColor: Color? = null,
    labelRightColor: Color? = null,
    padH: Float = 16f,
    padV: Float = 12f,
    onLabelRight: (() -> Unit)? = null,
    scene: (DrawScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalPalette.current
    val skin = LocalSkin.current
    Column(modifier.panel().then(if (scene != null) Modifier.drawBehind(scene) else Modifier).padding(horizontal = padH.u, vertical = padV.u)) {
        if (label != null || labelRight != null) {
            // Above the content, so a gauge's glow can reach up behind the title.
            Row(Modifier.fillMaxWidth().zIndex(1f), verticalAlignment = Alignment.CenterVertically) {
                if (label != null && skin.tileStyle == TileStyle.RALLY) {
                    SlantMark(p.accent)
                    HSpace(8f)
                }
                when {
                    label == null -> Spacer(Modifier.weight(1f))
                    // Printed in reverse on the glass, like the legends on an 80s digital dash.
                    skin.tileStyle == TileStyle.VFD -> Box(Modifier.weight(1f)) {
                        Box(Modifier.clip(RoundedCornerShape(2.u)).background(labelColor ?: p.label).padding(horizontal = 7.u, vertical = 3.u)) {
                            Label(label, color = p.bg, size = 15f)
                        }
                    }
                    else -> Label(label, Modifier.weight(1f), color = labelColor ?: p.label)
                }
                if (labelRight != null) {
                    HSpace(8f)
                    if (onLabelRight != null) {
                        Label(
                            labelRight,
                            Modifier.clip(controlShape()).background(p.tileHi).clickable(onClick = onLabelRight).padding(horizontal = 10.u, vertical = 6.u),
                            color = labelRightColor ?: p.accent,
                            size = 15f,
                        )
                    } else {
                        Label(labelRight, color = labelRightColor ?: p.label)
                    }
                }
            }
            if (skin.tileStyle == TileStyle.BEVEL) HeaderRule()
        }
        content()
    }
}

/** GT panels: a hairline under the title with a short highlight at its start, like an instrument page header. */
@Composable
private fun HeaderRule() {
    val p = LocalPalette.current
    VSpace(7f)
    Row(Modifier.fillMaxWidth().height(2.u), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(26.u).height(2.u).background(p.accent))
        Box(Modifier.weight(1f).height(1.u).background(p.tileBorder))
    }
}

/** Rally panels: a slanted gold flash before the title. */
@Composable
fun SlantMark(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.width(11.u).height(15.u)) {
        val s = size.width * 0.45f
        val path = Path().apply {
            moveTo(s, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width - s, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(path, color)
    }
}

/** Value + unit, used on the stat strip. */
@Composable
fun StatTile(label: String, value: String, unit: String?, modifier: Modifier = Modifier, valueColor: Color = LocalPalette.current.text) {
    val p = LocalPalette.current
    Tile(modifier, label = label) {
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.Bottom) {
            Numeric(value, 46f, color = valueColor)
            if (unit != null) {
                Spacer(Modifier.width(6.u))
                DText(unit, 20f, Modifier.padding(bottom = 4.u), p.label, FontWeight.SemiBold, tracking = 0.08f)
            }
        }
    }
}

enum class ButtonStyle { PRIMARY, SECONDARY, DANGER, GHOST }

/** Big, glove-friendly button. */
@Composable
fun DashButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ButtonStyle = ButtonStyle.SECONDARY,
    size: Float = 22f,
    height: Float = 64f,
) {
    val p = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val (bg, fg, border) = when (style) {
        ButtonStyle.PRIMARY -> Triple(p.accent, p.onAccent, p.accent)
        ButtonStyle.SECONDARY -> Triple(p.tileHi, p.text, p.tileBorder)
        ButtonStyle.DANGER -> Triple(p.tileHi, p.red, p.red.copy(alpha = 0.5f))
        ButtonStyle.GHOST -> Triple(Color.Transparent, p.textDim, p.tileBorder)
    }
    val shape = controlShape()
    Box(
        modifier
            .heightIn(min = height.u)
            .clip(shape)
            .background(if (pressed) bg.copy(alpha = 0.75f) else bg)
            .border(1.u, border, shape)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 20.u),
        contentAlignment = Alignment.Center,
    ) {
        DText(text.uppercase(), size, color = fg, weight = FontWeight.Bold, tracking = 0.1f)
    }
}

/** Row of mutually exclusive options (settings). */
@Composable
fun Segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Float = 58f,
    size: Float = 20f,
) {
    val p = LocalPalette.current
    val shape = controlShape()
    Row(
        modifier.clip(shape).border(1.u, p.tileBorder, shape),
        horizontalArrangement = Arrangement.spacedBy(0.u),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(height.u)
                    .background(if (on) p.accent else p.tileHi)
                    .clickable { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                DText(label, size, color = if (on) p.onAccent else p.textDim, weight = FontWeight.Bold, tracking = 0.08f)
            }
        }
    }
}

@Composable
fun Dot(color: Color, size: Float = 10f, modifier: Modifier = Modifier) {
    Box(modifier.width(size.u).height(size.u).clip(RoundedCornerShape(50)).background(color))
}

@Composable
fun VSpace(h: Float) = Spacer(Modifier.height(h.u))

@Composable
fun HSpace(w: Float) = Spacer(Modifier.width(w.u))
