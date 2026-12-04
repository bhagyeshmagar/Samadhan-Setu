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

// ─── Dark Mode: Gemini-Style Neutral Obsidian & Cool Blue (matches globals.css .dark) ──

val DarkBgPage         = Color(0xFF131314)
val DarkBgSection      = Color(0xFF1A1B1E)
val DarkBgCard         = Color(0xFF1E1F20)
val DarkBgHeader       = Color(0xFF131314)
val DarkBgFooter       = Color(0xFF0E0F10)
val DarkPrimaryOrange  = Color(0xFFA8C7FA)   // Primary Gemini Blue (kept symbol name for backwards compatibility)
val DarkBrandOrange    = Color(0xFFA8C7FA)
val DarkWordmarkOrange = Color(0xFFC58AF9)
val DarkPrimaryInk     = Color(0xFF062E6F)
val DarkEmblemBg       = Color(0xFF1E2430)
val DarkEmblemStroke   = Color(0xFFE3E3E3)
val DarkEmblemDot      = Color(0xFF81C995)
val DarkTextPrimary    = Color(0xFFE3E3E3)
val DarkTextSecondary  = Color(0xFFC4C7C5)
val DarkTextMuted      = Color(0xFF8E918F)
val DarkBorder         = Color(0xFF2D2F31)
val DarkBorderMid      = Color(0xFF3C4043)
val DarkGreen          = Color(0xFF81C995)
val DarkGreenBg        = Color(0xFF132A1C)
val DarkSaffronBg      = Color(0xFF261E31)
val DarkError          = Color(0xFFF28B82)
val DarkWarning        = Color(0xFFFDD663)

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
    accentSaffron      = DarkWordmarkOrange,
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
    statusSubmitted    = Color(0xFFA8C7FA),
    statusSubmittedBg  = Color(0xFF1B2638),
    statusProgress     = Color(0xFFFDD663),
    statusProgressBg   = Color(0xFF2C2412),
    statusResolved     = Color(0xFF81C995),
    statusResolvedBg   = Color(0xFF132A1C),
    statusCritical     = Color(0xFFF28B82),
    statusCriticalBg   = Color(0xFF331B1A),
    statusAppealed     = Color(0xFFD7AEFB),
    statusAppealedBg   = Color(0xFF281E35),
)

val LocalSamadhanColors = staticCompositionLocalOf { LightSamadhanColors }
