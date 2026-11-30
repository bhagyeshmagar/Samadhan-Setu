package `in`.samadhansetu.android.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val CivicLightColorScheme = lightColorScheme(
    primary            = CivicNavy,
    onPrimary          = CivicBgCard,
    primaryContainer   = CivicNavyLight,
    onPrimaryContainer = CivicNavy,
    secondary          = CivicSaffron,
    onSecondary        = CivicNavyDark,
    tertiary           = CivicGreen,
    onTertiary         = CivicBgCard,
    background         = CivicBgPage,
    onBackground       = CivicTextPrimary,
    surface            = CivicBgCard,
    onSurface          = CivicTextPrimary,
    surfaceVariant     = CivicBgSection,
    onSurfaceVariant   = CivicTextSecondary,
    error              = CivicError,
    onError            = CivicBgCard,
    outline            = CivicBorder,
)

private val PitchDarkOrangeColorScheme = darkColorScheme(
    primary            = DarkPrimaryOrange,
    onPrimary          = DarkPrimaryInk,
    primaryContainer   = DarkSaffronBg,
    onPrimaryContainer = DarkBrandOrange,
    secondary          = DarkWordmarkOrange,
    onSecondary        = DarkPrimaryInk,
    tertiary           = DarkGreen,
    onTertiary         = DarkPrimaryInk,
    background         = DarkBgPage,
    onBackground       = DarkTextPrimary,
    surface            = DarkBgCard,
    onSurface          = DarkTextPrimary,
    surfaceVariant     = DarkBgSection,
    onSurfaceVariant   = DarkTextSecondary,
    error              = DarkError,
    onError            = DarkPrimaryInk,
    outline            = DarkBorder,
)

@Composable
fun SamadhanSetuTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) PitchDarkOrangeColorScheme else CivicLightColorScheme
    val semantic    = if (darkTheme) DarkSamadhanColors else LightSamadhanColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = if (darkTheme) DarkBgHeader.toArgb() else CivicNavyDark.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
        }
    }

    CompositionLocalProvider(LocalSamadhanColors provides semantic) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography  = SamadhanTypography,
            content     = content,
        )
    }
}
