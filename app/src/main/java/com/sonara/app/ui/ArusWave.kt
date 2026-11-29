package com.sonara.app.ui

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.sonara.app.data.DetailMotionSpec
import com.sonara.app.data.deriveMiniHeaderColor
import com.sonara.app.data.derivePanelColor
import com.sonara.app.ui.theme.CurrentTokens
import com.sonara.app.ui.theme.DetailBgFallback
import com.sonara.app.ui.theme.Motion
import com.sonara.app.ui.theme.themeEasing
import com.sonara.app.ui.theme.WaveCream
import com.sonara.app.ui.theme.WaveGreen
import com.sonara.app.ui.theme.WaveLightGreen
import com.sonara.app.ui.theme.WaveRed
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
@Composable
fun ArusWaveProgress(
    progress: Float,
    playing: Boolean,
    onSeek: ((Float) -> Unit)? = null,
    onSeekEnd: (() -> Unit)? = null,
    showKnob: Boolean = true,
    amplitude: Dp = 5.dp,
    strokeWidth: Dp = 3.dp,
    height: Dp = 28.dp,
    waveColorA: Color = WaveLightGreen,
    waveColorB: Color = WaveRed,
    trackAlpha: Float = 0.28f,
    responsiveAmplitude: Boolean = false,
    markers: List<Float> = emptyList(),
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val flowing = playing && !reducedMotion
    var phase by remember { mutableStateOf(0f) }
    LaunchedEffect(flowing) {
        if (!flowing) return@LaunchedEffect
        var lastNanos = withFrameNanos { it }
        val periodMs = (Motion.waveFlowMs * 2).toFloat()
        while (true) {
            val nowNanos = withFrameNanos { it }
            val dtMs = (nowNanos - lastNanos) / 1_000_000f
            lastNanos = nowNanos
            phase = (phase + dtMs / periodMs * (2 * PI).toFloat()) % (2 * PI).toFloat()
        }
    }
    val phaseValue = phase
    val knobPulse = if (flowing) {
        val pulseTransition = rememberInfiniteTransition(label = "knob-pulse")
        pulseTransition.animateFloat(
            initialValue = 1f,
            targetValue = 1.15f,
            animationSpec = infiniteRepeatable(
                animation = tween(900),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "knob-pulse-scale",
        ).value
    } else {
        1f
    }
    val density = LocalDensity.current
    val waveTokens = CurrentTokens
    val animatedAmplitude by animateDpAsState(
        targetValue = if (responsiveAmplitude) {
            DetailMotionSpec.waveAmplitudeDp(playing, reducedMotion).dp
        } else {
            amplitude
        },
        animationSpec = tween(
            durationMillis = waveTokens.waveAmpMs,
            easing = themeEasing(waveTokens),
        ),
        label = "waveAmplitude",
    )
    val amplitudePx = with(density) { animatedAmplitude.toPx() }
    val strokePx = with(density) { strokeWidth.toPx() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .then(
                if (onSeek != null) {
                    Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            onSeek((down.position.x / size.width).coerceIn(0f, 1f))
                            down.consume()
                            var current = down
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == current.id }
                                    ?: break
                                if (!change.pressed) break
                                onSeek((change.position.x / size.width).coerceIn(0f, 1f))
                                change.consume()
                                current = change
                            }
                            onSeekEnd?.invoke()
                        }
                    }
                } else Modifier,
            ),
    ) {
        val width = size.width
        val centerY = size.height / 2f
        val wavelength = 48.dp.toPx()
        val frac = progress.coerceIn(0f, 1f)

        fun wavePath(colorPhase: Float): Path {
            val path = Path()
            var x = 0f
            var first = true
            while (x <= width) {
                val y = centerY + amplitudePx *
                    sin((2 * PI * x / wavelength).toFloat() + phaseValue + colorPhase).toFloat()
                if (first) {
                    path.moveTo(x, y)
                    first = false
                } else {
                    path.lineTo(x, y)
                }
                x += 4f
            }
            return path
        }

        val style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(wavePath(0f), waveColorA.copy(alpha = trackAlpha), style = style)
        drawPath(wavePath(PI.toFloat()), waveColorB.copy(alpha = trackAlpha), style = style)
        clipRect(right = width * frac) {
            drawPath(wavePath(0f), waveColorA, style = style)
            drawPath(wavePath(PI.toFloat()), waveColorB, style = style)
        }
        for (marker in markers) {
            val m = marker.coerceIn(0f, 1f)
            val x = width * m
            val tickHalf = amplitudePx + 3.dp.toPx()
            drawLine(
                color = waveColorB,
                start = Offset(x, centerY - tickHalf),
                end = Offset(x, centerY + tickHalf),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        if (showKnob && frac > 0f && frac < 1f) {
            val knobX = width * frac
            val knobY = centerY + amplitudePx *
                sin((2 * PI * knobX / wavelength).toFloat() + phaseValue).toFloat()
            drawCircle(
                color = Color.Black.copy(alpha = 0.22f),
                radius = 8.dp.toPx() * knobPulse,
                center = Offset(knobX, knobY + 1.dp.toPx()),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.35f),
                radius = 10.dp.toPx() * knobPulse,
                center = Offset(knobX, knobY),
            )
            drawCircle(
                color = Color.White,
                radius = 6.dp.toPx() * knobPulse,
                center = Offset(knobX, knobY),
            )
        }
    }
}

