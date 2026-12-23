package uk.co.gitwork.foundry.ui

import android.annotation.SuppressLint
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import com.google.android.material.color.utilities.DynamicScheme
import com.google.android.material.color.utilities.Hct
import com.google.android.material.color.utilities.SchemeFidelity
import com.google.android.material.color.utilities.SchemeTonalSpot
import uk.co.gitwork.foundry.core.brand.BrandColours

/** Colours that say how something is going. Material has no success or warning role. */
@Immutable
data class Severity(val success: Color, val warning: Color, val danger: Color)

private val lightSeverity = Severity(Color(0xFF15803D), Color(0xFFAD4E07), Color(0xFFCF2020))
private val darkSeverity = Severity(Color(0xFF4ADE80), Color(0xFFFBBF24), Color(0xFFF87171))
private val LocalSeverity = staticCompositionLocalOf { lightSeverity }
private val LocalIsDark = staticCompositionLocalOf { false }

object FoundryTheme {
    /** Behind everything, with [card] on top: Android's own Settings and Gmail are coloured this way. */
    val page: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainer

    /** A row, a card, the search bar: anything that sits on the page. */
    val card: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceBright

    val severity: Severity @Composable @ReadOnlyComposable get() = LocalSeverity.current
    val isDark: Boolean @Composable @ReadOnlyComposable get() = LocalIsDark.current

    /** One big number. Tabular, so it doesn't jiggle as it counts. */
    val figure: TextStyle
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.typography.displaySmallEmphasized.copy(fontFeatureSettings = "tnum")
}

/**
 * Material 3 Expressive in the business's own colour, or the phone's wallpaper colours when the
 * person has chosen that in Account. Type is the phone's own.
 */
@Composable
fun FoundryTheme(
    seed: Int = BrandColours.GITWORK_BLUE,
    useWallpaper: Boolean = false,
    dark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scheme = remember(seed, useWallpaper, dark, context) {
        when {
            useWallpaper && dark -> dynamicDarkColorScheme(context)
            useWallpaper -> dynamicLightColorScheme(context)
            else -> colourScheme(seed, dark)
        }
    }
    CompositionLocalProvider(LocalSeverity provides if (dark) darkSeverity else lightSeverity, LocalIsDark provides dark) {
        MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive(), content = content)
    }
}

/**
 * Google's own colour engine (HCT), the one behind Material You, so every pair of colours meets
 * Material's contrast. Its Android entry point only takes an activity's context; these classes are
 * the same engine for one colour, and are marked library-only.
 */
@SuppressLint("RestrictedApi")
fun colourScheme(seed: Int, dark: Boolean): ColorScheme {
    val s: DynamicScheme = SchemeFidelity(Hct.fromInt(seed), dark, 0.0)
    // The faithful scheme makes secondary as strong as the brand; the standard one keeps it quiet.
    val quiet: DynamicScheme = SchemeTonalSpot(Hct.fromInt(seed), dark, 0.0)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = Color(s.primary), onPrimary = Color(s.onPrimary),
        primaryContainer = Color(s.primaryContainer), onPrimaryContainer = Color(s.onPrimaryContainer),
        inversePrimary = Color(s.inversePrimary),
        secondary = Color(quiet.secondary), onSecondary = Color(quiet.onSecondary),
        secondaryContainer = Color(quiet.secondaryContainer), onSecondaryContainer = Color(quiet.onSecondaryContainer),
        tertiary = Color(s.tertiary), onTertiary = Color(s.onTertiary),
        tertiaryContainer = Color(s.tertiaryContainer), onTertiaryContainer = Color(s.onTertiaryContainer),
        background = Color(s.background), onBackground = Color(s.onBackground),
        surface = Color(s.surface), onSurface = Color(s.onSurface),
        surfaceVariant = Color(s.surfaceVariant), onSurfaceVariant = Color(s.onSurfaceVariant),
        surfaceTint = Color(s.surfaceTint),
        inverseSurface = Color(s.inverseSurface), inverseOnSurface = Color(s.inverseOnSurface),
        error = Color(s.error), onError = Color(s.onError),
        errorContainer = Color(s.errorContainer), onErrorContainer = Color(s.onErrorContainer),
        outline = Color(s.outline), outlineVariant = Color(s.outlineVariant), scrim = Color(s.scrim),
        surfaceBright = Color(s.surfaceBright), surfaceDim = Color(s.surfaceDim),
        surfaceContainer = Color(s.surfaceContainer), surfaceContainerHigh = Color(s.surfaceContainerHigh),
        surfaceContainerHighest = Color(s.surfaceContainerHighest), surfaceContainerLow = Color(s.surfaceContainerLow),
        surfaceContainerLowest = Color(s.surfaceContainerLowest),
        primaryFixed = Color(s.primaryFixed), primaryFixedDim = Color(s.primaryFixedDim),
        onPrimaryFixed = Color(s.onPrimaryFixed), onPrimaryFixedVariant = Color(s.onPrimaryFixedVariant),
        secondaryFixed = Color(s.secondaryFixed), secondaryFixedDim = Color(s.secondaryFixedDim),
        onSecondaryFixed = Color(s.onSecondaryFixed), onSecondaryFixedVariant = Color(s.onSecondaryFixedVariant),
        tertiaryFixed = Color(s.tertiaryFixed), tertiaryFixedDim = Color(s.tertiaryFixedDim),
        onTertiaryFixed = Color(s.onTertiaryFixed), onTertiaryFixedVariant = Color(s.onTertiaryFixedVariant),
    )
}
