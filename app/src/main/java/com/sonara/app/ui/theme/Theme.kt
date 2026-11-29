package com.sonara.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonara.app.R
import com.sonara.app.data.AppBodyFont
import com.sonara.app.data.AppDisplayFont
import com.sonara.app.data.AppLabelFont
import com.sonara.app.data.AppMotionEasing
import com.sonara.app.data.AppThemeId
import com.sonara.app.data.AppThemeMode
import com.sonara.app.data.AppThemePalette
import com.sonara.app.data.CustomThemeOverride
import com.sonara.app.data.CustomThemePolicy
import com.sonara.app.data.paletteFor
import com.sonara.app.data.playDiscPair


data class SonaraTokens(
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val text: Color,
    val textMuted: Color,
    val outline: Color,
    val accent: Color,
    val accentFill: Color,
    val accentDark: Color,
    val accentSoft: Color,
    val accentOnDark: Color,
    val onAccent: Color,
    val playDiscFill: Color,
    val playDiscTint: Color,
    val chrome: Color,
    val onChrome: Color,
    val stage: Color,
    val avatar: Color,
    val onAvatar: Color,
    val poster: Color,
    val posterFallback: Color,
    val error: Color,
    val cornerSmall: Dp,
    val cornerMedium: Dp,
    val cornerLarge: Dp,
    val cornerPoster: Dp,
    val cornerPill: Dp,
    val cornerRowCover: Dp,
    val cornerCard: Dp,
    val cornerTile: Dp,
    val cornerChip: Dp,
    val cornerSheet: Dp,
    val cornerButton: Dp,
    val cornerMiniPlayer: Dp,
    val cornerDetailCover: Dp,
    val rowPaddingV: Dp,
    val rowMinHeight: Dp,
    val sectionPaddingV: Dp,
    val sectionTopPadding: Dp,
    val cardPadding: Dp,
    val gridGap: Dp,
    val headerPaddingV: Dp,
    val sectionTitleSize: androidx.compose.ui.unit.TextUnit,
    val posterTitleSize: androidx.compose.ui.unit.TextUnit,
    val detailTitleSize: androidx.compose.ui.unit.TextUnit,
    val labelLetterSpacing: androidx.compose.ui.unit.TextUnit,
    val displayLetterSpacing: androidx.compose.ui.unit.TextUnit,
    val cardBorderWidth: Dp,
    val dividerThickness: Dp,
    val dividerAlpha: Float,
    val hardShadowPoster: Dp,
    val hardShadowTile: Dp,
    val hardShadowChip: Dp,
    val glowElevation: Dp,
    val glowAlpha: Float,
    val uppercaseTitles: Boolean,
    val hardShadow: Boolean,
    val flowField: Boolean,
    val orbitRing: Boolean,
    val dotGridBackground: Boolean,
    val constellationLines: Boolean,
    val dashedBorders: Boolean,
    val ticketNotches: Boolean,
    val stampBadge: Boolean,
    val flatNoCards: Boolean,
    val textTabNav: Boolean,
    val chartNumerals: Boolean,
    val displayFont: FontFamily,
    val bodyFont: FontFamily,
    val labelFont: FontFamily,
    val motionEasing: AppMotionEasing,
    val morphMs: Int,
    val tabSlideMs: Int,
    val panelFadeMs: Int,
    val panelExitMs: Int,
    val tintMs: Int,
    val waveAmpMs: Int,
    val themeId: AppThemeId,
    val clusterWaveHeight: Dp,
    val clusterPlayerHeight: Dp,
    val clusterPlayerCover: Dp,
    val clusterPlayerAction: Dp,
    val clusterPlayerControl: Dp,
    val clusterPlayerControlIcon: Dp,
    val clusterPlayerLikeIcon: Dp,
    val clusterPlayerPlayIcon: Dp,
    val clusterPlayerTitleSize: androidx.compose.ui.unit.TextUnit,
    val clusterPlayerArtistSize: androidx.compose.ui.unit.TextUnit,
    val clusterPlayerPaddingH: Dp,
    val clusterPlayerGap: Dp,
    val clusterNavHeight: Dp,
    val clusterNavIcon: Dp,
    val clusterNavLabelSize: androidx.compose.ui.unit.TextUnit,
    val clusterNavItemHeight: Dp,
    val clusterNavPaddingV: Dp,
    val clusterGap: Dp,
    val clusterBottomInset: Dp,
    val clusterJamChipHeight: Dp,
    val clusterJamChipGap: Dp,
    val clusterJamChipIcon: Dp,
)