@Composable
fun ArusWaveDecoration(
    playing: Boolean,
    modifier: Modifier = Modifier,
    amplitude: Dp = 6.dp,
) {
    val reducedMotion = rememberReducedMotion()
    val animated = playing && !reducedMotion
    val phaseValue = if (animated) {
        val transition = rememberInfiniteTransition(label = "arus-decor")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                tween(Motion.waveFlowMs * 2, easing = LinearEasing),
            ),
            label = "arus-decor-phase",
        ).value
    } else {
        0f
    }
    val density = LocalDensity.current
    val amplitudePx = with(density) { amplitude.toPx() }

    Canvas(modifier = modifier.fillMaxWidth().height(24.dp)) {
        val width = size.width
        val centerY = size.height / 2f
        val wavelength = 48.dp.toPx()
        val style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun wavePath(colorPhase: Float): Path {
            val path = Path()
            var x = 0f
            var first = true
            while (x <= width) {
                val y = centerY + amplitudePx *
                    sin((2 * PI * x / wavelength).toFloat() + phaseValue + colorPhase).toFloat()
                if (first) {
                    path.moveTo(x, y)
                    first = false
                } else {
                    path.lineTo(x, y)
                }
                x += 4f
            }
            return path
        }
        drawPath(wavePath(0f), WaveGreen.copy(alpha = 0.85f), style = style)
        drawPath(wavePath(PI.toFloat()), WaveRed.copy(alpha = 0.85f), style = style)
    }
}

@Composable
fun PosterWaveDecoration(
    playing: Boolean,
    modifier: Modifier = Modifier,
    amplitude: Dp = 5.dp,
) {
    val reducedMotion = rememberReducedMotion()
    val animated = playing && !reducedMotion
    val phaseValue = if (animated) {
        val transition = rememberInfiniteTransition(label = "poster-wave")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                tween(Motion.waveFlowMs * 2, easing = LinearEasing),
            ),
            label = "poster-wave-phase",
        ).value
    } else {
        0f
    }
    val density = LocalDensity.current
    val amplitudePx = with(density) { amplitude.toPx() }
    Canvas(modifier = modifier.fillMaxWidth().height(22.dp)) {
        val width = size.width
        val centerY = size.height / 2f
        val wavelength = 44.dp.toPx()
        val style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun wavePath(colorPhase: Float): Path {
            val path = Path()
            var x = 0f
            var first = true
            while (x <= width) {
                val y = centerY + amplitudePx *
                    sin((2 * PI * x / wavelength).toFloat() + phaseValue + colorPhase).toFloat()
                if (first) {
                    path.moveTo(x, y)
                    first = false
                } else {
                    path.lineTo(x, y)
                }
                x += 4f
            }
            return path
        }
        drawPath(wavePath(0f), WaveGreen.copy(alpha = 0.95f), style = style)
        drawPath(wavePath(PI.toFloat()), WaveCream.copy(alpha = 0.95f), style = style)
    }
}

