package com.apexdash.ui.theme

import android.content.res.Configuration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apexdash.R
import com.apexdash.core.model.Zone
import com.apexdash.data.SkinId

/**
 * Every colour on the dash. "accent" is the skin's highlight (selected tab, buttons, the G dot);
 * green / amber / red / purple keep their meaning in every skin (gaining, cornering, losing, best).
 */
@Immutable
data class Palette(
    val bg: Color,
    val tile: Color,
    /** Top of the tile's vertical gradient (equal to [tile] for flat panels). */
    val tileTop: Color,
    val tileBorder: Color,
    /** Bezel gradient for skins with metal-look borders (equal to [tileBorder] otherwise). */
    val bevelHi: Color,
    val bevelLo: Color,
    val tileHi: Color,
    val text: Color,
    val textDim: Color,
    val label: Color,
    val faint: Color,
    val accent: Color,
    val onAccent: Color,
    val green: Color,
    val amber: Color,
    val red: Color,
    val purple: Color,
    val blue: Color,
    val slate: Color,
    val ledOff: Color,
    val ledLow: Color,
    val ledMid: Color,
    val ledHigh: Color,
    // The rest is only for skins that paint the rail, dials or lap numbers (see [Skin.livery],
    // [Skin.sunray], [Skin.roundel]); other skins leave the defaults, which nothing draws.
    /** The rail's paint, like a car's bodywork, and what's written on it. */
    val rail: Color = Color.Transparent,
    val railText: Color = text,
    val railLabel: Color = label,
    /** The selected rail button's plate. */
    val railHi: Color = tileHi,
    /** The livery stripe down the rail's edge and the pinstripes either side of it. */
    val stripe: Color = Color.Transparent,
    val pinstripe: Color = Color.Transparent,
    /** A round dial's face and the light its sunray brushing catches. */
    val dialFace: Color = tileHi,
    val dialSheen: Color = tileHi,
    /** A race-number roundel and its number. */
    val roundel: Color = text,
    val roundelText: Color = bg,
) {
    fun zone(z: Zone): Color = when (z) {
        Zone.BRAKE -> red
        Zone.THROTTLE -> green
        Zone.CORNER -> amber
        Zone.COAST -> slate
    }
}

fun lerp(a: Palette, b: Palette, t: Float): Palette = Palette(
    bg = lerp(a.bg, b.bg, t),
    tile = lerp(a.tile, b.tile, t),
    tileTop = lerp(a.tileTop, b.tileTop, t),
    tileBorder = lerp(a.tileBorder, b.tileBorder, t),
    bevelHi = lerp(a.bevelHi, b.bevelHi, t),
    bevelLo = lerp(a.bevelLo, b.bevelLo, t),
    tileHi = lerp(a.tileHi, b.tileHi, t),
    text = lerp(a.text, b.text, t),
    textDim = lerp(a.textDim, b.textDim, t),
    label = lerp(a.label, b.label, t),
    faint = lerp(a.faint, b.faint, t),
    accent = lerp(a.accent, b.accent, t),
    onAccent = lerp(a.onAccent, b.onAccent, t),
    green = lerp(a.green, b.green, t),
    amber = lerp(a.amber, b.amber, t),
    red = lerp(a.red, b.red, t),
    purple = lerp(a.purple, b.purple, t),
    blue = lerp(a.blue, b.blue, t),
    slate = lerp(a.slate, b.slate, t),
    ledOff = lerp(a.ledOff, b.ledOff, t),
    ledLow = lerp(a.ledLow, b.ledLow, t),
    ledMid = lerp(a.ledMid, b.ledMid, t),
    ledHigh = lerp(a.ledHigh, b.ledHigh, t),
    rail = lerp(a.rail, b.rail, t),
    railText = lerp(a.railText, b.railText, t),
    railLabel = lerp(a.railLabel, b.railLabel, t),
    railHi = lerp(a.railHi, b.railHi, t),
    stripe = lerp(a.stripe, b.stripe, t),
    pinstripe = lerp(a.pinstripe, b.pinstripe, t),
    dialFace = lerp(a.dialFace, b.dialFace, t),
    dialSheen = lerp(a.dialSheen, b.dialSheen, t),
    roundel = lerp(a.roundel, b.roundel, t),
    roundelText = lerp(a.roundelText, b.roundelText, t),
)

// ---------------------------------------------------------------------------------- palettes

