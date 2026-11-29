package com.sonara.app.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.sonara.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

enum class YearCardDesign(val displayName: String) {
    POSTER("Poster"),
    STAGE("Stage"),
    TICKET("Ticket"),
    AURORA("Aurora"),
    VINYL("Vinyl"),
    MASTHEAD("Masthead"),
    ARCADE("Arcade");

    companion object {
        fun fromStorage(raw: String?): YearCardDesign = try {
            valueOf(raw ?: "")
        } catch (_: Exception) {
            POSTER
        }
    }
}

object StatsCard {
    const val WIDTH = 1080

    const val HEIGHT = 1920

    private const val COLOR_PAPER = 0xFFFFF9ED.toInt()
    private const val COLOR_INK = 0xFF1B1813.toInt()
    private const val COLOR_MUTED = 0xFF8A8378.toInt()
    private const val COLOR_ORANGE = 0xFFFF4E24.toInt()
    private const val COLOR_GREEN = 0xFF1FA34F.toInt()
    private const val COLOR_LINE = 0xFFE7DCC3.toInt()
    private const val COLOR_CREAM = 0xFFFFF8EC.toInt()

    private const val COLOR_GHOST = 0x211B1813.toInt()

    private const val COLOR_STAGE = 0xFF14100C.toInt()
    private const val COLOR_STAGE_TEXT = 0xFFF7EFE1.toInt()
    private const val COLOR_TICKET = 0xFFFFF6E3.toInt()
    private const val COLOR_TICKET_BG = 0xFFEFE3C8.toInt()
    private const val COLOR_RED = 0xFFD92027.toInt()
    private const val COLOR_AURORA_BG = 0xFF0B0B18.toInt()
    private const val COLOR_TEAL = 0xFF2DD4BF.toInt()
    private const val COLOR_VIOLET = 0xFF8B5CF6.toInt()
    private const val COLOR_MAGENTA = 0xFFEC4899.toInt()
    private const val COLOR_VINYL_BG = 0xFF111111.toInt()
    private const val COLOR_GROOVE = 0xFF2A2A2A.toInt()
    private const val COLOR_ARCADE_BG = 0xFF0D0D1A.toInt()
    private const val COLOR_ARCADE_GREEN = 0xFF4ADE80.toInt()
    private const val COLOR_GLASS = 0x22FFFFFF.toInt()

    private const val MARGIN = 96f

    private data class RankRow(
        val rank: String,
        val main: String,
        val meta: String,
        val plays: Int,
    )

    private fun formatGrouped(value: Long): String {
        if (value < 0) return "-" + formatGrouped(-value)
        val digits = value.toString()
        val out = StringBuilder()
        for ((i, ch) in digits.withIndex()) {
            if (i > 0 && (digits.length - i) % 3 == 0) out.append(',')
            out.append(ch)
        }
        return out.toString()
    }

    fun renderBitmap(
        stats: YearStats,
        year: Int,
        headlineTypeface: Typeface? = null,
        streaks: StreakInfo = StreakInfo(0, 0),
        design: YearCardDesign = YearCardDesign.POSTER,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(COLOR_PAPER)

        fun paintFor(
            size: Float,
            color: Int,
            bold: Boolean,
            letterSpacing: Float = 0f,
            typeface: Typeface? = null,
        ): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            this.typeface = typeface
                ?: Typeface.create(
                    Typeface.DEFAULT,
                    if (bold) Typeface.BOLD else Typeface.NORMAL,
                )
            this.letterSpacing = letterSpacing
        }

        fun ellipsized(text: String, paint: TextPaint, maxWidth: Float): String =
            TextUtils.ellipsize(
                text, paint, maxWidth, TextUtils.TruncateAt.END,
            ).toString()

        fun leftText(
            text: String,
            x: Float,
            y: Float,
            size: Float,
            color: Int,
            bold: Boolean,
            maxWidth: Float = WIDTH - MARGIN - x,
            letterSpacing: Float = 0f,
            typeface: Typeface? = null,
        ) {
            val paint = paintFor(size, color, bold, letterSpacing, typeface)
            canvas.drawText(ellipsized(text, paint, maxWidth), x, y, paint)
        }

        fun rightText(
            text: String,
            x: Float,
            y: Float,
            size: Float,
            color: Int,
            bold: Boolean,
            maxWidth: Float = 320f,
        ) {
            val paint = paintFor(size, color, bold)
            val shown = ellipsized(text, paint, maxWidth)
            canvas.drawText(shown, x - paint.measureText(shown), y, paint)
        }

        fun centeredText(
            text: String,
            y: Float,
            size: Float,
            color: Int,
            bold: Boolean,
            letterSpacing: Float = 0f,
        ) {
            val paint = paintFor(size, color, bold, letterSpacing)
            val shown = ellipsized(text, paint, WIDTH - MARGIN * 2f)
            canvas.drawText(shown, (WIDTH - paint.measureText(shown)) / 2f, y, paint)
        }

