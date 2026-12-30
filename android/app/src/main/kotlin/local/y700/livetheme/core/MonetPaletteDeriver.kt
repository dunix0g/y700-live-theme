package local.y700.livetheme.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class DerivedMonetPreview(
    val seedArgb: Int,
    val primaryArgb: Int,
    val secondaryArgb: Int,
    val tertiaryArgb: Int,
    val surfaceArgb: Int,
    val iconBgArgb: Int,
    val iconStrokeArgb: Int,
    // Full dark-mode Material 3 Expressive tonal roles for live studio theming
    val studioPrimaryArgb: Int = 0xFFD8B8FF.toInt(),
    val studioSecondaryArgb: Int = 0xFFD2C1E8.toInt(),
    val studioTertiaryArgb: Int = 0xFF8CE2B0.toInt(),
    val onPrimaryArgb: Int = 0xFF281746.toInt(),
    val primaryContainerArgb: Int = 0xFF423163.toInt(),
    val onPrimaryContainerArgb: Int = 0xFFEBDFFF.toInt(),
    val onSecondaryArgb: Int = 0xFF312842.toInt(),
    val secondaryContainerArgb: Int = 0xFF473E59.toInt(),
    val onSecondaryContainerArgb: Int = 0xFFE8DEF8.toInt(),
    val onTertiaryArgb: Int = 0xFF0A3826.toInt(),
    val tertiaryContainerArgb: Int = 0xFF1F4E3B.toInt(),
    val onTertiaryContainerArgb: Int = 0xFFB8F3D4.toInt(),
    val surfaceLowestArgb: Int = 0xFF0E0D13.toInt(),
    val surfaceLowArgb: Int = 0xFF16141C.toInt(),
    val surfaceContainerArgb: Int = 0xFF1D1B24.toInt(),
    val surfaceHighArgb: Int = 0xFF27242F.toInt(),
    val surfaceHighestArgb: Int = 0xFF322F3B.toInt(),
    val onSurfaceArgb: Int = 0xFFE8E2EE.toInt(),
    val onSurfaceVariantArgb: Int = 0xFFC7C0D1.toInt(),
    val outlineVariantArgb: Int = 0xFF494454.toInt(),
    // AD-2 4-layer zero-box icon preview tokens
    val ad2BladeArgb: Int = 0xFFF5EEFF.toInt(),
    val ad2QuartzFillArgb: Int = 0xFFCAC3D6.toInt(),
    val ad2QuartzRimArgb: Int = 0xFFF4EFFA.toInt(),
    val ad2CoreArgb: Int = 0xFF8BE2B6.toInt(),
)

/**
 * Pure-Kotlin Material You (Monet) palette deriver mirroring Y700 ColorBlendr ColorSpec 2026
 * roles for both live studio M3 Expressive re-skinning and AD-2 icon linkage preview.
 */
object MonetPaletteDeriver {

    private data class StylePreset(
        val accentSat: Float,
        val neutralSat: Float,
        val tertiaryHueShift: Float,
        val iconHueShift: Float,
    )