/** MOTORSPORT: near-black panels, white numerals, amber highlight, green/amber/red LEDs. */
val MotorsportDay = Palette(
    bg = Color(0xFF0A0B0D),
    tile = Color(0xFF14171C),
    tileTop = Color(0xFF14171C),
    tileBorder = Color(0xFF23272E),
    bevelHi = Color(0xFF23272E),
    bevelLo = Color(0xFF23272E),
    tileHi = Color(0xFF1D222A),
    text = Color(0xFFFFFFFF),
    textDim = Color(0xFFC3CBD6),
    label = Color(0xFF8B93A1),
    faint = Color(0xFF2E343D),
    accent = Color(0xFFF59E0B),
    onAccent = Color(0xFF1A1205),
    green = Color(0xFF22C55E),
    amber = Color(0xFFF59E0B),
    red = Color(0xFFFF4D4D),
    purple = Color(0xFFB57BFF),
    blue = Color(0xFF3B82F6),
    slate = Color(0xFF5B6B82),
    ledOff = Color(0xFF181C22),
    ledLow = Color(0xFF22C55E),
    ledMid = Color(0xFFF59E0B),
    ledHigh = Color(0xFFFF4D4D),
)

/** After dark: lower white level and deeper colours so the screen doesn't glare. */
val MotorsportNight = MotorsportDay.copy(
    bg = Color(0xFF050607),
    tile = Color(0xFF0C0E11),
    tileTop = Color(0xFF0C0E11),
    tileBorder = Color(0xFF181B20),
    bevelHi = Color(0xFF181B20),
    bevelLo = Color(0xFF181B20),
    tileHi = Color(0xFF14181D),
    text = Color(0xFFC9CED6),
    textDim = Color(0xFF99A2AD),
    label = Color(0xFF5F6773),
    faint = Color(0xFF22272E),
    accent = Color(0xFFC9850C),
    onAccent = Color(0xFF140D02),
    green = Color(0xFF1C9E4C),
    amber = Color(0xFFC9850C),
    red = Color(0xFFD64040),
    purple = Color(0xFF9563D6),
    slate = Color(0xFF465366),
    ledOff = Color(0xFF101317),
    ledLow = Color(0xFF1C9E4C),
    ledMid = Color(0xFFC9850C),
    ledHigh = Color(0xFFD64040),
)

/** RALLY: deep navy, rally-blue panels, gold details, slanted numerals. */
val RallyDay = Palette(
    bg = Color(0xFF081534),
    tile = Color(0xFF0B1B42),
    tileTop = Color(0xFF10275A),
    tileBorder = Color(0xFF1D3A7A),
    bevelHi = Color(0xFF1D3A7A),
    bevelLo = Color(0xFF1D3A7A),
    tileHi = Color(0xFF12295C),
    text = Color(0xFFFFFFFF),
    textDim = Color(0xFFCAD6F0),
    label = Color(0xFF9FB3DF),
    faint = Color(0xFF22407E),
    accent = Color(0xFFE0B040),
    onAccent = Color(0xFF1C1400),
    green = Color(0xFF2EDB7A),
    amber = Color(0xFFFFB627),
    red = Color(0xFFFF5468),
    purple = Color(0xFFC18BFF),
    blue = Color(0xFF4CC2FF),
    slate = Color(0xFF5F78AA),
    ledOff = Color(0xFF0E2152),
    ledLow = Color(0xFF3A7BFF),
    ledMid = Color(0xFFE0B040),
    ledHigh = Color(0xFFFF5468),
)

val RallyNight = RallyDay.copy(
    bg = Color(0xFF040B1E),
    tile = Color(0xFF07122E),
    tileTop = Color(0xFF0A1A3E),
    tileBorder = Color(0xFF13285A),
    bevelHi = Color(0xFF13285A),
    bevelLo = Color(0xFF13285A),
    tileHi = Color(0xFF0C1C44),
    text = Color(0xFFC9D3E8),
    textDim = Color(0xFF9AAAC9),
    label = Color(0xFF6B80AC),
    faint = Color(0xFF172E60),
    accent = Color(0xFFB38C2E),
    onAccent = Color(0xFF120D00),
    green = Color(0xFF1FA65A),
    amber = Color(0xFFC98F1E),
    red = Color(0xFFCC4253),
    purple = Color(0xFF9A6FD0),
    blue = Color(0xFF3A96C9),
    slate = Color(0xFF475C86),
    ledOff = Color(0xFF0A173A),
    ledLow = Color(0xFF2A5CC4),
    ledMid = Color(0xFFB38C2E),
    ledHigh = Color(0xFFCC4253),
)