val JakartaFontFamily: FontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans_regular),
    Font(R.font.plus_jakarta_sans_bold, FontWeight.Bold),
)

val BricolageFontFamily: FontFamily = FontFamily(
    Font(R.font.bricolage_grotesque_extrabold, FontWeight.ExtraBold),
)

val ArchivoFontFamily: FontFamily = FontFamily(
    Font(R.font.archivo_bold, FontWeight.Bold),
)

val JetBrainsMonoFontFamily: FontFamily = FontFamily(
    Font(R.font.jetbrains_mono_regular),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold),
)

val SpaceGroteskFontFamily: FontFamily = FontFamily(
    Font(R.font.space_grotesk_regular),
    Font(R.font.space_grotesk_medium, FontWeight.Medium),
    Font(R.font.space_grotesk_bold, FontWeight.Bold),
)

val AntonFontFamily: FontFamily = FontFamily(
    Font(R.font.anton_regular),
)

val FrauncesFontFamily: FontFamily = FontFamily(
    Font(R.font.fraunces_light, FontWeight.Light),
    Font(R.font.fraunces_black, FontWeight.Black),
)

val InterFontFamily: FontFamily = FontFamily(
    Font(R.font.inter_light, FontWeight.Light),
    Font(R.font.inter_regular),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

val PlexMonoFontFamily: FontFamily = FontFamily(
    Font(R.font.ibm_plex_mono_regular),
    Font(R.font.ibm_plex_mono_bold, FontWeight.Bold),
)

fun AppThemePalette.toTokens(themeId: AppThemeId): SonaraTokens = SonaraTokens(
    background = Color(background),
    surface = Color(surface),
    surfaceVariant = Color(surfaceVariant),
    text = Color(text),
    textMuted = Color(textMuted),
    outline = Color(outline),
    accent = Color(accent),
    accentFill = Color(accentFill),
    accentDark = Color(accentDark),
    accentSoft = Color(accentSoft),
    accentOnDark = Color(accentOnDark),
    onAccent = Color(onAccent),
    playDiscFill = Color(playDiscPair(this).first),
    playDiscTint = Color(playDiscPair(this).second),
    chrome = Color(chrome),
    onChrome = Color(onChrome),
    stage = Color(stage),
    avatar = Color(avatar),
    onAvatar = Color(onAvatar),
    poster = Color(poster),
    posterFallback = Color(posterFallback),
    error = Color(error),
    cornerSmall = cornerSmall.dp,
    cornerMedium = cornerMedium.dp,
    cornerLarge = cornerLarge.dp,
    cornerPoster = cornerPoster.dp,
    cornerPill = cornerPill.dp,
    cornerRowCover = cornerRowCover.dp,
    cornerCard = cornerCard.dp,
    cornerTile = cornerTile.dp,
    cornerChip = cornerChip.dp,
    cornerSheet = cornerSheet.dp,
    cornerButton = cornerButton.dp,
    cornerMiniPlayer = cornerMiniPlayer.dp,
    cornerDetailCover = if (cornerDetailCover >= 0) cornerDetailCover.dp else cornerPoster.dp,
    rowPaddingV = rowPaddingV.dp,
    rowMinHeight = rowMinHeight.dp,
    sectionPaddingV = sectionPaddingV.dp,
    sectionTopPadding = sectionTopPadding.dp,
    cardPadding = cardPadding.dp,
    gridGap = gridGap.dp,
    headerPaddingV = headerPaddingV.dp,
    sectionTitleSize = sectionTitleSize.sp,
    posterTitleSize = posterTitleSize.sp,
    detailTitleSize = detailTitleSize.sp,
    labelLetterSpacing = (labelLetterSpacingTenths / 10f).sp,
    displayLetterSpacing = (displayLetterSpacingTenths / 10f).sp,
    cardBorderWidth = cardBorderWidth.dp,
    dividerThickness = dividerThickness.dp,
    dividerAlpha = dividerAlphaPercent / 100f,
    hardShadowPoster = hardShadowPoster.dp,
    hardShadowTile = hardShadowTile.dp,
    hardShadowChip = hardShadowChip.dp,
    glowElevation = glowElevation.dp,
    glowAlpha = glowAlphaPercent / 100f,
    uppercaseTitles = uppercaseTitles,
    hardShadow = hardShadow,
    flowField = flowField,
    orbitRing = orbitRing,
    dotGridBackground = dotGridBackground,
    constellationLines = constellationLines,
    dashedBorders = dashedBorders,
    ticketNotches = ticketNotches,
    stampBadge = stampBadge,
    flatNoCards = flatNoCards,
    textTabNav = textTabNav,
    chartNumerals = chartNumerals,
    displayFont = when (displayFont) {
        AppDisplayFont.SYSTEM_BLACK -> FontFamily.Default
        AppDisplayFont.JAKARTA -> JakartaFontFamily
        AppDisplayFont.BRICOLAGE -> BricolageFontFamily
        AppDisplayFont.ARCHIVO -> ArchivoFontFamily
        AppDisplayFont.SPACE_GROTESK -> SpaceGroteskFontFamily
        AppDisplayFont.ANTON -> AntonFontFamily
        AppDisplayFont.FRAUNCES -> FrauncesFontFamily
    },
    bodyFont = when (bodyFont) {
        AppBodyFont.SYSTEM -> FontFamily.Default
        AppBodyFont.JAKARTA -> JakartaFontFamily
        AppBodyFont.ARCHIVO -> ArchivoFontFamily
        AppBodyFont.SPACE_GROTESK -> SpaceGroteskFontFamily
        AppBodyFont.INTER -> InterFontFamily
    },
    labelFont = when (labelFont) {
        AppLabelFont.SYSTEM_MONO -> FontFamily.Monospace
        AppLabelFont.JETBRAINS -> JetBrainsMonoFontFamily
        AppLabelFont.PLEX_MONO -> PlexMonoFontFamily
        AppLabelFont.INTER -> InterFontFamily
    },
    motionEasing = motionEasing,
    morphMs = morphMs,
    tabSlideMs = tabSlideMs,
    panelFadeMs = panelFadeMs,
    panelExitMs = panelExitMs,
    tintMs = tintMs,
    waveAmpMs = waveAmpMs,
    clusterWaveHeight = clusterWaveHeight.dp,
    clusterPlayerHeight = clusterPlayerHeight.dp,
    clusterPlayerCover = clusterPlayerCover.dp,
    clusterPlayerAction = clusterPlayerAction.dp,
    clusterPlayerControl = clusterPlayerControl.dp,
    clusterPlayerControlIcon = clusterPlayerControlIcon.dp,
    clusterPlayerLikeIcon = clusterPlayerLikeIcon.dp,
    clusterPlayerPlayIcon = clusterPlayerPlayIcon.dp,
    clusterPlayerTitleSize = clusterPlayerTitleSize.sp,
    clusterPlayerArtistSize = clusterPlayerArtistSize.sp,
    clusterPlayerPaddingH = clusterPlayerPaddingH.dp,
    clusterPlayerGap = clusterPlayerGap.dp,
    clusterNavHeight = clusterNavHeight.dp,
    clusterNavIcon = clusterNavIcon.dp,
    clusterNavLabelSize = clusterNavLabelSize.sp,
    clusterNavItemHeight = clusterNavItemHeight.dp,
    clusterNavPaddingV = clusterNavPaddingV.dp,
    clusterGap = clusterGap.dp,
    clusterBottomInset = clusterBottomInset.dp,
    clusterJamChipHeight = clusterJamChipHeight.dp,
    clusterJamChipGap = clusterJamChipGap.dp,
    clusterJamChipIcon = clusterJamChipIcon.dp,
    themeId = themeId,
)

val LocalSonaraTokens = compositionLocalOf {
    paletteFor(AppThemeId.ARUS, AppThemeMode.LIGHT).toTokens(AppThemeId.ARUS)
}

val CurrentTokens: SonaraTokens
    @Composable
    get() = LocalSonaraTokens.current

@Composable
fun SonaraTheme(
    theme: AppThemeId,
    mode: AppThemeMode,
    customOverride: CustomThemeOverride? = null,
    content: @Composable () -> Unit,
) {
    val tokens = run {
        val basePalette = paletteFor(theme, mode)
        if (customOverride?.enabled == true) {
            val resolved = CustomThemePolicy.resolve(basePalette, customOverride)
            val radiused = CustomThemePolicy.applyRadius(basePalette, customOverride.radius)
            radiused.copy(
                accent = resolved.accent,
                accentFill = resolved.accentFill,
                accentDark = resolved.accentDark,
                accentSoft = resolved.accentSoft,
                onAccent = resolved.onAccent,
            ).toTokens(theme)
        } else {
            basePalette.toTokens(theme)
        }
    }
    val baseTypography = Typography()
    val typography = baseTypography.copy(
        displayLarge = baseTypography.displayLarge.copy(
            fontFamily = tokens.displayFont, fontWeight = FontWeight.Black,
        ),
        displayMedium = baseTypography.displayMedium.copy(
            fontFamily = tokens.displayFont, fontWeight = FontWeight.Black,
        ),
        headlineLarge = baseTypography.headlineLarge.copy(
            fontFamily = tokens.displayFont, fontWeight = FontWeight.Black,
        ),
        headlineMedium = baseTypography.headlineMedium.copy(
            fontFamily = tokens.displayFont, fontWeight = FontWeight.Bold,
        ),
        titleLarge = baseTypography.titleLarge.copy(
            fontFamily = tokens.displayFont, fontWeight = FontWeight.Bold,
        ),
        titleMedium = baseTypography.titleMedium.copy(
            fontFamily = tokens.displayFont, fontWeight = FontWeight.Bold,
        ),
        bodyLarge = baseTypography.bodyLarge.copy(fontFamily = tokens.bodyFont),
        bodyMedium = baseTypography.bodyMedium.copy(fontFamily = tokens.bodyFont),
        bodySmall = baseTypography.bodySmall.copy(fontFamily = tokens.bodyFont),
        labelLarge = baseTypography.labelLarge.copy(
            fontFamily = tokens.labelFont,
            letterSpacing = tokens.labelLetterSpacing,
        ),
        labelMedium = baseTypography.labelMedium.copy(
            fontFamily = tokens.labelFont,
            letterSpacing = tokens.labelLetterSpacing,
        ),
        labelSmall = baseTypography.labelSmall.copy(
            fontFamily = tokens.labelFont,
            letterSpacing = tokens.labelLetterSpacing,
        ),
    )
    val scheme = if (mode == AppThemeMode.DARK) {
        darkColorScheme(
            primary = tokens.accentFill,
            onPrimary = tokens.onAccent,
            secondary = tokens.textMuted,
            tertiary = tokens.accent,
            background = tokens.background,
            surface = tokens.surface,
            surfaceVariant = tokens.surfaceVariant,
            surfaceContainerLowest = tokens.surface,
            surfaceContainerLow = tokens.surface,
            surfaceContainer = tokens.surfaceVariant,
            surfaceContainerHigh = tokens.surfaceVariant,
            surfaceContainerHighest = tokens.surfaceVariant,
            onBackground = tokens.text,
            onSurface = tokens.text,
            onSurfaceVariant = tokens.textMuted,
            error = tokens.error,
            outline = tokens.outline,
        )
    } else {
        lightColorScheme(
            primary = tokens.accentFill,
            onPrimary = tokens.onAccent,
            secondary = tokens.textMuted,
            tertiary = tokens.accent,
            background = tokens.background,
            surface = tokens.surface,
            surfaceVariant = tokens.surfaceVariant,
            surfaceContainerLowest = tokens.surface,
            surfaceContainerLow = tokens.surface,
            surfaceContainer = tokens.surfaceVariant,
            surfaceContainerHigh = tokens.surfaceVariant,
            surfaceContainerHighest = tokens.surfaceVariant,
            onBackground = tokens.text,
            onSurface = tokens.text,
            onSurfaceVariant = tokens.textMuted,
            error = tokens.error,
            outline = tokens.outline,
        )
    }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalSonaraTokens provides tokens,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            content = content,
        )
    }
}

