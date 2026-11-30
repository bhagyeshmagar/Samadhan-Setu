package `in`.samadhansetu.android.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// ─── Light Mode: Official Civic White & Navy (matches frontend/src/app/globals.css) ─

val CivicBgPage        = Color(0xFFF5F7FA)
val CivicBgSection     = Color(0xFFEEF2F8)
val CivicBgCard        = Color(0xFFFFFFFF)
val CivicBgHeader      = Color(0xFFFFFFFF)
val CivicNavy          = Color(0xFF003580)
val CivicNavyDark      = Color(0xFF002060)
val CivicNavyLight     = Color(0xFFEEF3FB)
val CivicSaffron       = Color(0xFFFF9933)
val CivicSaffronDark   = Color(0xFFE07800)
val CivicSaffronLight  = Color(0xFFFFF3E0)
val CivicGreen         = Color(0xFF138808)
val CivicGreenLight    = Color(0xFFE8F5E9)
val CivicTextPrimary   = Color(0xFF1C2B4A)
val CivicTextSecondary = Color(0xFF4A5568)
val CivicTextMuted     = Color(0xFF8896A5)
val CivicBorder        = Color(0xFFE2E8F0)
val CivicBorderMid     = Color(0xFFCBD5E1)
val CivicError         = Color(0xFFC62828)

// ─── Dark Mode: Pitch-Dark Orange OLED Nocturnal (matches globals.css .dark) ──

val DarkBgPage         = Color(0xFF000000)
val DarkBgSection      = Color(0xFF0A0908)
val DarkBgCard         = Color(0xFF110F0D)
val DarkBgHeader       = Color(0xFF050403)
val DarkBgFooter       = Color(0xFF0B0704)
val DarkPrimaryOrange  = Color(0xFFFF8C32)
val DarkBrandOrange    = Color(0xFFFF9442)
val DarkWordmarkOrange = Color(0xFFFF9E4F)
val DarkPrimaryInk     = Color(0xFF090604)
val DarkEmblemBg       = Color(0xFF160E07)
val DarkEmblemStroke   = Color(0xFFFFD2A6)
val DarkEmblemDot      = Color(0xFFFF6B1A)
val DarkTextPrimary    = Color(0xFFF5ECE4)
val DarkTextSecondary  = Color(0xFFCDBBA9)
val DarkTextMuted      = Color(0xFF998675)
val DarkBorder         = Color(0xFF261D16)
val DarkBorderMid      = Color(0xFF3A2B1F)
val DarkGreen          = Color(0xFF34D399)
val DarkGreenBg        = Color(0xFF072419)
val DarkSaffronBg      = Color(0xFF24160A)
val DarkError          = Color(0xFFF87171)
val DarkWarning        = Color(0xFFFBBF24)

/** Extended semantic design tokens synced 1:1 with web CSS custom properties. */
data class SamadhanColors(
    val isDark: Boolean,
    val bgPage: Color,
    val bgSection: Color,
    val bgCard: Color,
    val bgHeader: Color,
    val primary: Color,
    val primaryInk: Color,
    val accentSaffron: Color,
    val accentSaffronBg: Color,
    val indiaGreen: Color,
    val indiaGreenBg: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val border: Color,
    val borderMid: Color,
    val error: Color,
    val warning: Color,
    val emblemBg: Color,
    val emblemArch: Color,
    val emblemStroke: Color,
    val emblemDot: Color,
    val statusSubmitted: Color,
    val statusSubmittedBg: Color,
    val statusProgress: Color,
    val statusProgressBg: Color,
    val statusResolved: Color,
    val statusResolvedBg: Color,
    val statusCritical: Color,
    val statusCriticalBg: Color,
    val statusAppealed: Color,
    val statusAppealedBg: Color,
)

val LightSamadhanColors = SamadhanColors(
    isDark             = false,
    bgPage             = CivicBgPage,
    bgSection          = CivicBgSection,
    bgCard             = CivicBgCard,
    bgHeader           = CivicBgHeader,
    primary            = CivicNavy,
    primaryInk         = Color.White,
    accentSaffron      = CivicSaffron,
    accentSaffronBg    = CivicSaffronLight,
    indiaGreen         = CivicGreen,
    indiaGreenBg       = CivicGreenLight,
    textPrimary        = CivicTextPrimary,
    textSecondary      = CivicTextSecondary,
    textMuted          = CivicTextMuted,
    border             = CivicBorder,
    borderMid          = CivicBorderMid,
    error              = CivicError,
    warning            = Color(0xFFD97706),
    emblemBg           = CivicNavy,
    emblemArch         = CivicSaffron,
    emblemStroke       = Color.White,
    emblemDot          = CivicGreen,
    statusSubmitted    = Color(0xFF4338CA),
    statusSubmittedBg  = Color(0xFFEEF2FF),
    statusProgress     = Color(0xFFC2410C),
    statusProgressBg   = Color(0xFFFFF7ED),
    statusResolved     = Color(0xFF15803D),
    statusResolvedBg   = Color(0xFFF0FDF4),
    statusCritical     = Color(0xFFDC2626),
    statusCriticalBg   = Color(0xFFFEF2F2),
    statusAppealed     = Color(0xFF7C3AED),
    statusAppealedBg   = Color(0xFFF5F3FF),
)

val DarkSamadhanColors = SamadhanColors(
    isDark             = true,
    bgPage             = DarkBgPage,
    bgSection          = DarkBgSection,
    bgCard             = DarkBgCard,
    bgHeader           = DarkBgHeader,
    primary            = DarkBrandOrange,
    primaryInk         = DarkPrimaryInk,
    accentSaffron      = DarkBrandOrange,
    accentSaffronBg    = DarkSaffronBg,
    indiaGreen         = DarkGreen,
    indiaGreenBg       = DarkGreenBg,
    textPrimary        = DarkTextPrimary,
    textSecondary      = DarkTextSecondary,
    textMuted          = DarkTextMuted,
    border             = DarkBorder,
    borderMid          = DarkBorderMid,
    error              = DarkError,
    warning            = DarkWarning,
    emblemBg           = DarkEmblemBg,
    emblemArch         = DarkBrandOrange,
    emblemStroke       = DarkEmblemStroke,
    emblemDot          = DarkEmblemDot,
    statusSubmitted    = Color(0xFFFFB26B),
    statusSubmittedBg  = Color(0xFF24160A),
    statusProgress     = Color(0xFFFBBF24),
    statusProgressBg   = Color(0xFF291B07),
    statusResolved     = Color(0xFF4ADE80),
    statusResolvedBg   = Color(0xFF082414),
    statusCritical     = Color(0xFFFCA5A5),
    statusCriticalBg   = Color(0xFF2D0F10),
    statusAppealed     = Color(0xFFDDA8FF),
    statusAppealedBg   = Color(0xFF231233),
)

val LocalSamadhanColors = staticCompositionLocalOf { LightSamadhanColors }