/** GT: a Japanese GT multi-function display. Gunmetal glass, silver bezels, orange pointers. */
val GtDay = Palette(
    bg = Color(0xFF06080B),
    tile = Color(0xFF0C1015),
    tileTop = Color(0xFF161C25),
    tileBorder = Color(0xFF2A313B),
    bevelHi = Color(0xFF6A7381),
    bevelLo = Color(0xFF1B2028),
    tileHi = Color(0xFF19202A),
    text = Color(0xFFF3F6FA),
    textDim = Color(0xFFC3CBD6),
    label = Color(0xFF97A2B1),
    faint = Color(0xFF2A323D),
    accent = Color(0xFFFF8A1F),
    onAccent = Color(0xFF1F1000),
    green = Color(0xFF3DDC84),
    amber = Color(0xFFFFC02E),
    red = Color(0xFFFF4A3D),
    purple = Color(0xFFB98CFF),
    blue = Color(0xFF3FB6FF),
    slate = Color(0xFF5F6B7D),
    ledOff = Color(0xFF151A21),
    ledLow = Color(0xFF3FB6FF),
    ledMid = Color(0xFFFF8A1F),
    ledHigh = Color(0xFFFF3B30),
)

val GtNight = GtDay.copy(
    bg = Color(0xFF030405),
    tile = Color(0xFF080B0F),
    tileTop = Color(0xFF0E1218),
    tileBorder = Color(0xFF1B2028),
    bevelHi = Color(0xFF434B57),
    bevelLo = Color(0xFF11151B),
    tileHi = Color(0xFF10151C),
    text = Color(0xFFCBD2DB),
    textDim = Color(0xFF9EA8B5),
    label = Color(0xFF6E7886),
    faint = Color(0xFF1D232B),
    accent = Color(0xFFD2711A),
    onAccent = Color(0xFF170C00),
    green = Color(0xFF2EAE68),
    amber = Color(0xFFCC9A24),
    red = Color(0xFFD23D33),
    purple = Color(0xFF9570D0),
    blue = Color(0xFF3393CC),
    slate = Color(0xFF4A5462),
    ledOff = Color(0xFF0E1217),
    ledLow = Color(0xFF3393CC),
    ledMid = Color(0xFFD2711A),
    ledHigh = Color(0xFFD23D33),
)

/**
 * RETRO: an 80s Japanese digital dash. Black glass, teal vacuum-fluorescent segments that glow
 * (unlit segments faintly visible, as on the real thing), amber warnings, printed legends.
 */
val RetroDay = Palette(
    bg = Color(0xFF010605),
    tile = Color(0xFF030B0A),
    tileTop = Color(0xFF051311),
    tileBorder = Color(0xFF0F3D37),
    bevelHi = Color(0xFF0F3D37),
    bevelLo = Color(0xFF0F3D37),
    tileHi = Color(0xFF082321),
    text = Color(0xFF5DF5DC),
    textDim = Color(0xFF41C6B2),
    label = Color(0xFF2E9386),
    faint = Color(0xFF0F2F2B),
    accent = Color(0xFFFF9F2E),
    onAccent = Color(0xFF1A0E00),
    green = Color(0xFF48F08A),
    amber = Color(0xFFFFC53D),
    red = Color(0xFFFF4F5E),
    purple = Color(0xFFC490FF),
    blue = Color(0xFF3CC8FF),
    slate = Color(0xFF2B6B62),
    ledOff = Color(0xFF0A201D),
    ledLow = Color(0xFF3DEFD0),
    ledMid = Color(0xFFFFC53D),
    ledHigh = Color(0xFFFF4F5E),
)

val RetroNight = RetroDay.copy(
    bg = Color(0xFF000302),
    tile = Color(0xFF020807),
    tileTop = Color(0xFF030D0B),
    tileBorder = Color(0xFF0A2B27),
    bevelHi = Color(0xFF0A2B27),
    bevelLo = Color(0xFF0A2B27),
    tileHi = Color(0xFF061917),
    text = Color(0xFF46C7B2),
    textDim = Color(0xFF349E8E),
    label = Color(0xFF236C62),
    faint = Color(0xFF0B231F),
    accent = Color(0xFFCC7E22),
    onAccent = Color(0xFF140A00),
    green = Color(0xFF36B96A),
    amber = Color(0xFFCC9C2E),
    red = Color(0xFFCC3F4B),
    purple = Color(0xFF9C72CC),
    blue = Color(0xFF2FA0CC),
    slate = Color(0xFF214F49),
    ledOff = Color(0xFF071714),
    ledLow = Color(0xFF31BFA6),
    ledMid = Color(0xFFCC9C2E),
    ledHigh = Color(0xFFCC3F4B),
)

