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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import com.apexdash.ui.theme.LocalDims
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
) {
    val style = dashStyle(size, color, weight)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val cell = remember(style.fontSize, style.fontFamily, style.fontStyle, weight, density) {
        val w = "0123456789".maxOf { measurer.measure(it.toString(), style).size.width }
        with(density) { w.toDp() }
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
        TileStyle.FLAT -> RoundedCornerShape(skin.radius.u)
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
 * into a small button (used for RESET).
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
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalPalette.current
    val skin = LocalSkin.current
    Column(modifier.panel().padding(horizontal = padH.u, vertical = padV.u)) {
        if (label != null || labelRight != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (label != null && skin.tileStyle == TileStyle.RALLY) {
                    SlantMark(p.accent)
                    HSpace(8f)
                }
                if (label != null) Label(label, Modifier.weight(1f), color = labelColor ?: p.label) else Spacer(Modifier.weight(1f))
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
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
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
                    .height(58.u)
                    .background(if (on) p.accent else p.tileHi)
                    .clickable { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                DText(label, 20f, color = if (on) p.onAccent else p.textDim, weight = FontWeight.Bold, tracking = 0.08f)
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
