package local.y700.livetheme.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class PackParserTest {

    private fun findRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").canonicalFile
        while (dir != null) {
            if (File(dir, "shaders").isDirectory && File(dir, "packs").isDirectory) {
                return dir
            }
            dir = dir.parentFile
        }
        throw IllegalStateException("Could not locate repository root containing shaders/ and packs/")
    }

    @Test
    fun colorAndCoordinateConversionsMatchGlConventions() {
        val rgb = PackParser.hexToRgbFloats("#E8A23A")
        assertEquals(0xE8 / 255.0f, rgb[0], 1e-5f)
        assertEquals(0xA2 / 255.0f, rgb[1], 1e-5f)
        assertEquals(0x3A / 255.0f, rgb[2], 1e-5f)

        val fallback = PackParser.hexToRgbFloats("not-a-color", floatArrayOf(0.1f, 0.2f, 0.3f))
        assertEquals(0.1f, fallback[0], 1e-5f)
        assertEquals(0.2f, fallback[1], 1e-5f)
        assertEquals(0.3f, fallback[2], 1e-5f)

        assertEquals(0xFFE8A23A.toInt(), PackParser.hexToArgbInt("#E8A23A"))
        assertEquals(0xFF123456.toInt(), PackParser.hexToArgbInt("123456"))
        assertEquals(0xFF808080.toInt(), PackParser.hexToArgbInt("bad"))

        val glFocus = PackParser.focusJsonToGl(0.49f to 0.22f)
        assertEquals(0.49f, glFocus.first, 1e-5f)
        assertEquals(0.78f, glFocus.second, 1e-5f)

        val oscCfg = OscConfig(y = 0.64f, amp = 0.028f, freq = 3.0f, speed = 0.24f).toGlCfg()
        assertEquals(0.36f, oscCfg[0], 1e-5f)
        assertEquals(0.028f, oscCfg[1], 1e-5f)
        assertEquals(3.0f, oscCfg[2], 1e-5f)
        assertEquals(0.24f, oscCfg[3], 1e-5f)
    }

    @Test
    fun gradeOverrideAppliesAndClamps() {
        val base = GradeConfig(saturation = 1.1f, exposure = 0.1f, temperature = -0.2f, contrast = 1.03f, vignette = 0.1f)
        assertTrue(GradeOverride().isIdentity)

        val ov = GradeOverride(saturationDelta = 1.5f, exposureDelta = -1.5f, temperatureDelta = 1.5f)
        assertFalse(ov.isIdentity)
        val applied = ov.applyTo(base)
        assertEquals(2.0f, applied.saturation, 1e-5f)
        assertEquals(-1.0f, applied.exposure, 1e-5f)
        assertEquals(1.0f, applied.temperature, 1e-5f)
        assertEquals(1.03f, applied.contrast, 1e-5f)
        assertEquals(0.1f, applied.vignette, 1e-5f)
    }

    @Test
    fun parseAllRealPublicPacksAndProfiles() {
        val packsDir = File(findRepoRoot(), "packs")
        val packIds = listOf("gallery", "telemetry", "riso", "tactical", "pixel")
        val parsedPacks = packIds.map { pid ->
            val manifest = File(packsDir, "$pid/pack.json")
            PackParser.parsePack(manifest.readText(Charsets.UTF_8), source = "packs", rootDir = manifest.parentFile)
        }
        assertEquals(5, parsedPacks.size)

        val pixelPack = parsedPacks.first { it.id == "pixel" }
        assertEquals(5, pixelPack.variants.size)
        for (variant in pixelPack.variants.values) {
            assertEquals("nearest", variant.sampling)
            assertEquals(380 to 238, variant.logicalSize)
            assertEquals(48, variant.paletteFlat?.size)
        }

        val resolvedPixel = PackParser.resolveEndpoint(parsedPacks, EndpointSpec("pixel", "dusk"))
        assertTrue(resolvedPixel.isNearest)
        assertEquals(380 to 238, resolvedPixel.orientedLogicalSize(3040, 1904))
        assertEquals(238 to 380, resolvedPixel.orientedLogicalSize(1904, 3040))
        assertNull(resolvedPixel.textureKey)

        val resolvedTelemetry = PackParser.resolveEndpoint(parsedPacks, EndpointSpec("telemetry", "night"))
        assertNotNull(resolvedTelemetry.osc)
        assertEquals(0.36f, resolvedTelemetry.osc!!.toGlCfg()[0], 1e-5f)
        assertEquals("#E8A23A", resolvedTelemetry.colors.primary)
        assertEquals("#E8A23A", resolvedTelemetry.monet.seed)
        assertEquals("CMF", resolvedTelemetry.monet.style)
        assertEquals(135, resolvedTelemetry.monet.accentSaturation)
        assertEquals(18, resolvedTelemetry.monet.backgroundSaturation)
        assertFalse(resolvedTelemetry.overlay.items.contains("date"))
        val cbJson = org.json.JSONObject(resolvedTelemetry.monet.toColorBlendrConfigJson())
        assertEquals("#E8A23A", cbJson.getString("seedColor"))
        assertEquals("CMF", cbJson.getString("monetStyle"))
        assertEquals(135, cbJson.getInt("accentSaturation"))
        assertEquals(18, cbJson.getInt("backgroundSaturation"))
        assertEquals(100, cbJson.getInt("backgroundLightness"))
        assertFalse(cbJson.getBoolean("pitchBlack"))
        assertTrue(cbJson.getBoolean("accurateShades"))

        val resolvedTactical = PackParser.resolveEndpoint(parsedPacks, EndpointSpec("tactical", "night"))
        assertEquals("CMF", resolvedTactical.monet.style)
        assertEquals(12, resolvedTactical.monet.backgroundSaturation)

        val profilesDir = File(packsDir, "_profiles")
        val profileFiles = profilesDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }?.toList().orEmpty()
        assertEquals(3, profileFiles.size)
        for (pf in profileFiles) {
            val profile = PackParser.parseProfile(pf.readText(Charsets.UTF_8))
            assertTrue(profile.rules.isNotEmpty())
        }
    }

    @Test
    fun resolveEndpointHandlesArtworkSelectionAndFallbacks() {
        val packJson = """
            {
              "schema": 1,
              "id": "gallery",
              "name": "Gallery",
              "order": 1,
              "variants": {
                "twilight": {
                  "label": "Twilight",
                  "scene": "gallery",
                  "sampling": "linear",
                  "focus": [0.5, 0.5],
                  "colors": { "primary": "#8A56AC", "secondary": "#F29B68", "tertiary": "#6275B8", "dark_theme": false, "dark_text": false },
                  "artworks": [
                    {
                      "id": "art_a",
                      "title": "Art A",
                      "file": "art/a.jpg",
                      "focus": [0.3, 0.2],
                      "grade": { "saturation": 1.1, "exposure": 0.05, "temperature": 0.0, "contrast": 1.0, "vignette": 0.08 },
                      "colors": { "primary": "#112233", "secondary": "#445566", "tertiary": "#778899", "dark_theme": true, "dark_text": false }
                    },
                    {
                      "id": "art_b",
                      "title": "Art B",
                      "file": "art/b.jpg",
                      "focus": [0.7, 0.8],
                      "colors": { "primary": "#AABBCC", "secondary": "#DDEEFF", "tertiary": "#123456", "dark_theme": false, "dark_text": true }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val rootDir = File("/tmp/y700_test_pack")
        val pack = PackParser.parsePack(packJson, source = "local", rootDir = rootDir)

        val resolvedB = PackParser.resolveEndpoint(
            listOf(pack),
            EndpointSpec("gallery", "twilight", "art_b"),
            GradeOverride(saturationDelta = 0.2f)
        )
        assertEquals("art_b", resolvedB.artworkId)
        assertEquals("art/b.jpg", resolvedB.artworkRelFile)
        assertEquals(0.7f, resolvedB.focusGl.first, 1e-5f)
        assertEquals(0.2f, resolvedB.focusGl.second, 1e-5f)
        assertEquals("#AABBCC", resolvedB.colors.primary)
        assertEquals(1.2f, resolvedB.grade.saturation, 1e-5f)
        assertTrue(resolvedB.textureKey!!.startsWith("gallery/art/b.jpg@"))

        // Fallback when pack/variant/artwork do not exist
        val fallback = PackParser.resolveEndpoint(listOf(pack), EndpointSpec("missing", "missing", "missing"))
        assertEquals("gallery", fallback.packId)
        assertEquals("twilight", fallback.variantId)
        assertEquals("art_a", fallback.artworkId)
    }

    @Test
    fun parsePackRejectsInvalidSchemaColorsPixelAndTraversal() {
        val validMinimal = """
            {
              "schema": 1,
              "id": "demo",
              "name": "Demo",
              "variants": {
                "v1": {
                  "scene": "gallery",
                  "focus": [0.5, 0.5],
                  "colors": { "primary": "#112233", "secondary": "#445566", "tertiary": "#778899", "dark_theme": true, "dark_text": false }
                }
              }
            }
        """.trimIndent()
        assertEquals("demo", PackParser.parsePack(validMinimal).id)

        val badCases = listOf(
            // Wrong schema
            validMinimal.replace("\"schema\": 1", "\"schema\": 2"),
            // Invalid hex color
            validMinimal.replace("#112233", "#12345"),
            // pixel_rooftop with linear sampling
            """
            {
              "schema": 1, "id": "px", "name": "Px",
              "variants": {
                "d": {
                  "scene": "pixel_rooftop", "sampling": "linear",
                  "logical_size": [380, 238],
                  "palette": ["#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000"],
                  "focus": [0.5, 0.5],
                  "colors": { "primary": "#112233", "secondary": "#445566", "tertiary": "#778899", "dark_theme": true, "dark_text": false }
                }
              }
            }
            """.trimIndent(),
            // pixel_rooftop with 15-color palette
            """
            {
              "schema": 1, "id": "px", "name": "Px",
              "variants": {
                "d": {
                  "scene": "pixel_rooftop", "sampling": "nearest",
                  "logical_size": [380, 238],
                  "palette": ["#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000","#000000"],
                  "focus": [0.5, 0.5],
                  "colors": { "primary": "#112233", "secondary": "#445566", "tertiary": "#778899", "dark_theme": true, "dark_text": false }
                }
              }
            }
            """.trimIndent(),
            // Artwork path traversal with ..
            """
            {
              "schema": 1, "id": "g", "name": "G",
              "variants": {
                "d": {
                  "scene": "gallery", "focus": [0.5, 0.5],
                  "colors": { "primary": "#112233", "secondary": "#445566", "tertiary": "#778899", "dark_theme": true, "dark_text": false },
                  "artworks": [{
                    "id": "evil", "title": "Evil", "file": "../secret.jpg",
                    "focus": [0.5, 0.5],
                    "colors": { "primary": "#112233", "secondary": "#445566", "tertiary": "#778899", "dark_theme": true, "dark_text": false }
                  }]
                }
              }
            }
            """.trimIndent(),
            // Artwork leading slash
            """
            {
              "schema": 1, "id": "g", "name": "G",
              "variants": {
                "d": {
                  "scene": "gallery", "focus": [0.5, 0.5],
                  "colors": { "primary": "#112233", "secondary": "#445566", "tertiary": "#778899", "dark_theme": true, "dark_text": false },
                  "artworks": [{
                    "id": "evil2", "title": "Evil2", "file": "/etc/passwd",
                    "focus": [0.5, 0.5],
                    "colors": { "primary": "#112233", "secondary": "#445566", "tertiary": "#778899", "dark_theme": true, "dark_text": false }
                  }]
                }
              }
            }
            """.trimIndent(),
            // Invalid monet style
            """
            {
              "schema": 1, "id": "m", "name": "M",
              "variants": {
                "d": {
                  "scene": "gallery", "focus": [0.5, 0.5],
                  "colors": { "primary": "#112233", "secondary": "#445566", "tertiary": "#778899", "dark_theme": true, "dark_text": false },
                  "monet": { "seed": "#E8A23A", "style": "INVALID_STYLE", "accent_saturation": 110 }
                }
              }
            }
            """.trimIndent(),
            // Out-of-range monet background_saturation
            """
            {
              "schema": 1, "id": "m2", "name": "M2",
              "variants": {
                "d": {
                  "scene": "gallery", "focus": [0.5, 0.5],
                  "colors": { "primary": "#112233", "secondary": "#445566", "tertiary": "#778899", "dark_theme": true, "dark_text": false },
                  "monet": { "seed": "#E8A23A", "style": "CMF", "background_saturation": 250 }
                }
              }
            }
            """.trimIndent()
        )

        for ((idx, badJson) in badCases.withIndex()) {
            try {
                PackParser.parsePack(badJson)
                fail("Expected IllegalArgumentException for bad case #$idx")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun monetPaletteDeriverProducesDistinctOpaquePalettesForCmfAndExpressive() {
        val cmf = MonetPaletteDeriver.derive(
            monet = MonetProfile(
                seed = "#E8A23A",
                style = "CMF",
                accentSaturation = 115,
                backgroundSaturation = 18,
                backgroundLightness = 90,
            ),
            colors = MonetColors("#E8A23A", "#8D99AE", "#F5B841", darkTheme = true, darkText = false),
        )
        val expressive = MonetPaletteDeriver.derive(
            monet = MonetProfile(
                seed = "#8A56AC",
                style = "EXPRESSIVE",
                accentSaturation = 115,
                backgroundSaturation = 92,
                backgroundLightness = 100,
            ),
            colors = MonetColors("#8A56AC", "#F59E0B", "#3B1D5E", darkTheme = true, darkText = false),
        )
        val light = MonetPaletteDeriver.derive(
            monet = MonetProfile(seed = "#4A90D9", style = "TONAL_SPOT"),
            colors = MonetColors("#4A90D9", "#7BD0FF", "#F5F5F5", darkTheme = false, darkText = true),
        )

        for (p in listOf(cmf, expressive, light)) {
            assertEquals(0xFF, p.seedArgb ushr 24)
            assertEquals(0xFF, p.primaryArgb ushr 24)
            assertEquals(0xFF, p.secondaryArgb ushr 24)
            assertEquals(0xFF, p.tertiaryArgb ushr 24)
            assertEquals(0xFF, p.surfaceArgb ushr 24)
            assertEquals(0xFF, p.iconBgArgb ushr 24)
            assertEquals(0xFF, p.iconStrokeArgb ushr 24)
        }
        assertEquals(0xFFE8A23A.toInt(), cmf.seedArgb)
        assertTrue(cmf.iconBgArgb != expressive.iconBgArgb)
        assertTrue(cmf.primaryArgb != expressive.primaryArgb)
        assertTrue(light.surfaceArgb != cmf.surfaceArgb)
    }
}
