package local.y700.livetheme.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class RuleEngineTest {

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

    private fun loadProfile(name: String): RuleProfile {
        val file = File(findRepoRoot(), "packs/_profiles/$name.json")
        return PackParser.parseProfile(file.readText(Charsets.UTF_8))
    }

    @Test
    fun parseTimeToMinutesValidAndInvalid() {
        assertEquals(0, RuleEngine.parseTimeToMinutes("00:00"))
        assertEquals(420, RuleEngine.parseTimeToMinutes("07:00"))
        assertEquals(1080, RuleEngine.parseTimeToMinutes("18:00"))
        assertEquals(1439, RuleEngine.parseTimeToMinutes("23:59"))

        for (bad in listOf("24:00", "7:00", "12:60", "-01:00", "noon", "")) {
            try {
                RuleEngine.parseTimeToMinutes(bad)
                fail("Expected IllegalArgumentException for '$bad'")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun defaultProfileScheduleAndMidnightWrapAround() {
        val profile = loadProfile("default")

        // 03:00 wraps around to 18:00 night_telemetry
        val at0300 = RuleEngine.activeRuleAt(profile, 3 * 60, "gallery")
        assertEquals("night_telemetry", at0300?.id)
        assertEquals("telemetry", at0300?.target?.packId)
        assertEquals("night", at0300?.target?.variantId)

        // 07:00 -> morning (gallery:day)
        val at0700 = RuleEngine.activeRuleAt(profile, 7 * 60, "telemetry")
        assertEquals("morning", at0700?.id)
        assertEquals("gallery", at0700?.target?.packId)
        assertEquals("day", at0700?.target?.variantId)

        // 16:59 -> still morning
        assertEquals("morning", RuleEngine.activeRuleAt(profile, 16 * 60 + 59, "gallery")?.id)

        // 17:00 -> dusk (gallery:twilight)
        val at1700 = RuleEngine.activeRuleAt(profile, 17 * 60, "gallery")
        assertEquals("dusk", at1700?.id)
        assertEquals("twilight", at1700?.target?.variantId)

        // 18:00 -> night_telemetry with osc_line 3400ms
        val at1800 = RuleEngine.activeRuleAt(profile, 18 * 60, "gallery")
        assertEquals("night_telemetry", at1800?.id)
        assertEquals("osc_line", at1800?.transitionShader)
        assertEquals(3400, at1800?.durationMs)
    }

    @Test
    fun shadowHourOverrideAndWhenActivePackGate() {
        val defaultProfile = loadProfile("default")

        // Disabled by default in default.json
        assertEquals("night_telemetry", RuleEngine.activeRuleAt(defaultProfile, 0, "pixel", null)?.id)

        // Enabled via override + active_pack == pixel -> shadow_hour triggers at 00:00
        val shadow = RuleEngine.activeRuleAt(defaultProfile, 0, "pixel", shadowHourOverride = true)
        assertEquals("shadow_hour", shadow?.id)
        assertEquals("shadow_hour", shadow?.transitionShader)
        assertEquals(4000, shadow?.durationMs)

        // Enabled via override + active_pack == gallery -> gated out by when.active_pack
        val nonPixel = RuleEngine.activeRuleAt(defaultProfile, 0, "gallery", shadowHourOverride = true)
        assertEquals("night_telemetry", nonPixel?.id)

        // pixel_cycle enables pixel_shadow by default, and override=false disables it
        val pixelCycle = loadProfile("pixel_cycle")
        assertEquals("pixel_shadow", RuleEngine.activeRuleAt(pixelCycle, 0, "pixel", null)?.id)
        assertEquals("pixel_night", RuleEngine.activeRuleAt(pixelCycle, 0, "pixel", shadowHourOverride = false)?.id)
    }

    @Test
    fun evaluateTickRespectsManualHoldUntilNextRuleBoundary() {
        val profile = loadProfile("default")

        // User manually switched during dusk window (17:00..17:59), holding rule "dusk"
        val (rule1730, hold1730) = RuleEngine.evaluateTick(
            profile = profile,
            minuteOfDay = 17 * 60 + 30,
            currentActivePack = "riso",
            manualHoldForRuleId = "dusk"
        )
        assertNull(rule1730)
        assertEquals("dusk", hold1730)

        // At 18:00 the next rule window starts -> manual hold is released and night_telemetry fires
        val (rule1800, hold1800) = RuleEngine.evaluateTick(
            profile = profile,
            minuteOfDay = 18 * 60,
            currentActivePack = "riso",
            manualHoldForRuleId = "dusk"
        )
        assertNotNull(rule1800)
        assertEquals("night_telemetry", rule1800?.id)
        assertNull(hold1800)
    }

    @Test
    fun resolveManualTransitionHandlesExitAndTargetMappings() {
        val profile = loadProfile("default")

        val (exitPixel, exitDur) = RuleEngine.resolveManualTransition(profile, "pixel", "gallery")
        assertEquals("pixel_collapse:reverse", exitPixel)
        assertEquals(3000, exitDur)

        // Staying inside pixel uses target transition, not exit reverse
        val (withinPixel, _) = RuleEngine.resolveManualTransition(profile, "pixel", "pixel")
        assertEquals("pixel_collapse", withinPixel)

        val (toRiso, risoDur) = RuleEngine.resolveManualTransition(profile, "gallery", "riso")
        assertEquals("riso_register", toRiso)
        assertEquals(2800, risoDur)

        val (toTactical, tactDur) = RuleEngine.resolveManualTransition(profile, "gallery", "tactical")
        assertEquals("radar_sweep", toTactical)
        assertEquals(2800, tactDur)

        val (toUnknown, fallbackDur) = RuleEngine.resolveManualTransition(profile, "gallery", "slot6_custom")
        assertEquals("crossfade", toUnknown)
        assertTrue(fallbackDur > 0)
    }
}