/**
 * ENDURANCE: the 1960s Le Mans racers' livery. A powder blue rail with a marigold stripe and royal
 * blue pinstripes, like the bodywork; midnight panels with powder blue legends and marigold
 * highlights; round dials on a deep blue sunray face, like a racing chronograph's; lap numbers in
 * an ivory roundel, like the number on the door.
 */
val EnduranceDay = Palette(
    bg = Color(0xFF070B12),
    tile = Color(0xFF0E1726),
    tileTop = Color(0xFF0E1726),
    tileBorder = Color(0xFF22385A),
    bevelHi = Color(0xFF22385A),
    bevelLo = Color(0xFF22385A),
    tileHi = Color(0xFF16243A),
    text = Color(0xFFFFFFFF),
    textDim = Color(0xFFCFE4F3),
    label = Color(0xFF8FC6E8),
    faint = Color(0xFF2B4566),
    accent = Color(0xFFFF9A1F),
    onAccent = Color(0xFF1F1000),
    green = Color(0xFF2BD67B),
    amber = Color(0xFFFFD23F),
    red = Color(0xFFFF4F4F),
    purple = Color(0xFFB98CFF),
    blue = Color(0xFF6FB8F0),
    slate = Color(0xFF5B7391),
    ledOff = Color(0xFF13203A),
    ledLow = Color(0xFF8FC6E8),
    ledMid = Color(0xFFFF9A1F),
    ledHigh = Color(0xFFFF4F4F),
    rail = Color(0xFF8FC6E8),
    railText = Color(0xFF0B2147),
    railLabel = Color(0xFF1F4470),
    railHi = Color(0xFFEEF7FC),
    stripe = Color(0xFFFF9A1F),
    pinstripe = Color(0xFF1E4FA8),
    dialFace = Color(0xFF0D2550),
    dialSheen = Color(0xFF1D4282),
    roundel = Color(0xFFF4F1E8),
    roundelText = Color(0xFF0B2147),
)

/** After dark the bodywork goes to a dusky blue so the rail doesn't glare. */
val EnduranceNight = EnduranceDay.copy(
    bg = Color(0xFF04060A),
    tile = Color(0xFF0A111C),
    tileTop = Color(0xFF0A111C),
    tileBorder = Color(0xFF182A42),
    bevelHi = Color(0xFF182A42),
    bevelLo = Color(0xFF182A42),
    tileHi = Color(0xFF101B2C),
    text = Color(0xFFCBD6E2),
    textDim = Color(0xFFA7B9CA),
    label = Color(0xFF6E9CBB),
    faint = Color(0xFF213752),
    accent = Color(0xFFC97A18),
    onAccent = Color(0xFF170C00),
    green = Color(0xFF22A862),
    amber = Color(0xFFCCA834),
    red = Color(0xFFCC3F3F),
    purple = Color(0xFF9470CC),
    blue = Color(0xFF4F8FC0),
    slate = Color(0xFF455870),
    ledOff = Color(0xFF0D1626),
    ledLow = Color(0xFF6E9CBB),
    ledMid = Color(0xFFC97A18),
    ledHigh = Color(0xFFCC3F3F),
    rail = Color(0xFF22394F),
    railText = Color(0xFFCBD6E2),
    railLabel = Color(0xFF8EA6BC),
    railHi = Color(0xFF34536F),
    stripe = Color(0xFFC2721A),
    pinstripe = Color(0xFF17305A),
    dialFace = Color(0xFF0A1A38),
    dialSheen = Color(0xFF142D5A),
    roundel = Color(0xFFCFCBC0),
    roundelText = Color(0xFF0B1A33),
)

/** True for strongly coloured "white" (Retro's teal numerals), which would clash with red panels. */
private fun Color.isTinted(): Boolean = maxOf(red, green, blue) - minOf(red, green, blue) > 0.25f