fun themeEasing(tokens: SonaraTokens): Easing = when (tokens.motionEasing) {
    AppMotionEasing.FAST_OUT_SLOW_IN -> FastOutSlowInEasing
    AppMotionEasing.LINEAR_OUT_SLOW_IN -> LinearOutSlowInEasing
    AppMotionEasing.LINEAR -> LinearEasing
    AppMotionEasing.OVERSHOOT -> androidx.compose.animation.core.CubicBezierEasing(0.34f, 1.8f, 0.64f, 1f)
}

fun displayCased(text: String, tokens: SonaraTokens): String =
    if (tokens.uppercaseTitles) text.uppercase() else text


val PaperBg: Color
    @Composable get() = LocalSonaraTokens.current.background

val PaperSurface: Color
    @Composable get() = LocalSonaraTokens.current.surface

val SegmentBg: Color
    @Composable get() = LocalSonaraTokens.current.surfaceVariant

val PaperSurfaceVariant: Color
    @Composable get() = LocalSonaraTokens.current.surfaceVariant

val InkBlack: Color
    @Composable get() = LocalSonaraTokens.current.text

val Ink: Color
    @Composable get() = LocalSonaraTokens.current.text

val InkMuted: Color
    @Composable get() = LocalSonaraTokens.current.textMuted