    fun derive(monet: MonetProfile, colors: MonetColors): DerivedMonetPreview {
        val seedHex = monet.seed.ifBlank { colors.primary }.ifBlank { "#E8A23A" }
        val seedArgb = PackParser.hexToArgbInt(seedHex, 0xFFE8A23A.toInt())

        val r = ((seedArgb ushr 16) and 0xFF) / 255f
        val g = ((seedArgb ushr 8) and 0xFF) / 255f
        val b = (seedArgb and 0xFF) / 255f

        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val l = (maxC + minC) * 0.5f
        var h = 0f
        var s = 0f
        if (maxC != minC) {
            val d = maxC - minC
            s = if (l > 0.5f) d / (2f - maxC - minC) else d / (maxC + minC)
            h = when (maxC) {
                r -> ((g - b) / d + if (g < b) 6f else 0f) * 60f
                g -> ((b - r) / d + 2f) * 60f
                else -> ((r - g) / d + 4f) * 60f
            }
            s *= 100f
        }

        val preset = when (monet.style.uppercase()) {
            "CMF" -> StylePreset(max(s, 76f), 6f, 18f, 0f)
            "EXPRESSIVE" -> StylePreset(72f, 20f, 115f, 135f)
            "VIBRANT" -> StylePreset(84f, 22f, 42f, 0f)
            "FIDELITY", "CONTENT" -> StylePreset(max(s, 48f), 12f, 35f, 0f)
            "FRUIT_SALAD" -> StylePreset(78f, 18f, -50f, -35f)
            "SPRITZ", "MONOCHROMATIC" -> StylePreset(12f, 4f, 0f, 0f)
            else -> StylePreset(54f, 14f, 60f, 0f)
        }

        val accentMult = monet.accentSaturation.coerceIn(0, 200) / 100f
        val bgMult = monet.backgroundSaturation.coerceIn(0, 200) / 100f
        val accentS = (preset.accentSat * accentMult).coerceIn(0f, 100f)
        val neutralS = (preset.neutralSat * bgMult).coerceIn(0f, 55f)
        val secHue = h + preset.tertiaryHueShift * 0.35f
        val tertHue = h + preset.tertiaryHueShift
        val secSat = (accentS * 0.62f).coerceAtMost(72f)
        val tertSat = (accentS * 0.88f).coerceAtMost(90f)
        val surfaceSat = (neutralS * 0.72f).coerceIn(4f, 32f)

        // Studio always runs a rich dark M3 tonal hierarchy so bright daylight wallpapers remain high-contrast
        val primaryDark = hslToArgb(h, accentS.coerceAtMost(88f), 78f)
        val onPrimaryDark = hslToArgb(h, accentS.coerceAtMost(80f), 16f)
        val primaryContainerDark = hslToArgb(h, (accentS * 0.62f).coerceAtMost(64f), 26f)
        val onPrimaryContainerDark = hslToArgb(h, (accentS * 0.85f).coerceAtMost(92f), 91f)

        val secondaryDark = hslToArgb(secHue, secSat, 74f)
        val onSecondaryDark = hslToArgb(secHue, secSat, 18f)
        val secondaryContainerDark = hslToArgb(secHue, (secSat * 0.55f).coerceAtMost(48f), 24f)
        val onSecondaryContainerDark = hslToArgb(secHue, (secSat * 0.75f).coerceAtMost(80f), 90f)

        val tertiaryDark = hslToArgb(tertHue, tertSat, 75f)
        val onTertiaryDark = hslToArgb(tertHue, tertSat, 16f)
        val tertiaryContainerDark = hslToArgb(tertHue, (tertSat * 0.58f).coerceAtMost(58f), 24f)
        val onTertiaryContainerDark = hslToArgb(tertHue, (tertSat * 0.80f).coerceAtMost(90f), 90f)

        val surfaceLowest = hslToArgb(h, surfaceSat, 6.5f)
        val surfaceLow = hslToArgb(h, surfaceSat, 9.5f)
        val surfaceContainer = hslToArgb(h, surfaceSat, 12.5f)
        val surfaceHigh = hslToArgb(h, surfaceSat, 16.5f)
        val surfaceHighest = hslToArgb(h, surfaceSat, 21.0f)
        val onSurface = hslToArgb(h, (surfaceSat * 0.45f).coerceAtMost(18f), 92f)
        val onSurfaceVariant = hslToArgb(h, (surfaceSat * 0.55f).coerceAtMost(24f), 76f)
        val outlineVariant = hslToArgb(h, (surfaceSat * 0.60f).coerceAtMost(26f), 29f)

        val ad2Blade = hslToArgb(h, (accentS * 0.45f).coerceAtMost(52f), 94f)
        val ad2QuartzFill = hslToArgb(h, (neutralS * 0.85f).coerceAtMost(36f), 74f)
        val ad2QuartzRim = hslToArgb(h, (neutralS * 0.40f).coerceAtMost(20f), 94f)
        val ad2Core = hslToArgb(tertHue, tertSat.coerceAtLeast(52f), 72f)

        return if (colors.darkTheme) {
            DerivedMonetPreview(
                seedArgb = seedArgb,
                primaryArgb = primaryDark,
                secondaryArgb = secondaryDark,
                tertiaryArgb = tertiaryDark,
                surfaceArgb = hslToArgb(h, surfaceSat, 14f),
                iconBgArgb = hslToArgb(h + preset.iconHueShift, (neutralS * 1.45f + 8f).coerceAtMost(52f), 17f),
                iconStrokeArgb = hslToArgb(h, accentS, 84f),
                studioPrimaryArgb = primaryDark,
                studioSecondaryArgb = secondaryDark,
                studioTertiaryArgb = tertiaryDark,
                onPrimaryArgb = onPrimaryDark,
                primaryContainerArgb = primaryContainerDark,
                onPrimaryContainerArgb = onPrimaryContainerDark,
                onSecondaryArgb = onSecondaryDark,
                secondaryContainerArgb = secondaryContainerDark,
                onSecondaryContainerArgb = onSecondaryContainerDark,
                onTertiaryArgb = onTertiaryDark,
                tertiaryContainerArgb = tertiaryContainerDark,
                onTertiaryContainerArgb = onTertiaryContainerDark,
                surfaceLowestArgb = surfaceLowest,
                surfaceLowArgb = surfaceLow,
                surfaceContainerArgb = surfaceContainer,
                surfaceHighArgb = surfaceHigh,
                surfaceHighestArgb = surfaceHighest,
                onSurfaceArgb = onSurface,
                onSurfaceVariantArgb = onSurfaceVariant,
                outlineVariantArgb = outlineVariant,
                ad2BladeArgb = ad2Blade,
                ad2QuartzFillArgb = ad2QuartzFill,
                ad2QuartzRimArgb = ad2QuartzRim,
                ad2CoreArgb = ad2Core,
            )
        } else {
            DerivedMonetPreview(
                seedArgb = seedArgb,
                primaryArgb = hslToArgb(h, accentS, 38f),
                secondaryArgb = hslToArgb(secHue, secSat, 42f),
                tertiaryArgb = hslToArgb(tertHue, tertSat, 36f),
                surfaceArgb = hslToArgb(h, neutralS, 93f),
                iconBgArgb = hslToArgb(h + preset.iconHueShift, (neutralS * 1.6f + 14f).coerceAtMost(65f), 88f),
                iconStrokeArgb = hslToArgb(h, accentS, 26f),
                studioPrimaryArgb = primaryDark,
                studioSecondaryArgb = secondaryDark,
                studioTertiaryArgb = tertiaryDark,
                onPrimaryArgb = onPrimaryDark,
                primaryContainerArgb = primaryContainerDark,
                onPrimaryContainerArgb = onPrimaryContainerDark,
                onSecondaryArgb = onSecondaryDark,
                secondaryContainerArgb = secondaryContainerDark,
                onSecondaryContainerArgb = onSecondaryContainerDark,
                onTertiaryArgb = onTertiaryDark,
                tertiaryContainerArgb = tertiaryContainerDark,
                onTertiaryContainerArgb = onTertiaryContainerDark,
                surfaceLowestArgb = surfaceLowest,
                surfaceLowArgb = surfaceLow,
                surfaceContainerArgb = surfaceContainer,
                surfaceHighArgb = surfaceHigh,
                surfaceHighestArgb = surfaceHighest,
                onSurfaceArgb = onSurface,
                onSurfaceVariantArgb = onSurfaceVariant,
                outlineVariantArgb = outlineVariant,
                ad2BladeArgb = ad2Blade,
                ad2QuartzFillArgb = ad2QuartzFill,
                ad2QuartzRimArgb = ad2QuartzRim,
                ad2CoreArgb = ad2Core,
            )
        }
    }

    private fun hslToArgb(hueDeg: Float, satPct: Float, lightPct: Float): Int {
        val h = ((hueDeg % 360f) + 360f) % 360f
        val s = (satPct / 100f).coerceIn(0f, 1f)
        val l = (lightPct / 100f).coerceIn(0f, 1f)

        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c * 0.5f

        val (rf, gf, bf) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }

        val r = ((rf + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((gf + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((bf + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
