package com.cadence.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.cadence.app.R

val LocalCadenceDarkTheme = staticCompositionLocalOf { false }

object CadenceColors {
    val Indigo = Color(0xFF4338CA)
    val IndigoDark = Color(0xFF818CF8)
    val IndigoSoft = Color(0xFFEAE8FF)
    val IndigoSoftDark = Color(0xFF1E1B4B)

    val Mint = Color(0xFF059669)
    val MintDark = Color(0xFF34D399)
    val MintSoft = Color(0xFFE6F7F0)
    val MintSoftDark = Color(0xFF064E3B)

    val Amber = Color(0xFFEA580C)
    val AmberDark = Color(0xFFFB923C)
    val AmberSoft = Color(0xFFFFF1E6)
    val AmberSoftDark = Color(0xFF451A03)

    val Coral = Color(0xFFE11D48)
    val CoralDark = Color(0xFFFB7185)
    val CoralSoft = Color(0xFFFFEBF0)
    val CoralSoftDark = Color(0xFF4C0519)

    val Violet = Color(0xFF7C3AED)
    val VioletSoft = Color(0xFFF3EEFF)
    val VioletSoftDark = Color(0xFF2E1065)

    val Cyan = Color(0xFF0891B2)
    val CyanDark = Color(0xFF22D3EE)
    val CyanSoft = Color(0xFFE6F7FA)
    val CyanSoftDark = Color(0xFF083344)

    val Obsidian = Color(0xFF161922)
    val ObsidianSurface = Color(0xFF1E2332)
    val LockNowActive = Color(0xFF2D2A8A)
    val LockNowActiveDark = Color(0xFF34319E)

    val CardBorderLight = Color(0xFFDDD7CB)
    val CardBorderDark = Color(0xFF232A3C)

    // Refined editorial 4-tone palette + muted neutral for "Other"
    val ChartPalette = listOf(
        Color(0xFF3A36B3), // Deep Editorial Indigo
        Color(0xFF1B7F73), // Deep Mineral Teal
        Color(0xFFC4732A), // Warm Terracotta Ochre
        Color(0xFFB84562)  // Dusty Crimson Rose
    )
    val ChartPaletteDark = listOf(
        Color(0xFF7B82F4), // Soft Periwinkle
        Color(0xFF3EB2A2), // Calm Seafoam
        Color(0xFFDC9650), // Warm Sand Amber
        Color(0xFFDC6B86)  // Soft Rose
    )
    val ChartOtherLight = Color(0xFFA09A8E)
    val ChartOtherDark = Color(0xFF565E72)

    @Composable
    fun chartPalette(): List<Color> = if (LocalCadenceDarkTheme.current) ChartPaletteDark else ChartPalette

    @Composable
    fun chartOtherColor(): Color = if (LocalCadenceDarkTheme.current) ChartOtherDark else ChartOtherLight

    @Composable
    fun lockNowActiveBg(): Color = if (LocalCadenceDarkTheme.current) LockNowActiveDark else LockNowActive

    @Composable
    fun cardBorder(): Color = if (LocalCadenceDarkTheme.current) CardBorderDark else CardBorderLight

    @Composable
    fun indigoAccent(): Color = if (LocalCadenceDarkTheme.current) IndigoDark else Indigo

    @Composable
    fun indigoSoft(): Color = if (LocalCadenceDarkTheme.current) IndigoSoftDark else IndigoSoft

    @Composable
    fun mintSoft(): Color = if (LocalCadenceDarkTheme.current) MintSoftDark else MintSoft

    @Composable
    fun amberSoft(): Color = if (LocalCadenceDarkTheme.current) AmberSoftDark else AmberSoft

    @Composable
    fun coralSoft(): Color = if (LocalCadenceDarkTheme.current) CoralSoftDark else CoralSoft

    @Composable
    fun violetSoft(): Color = if (LocalCadenceDarkTheme.current) VioletSoftDark else VioletSoft

    @Composable
    fun cyanSoft(): Color = if (LocalCadenceDarkTheme.current) CyanSoftDark else CyanSoft

    @Composable
    fun auroraPrimary(): Color = if (LocalCadenceDarkTheme.current) {
        IndigoDark.copy(alpha = 0.14f)
    } else {
        Indigo.copy(alpha = 0.08f)
    }

    @Composable
    fun auroraSecondary(): Color = if (LocalCadenceDarkTheme.current) {
        CyanDark.copy(alpha = 0.11f)
    } else {
        Amber.copy(alpha = 0.07f)
    }
}