val PaperOutline: Color
    @Composable get() = LocalSonaraTokens.current.outline

val PosterGold = Color(0xFFE8BA0F)

val PosterFallback: Color
    @Composable get() = LocalSonaraTokens.current.posterFallback

val AvatarGold: Color
    @Composable get() = LocalSonaraTokens.current.avatar

val OnAvatar: Color
    @Composable get() = LocalSonaraTokens.current.onAvatar

val BurntOrange: Color
    @Composable get() = LocalSonaraTokens.current.accent
val BurntOrangeDark: Color
    @Composable get() = LocalSonaraTokens.current.accentDark
val BurntOrangeSoft: Color
    @Composable get() = LocalSonaraTokens.current.accentSoft

val AccentFill: Color
    @Composable get() = LocalSonaraTokens.current.accentFill

val OnAccent: Color
    @Composable get() = LocalSonaraTokens.current.onAccent

val DetailAccent: Color
    @Composable get() = LocalSonaraTokens.current.accentOnDark

val ChromeBg: Color
    @Composable get() = LocalSonaraTokens.current.chrome
val OnChrome: Color
    @Composable get() = LocalSonaraTokens.current.onChrome

val StageBg: Color
    @Composable get() = LocalSonaraTokens.current.stage

val ThemeError: Color
    @Composable get() = LocalSonaraTokens.current.error

