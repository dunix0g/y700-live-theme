package local.y700.livetheme.core

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MonetPaletteDeriverTest {

    private fun luminance(argb: Int): Double {
        val r = ((argb ushr 16) and 0xFF) / 255.0
        val g = ((argb ushr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    @Test
    fun expressiveAndCmfProduceDistinctM3AndAd2PalettesWithHighContrast() {
        val expressive = MonetPaletteDeriver.derive(
            monet = MonetProfile(seed = "#8A56AC", style = "EXPRESSIVE", accentSaturation = 115, backgroundSaturation = 90),
            colors = MonetColors("#8A56AC", "#F59E0B", "#7BD0FF", darkTheme = true, darkText = false),
        )
        val cmf = MonetPaletteDeriver.derive(
            monet = MonetProfile(seed = "#E8A23A", style = "CMF", accentSaturation = 120, backgroundSaturation = 18),
            colors = MonetColors("#E8A23A", "#FFD7A7", "#38BDF8", darkTheme = true, darkText = false),
        )

        assertNotEquals(expressive.primaryContainerArgb, cmf.primaryContainerArgb)
        assertNotEquals(expressive.ad2CoreArgb, cmf.ad2CoreArgb)
        assertNotEquals(expressive.tertiaryArgb, cmf.tertiaryArgb)

        // Ensure high visual contrast between dark container and onContainer content
        assertTrue(
            "EXPRESSIVE onPrimaryContainer must be significantly brighter than primaryContainer",
            luminance(expressive.onPrimaryContainerArgb) - luminance(expressive.primaryContainerArgb) > 0.45,
        )
        assertTrue(
            "CMF onPrimaryContainer must be significantly brighter than primaryContainer",
            luminance(cmf.onPrimaryContainerArgb) - luminance(cmf.primaryContainerArgb) > 0.45,
        )
        assertTrue(
            "AD-2 blade must be bright high-contrast tint",
            luminance(expressive.ad2BladeArgb) > 0.80,
        )
    }

    @Test
    fun daylightThemeKeepsLuminousDarkStudioAccentContrast() {
        val twilightLight = MonetPaletteDeriver.derive(
            monet = MonetProfile(seed = "#8A56AC", style = "EXPRESSIVE", accentSaturation = 115, backgroundSaturation = 90),
            colors = MonetColors("#8A56AC", "#F59E0B", "#7BD0FF", darkTheme = false, darkText = true),
        )
        assertTrue(
            "studioPrimaryArgb must stay luminous on darkTheme=false packs",
            luminance(twilightLight.studioPrimaryArgb) > 0.50,
        )
        assertTrue(
            "studioPrimaryArgb and onPrimaryArgb must have strong contrast",
            luminance(twilightLight.studioPrimaryArgb) - luminance(twilightLight.onPrimaryArgb) > 0.45,
        )
    }
}
