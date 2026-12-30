package local.y700.livetheme.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.y700.livetheme.core.DerivedMonetPreview

private val StudioShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

private val StudioTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 23.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 19.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 9.5.sp,
        lineHeight = 12.sp,
    ),
)

@Composable
private fun animColor(target: Color): Color {
    val value by animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 420),
        label = "m3_palette_color",
    )
    return value
}

@Composable
fun LiveStudioTheme(
    derived: DerivedMonetPreview?,
    content: @Composable () -> Unit,
) {
    val base = dynamicDarkColorScheme(LocalContext.current)
    val scheme: ColorScheme = if (derived != null) {
        base.copy(
            primary = animColor(Color(derived.studioPrimaryArgb)),
            onPrimary = animColor(Color(derived.onPrimaryArgb)),
            primaryContainer = animColor(Color(derived.primaryContainerArgb)),
            onPrimaryContainer = animColor(Color(derived.onPrimaryContainerArgb)),
            secondary = animColor(Color(derived.studioSecondaryArgb)),
            onSecondary = animColor(Color(derived.onSecondaryArgb)),
            secondaryContainer = animColor(Color(derived.secondaryContainerArgb)),
            onSecondaryContainer = animColor(Color(derived.onSecondaryContainerArgb)),
            tertiary = animColor(Color(derived.studioTertiaryArgb)),
            onTertiary = animColor(Color(derived.onTertiaryArgb)),
            tertiaryContainer = animColor(Color(derived.tertiaryContainerArgb)),
            onTertiaryContainer = animColor(Color(derived.onTertiaryContainerArgb)),
            background = animColor(Color(derived.surfaceLowestArgb)),
            onBackground = animColor(Color(derived.onSurfaceArgb)),
            surface = animColor(Color(derived.surfaceLowArgb)),
            onSurface = animColor(Color(derived.onSurfaceArgb)),
            onSurfaceVariant = animColor(Color(derived.onSurfaceVariantArgb)),
            surfaceContainerLowest = animColor(Color(derived.surfaceLowestArgb)),
            surfaceContainerLow = animColor(Color(derived.surfaceLowArgb)),
            surfaceContainer = animColor(Color(derived.surfaceContainerArgb)),
            surfaceContainerHigh = animColor(Color(derived.surfaceHighArgb)),
            surfaceContainerHighest = animColor(Color(derived.surfaceHighestArgb)),
            outlineVariant = animColor(Color(derived.outlineVariantArgb)),
        )
    } else {
        base
    }

    MaterialTheme(
        colorScheme = scheme,
        shapes = StudioShapes,
        typography = StudioTypography,
        content = content,
    )
}