val InkFixed = Color(0xFF1B1813)

val PaperFixed = Color(0xFFFFF9ED)

val WaveGreen = Color(0xFF1FA34F)
val WaveCream = Color(0xFFF5E9C8)

val WaveLightGreen = Color(0xFF7ED957)

val WaveRed = Color(0xFFFF0000)

val WaveStripTrack = Color(0xFFDCCFB2)
val WaveStripProgress = Color(0xFF8A8378)

val WaveDetailTrack = Color(0xFF6F6862)
val WaveDetailProgress = Color(0xFF8B8683)

val SourceDotYtm = Color(0xFFFF0000)
val SourceDotLocal = Color(0xFF8E8E9C)

val GenrePop = Color(0xFFFF4E24)
val GenreIndie = Color(0xFF0E7C7B)
val GenreGalau = Color(0xFF7A50D0)
val GenreRock = Color(0xFF1A1613)
val GenrePodcast = Color(0xFF2E6B4F)
val GenreDangdut = Color(0xFFD81B60)
val GenreKPop = Color(0xFF1E88E5)
val GenreHipHop = Color(0xFFFFB300)
val GenreRnB = Color(0xFF7B1E3B)
val GenreJazz = Color(0xFFBF8F00)
val GenreElectronic = Color(0xFF00ACC1)
val GenreAcoustic = Color(0xFF6D4C41)
val GenreMetal = Color(0xFF455A64)
val CardOffline = Color(0xFF147C7B)
val CardLikedDeco = Color(0xFFFF8C71)
val CardSlate = Color(0xFF445879)

