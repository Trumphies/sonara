package com.sonara.app.data

import org.json.JSONObject

enum class CustomRadius {
    SHARP,
    BALANCED,
    ROUND,
}

data class CustomThemeOverride(
    val enabled: Boolean = false,
    val accent: Long = 0xFFFF4E24L,
    val radius: CustomRadius = CustomRadius.BALANCED,
) {
    companion object {
        val DEFAULT = CustomThemeOverride()
    }
}

data class ResolvedCustomTheme(
    val accent: Long,
    val accentFill: Long,
    val accentDark: Long,
    val accentSoft: Long,
    val onAccent: Long,
)

object CustomThemePolicy {
    val ACCENT_SWATCHES: List<Long> = listOf(
        0xFFFF4E24L, 
        0xFF7C3AEDL, 
        0xFF0F766EL, 
        0xFF1D4ED8L, 
        0xFFE11D48L, 
        0xFFB45309L, 
        0xFF15803DL, 
        0xFFBE185DL, 
    )

    private const val MIN_TEXT_RATIO = 4.5

    private fun red(argb: Long): Int = ((argb shr 16) and 0xFF).toInt()
    private fun green(argb: Long): Int = ((argb shr 8) and 0xFF).toInt()
    private fun blue(argb: Long): Int = (argb and 0xFF).toInt()

    private fun rgb(r: Int, g: Int, b: Int): Long =
        0xFF000000L or (r.coerceIn(0, 255).toLong() shl 16) or
            (g.coerceIn(0, 255).toLong() shl 8) or b.coerceIn(0, 255).toLong()

    private fun darken(argb: Long, factor: Double): Long =
        rgb((red(argb) * factor).toInt(), (green(argb) * factor).toInt(), (blue(argb) * factor).toInt())

    private fun lighten(argb: Long, factor: Double): Long {
        fun up(c: Int): Int = (c + (255 - c) * factor).toInt()
        return rgb(up(red(argb)), up(green(argb)), up(blue(argb)))
    }

    private fun blend(fg: Long, bg: Long, alpha: Double): Long {
        fun mix(a: Int, b: Int): Int = (a * alpha + b * (1.0 - alpha)).toInt()
        return rgb(mix(red(fg), red(bg)), mix(green(fg), green(bg)), mix(blue(fg), blue(bg)))
    }

    private fun adjustForContrast(color: Long, background: Long, minRatio: Double): Long? {
        if (contrastRatio(color, background) >= minRatio) return color
        var dark: Long? = null
        var light: Long? = null
        var current = color
        for (step in 1..24) {
            current = darken(current, 0.9)
            if (contrastRatio(current, background) >= minRatio) {
                dark = current
                break
            }
        }
        current = color
        for (step in 1..24) {
            current = lighten(current, 0.1)
            if (contrastRatio(current, background) >= minRatio) {
                light = current
                break
            }
        }
        return when {
            dark != null && light != null -> {
                val baseLum = relativeLuminance(color)
                val darkDelta = kotlin.math.abs(relativeLuminance(dark) - baseLum)
                val lightDelta = kotlin.math.abs(relativeLuminance(light) - baseLum)
                if (darkDelta <= lightDelta) dark else light
            }
            dark != null -> dark
            else -> light
        }
    }

    private fun deriveOnAccent(fill: Long): Long {
        val darkInk = 0xFF1B1813L
        val lightInk = 0xFFFFFFFFL
        val darkRatio = contrastRatio(darkInk, fill)
        val lightRatio = contrastRatio(lightInk, fill)
        return if (darkRatio >= lightRatio) darkInk else lightInk
    }

    fun resolve(base: AppThemePalette, override: CustomThemeOverride): ResolvedCustomTheme {
        val adjusted = adjustForContrast(override.accent, base.background, MIN_TEXT_RATIO)
        if (adjusted == null) {
            return ResolvedCustomTheme(
                accent = base.accent,
                accentFill = base.accentFill,
                accentDark = base.accentDark,
                accentSoft = base.accentSoft,
                onAccent = base.onAccent,
            )
        }
        val onAccent = deriveOnAccent(adjusted)
        if (contrastRatio(onAccent, adjusted) < MIN_TEXT_RATIO) {
            return ResolvedCustomTheme(
                accent = base.accent,
                accentFill = base.accentFill,
                accentDark = base.accentDark,
                accentSoft = base.accentSoft,
                onAccent = base.onAccent,
            )
        }
        return ResolvedCustomTheme(
            accent = adjusted,
            accentFill = adjusted,
            accentDark = darken(adjusted, 0.75),
            accentSoft = blend(adjusted, base.surface, 0.12),
            onAccent = onAccent,
        )
    }

    fun applyRadius(base: AppThemePalette, radius: CustomRadius): AppThemePalette {
        if (radius == CustomRadius.BALANCED) return base
        fun sharp(v: Int): Int = if (v >= 999) 8 else minOf(v, 6)
        fun round(v: Int): Int = if (v >= 999) 999 else maxOf(v, 28)
        fun map(v: Int): Int = when (radius) {
            CustomRadius.SHARP -> sharp(v)
            CustomRadius.ROUND -> round(v)
            CustomRadius.BALANCED -> v
        }
        return base.copy(
            cornerSmall = map(base.cornerSmall),
            cornerMedium = map(base.cornerMedium),
            cornerLarge = map(base.cornerLarge),
            cornerPoster = map(base.cornerPoster),
            cornerPill = if (radius == CustomRadius.ROUND) 999 else map(base.cornerPill),
            cornerRowCover = map(base.cornerRowCover),
            cornerCard = map(base.cornerCard),
            cornerTile = map(base.cornerTile),
            cornerChip = map(base.cornerChip),
            cornerSheet = map(base.cornerSheet),
            cornerButton = map(base.cornerButton),
            cornerMiniPlayer = map(base.cornerMiniPlayer),
            cornerDetailCover = if (base.cornerDetailCover < 0) {
                base.cornerDetailCover
            } else {
                map(base.cornerDetailCover)
            },
        )
    }

    fun toJson(override: CustomThemeOverride): String {
        val obj = JSONObject()
        obj.put("e", override.enabled)
        obj.put("a", override.accent)
        obj.put("r", override.radius.name)
        return obj.toString()
    }

    fun fromJson(raw: String?): CustomThemeOverride? {
        if (raw.isNullOrBlank()) return null
        return try {
            val obj = JSONObject(raw)
            if (!obj.has("a")) return null
            val radius = try {
                CustomRadius.valueOf(obj.optString("r", "BALANCED"))
            } catch (_: Exception) {
                CustomRadius.BALANCED
            }
            CustomThemeOverride(
                enabled = obj.optBoolean("e", false),
                accent = obj.optLong("a", 0xFFFF4E24L),
                radius = radius,
            )
        } catch (_: Exception) {
            null
        }
    }
}
