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
)

/**
 * Pure-Kotlin Material You (Monet) preview palette deriver used by SwitcherActivity
 * to mirror real Y700 ColorBlendr ColorSpec 2026 palettes without AndroidX dependencies.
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
            "CMF" -> StylePreset(max(s, 76f), 5f, 18f, 0f)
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
        val neutralS = (preset.neutralSat * bgMult).coerceIn(0f, 65f)

        return if (colors.darkTheme) {
            DerivedMonetPreview(
                seedArgb = seedArgb,
                primaryArgb = hslToArgb(h, accentS, 76f),
                secondaryArgb = hslToArgb(h + preset.tertiaryHueShift * 0.35f, (accentS * 0.65f).coerceAtMost(75f), 74f),
                tertiaryArgb = hslToArgb(h + preset.tertiaryHueShift, (accentS * 0.9f).coerceAtMost(90f), 75f),
                surfaceArgb = hslToArgb(h, neutralS, 15f),
                iconBgArgb = hslToArgb(h + preset.iconHueShift, (neutralS * 1.45f + 8f).coerceAtMost(52f), 17f),
                iconStrokeArgb = hslToArgb(h, accentS, 84f),
            )
        } else {
            DerivedMonetPreview(
                seedArgb = seedArgb,
                primaryArgb = hslToArgb(h, accentS, 38f),
                secondaryArgb = hslToArgb(h + preset.tertiaryHueShift * 0.35f, (accentS * 0.65f).coerceAtMost(70f), 42f),
                tertiaryArgb = hslToArgb(h + preset.tertiaryHueShift, (accentS * 0.85f).coerceAtMost(85f), 36f),
                surfaceArgb = hslToArgb(h, neutralS, 93f),
                iconBgArgb = hslToArgb(h + preset.iconHueShift, (neutralS * 1.6f + 14f).coerceAtMost(65f), 88f),
                iconStrokeArgb = hslToArgb(h, accentS, 26f),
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