val DetailBgFallback = Color(0xFF241407)
val DetailTextPrimary = Color(0xFFFFFFFF)
val DetailTextSecondary = Color(0xFFD8C9B8)

val DetailMiniHeaderBg = Color(0xFF473706)
val DetailLyricsCardBg = Color(0xFF3D3119)
val DetailRelatedPanelBg = Color(0xFF403517)

val VideoRectBg = Color(0xFF7F6609)

object Spacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val x6 = 6.dp
    val x20 = 20.dp
}

object Corners {
    val small: Dp
        @Composable get() = LocalSonaraTokens.current.cornerSmall
    val medium: Dp
        @Composable get() = LocalSonaraTokens.current.cornerMedium
    val large: Dp
        @Composable get() = LocalSonaraTokens.current.cornerLarge
    val poster: Dp
        @Composable get() = LocalSonaraTokens.current.cornerPoster
    val pill: Dp
        @Composable get() = LocalSonaraTokens.current.cornerPill
    val rowCover: Dp
        @Composable get() = LocalSonaraTokens.current.cornerRowCover
    val card: Dp
        @Composable get() = LocalSonaraTokens.current.cornerCard
    val tile: Dp
        @Composable get() = LocalSonaraTokens.current.cornerTile
    val chip: Dp
        @Composable get() = LocalSonaraTokens.current.cornerChip
    val sheet: Dp
        @Composable get() = LocalSonaraTokens.current.cornerSheet
    val button: Dp
        @Composable get() = LocalSonaraTokens.current.cornerButton
    val miniPlayer: Dp
        @Composable get() = LocalSonaraTokens.current.cornerMiniPlayer
    val detailCover: Dp
        @Composable get() = LocalSonaraTokens.current.cornerDetailCover
}

object Density {
    val rowPaddingV: Dp
        @Composable get() = LocalSonaraTokens.current.rowPaddingV
    val rowMinHeight: Dp
        @Composable get() = LocalSonaraTokens.current.rowMinHeight
    val sectionPaddingV: Dp
        @Composable get() = LocalSonaraTokens.current.sectionPaddingV
    val sectionTopPadding: Dp
        @Composable get() = LocalSonaraTokens.current.sectionTopPadding
    val cardPadding: Dp
        @Composable get() = LocalSonaraTokens.current.cardPadding
    val gridGap: Dp
        @Composable get() = LocalSonaraTokens.current.gridGap
    val headerPaddingV: Dp
        @Composable get() = LocalSonaraTokens.current.headerPaddingV
}

