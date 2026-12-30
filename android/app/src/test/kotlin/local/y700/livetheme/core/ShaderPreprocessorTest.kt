package local.y700.livetheme.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class ShaderPreprocessorTest {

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
    fun resolveIncludePathHandlesRootedAndRelativePaths() {
        assertEquals("lib/common.glsl", ShaderPreprocessor.resolveIncludePath("scenes/gallery.frag", "lib/common.glsl"))
        assertEquals("lib/noise.glsl", ShaderPreprocessor.resolveIncludePath("scenes/gallery.frag", "/lib/noise.glsl"))
        assertEquals("scenes/helper.glsl", ShaderPreprocessor.resolveIncludePath("scenes/gallery.frag", "helper.glsl"))

        try {
            ShaderPreprocessor.resolveIncludePath("scenes/gallery.frag", "../secrets.txt")
            fail("Expected IllegalArgumentException for path traversal")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun preprocessDeduplicatesDiamondIncludesAndStripsNestedVersion() {
        val files = mapOf(
            "scenes/root.frag" to """
                #version 300 es
                precision highp float;
                #include "lib/a.glsl"
                #include "lib/b.glsl"
                void main() {}
            """.trimIndent(),
            "lib/a.glsl" to """
                #version 300 es
                #include "lib/shared.glsl"
                float fnA() { return sharedVal(); }
            """.trimIndent(),
            "lib/b.glsl" to """
                #include "lib/shared.glsl"
                float fnB() { return sharedVal(); }
            """.trimIndent(),
            "lib/shared.glsl" to """
                #version 300 es
                float sharedVal() { return 1.0; }
            """.trimIndent()
        )

        val expanded = ShaderPreprocessor.preprocess("scenes/root.frag") { path ->
            files[path] ?: error("Missing synthetic file: $path")
        }

        val lines = expanded.lines()
        assertEquals("#version 300 es", lines.first().trim())
        assertEquals(1, lines.count { it.trim().startsWith("#version") })
        assertEquals(1, lines.count { it.contains("float sharedVal()") })
        assertTrue(expanded.contains("// [dedup include skipped: lib/shared.glsl]"))
        assertFalse(expanded.contains("#include"))
    }

    @Test
    fun preprocessRejectsCircularIncludes() {
        val files = mapOf(
            "scenes/a.frag" to "#version 300 es\n#include \"lib/b.glsl\"",
            "lib/b.glsl" to "#include \"lib/c.glsl\"",
            "lib/c.glsl" to "#include \"lib/b.glsl\""
        )

        try {
            ShaderPreprocessor.preprocess("scenes/a.frag") { path ->
                files[path] ?: error("Missing $path")
            }
            fail("Expected IllegalArgumentException for circular include")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("Circular"))
        }
    }

    @Test
    fun preprocessAllRealRepoSceneAndTransitionShaders() {
        val shadersDir = File(findRepoRoot(), "shaders")
        val loader: (String) -> String = { relPath ->
            val file = File(shadersDir, relPath)
            require(file.isFile) { "Missing shader file: ${file.absolutePath}" }
            file.readText(Charsets.UTF_8)
        }

        val allEntries = listOf(
            "scenes/gallery.frag",
            "scenes/telemetry.frag",
            "scenes/riso.frag",
            "scenes/tactical.frag",
            "scenes/pixel_rooftop.frag",
            "transitions/osc_line.frag",
            "transitions/riso_register.frag",
            "transitions/radar_sweep.frag",
            "transitions/pixel_collapse.frag",
            "transitions/shadow_hour.frag",
            "transitions/light_ripple.frag",
            "transitions/crossfade.frag"
        )

        for (entry in allEntries) {
            val expanded = ShaderPreprocessor.preprocess(entry, loader)
            val lines = expanded.lines()
            assertEquals("$entry must start with #version 300 es", "#version 300 es", lines.first().trim())
            assertEquals("$entry must have exactly one #version", 1, lines.count { it.trim().startsWith("#version") })
            assertFalse("$entry still contains unresolved #include", expanded.contains("#include"))
            assertTrue("$entry output unexpectedly short", expanded.length > 200)
        }
    }
}