/**
 * Track mode: the dash goes red, like a road car switched into its race setting. Panels, borders,
 * labels and the highlight turn red; timing colours (green gaining, red losing, purple best) stay.
 */
fun redline(p: Palette, night: Boolean): Palette = if (!night) p.copy(
    text = if (p.text.isTinted()) Color(0xFFFFF0EE) else p.text,
    bg = Color(0xFF0C0303),
    tile = Color(0xFF160707),
    tileTop = Color(0xFF210A0A),
    tileBorder = Color(0xFF4C1515),
    bevelHi = Color(0xFF9A3030),
    bevelLo = Color(0xFF2A0B0B),
    tileHi = Color(0xFF260C0C),
    textDim = Color(0xFFEBCACA),
    label = Color(0xFFC28B8B),
    faint = Color(0xFF431A1A),
    accent = Color(0xFFFF2A1F),
    onAccent = Color(0xFFFFFFFF),
    slate = Color(0xFF6E5252),
    ledOff = Color(0xFF240C0C),
    ledLow = Color(0xFFFF2A1F),
    ledMid = Color(0xFFFF2A1F),
    ledHigh = Color(0xFFFFFFFF),
    // A painted rail turns race red, with a white stripe.
    rail = Color(0xFF8E1712),
    railText = Color(0xFFFFF0EE),
    railLabel = Color(0xFFF2C2BE),
    railHi = Color(0xFF5A0D0A),
    stripe = Color(0xFFFFFFFF),
    pinstripe = Color(0xFF3A0705),
    dialFace = Color(0xFF240909),
    dialSheen = Color(0xFF3F1212),
    roundel = Color(0xFFFFF0EE),
    roundelText = Color(0xFF3A0705),
) else p.copy(
    text = if (p.text.isTinted()) Color(0xFFDCC8C8) else p.text,
    bg = Color(0xFF060101),
    tile = Color(0xFF0E0404),
    tileTop = Color(0xFF150606),
    tileBorder = Color(0xFF2F0C0C),
    bevelHi = Color(0xFF5C1E1E),
    bevelLo = Color(0xFF180606),
    tileHi = Color(0xFF180707),
    textDim = Color(0xFFB89999),
    label = Color(0xFF8A5B5B),
    faint = Color(0xFF2C1010),
    accent = Color(0xFFD0231A),
    onAccent = Color(0xFFF5E6E6),
    slate = Color(0xFF4E3A3A),
    ledOff = Color(0xFF170707),
    ledLow = Color(0xFFD0231A),
    ledMid = Color(0xFFD0231A),
    ledHigh = Color(0xFFD8C4C4),
    rail = Color(0xFF4A0D0A),
    railText = Color(0xFFDCC8C8),
    railLabel = Color(0xFFB08A88),
    railHi = Color(0xFF2C0705),
    stripe = Color(0xFFD8C4C4),
    pinstripe = Color(0xFF200403),
    dialFace = Color(0xFF170606),
    dialSheen = Color(0xFF2A0C0C),
    roundel = Color(0xFFDCC8C8),
    roundelText = Color(0xFF2A0705),
)

// ---------------------------------------------------------------------------------- fonts

val Barlow = FontFamily(
    Font(R.font.barlow_condensed_regular, FontWeight.Normal),
    Font(R.font.barlow_condensed_medium, FontWeight.Medium),
    Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_condensed_bold, FontWeight.Bold),
    Font(R.font.barlow_condensed_extrabold, FontWeight.ExtraBold),
)

val BarlowItalic = FontFamily(
    Font(R.font.barlow_condensed_medium_italic, FontWeight.Medium, FontStyle.Italic),
    Font(R.font.barlow_condensed_semibold_italic, FontWeight.SemiBold, FontStyle.Italic),
    Font(R.font.barlow_condensed_bold_italic, FontWeight.Bold, FontStyle.Italic),
    Font(R.font.barlow_condensed_extrabold_italic, FontWeight.ExtraBold, FontStyle.Italic),
)

val ChakraPetch = FontFamily(
    Font(R.font.chakra_petch_regular, FontWeight.Normal),
    Font(R.font.chakra_petch_medium, FontWeight.Medium),
    Font(R.font.chakra_petch_semibold, FontWeight.SemiBold),
    Font(R.font.chakra_petch_bold, FontWeight.Bold),
)

// ---------------------------------------------------------------------------------- skins

/**
 * How panels are drawn: flat with a hairline, rally plates with cut corners, GT glass with a
 * bezel, or black VFD glass with legends printed in reverse (Retro).
 */