@OptIn(ExperimentalTextApi::class)
val OutfitFontFamily = FontFamily(
    Font(
        resId = R.font.outfit_variable,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600))
    ),
    Font(
        resId = R.font.outfit_variable,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700))
    )
)

@OptIn(ExperimentalTextApi::class)
val PlusJakartaFontFamily = FontFamily(
    Font(
        resId = R.font.plus_jakarta_sans_variable,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400))
    ),
    Font(
        resId = R.font.plus_jakarta_sans_variable,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500))
    ),
    Font(
        resId = R.font.plus_jakarta_sans_variable,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600))
    ),
    Font(
        resId = R.font.plus_jakarta_sans_variable,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700))
    )
)

// Warm Editorial Sand (Not plain sterile white!)
private val WarmSandLightColors = lightColorScheme(
    primary = CadenceColors.Indigo,
    onPrimary = Color.White,
    primaryContainer = CadenceColors.IndigoSoft,
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = Color(0xFF475569),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE4DFD4),
    onSecondaryContainer = Color(0xFF16181D),
    tertiary = CadenceColors.Violet,
    onTertiary = Color.White,
    tertiaryContainer = CadenceColors.VioletSoft,
    onTertiaryContainer = Color(0xFF2E1065),
    background = Color(0xFFEFECE4),
    onBackground = Color(0xFF16181D),
    surface = Color(0xFFEFECE4),
    onSurface = Color(0xFF16181D),
    surfaceVariant = Color(0xFFE4DFD4),
    onSurfaceVariant = Color(0xFF61646F),
    surfaceContainerLowest = Color(0xFFFAF8F3),
    surfaceContainerLow = Color(0xFFFAF8F3),
    surfaceContainer = Color(0xFFF6F3EC),
    surfaceContainerHigh = Color(0xFFE4DFD4),
    surfaceContainerHighest = Color(0xFFD8D2C5),
    outline = Color(0xFFBDB6A7),
    outlineVariant = CadenceColors.CardBorderLight,
    error = CadenceColors.Coral,
    onError = Color.White,
    errorContainer = CadenceColors.CoralSoft,
    onErrorContainer = Color(0xFF881337)
)

// Midnight Obsidian Dark
private val MidnightObsidianDarkColors = darkColorScheme(
    primary = CadenceColors.IndigoDark,
    onPrimary = Color(0xFF0B0D14),
    primaryContainer = CadenceColors.IndigoSoftDark,
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFF9096A8),
    onSecondary = Color(0xFF0B0D14),
    secondaryContainer = Color(0xFF1D2333),
    onSecondaryContainer = Color(0xFFF5F4F0),
    tertiary = Color(0xFFA78BFA),
    onTertiary = Color(0xFF1E1B4B),
    tertiaryContainer = CadenceColors.VioletSoftDark,
    onTertiaryContainer = Color(0xFFEDE9FE),
    background = Color(0xFF0B0D14),
    onBackground = Color(0xFFF5F4F0),
    surface = Color(0xFF0B0D14),
    onSurface = Color(0xFFF5F4F0),
    surfaceVariant = Color(0xFF1D2333),
    onSurfaceVariant = Color(0xFF9096A8),
    surfaceContainerLowest = Color(0xFF10131E),
    surfaceContainerLow = Color(0xFF141824),
    surfaceContainer = Color(0xFF141824),
    surfaceContainerHigh = Color(0xFF1D2333),
    surfaceContainerHighest = Color(0xFF283046),
    outline = Color(0xFF39425B),
    outlineVariant = CadenceColors.CardBorderDark,
    error = CadenceColors.CoralDark,
    onError = Color(0xFF4C0519),
    errorContainer = CadenceColors.CoralSoftDark,
    onErrorContainer = Color(0xFFFFE4E6)
)

val TabularNumStyle = TextStyle(
    fontFeatureSettings = "tnum"
)

val CadenceTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = OutfitFontFamily,
        fontSize = 36.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.8).sp,
        fontFeatureSettings = "tnum"
    ),
    headlineLarge = TextStyle(
        fontFamily = OutfitFontFamily,
        fontSize = 30.sp,
        lineHeight = 35.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.7).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = OutfitFontFamily,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.6).sp
    ),
    titleLarge = TextStyle(
        fontFamily = OutfitFontFamily,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp
    ),
    titleSmall = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Medium
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    bodySmall = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal
    ),
    labelLarge = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum"
    ),
    labelMedium = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.5.sp
    )
)

@Composable
fun CadenceTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) MidnightObsidianDarkColors else WarmSandLightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
    }

    CompositionLocalProvider(LocalCadenceDarkTheme provides darkTheme) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CadenceTypography,
            content = content
        )
    }
}