private suspend fun extractArtworkAverageColor(
    context: android.content.Context,
    imageUrl: String,
): Triple<Int, Int, Int>? {
    val loader = coil.Coil.imageLoader(context)
    val result = loader.execute(
        ImageRequest.Builder(context)
            .data(imageUrl)
            .size(64, 64)
            .allowHardware(false)
            .build(),
    )
    val drawable = (result as? SuccessResult)?.drawable as? BitmapDrawable
        ?: return null
    val bmp = drawable.bitmap
    var rSum = 0L
    var gSum = 0L
    var bSum = 0L
    var count = 0L
    val step = 4
    for (y in 0 until bmp.height step step) {
        for (x in 0 until bmp.width step step) {
            val px = bmp.getPixel(x, y)
            val a = android.graphics.Color.alpha(px)
            if (a < 128) continue
            rSum += android.graphics.Color.red(px)
            gSum += android.graphics.Color.green(px)
            bSum += android.graphics.Color.blue(px)
            count++
        }
    }
    if (count == 0L) return null
    return Triple((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
}

@Composable
fun rememberDominantColor(imageUrl: String?, fallback: Color = DetailBgFallback): Color {
    val context = LocalContext.current
    var color by remember { mutableStateOf(fallback) }
    LaunchedEffect(imageUrl) {
        if (imageUrl.isNullOrBlank()) {
            color = fallback
            return@LaunchedEffect
        }
        val avg = withContext(Dispatchers.IO) {
            runCatching { extractArtworkAverageColor(context, imageUrl) }.getOrNull()
        }
        color = avg?.let { (r, g, b) ->
            Color(
                red = (r * 0.38f).toInt(),
                green = (g * 0.38f).toInt(),
                blue = (b * 0.38f).toInt(),
            )
        } ?: fallback
    }
    return color
}

data class DetailPanelColors(val panel: Color, val miniHeader: Color)

@Composable
fun rememberDetailPanelColors(imageUrl: String?): DetailPanelColors? {
    val context = LocalContext.current
    var avg by remember { mutableStateOf<Triple<Int, Int, Int>?>(null) }
    LaunchedEffect(imageUrl) {
        if (imageUrl.isNullOrBlank()) {
            avg = null
            return@LaunchedEffect
        }
        avg = withContext(Dispatchers.IO) {
            runCatching { extractArtworkAverageColor(context, imageUrl) }.getOrNull()
        }
    }
    val a = avg ?: return null
    val panelArgb = derivePanelColor(
        (0xFF shl 24) or (a.first shl 16) or (a.second shl 8) or a.third,
    )
    return DetailPanelColors(
        panel = Color(panelArgb),
        miniHeader = Color(deriveMiniHeaderColor(panelArgb)),
    )
}

data class WavePalette(val colorA: Color, val colorB: Color)

val WaveFallbackPalette = WavePalette(WaveLightGreen, WaveRed)

@Composable
fun rememberWavePalette(imageUrl: String?): WavePalette {
    val context = LocalContext.current
    var target by remember { mutableStateOf(WaveFallbackPalette) }
    val animatedA by animateColorAsState(
        targetValue = target.colorA,
        animationSpec = tween(600),
        label = "waveA",
    )
    val animatedB by animateColorAsState(
        targetValue = target.colorB,
        animationSpec = tween(600),
        label = "waveB",
    )
    LaunchedEffect(imageUrl) {
        if (imageUrl.isNullOrBlank()) {
            target = WaveFallbackPalette
            return@LaunchedEffect
        }
        val extracted = withContext(Dispatchers.IO) {
            runCatching { extractWavePalette(context, imageUrl) }.getOrNull()
        }
        target = extracted ?: WaveFallbackPalette
    }
    return WavePalette(animatedA, animatedB)
}

private suspend fun extractWavePalette(context: android.content.Context, imageUrl: String): WavePalette? {
    val loader = coil.Coil.imageLoader(context)
    val result = loader.execute(
        ImageRequest.Builder(context)
            .data(imageUrl)
            .size(64, 64)
            .allowHardware(false)
            .build(),
    )
    val drawable = (result as? SuccessResult)?.drawable as? BitmapDrawable
        ?: return null
    val bmp = drawable.bitmap
    val counts = HashMap<Int, Int>()
    val step = 2
    for (y in 0 until bmp.height step step) {
        for (x in 0 until bmp.width step step) {
            val px = bmp.getPixel(x, y)
            if (android.graphics.Color.alpha(px) < 128) continue
            val key = (android.graphics.Color.red(px) shr 4 shl 8) or
                (android.graphics.Color.green(px) shr 4 shl 4) or
                (android.graphics.Color.blue(px) shr 4)
            counts[key] = (counts[key] ?: 0) + 1
        }
    }
    if (counts.isEmpty()) return null
    val ranked = counts.entries.sortedByDescending { it.value }
    val dominantKey = ranked.first().key
    val dominantHsv = FloatArray(3)
    android.graphics.Color.colorToHSV(bucketCenter(dominantKey), dominantHsv)
    val companionKey = ranked.firstOrNull { entry ->
        if (entry.key == dominantKey) return@firstOrNull false
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(bucketCenter(entry.key), hsv)
        var diff = kotlin.math.abs(hsv[0] - dominantHsv[0]) % 360f
        if (diff > 180f) diff = 360f - diff
        diff >= 50f
    }?.key ?: ranked.getOrNull(1)?.key ?: dominantKey
    return WavePalette(
        colorA = normalizePaletteColor(bucketCenter(dominantKey)),
        colorB = normalizePaletteColor(bucketCenter(companionKey)),
    )
}

private fun bucketCenter(key: Int): Int {
    val r = ((key shr 8) and 0xF) * 16 + 8
    val g = ((key shr 4) and 0xF) * 16 + 8
    val b = (key and 0xF) * 16 + 8
    return android.graphics.Color.rgb(r, g, b)
}

private fun normalizePaletteColor(argb: Int): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(argb, hsv)
    hsv[1] = hsv[1].coerceAtLeast(0.55f)
    hsv[2] = hsv[2].coerceIn(0.45f, 0.75f)
    val normalized = android.graphics.Color.HSVToColor(hsv)
    return Color(normalized)
}

fun prefetchArtwork(context: android.content.Context, urls: List<String?>) {
    val loader = coil.Coil.imageLoader(context)
    for (url in urls) {
        if (url.isNullOrBlank()) continue
        runCatching {
            loader.enqueue(
                ImageRequest.Builder(context)
                    .data(url)
                    .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
                    .diskCachePolicy(coil.request.CachePolicy.ENABLED)
                    .build(),
            )
        }
    }
}