enum class TileStyle { FLAT, RALLY, BEVEL, VFD }

/** LED strip segments: rounded pills, slanted rally blocks, glowing bars, or slim slanted VFD bars. */
enum class LedShape { ROUNDED, SLANT, BAR, VFD }

@Immutable
class Skin(
    val id: SkinId,
    val title: String,
    val tagline: String,
    val day: Palette,
    val night: Palette,
    val font: FontFamily,
    val italic: Boolean,
    /** Wider typefaces are drawn smaller so every layout keeps the same proportions. */
    val sizeScale: Float,
    val tileStyle: TileStyle,
    val radius: Float,
    val ledShape: LedShape,
    /** Numbers are drawn as seven-segment digits (with the unlit segments faintly showing). */
    val segments: Boolean = false,
    /** The rail is painted like a car's bodywork ([Palette.rail]), with the livery stripe down its edge. */
    val livery: Boolean = false,
    /** Round dials (G ball, compass, grip shape) get a sunray-brushed face, like a chronograph's. */
    val sunray: Boolean = false,
    /** The lap number on TRACK sits in a race-number roundel. */
    val roundel: Boolean = false,
    /** The two colours the moving gauges glow in, picked from the palette so they dim and fade with it. */
    val neon: (Palette) -> Color = { it.ledLow },
    val neon2: (Palette) -> Color = { it.accent },
) {
    fun palette(night: Boolean) = if (night) this.night else day
}

/** The colour of an LED [along] the way up a strip, 0 to 1. */
fun Palette.led(along: Float): Color = when {
    along < 0.6f -> ledLow
    along < 0.85f -> ledMid
    else -> ledHigh
}

object Skins {
    val Motorsport = Skin(
        SkinId.MOTORSPORT, "MOTORSPORT", "Race-car dash",
        MotorsportDay, MotorsportNight, Barlow, italic = false, sizeScale = 1f,
        tileStyle = TileStyle.FLAT, radius = 5f, ledShape = LedShape.ROUNDED,
        neon = { it.accent }, neon2 = { it.blue }, // its first LED colour is green, which means throttle
    )
    val Rally = Skin(
        SkinId.RALLY, "RALLY", "Blue and gold stage dash",
        RallyDay, RallyNight, BarlowItalic, italic = true, sizeScale = 1f,
        tileStyle = TileStyle.RALLY, radius = 3f, ledShape = LedShape.SLANT,
    )
    val Gt = Skin(
        SkinId.GT, "GT", "Multi-function display",
        GtDay, GtNight, ChakraPetch, italic = false, sizeScale = 0.74f,
        tileStyle = TileStyle.BEVEL, radius = 10f, ledShape = LedShape.BAR,
    )
    val Retro = Skin(
        SkinId.RETRO, "RETRO", "80s digital dash",
        RetroDay, RetroNight, Barlow, italic = false, sizeScale = 1f,
        tileStyle = TileStyle.VFD, radius = 3f, ledShape = LedShape.VFD, segments = true,
    )
    val Endurance = Skin(
        SkinId.ENDURANCE, "ENDURANCE", "Le Mans racer livery",
        EnduranceDay, EnduranceNight, Barlow, italic = false, sizeScale = 1f,
        tileStyle = TileStyle.FLAT, radius = 6f, ledShape = LedShape.ROUNDED,
        livery = true, sunray = true, roundel = true,
    )
    val all = listOf(Motorsport, Rally, Gt, Retro, Endurance)

    fun of(id: SkinId): Skin = when (id) {
        SkinId.MOTORSPORT -> Motorsport
        SkinId.RALLY -> Rally
        SkinId.GT -> Gt
        SkinId.RETRO -> Retro
        SkinId.ENDURANCE -> Endurance
    }
}

// ---------------------------------------------------------------------------------- scale

/**
 * Everything is laid out on a 1280 x 720 design canvas and scaled to the real screen, so the
 * dash looks identical on 1024x600, 1280x720 (any density) and wide 1920x720 head units.
 * Text ignores the system font-size setting on purpose: the layout is sized for glanceability.
 */
@Immutable
class Dims(val scale: Float, private val fontScale: Float) {
    fun dp(v: Float): Dp = (v * scale).dp
    fun sp(v: Float): TextUnit = (v * scale / fontScale).sp
}

