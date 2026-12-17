package com.apexdash.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.apexdash.service.NowPlaying
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.controlShape
import com.apexdash.ui.theme.LocalDims
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.u
import kotlin.math.min

/** What NOW PLAYING looks like in the picker when there's no song to show. */
private val SampleSong = NowPlaying("Song title", "Artist", null, null, playing = true)

private const val MUSIC_GAP = 10f

/** Rough width of one letter of a song title, in ems. */
private const val TITLE_EM = 0.52f

/**
 * What's playing, with big previous / play-pause / next buttons. The buttons always work, as media
 * keys; seeing the song needs Android's notification access, which ALLOW opens. The artwork sits
 * beside the song, or above it in a tall panel where that makes it a good deal bigger.
 */
@Composable
internal fun MusicWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val sample = LocalWidgetSample.current
    val now = ctx.nowPlaying ?: if (sample) SampleSong else null
    val needsAccess = !ctx.musicAccess && !sample
    val right = if (needsAccess) "ALLOW" else now?.app
    BoxWithConstraints(modifier) {
        // A long player name ("YOUTUBE MUSIC") gets the title's room in a narrow panel.
        val roomy = (NOW_PLAYING.length + (right?.length ?: 0)) * LABEL_EM * 16f + 60f <= maxWidth.value / LocalDims.current.scale
        Tile(
            Modifier.fillMaxSize(), label = if (roomy) NOW_PLAYING else "MUSIC", labelRight = right,
            labelRightColor = if (needsAccess) null else p.textDim, onLabelRight = if (needsAccess) ctx.actions.allowMusic else null,
        ) {
            VSpace(8f)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val d = LocalDims.current
                val wU = maxWidth.value / d.scale
                val hU = maxHeight.value / d.scale
                val buttonH = (hU * 0.26f).coerceIn(46f, 96f)
                val songH = hU - buttonH - MUSIC_GAP
                val beside = min(wU * 0.4f, songH)
                val titleAbove = titleSize(now?.title, wU, hU * 0.36f)
                val above = min(wU, songH - titleAbove * 3.7f - MUSIC_GAP)
                Column(Modifier.fillMaxSize()) {
                    if (now != null && above > beside * 1.6f) {
                        Column(Modifier.height(songH.u).fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally) {
                            Artwork(now.art, above)
                            VSpace(MUSIC_GAP)
                            SongText(now, titleAbove, wU, 2, TextAlign.Center, Modifier.fillMaxWidth())
                        }
                    } else {
                        val textW = wU - beside - 12f
                        Row(Modifier.height(songH.u).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            if (!needsAccess) {
                                Artwork(now?.art, beside)
                                HSpace(12f)
                            }
                            when {
                                now != null -> SongText(now, titleSize(now.title, textW, songH), textW, if (songH >= 160f) 3 else 2, TextAlign.Start, Modifier.weight(1f))
                                needsAccess -> DText("Tap ALLOW to see the song here. The buttons already work.", 18f, Modifier.weight(1f), p.textDim, FontWeight.Medium, maxLines = 4)
                                else -> DText("Nothing playing", 22f, Modifier.weight(1f), p.textDim, FontWeight.Medium, maxLines = 2)
                            }
                        }
                    }
                    VSpace(MUSIC_GAP)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.u)) {
                        // Without access Apex can't tell whether it's playing, so the button says it does both.
                        val middle = when {
                            needsAccess -> MediaIcon.PLAY_PAUSE
                            now?.playing == true -> MediaIcon.PAUSE
                            else -> MediaIcon.PLAY
                        }
                        MediaButton(MediaIcon.PREVIOUS, ctx.actions.previousSong, buttonH, Modifier.weight(1f))
                        MediaButton(middle, ctx.actions.playPause, buttonH, Modifier.weight(1.3f), primary = true)
                        MediaButton(MediaIcon.NEXT, ctx.actions.nextSong, buttonH, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

private const val NOW_PLAYING = "NOW PLAYING"

/**
 * How big to set [title] in a space [wU] x [hU]: on one line if that's big enough to read at a
 * glance, or else as big as lets it go over two without breaking its longest word.
 */
private fun titleSize(title: String?, wU: Float, hU: Float): Float {
    if (title == null) return 20f
    val oneLine = wU / (title.length.coerceAtLeast(1) * TITLE_EM)
    val longest = title.split(' ').maxOf { it.length }.coerceAtLeast(1)
    val fitted = if (oneLine >= 26f) oneLine else min(oneLine * 1.7f, wU / (longest * TITLE_EM))
    return min(hU * 0.2f, fitted).coerceIn(20f, 44f)
}

/** The title over up to [lines] lines, and the artist under it, a little smaller if that's what it takes to fit [wU]. */
@Composable
private fun SongText(now: NowPlaying, size: Float, wU: Float, lines: Int, align: TextAlign, modifier: Modifier) {
    val p = LocalPalette.current
    Column(modifier) {
        DText(now.title, size, Modifier.fillMaxWidth(), p.text, align = align, maxLines = lines)
        if (now.artist != null) {
            VSpace(4f)
            DText(now.artist, min(size * 0.78f, wU / (now.artist.length * TITLE_EM)).coerceIn(17f, 30f), Modifier.fillMaxWidth(), p.textDim, FontWeight.SemiBold, align = align)
        }
    }
}

private enum class MediaIcon { PREVIOUS, PLAY, PAUSE, PLAY_PAUSE, NEXT }

@Composable
private fun MediaButton(icon: MediaIcon, onClick: () -> Unit, heightU: Float, modifier: Modifier, primary: Boolean = false) {
    val p = LocalPalette.current
    val shape = controlShape()
    val fg = if (primary) p.onAccent else p.text
    Box(
        modifier
            .height(heightU.u)
            .clip(shape)
            .background(if (primary) p.accent else p.tileHi)
            .border(1.u, if (primary) p.accent else p.tileBorder, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val iconH = heightU * 0.43f
        Canvas(Modifier.width((iconH * 1.25f).u).height(iconH.u)) {
            val w = size.width
            val h = size.height
            /** A triangle from its flat side at [x0] to its point at [x1], whichever way that faces. */
            fun tri(x0: Float, x1: Float) = drawPath(Path().apply { moveTo(w * x0, 0f); lineTo(w * x1, h / 2f); lineTo(w * x0, h); close() }, fg)
            fun bar(x: Float, width: Float = 0.14f) = drawRect(fg, Offset(w * x, 0f), Size(w * width, h))
            when (icon) {
                MediaIcon.PLAY -> tri(0.22f, 0.86f)
                MediaIcon.PAUSE -> {
                    bar(0.24f, 0.2f)
                    bar(0.56f, 0.2f)
                }
                MediaIcon.PLAY_PAUSE -> {
                    tri(0f, 0.52f)
                    bar(0.62f)
                    bar(0.86f)
                }
                MediaIcon.NEXT -> {
                    tri(0.12f, 0.72f)
                    bar(0.74f)
                }
                MediaIcon.PREVIOUS -> {
                    bar(0.12f)
                    tri(0.88f, 0.28f)
                }
            }
        }
    }
}

/** Album art [sizeU] across, or a music note when the player doesn't share any. */
@Composable
private fun Artwork(art: ImageBitmap?, sizeU: Float) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(4.u)
    val modifier = Modifier.size(sizeU.u).clip(shape)
    if (art != null) {
        Image(art, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
        return
    }
    Box(modifier.background(p.tileHi).border(1.u, p.tileBorder, shape), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize(0.46f)) {
            val w = size.width
            val h = size.height
            val r = w * 0.2f
            drawCircle(p.label, r, Offset(w * 0.28f, h - r))
            drawCircle(p.label, r, Offset(w * 0.78f, h * 0.86f - r))
            drawRect(p.label, Offset(w * 0.28f + r * 0.7f, h * 0.12f), Size(w * 0.08f, h * 0.76f))
            drawRect(p.label, Offset(w * 0.78f + r * 0.7f, 0f), Size(w * 0.08f, h * 0.74f))
            drawPath(Path().apply {
                moveTo(w * 0.28f + r * 0.7f, h * 0.12f)
                lineTo(w * 0.86f + r * 0.7f, 0f)
                lineTo(w * 0.86f + r * 0.7f, h * 0.14f)
                lineTo(w * 0.28f + r * 0.7f, h * 0.26f)
                close()
            }, p.label)
        }
    }
}
