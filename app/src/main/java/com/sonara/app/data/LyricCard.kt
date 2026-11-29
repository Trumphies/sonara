package com.sonara.app.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import coil.Coil
import coil.request.ImageRequest
import com.sonara.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min

object LyricCard {
    const val WIDTH = 1080

    const val MAX_HEIGHT = 1350

    const val MAX_LINES = 5

    const val CLEARANCE = 66f

    const val FALLBACK_TINT = 0xFF4A6B84.toInt()

    private const val MARGIN = 72f
    private const val CARD_PAD = 54f
    private const val CARD_RADIUS = 60f
    private const val HEADER_ART = 120f
    private const val HEADER_RIGHT_RESERVE = 170f
    private const val BASE_TEXT_SIZE = 81f
    private const val MIN_TEXT_SIZE = 52f
    private const val LINE_SPACING = 1.22f
    private const val MAX_WRAPS_PER_LINE = 2
    private const val FOOTER_H = 86f

    private const val COLOR_NEON_CYAN = 0xFF22D3EE.toInt()
    private const val COLOR_NEON_PINK = 0xFFFF5C8A.toInt()
    private const val COLOR_NEON_BG = 0xFF0A0A12.toInt()
    private const val COLOR_STICKER_BG = 0xFFFFD23F.toInt()
    private const val COLOR_CASSETTE_BG = 0xFFE8DCC3.toInt()
    private const val COLOR_CASSETTE_DARK = 0xFF4A3B28.toInt()
    private const val COLOR_HIGHLIGHT = 0x66FFD54F.toInt()
    private const val COLOR_HEADLINE_BG = 0xFFFFF3D6.toInt()

    private const val COLOR_PAPER = 0xFFFFF9ED.toInt()
    private const val COLOR_INK = 0xFF1B1813.toInt()
    private const val COLOR_MUTED = 0xFF8A8378.toInt()
    private const val COLOR_ORANGE = 0xFFFF4E24.toInt()
    private const val COLOR_GREEN = 0xFF1FA34F.toInt()
    private const val COLOR_YELLOW = 0xFFE8B93C.toInt()
    private const val COLOR_PURPLE = 0xFF8A6FA8.toInt()
    private const val COLOR_DARK = 0xFF14100C.toInt()
    private const val COLOR_SUNSET_TOP = 0xFFF6C9D9.toInt()
    private const val COLOR_SUNSET_MID = 0xFFF9B98A.toInt()
    private const val COLOR_SUNSET_BOTTOM = 0xFFF2A37E.toInt()
    private const val COLOR_TINTED_INK = 0xFFFFFFFF.toInt()
    private const val COLOR_TINTED_MUTED = 0xB3FFFFFF.toInt()
    private const val COLOR_ACCENT_LIGHT = 0xFFFFB59A.toInt()
    private const val COLOR_ART_DISC = 0xFFE8875B.toInt()
    private const val COLOR_ART_DARK = 0xFF7A2D08.toInt()

    enum class CardStyle { PAPER, TINTED }

    enum class LyricCardDesign(val displayName: String) {
        GROTESQUE("Grotesque"),
        SPOTLIGHT("Spotlight"),
        GALLERY("Gallery"),
        HEADLINE("Headline"),
        STICKER("Sticker"),
        NEON("Neon"),
        CASSETTE("Cassette");

        companion object {
            fun fromStorage(raw: String?): LyricCardDesign = try {
                valueOf(raw ?: "")
            } catch (_: Exception) {
                GROTESQUE
            }
        }
    }

    private data class VisualLine(val text: String, val lyricIndex: Int)

    private data class MeasuredCard(
        val visualLines: List<VisualLine>,
        val lyricHeight: Float,
        val totalHeight: Float,
        val textSize: Float,
    )