val LocalPalette = staticCompositionLocalOf { MotorsportDay }
val LocalDims = staticCompositionLocalOf { Dims(1f, 1f) }
val LocalSkin = staticCompositionLocalOf { Skins.Motorsport }

/** Design units -> Dp. Usage: `12.u`. */
val Number.u: Dp
    @Composable @ReadOnlyComposable get() = LocalDims.current.dp(this.toFloat())

/** Design units -> font size. Usage: `24.us`. */
val Number.us: TextUnit
    @Composable @ReadOnlyComposable get() = LocalDims.current.sp(this.toFloat())

/**
 * The app's look. [trackMode] blends the whole palette to red over about half a second (and back
 * when it ends), with a red sweep across the screen on the way in.
 */
@Composable
fun ApexTheme(night: Boolean, skin: Skin = Skins.Motorsport, trackMode: Boolean = false, content: @Composable () -> Unit) {
    val base = skin.palette(night)
    val red = remember(skin, night) { redline(base, night) }
    val t by animateFloatAsState(
        targetValue = if (trackMode) 1f else 0f,
        animationSpec = tween(if (trackMode) 480 else 700, easing = FastOutSlowInEasing),
        label = "trackMode",
    )
    val palette = when {
        t <= 0f -> base
        t >= 1f -> red
        else -> lerp(base, red, t)
    }
    Box(Modifier.fillMaxSize().background(palette.bg)) {
        // Stay clear of the head unit's bars when full screen is off (insets are zero when hidden).
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
            val scale = minOf(maxWidth.value / 1280f, maxHeight.value / 720f).coerceIn(0.4f, 3f)
            val dims = Dims(scale, LocalDensity.current.fontScale)
            CompositionLocalProvider(LocalPalette provides palette, LocalDims provides dims, LocalSkin provides skin) {
                content()
                TrackModeSweep(trackMode, night)
            }
        }
    }
}

/**
 * How big design units are for something floating over another app: to suit the whole screen, as its own window
 * is only as big as what's in it.
 */
fun overlayScale(screen: Configuration, large: Boolean): Float =
    minOf(screen.screenWidthDp / 1280f, screen.screenHeightDp / 720f).coerceIn(0.4f, 3f) * (if (large) 1.35f else 1f)

/** The skin, for something floating over another app: nothing behind it, and no bars to keep clear of. */
@Composable
fun ApexOverlayTheme(night: Boolean, skin: Skin, large: Boolean, content: @Composable () -> Unit) {
    val dims = Dims(overlayScale(LocalConfiguration.current, large), LocalDensity.current.fontScale)
    CompositionLocalProvider(LocalPalette provides skin.palette(night), LocalDims provides dims, LocalSkin provides skin, content = content)
}

/** A red band that sweeps across the dash as track mode switches on. Draw-only: costs nothing when idle. */
@Composable
private fun TrackModeSweep(active: Boolean, night: Boolean) {
    val sweep = remember { Animatable(1f) }
    val previous = remember { booleanArrayOf(active) }
    LaunchedEffect(active) {
        val was = previous[0]
        previous[0] = active
        if (active && !was) {
            sweep.snapTo(0f)
            sweep.animateTo(1f, tween(720, easing = FastOutSlowInEasing))
        }
    }
    SweepOverlay({ sweep.value }, night)
}

/** One frame of the track-mode sweep at [progress] (0 = starting, 1 = finished and invisible). */
@Composable
internal fun SweepOverlay(progress: () -> Float, night: Boolean) {
    val red = if (night) Color(0xFFD0231A) else Color(0xFFFF2A1F)
    Canvas(Modifier.fillMaxSize()) {
        val p = progress()
        if (p >= 1f) return@Canvas
        val w = size.width
        val band = w * 0.42f
        val lead = -band * 0.2f + (w + band) * p
        // Whole-screen flash that fades as the band crosses.
        drawRect(red.copy(alpha = 0.16f * (1f - p)))
        drawRect(
            Brush.horizontalGradient(
                0f to Color.Transparent,
                0.75f to red.copy(alpha = 0.30f),
                1f to red.copy(alpha = 0.55f),
                startX = lead - band,
                endX = lead,
            ),
            topLeft = Offset(lead - band, 0f),
            size = Size(band, size.height),
        )
        val edge = 3.dp.toPx()
        drawRect(red.copy(alpha = 0.9f), topLeft = Offset(lead - edge, 0f), size = Size(edge, size.height))
    }
}