object BottomCluster {
    val waveHeight: Dp
        @Composable get() = LocalSonaraTokens.current.clusterWaveHeight
    val playerHeight: Dp
        @Composable get() = LocalSonaraTokens.current.clusterPlayerHeight
    val playerCover: Dp
        @Composable get() = LocalSonaraTokens.current.clusterPlayerCover
    val playerAction: Dp
        @Composable get() = LocalSonaraTokens.current.clusterPlayerAction
    val playerControl: Dp
        @Composable get() = LocalSonaraTokens.current.clusterPlayerControl
    val playerControlIcon: Dp
        @Composable get() = LocalSonaraTokens.current.clusterPlayerControlIcon
    val playerLikeIcon: Dp
        @Composable get() = LocalSonaraTokens.current.clusterPlayerLikeIcon
    val playerPlayIcon: Dp
        @Composable get() = LocalSonaraTokens.current.clusterPlayerPlayIcon
    val playerTitleSize: androidx.compose.ui.unit.TextUnit
        @Composable get() = LocalSonaraTokens.current.clusterPlayerTitleSize
    val playerArtistSize: androidx.compose.ui.unit.TextUnit
        @Composable get() = LocalSonaraTokens.current.clusterPlayerArtistSize
    val playerPaddingH: Dp
        @Composable get() = LocalSonaraTokens.current.clusterPlayerPaddingH
    val playerGap: Dp
        @Composable get() = LocalSonaraTokens.current.clusterPlayerGap
    val navHeight: Dp
        @Composable get() = LocalSonaraTokens.current.clusterNavHeight
    val navIcon: Dp
        @Composable get() = LocalSonaraTokens.current.clusterNavIcon
    val navLabelSize: androidx.compose.ui.unit.TextUnit
        @Composable get() = LocalSonaraTokens.current.clusterNavLabelSize
    val navItemHeight: Dp
        @Composable get() = LocalSonaraTokens.current.clusterNavItemHeight
    val navPaddingV: Dp
        @Composable get() = LocalSonaraTokens.current.clusterNavPaddingV
    val gap: Dp
        @Composable get() = LocalSonaraTokens.current.clusterGap
    val bottomInset: Dp
        @Composable get() = LocalSonaraTokens.current.clusterBottomInset
    val jamChipHeight: Dp
        @Composable get() = LocalSonaraTokens.current.clusterJamChipHeight
    val jamChipGap: Dp
        @Composable get() = LocalSonaraTokens.current.clusterJamChipGap
    val jamChipIcon: Dp
        @Composable get() = LocalSonaraTokens.current.clusterJamChipIcon
}

object Sizes {
    val rowCover = 54.dp        
    val rowMinHeight = 72.dp    
    val shelfCover = 160.dp
    val shelfPeek = 24.dp
    val playButton = 72.dp      
    val playButtonIcon = 36.dp
    val skipButton = 56.dp
    val skipIcon = 32.dp
    val controlButton = 48.dp
    val controlIcon = 24.dp
    val nowPlayingCover = 256.dp
    val playlistCover = 56.dp
    val segmentHeight = 64.dp   
    val segmentPillHeight = 48.dp
    val posterHeight = 204.dp   
    val posterPlayButton = 64.dp
}

object Type {
    val greeting = 32.sp
    val screenTitle = 24.sp
    val sectionTitle = 30.sp    
    val posterTitle = 42.sp     
    val trackTitle = 17.sp      
    val trackTitleLarge = 36.sp 
    val artist = 14.sp
    val artistLarge = 16.sp
    val sourceLabel = 11.sp     
    val body = 14.sp
    val caption = 12.sp
    val lyricActive = 28.sp     
    val lyricInactive = 22.sp   
    val headline = 38.sp        
}

val MonoLetterSpacing = 1.3.sp

val MonoFont: FontFamily = FontFamily.Monospace

val LyricsFontFamily: FontFamily = FontFamily(
    androidx.compose.ui.text.font.Font(
        com.sonara.app.R.font.plus_jakarta_sans_regular,
    ),
)

object Motion {
    const val fastMs = 150
    const val mediumMs = 300
    const val slowMs = 450
    const val staggerMs = 45L
    const val spinMs = 8000
    const val waveFlowMs = 2500
}

fun sourceDot(source: com.sonara.app.data.Source): Color = when (source) {
    com.sonara.app.data.Source.YOUTUBE_MUSIC -> SourceDotYtm
    com.sonara.app.data.Source.LOCAL -> SourceDotLocal
}