        fun brandFooter(inkColor: Int) {
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
            }
            ringPaint.color = COLOR_ORANGE
            ringPaint.strokeWidth = 5f
            canvas.drawCircle(WIDTH / 2f, HEIGHT - 96f, 15f, ringPaint)
            ringPaint.color = COLOR_GREEN
            ringPaint.strokeWidth = 4f
            canvas.drawCircle(WIDTH / 2f, HEIGHT - 96f, 9f, ringPaint)
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_ORANGE }
            canvas.drawCircle(WIDTH / 2f, HEIGHT - 96f, 5.5f, dotPaint)
            centeredText("SONARA", HEIGHT - 28f, 32f, inkColor, true, 0.35f)
        }

        fun waveAt(
            phase: Float,
            centerY: Float,
            amplitude: Float,
            wavelength: Float,
        ): Path {
            val path = Path()
            var x = 0f
            path.moveTo(0f, centerY + amplitude * kotlin.math.sin(phase))
            while (x <= WIDTH) {
                val y = centerY + amplitude *
                    kotlin.math.sin(phase + 2f * Math.PI.toFloat() * x / wavelength)
                path.lineTo(x, y)
                x += 10f
            }
            return path
        }

        fun drawWaves(centerY: Float) {
            val ribbonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 30f
                strokeCap = Paint.Cap.ROUND
            }
            ribbonPaint.color = COLOR_GREEN
            canvas.drawPath(waveAt(0f, centerY, 48f, 720f), ribbonPaint)
            ribbonPaint.color = COLOR_ORANGE
            canvas.drawPath(waveAt(Math.PI.toFloat(), centerY + 40f, 48f, 720f), ribbonPaint)
        }

        fun topList(
            startY: Float,
            textColor: Int,
            metaColor: Int,
            accentColor: Int,
            mono: Boolean,
            compact: Boolean = false,
            maxRows: Int = 3,
        ): Float {
            var cursorY = startY
            val monoFace = if (mono) Typeface.MONOSPACE else null
            val rowStep = if (compact) 76f else 88f
            val headGap = if (compact) 56f else 64f
            val secGap = if (compact) 28f else 40f
            fun listSection(header: String, rows: List<RankRow>) {
                if (rows.isEmpty()) return
                leftText(header, MARGIN, cursorY, 30f, accentColor, true,
                    letterSpacing = 0.3f, typeface = monoFace)
                var rowY = cursorY + headGap
                for (row in rows) {
                    leftText(row.rank, MARGIN, rowY, 38f, accentColor, true,
                        maxWidth = 64f, typeface = monoFace)
                    leftText(row.main, MARGIN + 72f, rowY, 42f, textColor, false,
                        maxWidth = WIDTH - MARGIN * 2f - 72f - 200f, typeface = monoFace)
                    rightText(row.meta, WIDTH - MARGIN, rowY, 34f, metaColor, false)
                    rowY += rowStep
                }
                cursorY = rowY + secGap
            }
            listSection(
                "TOP ARTISTS",
                stats.topArtists.take(maxRows).mapIndexed { i, a ->
                    RankRow("%02d".format(i + 1), a.artist,
                        "${formatGrouped(a.plays.toLong())} plays", a.plays)
                },
            )
            listSection(
                "TOP SONGS",
                stats.topTracks.take(maxRows).mapIndexed { i, t ->
                    val main = if (t.artist.isNotBlank()) "${t.title} — ${t.artist}" else t.title
                    RankRow("%02d".format(i + 1), main,
                        "${formatGrouped(t.plays.toLong())} plays", t.plays)
                },
            )
            return cursorY
        }

        fun renderStage() {
            canvas.drawColor(COLOR_STAGE)
            leftText("YOUR $year IN MUSIC", MARGIN, 220f, 34f, COLOR_STAGE_TEXT,
                true, letterSpacing = 0.28f)
            canvas.drawLine(MARGIN, 260f, WIDTH - MARGIN, 260f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_ORANGE })
            val heroText = formatGrouped(stats.plays.toLong())
            var heroSize = 300f
            val heroPaint = paintFor(heroSize, COLOR_STAGE_TEXT, true)
            while (heroSize > 120f && heroPaint.measureText(heroText) > WIDTH - MARGIN * 2f) {
                heroSize -= 10f
                heroPaint.textSize = heroSize
            }
            leftText(heroText, MARGIN + 14f, 620f + 14f, heroSize, COLOR_ORANGE, true,
                typeface = headlineTypeface?.let { Typeface.create(it, Typeface.BOLD) })
            leftText(heroText, MARGIN, 620f, heroSize, COLOR_STAGE_TEXT, true,
                typeface = headlineTypeface?.let { Typeface.create(it, Typeface.BOLD) })
            leftText("PLAYS", MARGIN, 700f, 40f, COLOR_ORANGE, true, letterSpacing = 0.35f)
            drawWaves(790f)
            val boxY0 = 920f
            val boxY1 = 1120f
            val boxW = (WIDTH - MARGIN * 2f - 32f) / 2f
            val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1E1812.toInt() }
            val boxStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_ORANGE
                style = Paint.Style.STROKE
                strokeWidth = 3f
            }
            for (i in 0..1) {
                val x0 = MARGIN + i * (boxW + 32f)
                canvas.drawRoundRect(x0, boxY0, x0 + boxW, boxY1, 24f, 24f, boxPaint)
                canvas.drawRoundRect(x0, boxY0, x0 + boxW, boxY1, 24f, 24f, boxStroke)
            }
            leftText(formatGrouped(stats.minutes), MARGIN + 32f, 1010f, 72f,
                COLOR_STAGE_TEXT, true)
            leftText("MINUTES", MARGIN + 32f, 1072f, 28f, COLOR_ORANGE, true,
                letterSpacing = 0.3f)
            val streakX = MARGIN + boxW + 32f + 32f
            leftText("${streaks.current}", streakX, 1010f, 72f, COLOR_STAGE_TEXT, true)
            leftText("STREAK · BEST ${streaks.longest}", streakX, 1072f, 26f,
                COLOR_ORANGE, true, letterSpacing = 0.1f,
                maxWidth = boxW - 64f)
            topList(1170f, COLOR_STAGE_TEXT, 0xFFB8AC96.toInt(), COLOR_ORANGE, false,
                compact = true)
            brandFooter(COLOR_STAGE_TEXT)
        }

        fun renderTicket() {
            canvas.drawColor(COLOR_TICKET_BG)
            val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_TICKET }
            canvas.drawRoundRect(48f, 96f, WIDTH - 48f, HEIGHT - 96f, 36f, 36f, cardPaint)
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK
                style = Paint.Style.STROKE
                strokeWidth = 3f
            }
            canvas.drawRoundRect(48f, 96f, WIDTH - 48f, HEIGHT - 96f, 36f, 36f, borderPaint)
            leftText("SONARA  ·  ADMIT ONE", MARGIN, 220f, 32f, COLOR_INK, true,
                letterSpacing = 0.3f)
            leftText("YOUR YEAR", MARGIN, 300f, 44f, COLOR_MUTED, false,
                letterSpacing = 0.3f)
            val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_ORANGE
                style = Paint.Style.STROKE
                strokeWidth = 5f
            }
            val stampText = year.toString()
            val stampTextPaint = paintFor(72f, COLOR_ORANGE, true)
            val stampW = stampTextPaint.measureText(stampText) + 56f
            canvas.drawRoundRect(WIDTH - MARGIN - stampW, 330f,
                WIDTH - MARGIN, 330f + 108f, 16f, 16f, stampPaint)
            canvas.drawText(stampText, WIDTH - MARGIN - stampW + 28f, 330f + 74f, stampTextPaint)
            val heroText = formatGrouped(stats.plays.toLong())
            var heroSize = 280f
            val heroPaint = paintFor(heroSize, COLOR_INK, true)
            while (heroSize > 120f && heroPaint.measureText(heroText) > WIDTH - MARGIN * 2f) {
                heroSize -= 10f
                heroPaint.textSize = heroSize
            }
            leftText(heroText, MARGIN, 600f, heroSize, COLOR_INK, true,
                typeface = headlineTypeface?.let { Typeface.create(it, Typeface.BOLD) })
            leftText("PLAYS IN $year", MARGIN, 680f, 36f, COLOR_ORANGE, true,
                letterSpacing = 0.3f)
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_MUTED }
            canvas.drawLine(MARGIN, 760f, WIDTH - MARGIN, 760f, dotPaint)
            leftText("${formatGrouped(stats.minutes)} MINUTES", MARGIN, 840f, 40f,
                COLOR_INK, true)
            leftText("LISTENING", MARGIN, 888f, 28f, COLOR_MUTED, false,
                letterSpacing = 0.25f)
            rightText("${streaks.current} DAYS", WIDTH - MARGIN, 840f, 40f, COLOR_INK, true)
            rightText("STREAK · BEST ${streaks.longest}", WIDTH - MARGIN, 888f, 28f,
                COLOR_MUTED, false)
            topList(970f, COLOR_INK, COLOR_MUTED, COLOR_ORANGE, false, compact = true)
            val perfY = 1640f
            val perfPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_TICKET_BG }
            var px = 96f
            while (px < WIDTH - 96f) {
                canvas.drawCircle(px, perfY, 9f, perfPaint)
                px += 32f
            }
            canvas.drawCircle(48f, perfY, 40f, perfPaint)
            canvas.drawCircle(WIDTH - 48f, perfY, 40f, perfPaint)
            var bx = 150f
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_INK }
            var bi = 0
            while (bx < WIDTH - 150f) {
                val w = if ((stats.plays + bi * 7) % 3 == 0) 9f else 4f
                canvas.drawRect(bx, 1690f, bx + w, 1760f, barPaint)
                bx += w + 7f
                bi++
            }
            centeredText("SONARA  ·  NO. ${formatGrouped(stats.plays.toLong())}",
                HEIGHT - 120f, 28f, COLOR_MUTED, false, 0.25f)
        }

        fun renderAurora() {
            canvas.drawColor(COLOR_AURORA_BG)
            fun auroraBand(centerY: Float, amplitude: Float, color: Int, thickness: Float) {
                val path = Path()
                var x = 0f
                path.moveTo(0f, centerY + amplitude * kotlin.math.sin(0f))
                while (x <= WIDTH) {
                    val y = centerY + amplitude *
                        kotlin.math.sin(2f * Math.PI.toFloat() * x / 900f)
                    path.lineTo(x, y)
                    x += 10f
                }
                var xr = WIDTH.toFloat()
                while (xr >= 0f) {
                    val y = centerY + thickness + amplitude *
                        kotlin.math.sin(2f * Math.PI.toFloat() * xr / 900f + 0.6f)
                    path.lineTo(xr, y)
                    xr -= 10f
                }
                path.close()
                canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
            }
            auroraBand(300f, 70f, 0x552DD4BF.toInt(), 150f)
            auroraBand(430f, 80f, 0x558B5CF6.toInt(), 170f)
            auroraBand(560f, 70f, 0x55EC4899.toInt(), 150f)
            auroraBand(690f, 60f, 0x44FB923C.toInt(), 130f)
            centeredText("YOUR $year IN COLOUR", 240f, 32f, 0xFFF7EFE1.toInt(), true, 0.3f)
            val heroText = formatGrouped(stats.plays.toLong())
            var heroSize = 300f
            val heroPaint = paintFor(heroSize, 0xFFFFFFFF.toInt(), true)
            while (heroSize > 120f && heroPaint.measureText(heroText) > WIDTH - MARGIN * 2f) {
                heroSize -= 10f
                heroPaint.textSize = heroSize
            }
            val heroW = heroPaint.measureText(heroText)
            val heroX = (WIDTH - heroW) / 2f
            canvas.drawText(heroText, heroX + 8f, 648f + 8f,
                paintFor(heroSize, 0x66FF4E24.toInt(), true))
            canvas.drawText(heroText, heroX, 648f, heroPaint)
            centeredText("PLAYS", 730f, 40f, COLOR_ORANGE, true, 0.35f)
            drawWaves(820f)
            val glassFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_GLASS }
            val glassStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x55FFFFFF.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 2f
            }
            val panelW = (WIDTH - MARGIN * 2f - 32f) / 2f
            for (i in 0..1) {
                val x0 = MARGIN + i * (panelW + 32f)
                canvas.drawRoundRect(x0, 940f, x0 + panelW, 1140f, 28f, 28f, glassFill)
                canvas.drawRoundRect(x0, 940f, x0 + panelW, 1140f, 28f, 28f, glassStroke)
            }
            leftText(formatGrouped(stats.minutes), MARGIN + 32f, 1030f, 72f,
                0xFFFFFFFF.toInt(), true)
            leftText("MINUTES", MARGIN + 32f, 1092f, 28f, COLOR_TEAL, true,
                letterSpacing = 0.3f)
            val streakX = MARGIN + panelW + 32f + 32f
            leftText("${streaks.current}", streakX, 1030f, 72f, 0xFFFFFFFF.toInt(), true)
            leftText("STREAK · BEST ${streaks.longest}", streakX, 1092f, 24f,
                COLOR_MAGENTA, true, letterSpacing = 0.1f, maxWidth = panelW - 48f)
            topList(1180f, 0xFFF7EFE1.toInt(), 0xFFB8AC96.toInt(), COLOR_ORANGE, false,
                compact = true)
            brandFooter(0xFFF7EFE1.toInt())
        }

        fun renderVinyl() {
            canvas.drawColor(COLOR_VINYL_BG)
            val cx = 500f
            val cy = 620f
            val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_GROOVE
                style = Paint.Style.STROKE
                strokeWidth = 3f
            }
            var r = 200f
            while (r <= 440f) {
                canvas.drawCircle(cx, cy, r, groovePaint)
                r += 18f
            }
            canvas.drawCircle(cx, cy, 442f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF3A3A3A.toInt()
                    style = Paint.Style.STROKE
                    strokeWidth = 4f
                })
            canvas.drawCircle(cx, cy, 178f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_ORANGE })
            val heroText = formatGrouped(stats.plays.toLong())
            var heroSize = 110f
            val heroPaint = paintFor(heroSize, COLOR_INK, true)
            while (heroSize > 48f && heroPaint.measureText(heroText) > 320f) {
                heroSize -= 6f
                heroPaint.textSize = heroSize
            }
            val hw = heroPaint.measureText(heroText)
            canvas.drawCircle(cx, cy, 14f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_VINYL_BG })
            canvas.drawText(heroText, cx - hw / 2f, cy + 8f, heroPaint)
            centeredText("PLAYS", cy + 62f, 26f, COLOR_INK, true, 0.3f)
            canvas.drawCircle(880f, 240f, 36f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8A8378.toInt() })
            val armPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFC9C2B4.toInt()
                strokeWidth = 14f
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawLine(880f, 240f, 668f, 560f, armPaint)
            canvas.drawCircle(668f, 560f, 20f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFC9C2B4.toInt() })
            leftText("SONARA · $year", MARGIN, 220f, 32f, 0xFFF7EFE1.toInt(), true,
                letterSpacing = 0.3f)
            val monoFace = Typeface.MONOSPACE
            leftText("SIDE A — MINUTES & ARTISTS", MARGIN, 1160f, 30f, COLOR_ORANGE,
                true, letterSpacing = 0.2f, typeface = monoFace)
            leftText("A1  ${formatGrouped(stats.minutes)} MINUTES LISTENING", MARGIN,
                1224f, 36f, 0xFFF7EFE1.toInt(), false, typeface = monoFace)
            var rowY = 1288f
            for ((i, a) in stats.topArtists.take(3).withIndex()) {
                leftText("A${i + 2}  ${a.artist} — ${a.plays} plays", MARGIN, rowY, 36f,
                    0xFFF7EFE1.toInt(), false, typeface = monoFace,
                    maxWidth = WIDTH - MARGIN * 2f)
                rowY += 64f
            }
            leftText("SIDE B — STREAK & SONGS", MARGIN, rowY + 24f, 30f, COLOR_ORANGE,
                true, letterSpacing = 0.2f, typeface = monoFace)
            leftText("B1  ${streaks.current}-DAY STREAK · BEST ${streaks.longest}", MARGIN,
                rowY + 88f, 36f, 0xFFF7EFE1.toInt(), false, typeface = monoFace)
            var rowY2 = rowY + 152f
            for ((i, t) in stats.topTracks.take(3).withIndex()) {
                leftText("B${i + 2}  ${t.title} — ${t.plays} plays", MARGIN, rowY2, 36f,
                    0xFFF7EFE1.toInt(), false, typeface = monoFace,
                    maxWidth = WIDTH - MARGIN * 2f)
                rowY2 += 64f
            }
            brandFooter(0xFFF7EFE1.toInt())
        }

        fun renderMasthead() {
            canvas.drawColor(COLOR_PAPER)
            val mastPaint = paintFor(148f, COLOR_RED, true, 0.04f,
                Typeface.create(Typeface.SERIF, Typeface.BOLD))
            val mastText = "SONARA"
            val mastW = mastPaint.measureText(mastText)
            canvas.drawText(mastText, (WIDTH - mastW) / 2f, 250f, mastPaint)
            val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK
                strokeWidth = 5f
            }
            canvas.drawLine(MARGIN, 290f, WIDTH - MARGIN, 290f, rulePaint)
            canvas.drawLine(MARGIN, 302f, WIDTH - MARGIN, 302f, rulePaint)
            centeredText("$year  ·  THE YEAR IN MUSIC", 360f, 30f, COLOR_MUTED, false, 0.3f)
            val starCx = 884f
            val starCy = 470f
            val starPath = Path()
            for (i in 0 until 32) {
                val ang = Math.PI.toFloat() * i / 16f - Math.PI.toFloat() / 2f
                val rad = if (i % 2 == 0) 92f else 62f
                val px = starCx + rad * kotlin.math.cos(ang)
                val py = starCy + rad * kotlin.math.sin(ang)
                if (i == 0) starPath.moveTo(px, py) else starPath.lineTo(px, py)
            }
            starPath.close()
            canvas.drawPath(starPath, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_ORANGE })
            val starYearPaint = paintFor(52f, COLOR_CREAM, true)
            val starYearText = year.toString()
            canvas.drawText(starYearText, starCx - starYearPaint.measureText(starYearText) / 2f,
                starCy + 24f, starYearPaint)
            val heroText = formatGrouped(stats.plays.toLong())
            var heroSize = 300f
            val heroPaint = paintFor(heroSize, COLOR_INK, true,
                typeface = headlineTypeface?.let { Typeface.create(it, Typeface.BOLD) })
            while (heroSize > 120f && heroPaint.measureText(heroText) > WIDTH - MARGIN * 2f) {
                heroSize -= 10f
                heroPaint.textSize = heroSize
            }
            leftText(heroText, MARGIN, 700f, heroSize, COLOR_INK, true,
                typeface = headlineTypeface?.let { Typeface.create(it, Typeface.BOLD) })
            leftText("PLAYS", MARGIN, 780f, 40f, COLOR_RED, true, letterSpacing = 0.35f)
            val serifFace = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            val topArtist = stats.topArtists.firstOrNull()?.artist.orEmpty()
            val topSong = stats.topTracks.firstOrNull()?.title.orEmpty()
            if (topArtist.isNotBlank()) {
                leftText("TOP ARTIST: $topArtist", MARGIN, 870f, 38f, COLOR_INK, true,
                    typeface = serifFace)
            }
            if (topSong.isNotBlank()) {
                leftText("TOP SONG: $topSong", MARGIN, 930f, 38f, COLOR_INK, true,
                    typeface = serifFace)
            }
            val hairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK
                style = Paint.Style.STROKE
                strokeWidth = 2f
            }
            val boxW = (WIDTH - MARGIN * 2f - 32f) / 2f
            for (i in 0..1) {
                val x0 = MARGIN + i * (boxW + 32f)
                canvas.drawRect(x0, 1010f, x0 + boxW, 1190f, hairPaint)
            }
            leftText(formatGrouped(stats.minutes), MARGIN + 28f, 1090f, 64f, COLOR_INK, true)
            leftText("MINUTES", MARGIN + 28f, 1148f, 26f, COLOR_MUTED, false,
                letterSpacing = 0.3f)
            val streakX = MARGIN + boxW + 32f + 28f
            leftText("${streaks.current}", streakX, 1090f, 64f, COLOR_INK, true)
            leftText("DAY STREAK · BEST ${streaks.longest}", streakX, 1148f, 26f,
                COLOR_MUTED, false, letterSpacing = 0.15f, maxWidth = boxW - 56f)
            topList(1230f, COLOR_INK, COLOR_MUTED, COLOR_RED, false,
                compact = true, maxRows = 2)
            var bx = 150f
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_INK }
            var bi = 0
            while (bx < 420f) {
                val w = if ((stats.plays + bi * 5) % 3 == 0) 8f else 3f
                canvas.drawRect(bx, HEIGHT - 210f, bx + w, HEIGHT - 130f, barPaint)
                bx += w + 6f
                bi++
            }
            rightText("ISSUE $year · SONARA", WIDTH - MARGIN, HEIGHT - 150f, 26f,
                COLOR_MUTED, false)
            brandFooter(COLOR_INK)
        }

        fun renderArcade() {
            canvas.drawColor(COLOR_ARCADE_BG)
            val scanPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x0DFFFFFF.toInt() }
            var sy = 0f
            while (sy < HEIGHT) {
                canvas.drawLine(0f, sy, WIDTH.toFloat(), sy, scanPaint)
                sy += 6f
            }
            val framePaint = Paint(Paint.ANTI_ALIAS_FLAG)
            var fx = 0f
            var fi = 0
            while (fx < WIDTH) {
                framePaint.color = if (fi % 2 == 0) COLOR_ORANGE else COLOR_ARCADE_GREEN
                canvas.drawRect(fx, 0f, fx + 48f, 24f, framePaint)
                canvas.drawRect(fx, HEIGHT - 24f, fx + 48f, HEIGHT.toFloat(), framePaint)
                fx += 48f
                fi++
            }
            var fy = 0f
            var fj = 0
            while (fy < HEIGHT) {
                framePaint.color = if (fj % 2 == 0) COLOR_ARCADE_GREEN else COLOR_ORANGE
                canvas.drawRect(0f, fy, 24f, fy + 48f, framePaint)
                canvas.drawRect(WIDTH - 24f, fy, WIDTH.toFloat(), fy + 48f, framePaint)
                fy += 48f
                fj++
            }
            val monoFace = Typeface.MONOSPACE
            leftText("PLAYER 1  ·  $year", MARGIN, 200f, 34f, COLOR_ARCADE_GREEN, true,
                letterSpacing = 0.2f, typeface = monoFace)
            leftText("SCORE", MARGIN, 300f, 36f, COLOR_ORANGE, true,
                letterSpacing = 0.35f, typeface = monoFace)
            val scoreText = stats.plays.toString().padStart(6, '0')
            leftText(scoreText, MARGIN, 460f, 150f, 0xFFFFFFFF.toInt(), true,
                typeface = monoFace)
            leftText("PLAY TIME  ${formatGrouped(stats.minutes)} MIN", MARGIN, 560f, 38f,
                COLOR_ARCADE_GREEN, true, typeface = monoFace)
            leftText("COMBO x${streaks.current}", MARGIN, 680f, 64f, COLOR_ORANGE, true,
                typeface = monoFace)
            leftText("BEST x${streaks.longest}", MARGIN, 760f, 44f, 0xFFF7EFE1.toInt(),
                true, typeface = monoFace)
            val segW = 72f
            val filled = if (streaks.longest > 0) {
                (10 * streaks.current / streaks.longest).coerceIn(0, 10)
            } else {
                0
            }
            for (i in 0 until 10) {
                val segPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (i < filled) COLOR_ORANGE else 0xFF2A2A3A.toInt()
                }
                canvas.drawRect(MARGIN + i * (segW + 10f), 810f,
                    MARGIN + i * (segW + 10f) + segW, 850f, segPaint)
            }
            for (i in 0 until 5) {
                val hx = MARGIN + i * 64f
                val hy = 920f
                val heartPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_MAGENTA }
                canvas.drawCircle(hx + 12f, hy, 13f, heartPaint)
                canvas.drawCircle(hx + 36f, hy, 13f, heartPaint)
                val heartPath = Path().apply {
                    moveTo(hx, hy + 6f)
                    lineTo(hx + 48f, hy + 6f)
                    lineTo(hx + 24f, hy + 42f)
                    close()
                }
                canvas.drawPath(heartPath, heartPaint)
            }
            topList(1040f, 0xFFF7EFE1.toInt(), 0xFF9A9AB0.toInt(), COLOR_ARCADE_GREEN, true)
            centeredText("SONARA · PRESS START", HEIGHT - 120f, 30f, COLOR_ARCADE_GREEN,
                true, 0.25f)
            brandFooter(0xFFF7EFE1.toInt())
        }

        when (design) {
            YearCardDesign.STAGE -> { renderStage(); return bitmap }
            YearCardDesign.TICKET -> { renderTicket(); return bitmap }
            YearCardDesign.AURORA -> { renderAurora(); return bitmap }
            YearCardDesign.VINYL -> { renderVinyl(); return bitmap }
            YearCardDesign.MASTHEAD -> { renderMasthead(); return bitmap }
            YearCardDesign.ARCADE -> { renderArcade(); return bitmap }
            YearCardDesign.POSTER -> {  }
        }

        val ghostPaint = paintFor(340f, COLOR_GHOST, true)
        val yearText = year.toString()
        canvas.drawText(
            yearText,
            WIDTH - 30f - ghostPaint.measureText(yearText),
            340f,
            ghostPaint,
        )

        fun wavePath(
            phase: Float,
            centerY: Float,
            amplitude: Float,
            wavelength: Float,
        ): Path {
            val path = Path()
            var x = 0f
            val step = 10f
            path.moveTo(0f, centerY + amplitude * kotlin.math.sin(phase))
            while (x <= WIDTH) {
                val y = centerY + amplitude *
                    kotlin.math.sin(phase + 2f * Math.PI.toFloat() * x / wavelength)
                path.lineTo(x, y)
                x += step
            }
            return path
        }
        val ribbonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 30f
            strokeCap = Paint.Cap.ROUND
        }
        ribbonPaint.color = COLOR_GREEN
        canvas.drawPath(wavePath(0f, 452f, 48f, 720f), ribbonPaint)
        ribbonPaint.color = COLOR_ORANGE
        canvas.drawPath(wavePath(Math.PI.toFloat(), 492f, 48f, 720f), ribbonPaint)

        val kickerText = "YOUR $year IN MUSIC"
        val kickerPaint = paintFor(34f, COLOR_CREAM, true, 0.28f)
        val kickerW = kickerPaint.measureText(kickerText)
        val kickerPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_ORANGE }
        canvas.drawRoundRect(
            MARGIN - 28f, 236f,
            MARGIN + kickerW + 28f, 302f,
            33f, 33f, kickerPillPaint,
        )
        canvas.drawText(kickerText, MARGIN, 284f, kickerPaint)

        val heroText = formatGrouped(stats.plays.toLong())
        var heroSize = 280f
        val heroPaint = paintFor(heroSize, COLOR_INK, true)
        while (heroSize > 120f && heroPaint.measureText(heroText) > WIDTH - MARGIN * 2f) {
            heroSize -= 10f
            heroPaint.textSize = heroSize
        }
        val heroShadowDx = 14f
        val heroShadowDy = 14f
        val heroTypeface =
            headlineTypeface?.let { Typeface.create(it, Typeface.BOLD) }
        leftText(
            text = heroText,
            x = MARGIN + heroShadowDx,
            y = 690f + heroShadowDy,
            size = heroSize,
            color = COLOR_ORANGE,
            bold = true,
            typeface = heroTypeface,
        )
        leftText(
            text = heroText,
            x = MARGIN,
            y = 690f,
            size = heroSize,
            color = COLOR_INK,
            bold = true,
            typeface = heroTypeface,
        )

        val minutesText = "${formatGrouped(stats.minutes)} minutes listening".uppercase()
        val minutesPaint = paintFor(36f, COLOR_INK, true, 0.3f)
        val minutesBulletCx = MARGIN + 10f
        val minutesBulletCy = 780f - 12f
        val minutesBulletPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_ORANGE }
        canvas.drawCircle(minutesBulletCx, minutesBulletCy, 10f, minutesBulletPaint)
        canvas.drawText(minutesText, MARGIN + 36f, 780f, minutesPaint)

        val streakText =
            "${streaks.current}-DAY STREAK · LONGEST ${streaks.longest}".uppercase()
        val streakPaint = paintFor(30f, COLOR_INK, true, 0.25f)
        val streakBulletPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_GREEN }
        canvas.drawCircle(minutesBulletCx, 832f - 10f, 10f, streakBulletPaint)
        canvas.drawText(streakText, MARGIN + 36f, 832f, streakPaint)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_LINE }
        canvas.drawLine(MARGIN, 884f, WIDTH - MARGIN, 884f, linePaint)

        var cursor = 968f
        fun section(header: String, rows: List<RankRow>) {
            if (rows.isEmpty()) return
            leftText(
                text = header,
                x = MARGIN,
                y = cursor,
                size = 30f,
                color = COLOR_ORANGE,
                bold = true,
                letterSpacing = 0.3f,
            )
            val sectionMax = rows.maxOf { it.plays }.coerceAtLeast(1)
            val barH = 9f
            val barTrackX0 = MARGIN + 72f
            val barTrackX1 = WIDTH - MARGIN
            val barTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_LINE }
            val barFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_ORANGE }
            var rowY = cursor + 64f
            for (row in rows) {
                leftText(
                    text = row.rank,
                    x = MARGIN,
                    y = rowY,
                    size = 38f,
                    color = COLOR_ORANGE,
                    bold = true,
                    maxWidth = 64f,
                )
                leftText(
                    text = row.main,
                    x = MARGIN + 72f,
                    y = rowY,
                    size = 42f,
                    color = COLOR_INK,
                    bold = false,
                    maxWidth = WIDTH - MARGIN * 2f - 72f - 200f,
                )
                rightText(
                    text = row.meta,
                    x = WIDTH - MARGIN,
                    y = rowY,
                    size = 34f,
                    color = COLOR_MUTED,
                    bold = false,
                )
                val barY = rowY + 18f
                canvas.drawRoundRect(
                    barTrackX0, barY, barTrackX1, barY + barH,
                    barH / 2f, barH / 2f, barTrackPaint,
                )
                val fillW = (barTrackX1 - barTrackX0) *
                    row.plays.toFloat() / sectionMax.toFloat()
                canvas.drawRoundRect(
                    barTrackX0, barY,
                    barTrackX0 + fillW.coerceAtLeast(barH), barY + barH,
                    barH / 2f, barH / 2f, barFillPaint,
                )
                rowY += 88f
            }
            cursor = rowY + 40f
        }

        section(
            header = "TOP ARTISTS",
            rows = stats.topArtists.take(3).mapIndexed { i, artist ->
                RankRow(
                    "%02d".format(i + 1),
                    artist.artist,
                    "${formatGrouped(artist.plays.toLong())} plays",
                    artist.plays,
                )
            },
        )
        section(
            header = "TOP SONGS",
            rows = stats.topTracks.take(3).mapIndexed { i, track ->
                val main = if (track.artist.isNotBlank()) {
                    "${track.title} — ${track.artist}"
                } else {
                    track.title
                }
                RankRow(
                    "%02d".format(i + 1),
                    main,
                    "${formatGrouped(track.plays.toLong())} plays",
                    track.plays,
                )
            },
        )

        val footnote = if (stats.knownDurationPlays < stats.plays) {
            "Listening time counts ${formatGrouped(stats.knownDurationPlays.toLong())} of " +
                "${formatGrouped(stats.plays.toLong())} plays with known lengths."
        } else {
            "Plays recorded on this device since v1.0.6."
        }
        leftText(
            text = footnote,
            x = MARGIN,
            y = HEIGHT - 210f,
            size = 26f,
            color = COLOR_MUTED,
            bold = false,
        )

        fun ripplesMark(cx: Float, cy: Float) {
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
            }
            ringPaint.color = COLOR_ORANGE
            ringPaint.strokeWidth = 5f
            canvas.drawCircle(cx, cy, 15f, ringPaint)
            ringPaint.color = COLOR_GREEN
            ringPaint.strokeWidth = 4f
            canvas.drawCircle(cx, cy, 9f, ringPaint)
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_ORANGE }
            canvas.drawCircle(cx, cy, 5.5f, dotPaint)
        }
        ripplesMark(WIDTH / 2f, HEIGHT - 96f)
        centeredText(
            text = "SONARA",
            y = HEIGHT - 28f,
            size = 32f,
            color = COLOR_INK,
            bold = true,
            letterSpacing = 0.35f,
        )
        return bitmap
    }

    suspend fun share(
        context: Context,
        stats: YearStats,
        year: Int,
        streaks: StreakInfo = StreakInfo(0, 0),
        design: YearCardDesign = YearCardDesign.POSTER,
    ): Boolean = withContext(Dispatchers.Default) {
        if (!stats.hasData) return@withContext false
        try {
            val headlineTypeface = runCatching {
                ResourcesCompat.getFont(context, R.font.plus_jakarta_sans_regular)
            }.getOrNull()
            val bitmap = renderBitmap(stats, year, headlineTypeface, streaks, design)
            val dir = File(context.cacheDir, "stats-cards").apply { mkdirs() }
            val file = File(dir, "stats-card-$year-${System.currentTimeMillis()}.png")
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
                putExtra(
                    Intent.EXTRA_TEXT,
                    "My $year in SONARA: ${stats.plays} plays, " +
                        "${stats.minutes} minutes listening.",
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            withContext(Dispatchers.Main) {
                context.startActivity(Intent.createChooser(intent, "Share year card"))
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}