    private fun lyricPaint(textSize: Float, lyricTypeface: Typeface?): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK
            this.textSize = textSize
            typeface = lyricTypeface?.let { Typeface.create(it, Typeface.BOLD) }
                ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = -0.02f
        }

    private fun wrapLyricLine(
        text: String,
        paint: TextPaint,
        maxWidth: Float,
    ): List<String> {
        val words = text.split(" ")
        val wraps = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val trial = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(trial) <= maxWidth || current.isEmpty()) {
                current = trial
            } else {
                wraps += current
                current = word
            }
        }
        if (current.isNotEmpty()) wraps += current
        if (wraps.size <= MAX_WRAPS_PER_LINE) return wraps
        val rest = wraps.drop(1).joinToString(" ")
        val second = TextUtils.ellipsize(
            rest, paint, maxWidth, TextUtils.TruncateAt.END,
        ).toString()
        return listOf(wraps[0], second)
    }

    private data class DesignMeasureSpec(
        val maxWidth: Float,
        val baseSize: Float,
        val minSize: Float,
        val spacing: Float,
        val headerH: Float,
        val footerH: Float,
        val topPad: Float,
        val bottomPad: Float,
        val perLineExtra: Float = 0f,
    )

    private fun measureSpecFor(design: LyricCardDesign): DesignMeasureSpec =
        when (design) {
            LyricCardDesign.GROTESQUE -> DesignMeasureSpec(
                WIDTH - MARGIN * 2f - CARD_PAD * 2f, BASE_TEXT_SIZE, MIN_TEXT_SIZE,
                LINE_SPACING, HEADER_ART, FOOTER_H, MARGIN + CARD_PAD, MARGIN + CARD_PAD,
            )
            LyricCardDesign.SPOTLIGHT -> DesignMeasureSpec(
                730f, 62f, 44f,
                1.30f, HEADER_ART, 96f, MARGIN + CARD_PAD, MARGIN + CARD_PAD,
            )
            LyricCardDesign.GALLERY -> DesignMeasureSpec(
                WIDTH - 192f - 108f, 58f, 42f,
                1.35f, 110f, 110f, 150f, 150f,
            )
            LyricCardDesign.HEADLINE -> DesignMeasureSpec(
                WIDTH - MARGIN * 2f - CARD_PAD * 2f, 72f, 50f,
                1.25f, 150f, 90f, MARGIN + CARD_PAD, MARGIN + CARD_PAD,
            )
            LyricCardDesign.STICKER -> DesignMeasureSpec(
                WIDTH - MARGIN * 2f - 120f, 64f, 40f,
                LINE_SPACING, HEADER_ART, 100f, MARGIN + CARD_PAD, MARGIN + CARD_PAD,
                perLineExtra = 44f,
            )
            LyricCardDesign.NEON -> DesignMeasureSpec(
                WIDTH - 192f - 108f, 60f, 42f,
                1.30f, HEADER_ART, 96f, 150f, 150f,
            )
            LyricCardDesign.CASSETTE -> DesignMeasureSpec(
                WIDTH - MARGIN * 2f - 120f, 56f, 42f,
                1.50f, 200f, 100f, MARGIN + CARD_PAD, MARGIN + CARD_PAD,
            )
        }

    private fun measureDesign(
        lines: List<String>,
        spec: DesignMeasureSpec,
        makePaint: (Float) -> TextPaint,
    ): MeasuredCard {
        var textSize = spec.baseSize
        var measured: MeasuredCard? = null
        while (true) {
            val paint = makePaint(textSize)
            val visual = lines.flatMapIndexed { index, line ->
                wrapLyricLine(line, paint, spec.maxWidth).map { VisualLine(it, index) }
            }
            val lyricHeight = visual.size * textSize * spec.spacing +
                spec.perLineExtra * lines.size
            val totalHeight = spec.topPad + spec.headerH + CLEARANCE +
                lyricHeight + CLEARANCE + spec.footerH + spec.bottomPad
            measured = MeasuredCard(visual, lyricHeight, totalHeight, textSize)
            if (totalHeight <= MAX_HEIGHT || textSize <= spec.minSize) break
            textSize -= 2f
        }
        return measured!!
    }

    private fun measureCard(
        lines: List<String>,
        lyricTypeface: Typeface?,
    ): MeasuredCard = measureDesign(
        lines,
        measureSpecFor(LyricCardDesign.GROTESQUE),
    ) { size -> lyricPaint(size, lyricTypeface) }

    private fun designLyricPaint(
        textSize: Float,
        face: Typeface?,
        bold: Boolean,
        italic: Boolean,
        letterSpacing: Float,
    ): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_INK
        this.textSize = textSize
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        typeface = face?.let { Typeface.create(it, style) }
            ?: Typeface.create(Typeface.DEFAULT, style)
        this.letterSpacing = letterSpacing
    }

    private fun wavePath(
        phase: Float,
        centerY: Float,
        amplitude: Float,
        wavelength: Float,
        x0: Float,
        x1: Float,
    ): Path {
        val path = Path()
        var x = x0
        val step = 10f
        path.moveTo(x0, centerY + amplitude * kotlin.math.sin(phase))
        while (x <= x1) {
            val y = centerY + amplitude *
                kotlin.math.sin(phase + 2f * Math.PI.toFloat() * x / wavelength)
            path.lineTo(x, y)
            x += step
        }
        return path
    }

    private fun drawStar(canvas: Canvas, cx: Float, cy: Float, r: Float, paint: Paint) {
        val path = Path()
        val k = 0.22f
        path.moveTo(cx, cy - r)
        path.quadTo(cx + r * k, cy - r * k, cx + r, cy)
        path.quadTo(cx + r * k, cy + r * k, cx, cy + r)
        path.quadTo(cx - r * k, cy + r * k, cx - r, cy)
        path.quadTo(cx - r * k, cy - r * k, cx, cy - r)
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun drawRipplesMark(canvas: Canvas, cx: Float, cy: Float, paint: Paint) {
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = COLOR_ORANGE
        paint.strokeWidth = 5f
        canvas.drawCircle(cx, cy, 15f, paint)
        paint.color = COLOR_GREEN
        paint.strokeWidth = 4f
        canvas.drawCircle(cx, cy, 9f, paint)
        paint.style = Paint.Style.FILL
        paint.color = COLOR_ORANGE
        canvas.drawCircle(cx, cy, 5.5f, paint)
    }

    fun renderBitmap(
        lyricLines: List<String>,
        title: String,
        artist: String,
        source: String,
        lyricTypeface: Typeface? = null,
        activeLineIndex: Int = -1,
        style: CardStyle = CardStyle.PAPER,
        artwork: Bitmap? = null,
        tintColor: Int? = null,
        design: LyricCardDesign = LyricCardDesign.GROTESQUE,
    ): Bitmap {
        val shown = lyricLines.filter { it.isNotBlank() }.take(MAX_LINES)
        val spec = measureSpecFor(design)
        val measured = when (design) {
            LyricCardDesign.GROTESQUE -> measureCard(shown, lyricTypeface)
            LyricCardDesign.SPOTLIGHT -> measureDesign(shown, spec) { size ->
                designLyricPaint(size, Typeface.SERIF, false, false, 0f)
            }
            LyricCardDesign.GALLERY -> measureDesign(shown, spec) { size ->
                designLyricPaint(size, Typeface.SERIF, false, false, 0.01f)
            }
            LyricCardDesign.HEADLINE -> measureDesign(shown, spec) { size ->
                designLyricPaint(size, Typeface.DEFAULT, true, false, 0.02f)
            }
            LyricCardDesign.STICKER -> measureDesign(shown, spec) { size ->
                lyricPaint(size, lyricTypeface)
            }
            LyricCardDesign.NEON -> measureDesign(shown, spec) { size ->
                designLyricPaint(size, Typeface.MONOSPACE, true, false, 0.01f)
            }
            LyricCardDesign.CASSETTE -> measureDesign(shown, spec) { size ->
                designLyricPaint(size, Typeface.MONOSPACE, false, false, 0f)
            }
        }
        val height = measured.totalHeight.toInt()
        val bitmap = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        if (design != LyricCardDesign.GROTESQUE) {
            val accentPos =
                if (activeLineIndex in shown.indices) activeLineIndex else shown.size / 2
            val isTintedDesign = style == CardStyle.TINTED
            val headerTop = spec.topPad
            val headerBottom = headerTop + spec.headerH
            val lyricTop = headerBottom + CLEARANCE
            val footerTop = lyricTop + measured.lyricHeight + CLEARANCE
            val innerL = MARGIN + CARD_PAD
            val innerR = WIDTH - MARGIN - CARD_PAD

            fun artBox(x: Float, y: Float, size: Float, round: Float, cardColor: Int) {
                if (artwork != null) {
                    canvas.save()
                    val clip = Path().apply {
                        addRoundRect(RectF(x, y, x + size, y + size),
                            round, round, Path.Direction.CW)
                    }
                    canvas.clipPath(clip)
                    val side = min(artwork.width, artwork.height)
                    val src = Rect(
                        (artwork.width - side) / 2, (artwork.height - side) / 2,
                        (artwork.width + side) / 2, (artwork.height + side) / 2,
                    )
                    canvas.drawBitmap(artwork, src, RectF(x, y, x + size, y + size), null)
                    canvas.restore()
                } else {
                    val cx = x + size / 2f
                    val cy = y + size / 2f
                    val discPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                    discPaint.color = COLOR_ART_DISC
                    canvas.drawCircle(cx, cy, size / 2f, discPaint)
                    discPaint.style = Paint.Style.STROKE
                    discPaint.color = COLOR_ORANGE
                    discPaint.strokeWidth = 6f
                    canvas.drawCircle(cx, cy, size * 0.37f, discPaint)
                    discPaint.style = Paint.Style.FILL
                    discPaint.color = cardColor
                    canvas.drawCircle(cx, cy, size * 0.12f, discPaint)
                }
            }

            fun titleBlock(
                x: Float, y: Float, maxW: Float,
                mainColor: Int, mutedColor: Int, serif: Boolean, size: Float = 42f,
            ) {
                val face = if (serif) Typeface.SERIF else Typeface.DEFAULT
                val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = mainColor
                    textSize = size
                    typeface = Typeface.create(face, Typeface.BOLD)
                }
                val shownTitle = TextUtils.ellipsize(
                    title, titlePaint, maxW, TextUtils.TruncateAt.END,
                ).toString()
                canvas.drawText(shownTitle, x, y + 54f, titlePaint)
                val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = mutedColor
                    textSize = 34f
                    typeface = face
                }
                val shownArtist = TextUtils.ellipsize(
                    artist, artistPaint, maxW, TextUtils.TruncateAt.END,
                ).toString()
                if (shownArtist.isNotBlank()) {
                    canvas.drawText(shownArtist, x, y + 102f, artistPaint)
                }
            }

            fun brandRow(y: Float, mainColor: Int, center: Boolean) {
                val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = mainColor
                    textSize = 36f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    letterSpacing = 0.35f
                }
                if (center) {
                    val w = brandPaint.measureText("SONARA")
                    drawRipplesMark(canvas, (WIDTH - w) / 2f - 26f, y, Paint(Paint.ANTI_ALIAS_FLAG))
                    canvas.drawText("SONARA", (WIDTH - w) / 2f, y + 13f, brandPaint)
                } else {
                    drawRipplesMark(canvas, innerL + 18f, y, Paint(Paint.ANTI_ALIAS_FLAG))
                    canvas.drawText("SONARA", innerL + 44f, y + 13f, brandPaint)
                }
            }

            when (design) {
                LyricCardDesign.SPOTLIGHT -> {
                    val bg = if (isTintedDesign) COLOR_DARK else (tintColor ?: FALLBACK_TINT)
                    canvas.drawColor(bg)
                    val mainColor = COLOR_TINTED_INK
                    val mutedColor = COLOR_TINTED_MUTED
                    val accentColor = COLOR_ACCENT_LIGHT
                    artBox(innerL, headerTop, HEADER_ART, 24f, bg)
                    titleBlock(innerL + HEADER_ART + 36f, headerTop,
                        innerR - innerL - HEADER_ART - 36f, mainColor, mutedColor, true)
                    val waveY = headerBottom + CLEARANCE / 2f
                    val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        this.style = Paint.Style.STROKE
                        strokeWidth = 6f
                        strokeCap = Paint.Cap.ROUND
                    }
                    wavePaint.color = COLOR_GREEN
                    canvas.drawPath(wavePath(0f, waveY, 8f, 360f, innerL, innerR), wavePaint)
                    wavePaint.color = COLOR_ORANGE
                    canvas.drawPath(
                        wavePath(Math.PI.toFloat(), waveY, 8f, 360f, innerL, innerR), wavePaint,
                    )
                    val paint = designLyricPaint(measured.textSize, Typeface.SERIF,
                        false, false, 0f)
                    val metrics = paint.fontMetrics
                    val advance = measured.textSize * spec.spacing
                    for ((i, visual) in measured.visualLines.withIndex()) {
                        val isActive = visual.lyricIndex == accentPos
                        val linePaint = designLyricPaint(
                            if (isActive) measured.textSize * 1.12f else measured.textSize,
                            Typeface.SERIF, isActive, isActive, 0f,
                        ).apply { color = if (isActive) accentColor else mainColor }
                        val w = linePaint.measureText(visual.text)
                        val baseline = lyricTop - metrics.ascent + i * advance
                        canvas.drawText(visual.text, (WIDTH - w) / 2f, baseline, linePaint)
                    }
                    brandRow(footerTop + 40f, mainColor, center = true)
                }
                LyricCardDesign.GALLERY -> {
                    val bg = if (isTintedDesign) COLOR_DARK else 0xFFFFFFFF.toInt()
                    val mainColor = if (isTintedDesign) COLOR_TINTED_INK else COLOR_INK
                    val mutedColor = if (isTintedDesign) COLOR_TINTED_MUTED else COLOR_MUTED
                    canvas.drawColor(bg)
                    val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = if (isTintedDesign) 0xFFD8D2C4.toInt() else COLOR_INK
                        this.style = Paint.Style.STROKE
                        strokeWidth = 2f
                    }
                    canvas.drawRect(36f, 36f, WIDTH - 36f, height - 36f, framePaint)
                    val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = mutedColor
                        textSize = 26f
                        typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
                        letterSpacing = 0.3f
                    }
                    canvas.drawText("SONARA  ·  LYRICS", innerL, headerTop + 8f, labelPaint)
                    canvas.drawLine(innerL, headerTop + 30f, innerR, headerTop + 30f,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mutedColor })
                    artBox(innerL, headerTop + 48f, 96f, 12f, bg)
                    titleBlock(innerL + 96f + 24f, headerTop + 48f,
                        innerR - innerL - 120f, mainColor, mutedColor, true, 36f)
                    val paint = designLyricPaint(measured.textSize, Typeface.SERIF,
                        false, false, 0.01f)
                    val metrics = paint.fontMetrics
                    val advance = measured.textSize * spec.spacing
                    for ((i, visual) in measured.visualLines.withIndex()) {
                        paint.color = if (visual.lyricIndex == accentPos) COLOR_ORANGE else mainColor
                        val baseline = lyricTop - metrics.ascent + i * advance
                        canvas.drawText(visual.text, innerL, baseline, paint)
                    }
                    canvas.drawLine(innerL, footerTop + 8f, innerR, footerTop + 8f,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mutedColor })
                    brandRow(footerTop + 48f, mainColor, center = false)
                }
                LyricCardDesign.HEADLINE -> {
                    canvas.drawColor(COLOR_HEADLINE_BG)
                    val mastPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = COLOR_INK
                        textSize = 92f
                        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                        letterSpacing = 0.08f
                    }
                    val mastW = mastPaint.measureText("SONARA")
                    canvas.drawText("SONARA", (WIDTH - mastW) / 2f, headerTop + 84f, mastPaint)
                    val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = COLOR_INK
                        strokeWidth = 4f
                    }
                    canvas.drawLine(innerL, headerTop + 104f, innerR, headerTop + 104f, rulePaint)
                    canvas.drawLine(innerL, headerTop + 112f, innerR, headerTop + 112f, rulePaint)
                    val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = COLOR_INK
                        textSize = 30f
                        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                        letterSpacing = 0.2f
                    }
                    artBox(innerL, headerTop + 128f, 72f, 8f, COLOR_HEADLINE_BG)
                    val sub = (if (title.isNotBlank()) title.uppercase() else "") +
                        (if (artist.isNotBlank()) "  —  ${artist.uppercase()}" else "")
                    canvas.drawText(
                        TextUtils.ellipsize(sub, subPaint, innerR - innerL - 88f,
                            TextUtils.TruncateAt.END).toString(),
                        innerL + 88f, headerTop + 176f, subPaint,
                    )
                    val paint = designLyricPaint(measured.textSize, Typeface.DEFAULT,
                        true, false, 0.02f)
                    val metrics = paint.fontMetrics
                    val advance = measured.textSize * spec.spacing
                    for ((i, visual) in measured.visualLines.withIndex()) {
                        val upper = visual.text.uppercase()
                        val linePaint = designLyricPaint(measured.textSize,
                            Typeface.DEFAULT, true, false, 0.02f)
                        val w = linePaint.measureText(upper)
                        val baseline = lyricTop - metrics.ascent + i * advance
                        if (visual.lyricIndex == accentPos) {
                            canvas.drawRect(innerL - 12f, baseline - measured.textSize * 0.82f,
                                innerL + w + 12f, baseline + measured.textSize * 0.30f,
                                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    color = 0x55FF4E24.toInt()
                                })
                        }
                        linePaint.color = COLOR_INK
                        canvas.drawText(upper, innerL, baseline, linePaint)
                    }
                    canvas.drawLine(innerL, footerTop + 8f, innerR, footerTop + 8f, rulePaint)
                    brandRow(footerTop + 48f, COLOR_INK, center = true)
                }
                LyricCardDesign.STICKER -> {
                    canvas.drawColor(COLOR_STICKER_BG)
                    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_YELLOW }
                    var dy = 40f
                    var rowIdx = 0
                    while (dy < height) {
                        var dx = if (rowIdx % 2 == 0) 40f else 72f
                        while (dx < WIDTH) {
                            canvas.drawCircle(dx, dy, 6f, dotPaint)
                            dx += 64f
                        }
                        dy += 64f
                        rowIdx++
                    }
                    val headerChip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
                    canvas.drawRoundRect(innerL - 18f, headerTop - 18f, innerR + 18f,
                        headerBottom + 18f, 28f, 28f, headerChip)
                    artBox(innerL, headerTop, HEADER_ART, 24f, 0xFFFFFFFF.toInt())
                    titleBlock(innerL + HEADER_ART + 36f, headerTop,
                        innerR - innerL - HEADER_ART - 36f, COLOR_INK, COLOR_MUTED, false)
                    val paint = lyricPaint(measured.textSize, lyricTypeface)
                    val metrics = paint.fontMetrics
                    val advance = measured.textSize * spec.spacing
                    val groups = measured.visualLines.groupBy { it.lyricIndex }.entries
                        .sortedBy { it.key }
                    var cursorY = lyricTop
                    for ((gIdx, group) in groups.withIndex()) {
                        val groupH = group.value.size * advance
                        val skew = if (gIdx % 2 == 0) 12f else -12f
                        val chipTop = cursorY
                        val chipBottom = cursorY + groupH + 24f
                        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = 0x33000000.toInt()
                        }
                        val chipPath = Path().apply {
                            moveTo(innerL + skew, chipTop + 8f)
                            lineTo(innerR + skew, chipTop + 8f)
                            lineTo(innerR - skew, chipBottom + 8f)
                            lineTo(innerL - skew, chipBottom + 8f)
                            close()
                        }
                        canvas.drawPath(chipPath, shadowPaint)
                        val isActive = group.key == accentPos
                        val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = if (isActive) COLOR_ORANGE else 0xFFFFFFFF.toInt()
                        }
                        val chipPath2 = Path().apply {
                            moveTo(innerL + skew, chipTop)
                            lineTo(innerR + skew, chipTop)
                            lineTo(innerR - skew, chipBottom)
                            lineTo(innerL - skew, chipBottom)
                            close()
                        }
                        canvas.drawPath(chipPath2, chipPaint)
                        canvas.drawPath(chipPath2, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = COLOR_INK
                            this.style = Paint.Style.STROKE
                            strokeWidth = 3f
                        })
                        paint.color = if (isActive) 0xFFFFFFFF.toInt() else COLOR_INK
                        for ((vi, visual) in group.value.withIndex()) {
                            val baseline = chipTop + 12f - metrics.ascent + vi * advance
                            canvas.drawText(visual.text, innerL + 28f, baseline, paint)
                        }
                        cursorY = chipBottom + 24f
                    }
                    val doodlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
                    doodlePaint.color = COLOR_ORANGE
                    drawStar(canvas, innerR - 40f, footerTop + 30f, 24f, doodlePaint)
                    doodlePaint.style = Paint.Style.STROKE
                    doodlePaint.color = COLOR_PURPLE
                    doodlePaint.strokeWidth = 5f
                    canvas.drawCircle(innerL + 30f, footerTop + 30f, 12f, doodlePaint)
                    brandRow(footerTop + 48f, COLOR_INK, center = false)
                }
                LyricCardDesign.NEON -> {
                    canvas.drawColor(COLOR_NEON_BG)
                    val frameRect = RectF(48f, 48f, WIDTH - 48f, height - 48f)
                    val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        this.style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                    }
                    framePaint.color = 0x3322D3EE.toInt()
                    framePaint.strokeWidth = 12f
                    canvas.drawRoundRect(frameRect.left, frameRect.top, frameRect.right,
                        frameRect.bottom, 36f, 36f, framePaint)
                    framePaint.color = 0x6622D3EE.toInt()
                    framePaint.strokeWidth = 6f
                    canvas.drawRoundRect(frameRect.left, frameRect.top, frameRect.right,
                        frameRect.bottom, 36f, 36f, framePaint)
                    framePaint.color = COLOR_NEON_CYAN
                    framePaint.strokeWidth = 3f
                    canvas.drawRoundRect(frameRect.left, frameRect.top, frameRect.right,
                        frameRect.bottom, 36f, 36f, framePaint)
                    artBox(innerL, headerTop, HEADER_ART, 24f, COLOR_NEON_BG)
                    canvas.drawRoundRect(innerL, headerTop, innerL + HEADER_ART,
                        headerTop + HEADER_ART, 24f, 24f,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = COLOR_NEON_CYAN
                            this.style = Paint.Style.STROKE
                            strokeWidth = 3f
                        })
                    titleBlock(innerL + HEADER_ART + 36f, headerTop,
                        innerR - innerL - HEADER_ART - 36f, 0xFFFFFFFF.toInt(),
                        COLOR_TINTED_MUTED, false)
                    val paint = designLyricPaint(measured.textSize, Typeface.MONOSPACE,
                        true, false, 0.01f)
                    val metrics = paint.fontMetrics
                    val advance = measured.textSize * spec.spacing
                    for ((i, visual) in measured.visualLines.withIndex()) {
                        val isActive = visual.lyricIndex == accentPos
                        val linePaint = designLyricPaint(measured.textSize,
                            Typeface.MONOSPACE, true, false, 0.01f)
                        val baseline = lyricTop - metrics.ascent + i * advance
                        if (isActive) {
                            linePaint.color = 0x66FF5C8A.toInt()
                            canvas.drawText(visual.text, innerL, baseline, linePaint)
                            canvas.drawText(visual.text, innerL, baseline, linePaint)
                            linePaint.color = COLOR_NEON_PINK
                            canvas.drawText(visual.text, innerL, baseline, linePaint)
                        } else {
                            linePaint.color = COLOR_NEON_CYAN
                            canvas.drawText(visual.text, innerL, baseline, linePaint)
                        }
                    }
                    val signPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = COLOR_NEON_PINK
                        this.style = Paint.Style.STROKE
                        strokeWidth = 3f
                    }
                    val signText = "SONARA"
                    val signTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = COLOR_NEON_PINK
                        textSize = 36f
                        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                        letterSpacing = 0.35f
                    }
                    val signW = signTextPaint.measureText(signText) + 56f
                    val signX = (WIDTH - signW) / 2f
                    canvas.drawRoundRect(signX, footerTop + 8f, signX + signW,
                        footerTop + 64f, 28f, 28f, signPaint)
                    canvas.drawText(signText, signX + 28f, footerTop + 50f, signTextPaint)
                }
                LyricCardDesign.CASSETTE -> {
                    canvas.drawColor(COLOR_CASSETTE_BG)
                    val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF5EDD8.toInt() }
                    canvas.drawRoundRect(48f, 48f, WIDTH - 48f, height - 48f, 28f, 28f, cardPaint)
                    canvas.drawRoundRect(48f, 48f, WIDTH - 48f, height - 48f, 28f, 28f,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = COLOR_CASSETTE_DARK
                            this.style = Paint.Style.STROKE
                            strokeWidth = 3f
                        })
                    val screwPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = COLOR_CASSETTE_DARK
                    }
                    for ((sx, sy) in listOf(84f to 84f, WIDTH - 84f to 84f,
                            84f to height - 84f, WIDTH - 84f to height - 84f)) {
                        canvas.drawCircle(sx, sy, 12f, screwPaint)
                        canvas.drawLine(sx - 7f, sy, sx + 7f, sy,
                            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = 0xFFF5EDD8.toInt()
                                strokeWidth = 3f
                            })
                    }
                    val reelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = COLOR_CASSETTE_DARK
                        this.style = Paint.Style.STROKE
                        strokeWidth = 4f
                    }
                    val reelFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = 0xFFFFFFFF.toInt()
                    }
                    for (reelCx in listOf(300f, 780f)) {
                        val reelCy = headerTop + 62f
                        canvas.drawCircle(reelCx, reelCy, 52f, reelFill)
                        canvas.drawCircle(reelCx, reelCy, 52f, reelPaint)
                        for (k in 0 until 4) {
                            val ang = Math.PI.toFloat() * k / 2f
                            canvas.drawLine(
                                reelCx - 40f * kotlin.math.cos(ang),
                                reelCy - 40f * kotlin.math.sin(ang),
                                reelCx + 40f * kotlin.math.cos(ang),
                                reelCy + 40f * kotlin.math.sin(ang),
                                reelPaint,
                            )
                        }
                        canvas.drawCircle(reelCx, reelCy, 12f, reelPaint)
                    }
                    artBox(504f, headerTop + 26f, 72f, 10f, 0xFFF5EDD8.toInt())
                    titleBlock(innerL, headerTop + 118f,
                        innerR - innerL, COLOR_CASSETTE_DARK, COLOR_MUTED, false, 40f)
                    val paint = designLyricPaint(measured.textSize, Typeface.MONOSPACE,
                        false, false, 0f)
                    val metrics = paint.fontMetrics
                    val advance = measured.textSize * spec.spacing
                    for ((i, visual) in measured.visualLines.withIndex()) {
                        val baseline = lyricTop - metrics.ascent + i * advance
                        val w = paint.measureText(visual.text)
                        if (visual.lyricIndex == accentPos) {
                            canvas.drawRect(innerL - 10f, baseline + metrics.ascent - 4f,
                                innerL + w + 10f, baseline + metrics.descent + 6f,
                                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_HIGHLIGHT })
                        }
                        paint.color = COLOR_CASSETTE_DARK
                        canvas.drawText(visual.text, innerL, baseline, paint)
                    }
                    brandRow(footerTop + 48f, COLOR_CASSETTE_DARK, center = false)
                }
                LyricCardDesign.GROTESQUE -> {  }
            }
            return bitmap
        }

        val isTinted = style == CardStyle.TINTED
        val cardColor = if (isTinted) (tintColor ?: FALLBACK_TINT) else COLOR_PAPER
        val mainColor = if (isTinted) COLOR_TINTED_INK else COLOR_INK
        val mutedColor = if (isTinted) COLOR_TINTED_MUTED else COLOR_MUTED
        val accentColor = if (isTinted) COLOR_ACCENT_LIGHT else COLOR_ORANGE
        val accentPos =
            if (activeLineIndex in shown.indices) activeLineIndex else shown.size / 2

        if (isTinted) {
            canvas.drawColor(COLOR_DARK)
        } else {
            val gradientPaint = Paint().apply {
                shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    intArrayOf(COLOR_SUNSET_TOP, COLOR_SUNSET_MID, COLOR_SUNSET_BOTTOM),
                    floatArrayOf(0f, 0.62f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, WIDTH.toFloat(), height.toFloat(), gradientPaint)
        }

        val cardLeft = MARGIN
        val cardTop = MARGIN
        val cardRight = WIDTH - MARGIN
        val cardBottom = height - MARGIN
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardColor }
        canvas.drawRoundRect(
            cardLeft, cardTop, cardRight, cardBottom,
            CARD_RADIUS, CARD_RADIUS, cardPaint,
        )

        val innerLeft = cardLeft + CARD_PAD
        val innerRight = cardRight - CARD_PAD
        val headerTop = cardTop + CARD_PAD
        val headerBottom = headerTop + HEADER_ART

        val artX = innerLeft
        val artY = headerTop
        if (artwork != null) {
            canvas.save()
            val clip = Path().apply {
                addRoundRect(
                    RectF(artX, artY, artX + HEADER_ART, artY + HEADER_ART),
                    24f, 24f, Path.Direction.CW,
                )
            }
            canvas.clipPath(clip)
            val side = min(artwork.width, artwork.height)
            val src = Rect(
                (artwork.width - side) / 2, (artwork.height - side) / 2,
                (artwork.width + side) / 2, (artwork.height + side) / 2,
            )
            canvas.drawBitmap(
                artwork, src,
                RectF(artX, artY, artX + HEADER_ART, artY + HEADER_ART), null,
            )
            canvas.restore()
        } else {
            val cx = artX + HEADER_ART / 2f
            val cy = artY + HEADER_ART / 2f
            val discPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            discPaint.color = COLOR_ART_DISC
            canvas.drawCircle(cx, cy, 60f, discPaint)
            discPaint.style = Paint.Style.STROKE
            discPaint.color = COLOR_ORANGE
            discPaint.strokeWidth = 6f
            canvas.drawCircle(cx, cy, 44f, discPaint)
            discPaint.style = Paint.Style.FILL
            discPaint.color = cardColor
            canvas.drawCircle(cx, cy, 14f, discPaint)
            discPaint.color = COLOR_ORANGE
            canvas.drawCircle(cx, cy, 6f, discPaint)
        }
        val textX = artX + HEADER_ART + 36f
        val titleMaxWidth = innerRight - textX - HEADER_RIGHT_RESERVE
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mainColor
            textSize = 42f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val shownTitle = TextUtils.ellipsize(
            title, titlePaint, titleMaxWidth, TextUtils.TruncateAt.END,
        ).toString()
        canvas.drawText(shownTitle, textX, headerTop + 54f, titlePaint)
        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedColor
            textSize = 34f
            typeface = Typeface.DEFAULT
        }
        val shownArtist = TextUtils.ellipsize(
            artist, artistPaint, titleMaxWidth, TextUtils.TruncateAt.END,
        ).toString()
        if (shownArtist.isNotBlank()) {
            canvas.drawText(shownArtist, textX, headerTop + 102f, artistPaint)
        }

        val doodlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        doodlePaint.color = COLOR_ORANGE
        drawStar(canvas, innerRight - 52f, headerTop + 34f, 26f, doodlePaint)
        doodlePaint.style = Paint.Style.STROKE
        doodlePaint.color = COLOR_PURPLE
        doodlePaint.strokeWidth = 5f
        canvas.drawCircle(innerRight - 118f, headerTop + 26f, 11f, doodlePaint)
        canvas.drawCircle(innerRight - 92f, headerTop + 52f, 8f, doodlePaint)

        val waveY = headerBottom + CLEARANCE / 2f
        val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = 6f
            strokeCap = Paint.Cap.ROUND
        }
        wavePaint.color = COLOR_GREEN
        canvas.drawPath(
            wavePath(0f, waveY, 8f, 360f, innerLeft, innerRight), wavePaint,
        )
        wavePaint.color = COLOR_ORANGE
        canvas.drawPath(
            wavePath(Math.PI.toFloat(), waveY, 8f, 360f, innerLeft, innerRight), wavePaint,
        )

        val lyricTop = headerBottom + CLEARANCE
        val paint = lyricPaint(measured.textSize, lyricTypeface)
        val metrics = paint.fontMetrics
        val advance = measured.textSize * LINE_SPACING
        for ((i, visual) in measured.visualLines.withIndex()) {
            paint.color = if (visual.lyricIndex == accentPos) accentColor else mainColor
            val baseline = lyricTop - metrics.ascent + i * advance
            canvas.drawText(visual.text, innerLeft, baseline, paint)
        }
        val lyricBottom = lyricTop + measured.lyricHeight

        val footerTop = lyricBottom + CLEARANCE
        val brandCy = footerTop + 52f
        drawRipplesMark(canvas, innerLeft + 18f, brandCy, Paint(Paint.ANTI_ALIAS_FLAG))
        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mainColor
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.35f
        }
        canvas.drawText("SONARA", innerLeft + 44f, brandCy + 13f, brandPaint)
        val arcCx = innerRight - 50f
        val arcCy = footerTop + 60f
        val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = 7f
            strokeCap = Paint.Cap.ROUND
        }
        val arcs = listOf(46f to COLOR_ORANGE, 31f to COLOR_YELLOW, 16f to COLOR_GREEN)
        for ((radius, arcColor) in arcs) {
            arcPaint.color = arcColor
            canvas.drawArc(
                RectF(arcCx - radius, arcCy - radius, arcCx + radius, arcCy + radius),
                180f, 180f, false, arcPaint,
            )
        }
        return bitmap
    }

    private fun averageRgb(bitmap: Bitmap): Int {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0L
        var i = 0
        while (i < pixels.size) {
            val px = pixels[i]
            if (Color.alpha(px) >= 128) {
                rSum += Color.red(px)
                gSum += Color.green(px)
                bSum += Color.blue(px)
                count++
            }
            i += 4
        }
        if (count == 0L) return 0xFF808080.toInt()
        return Color.argb(
            255,
            (rSum / count).toInt(),
            (gSum / count).toInt(),
            (bSum / count).toInt(),
        )
    }

    private suspend fun loadArtwork(context: Context, url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        return try {
            val request = ImageRequest.Builder(context)
                .data(url)
                .allowHardware(false)
                .size(256, 256)
                .build()
            val result = Coil.imageLoader(context).execute(request)
            (result.drawable as? BitmapDrawable)?.bitmap
        } catch (_: Exception) {
            null
        }
    }

    suspend fun loadArtworkWithTint(
        context: Context,
        url: String?,
    ): Pair<Bitmap?, Int?> {
        val artwork = withContext(Dispatchers.IO) { loadArtwork(context, url) }
        val tint = artwork?.let { deriveCardTint(averageRgb(it)) }
        return artwork to tint
    }

    suspend fun share(
        context: Context,
        track: Track,
        kind: LyricsApi.Kind,
        lines: List<LyricsApi.Line>,
        activeIndex: Int,
        source: String,
        chosenIndices: List<Int>? = null,
        style: CardStyle = CardStyle.PAPER,
        design: LyricCardDesign = LyricCardDesign.GROTESQUE,
    ): Boolean = withContext(Dispatchers.Default) {
        val ordered = (chosenIndices?.sorted()
            ?: selectLyricCardIndices(kind, lines, activeIndex)).take(MAX_LINES)
        val pairs = ordered.mapNotNull { index ->
            lines.getOrNull(index)?.text?.takeIf { it.isNotBlank() }
                ?.let { index to it }
        }
        if (pairs.isEmpty()) return@withContext false
        val cardLines = pairs.map { it.second }
        val activeShown = pairs.indexOfFirst { it.first == activeIndex }
        try {
            val lyricTypeface = runCatching {
                ResourcesCompat.getFont(context, R.font.archivo_bold)
            }.getOrNull()
            val artwork = withContext(Dispatchers.IO) {
                loadArtwork(context, track.imageUrl)
            }
            val tint = if (style == CardStyle.TINTED) {
                artwork?.let { deriveCardTint(averageRgb(it)) } ?: FALLBACK_TINT
            } else {
                null
            }
            val bitmap = renderBitmap(
                cardLines, track.title, track.artist, source,
                lyricTypeface = lyricTypeface,
                activeLineIndex = activeShown,
                style = style,
                artwork = artwork,
                tintColor = tint,
                design = design,
            )
            val dir = File(context.cacheDir, "lyric-cards").apply { mkdirs() }
            val file = File(dir, "lyric-card-${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            bitmap.recycle()
            val uri = FileProvider.getUriForFile(
                context,
                "com.sonara.app.fileprovider",
                file,
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, shareTextFor(track))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            withContext(Dispatchers.Main) {
                context.startActivity(Intent.createChooser(intent, "Share lyric card"))
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}
