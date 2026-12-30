package local.y700.livetheme.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerPolicyTest {

    @Test
    fun isPluggedUsesExtraPluggedBitmaskOnly() {
        assertFalse(PowerPolicy.isPlugged(0))
        // BATTERY_PLUGGED_AC = 1, USB = 2, WIRELESS = 4, DOCK = 8
        assertTrue(PowerPolicy.isPlugged(1))
        assertTrue(PowerPolicy.isPlugged(2))
        assertTrue(PowerPolicy.isPlugged(4))
        assertTrue(PowerPolicy.isPlugged(8))
        assertTrue(PowerPolicy.isPlugged(1 or 2))
    }

    @Test
    fun pluggedFrameIntervalThrottles165HzTo60Fps() {
        assertEquals(16_000_000L, PowerPolicy.PLUGGED_FRAME_INTERVAL_NANOS)
    }

    @Test
    fun invisibleWallpaperAlwaysStopsAtZeroFps() {
        assertEquals(0, PowerPolicy.targetFps(plugged = true, visible = false, transitioning = false))
        assertEquals(0, PowerPolicy.targetFps(plugged = true, visible = false, transitioning = true))
        assertEquals(0, PowerPolicy.targetFps(plugged = false, visible = false, transitioning = false))
        assertEquals(0, PowerPolicy.targetFps(plugged = false, visible = false, transitioning = true))

        assertFalse(PowerPolicy.shouldScheduleChoreographer(plugged = true, visible = false, transitioning = false))
        assertFalse(PowerPolicy.shouldScheduleChoreographer(plugged = true, visible = false, transitioning = true))
        assertFalse(PowerPolicy.shouldScheduleChoreographer(plugged = false, visible = false, transitioning = false))
        assertFalse(PowerPolicy.shouldScheduleChoreographer(plugged = false, visible = false, transitioning = true))
    }

    @Test
    fun pluggedVisibleRunsAt60Fps() {
        assertEquals(60, PowerPolicy.targetFps(plugged = true, visible = true, transitioning = false))
        assertEquals(60, PowerPolicy.targetFps(plugged = true, visible = true, transitioning = true))
        assertTrue(PowerPolicy.shouldScheduleChoreographer(plugged = true, visible = true, transitioning = false))
        assertTrue(PowerPolicy.shouldScheduleChoreographer(plugged = true, visible = true, transitioning = true))
    }

    @Test
    fun unpluggedVisibleStaysAtZeroFpsUnlessTransitioning() {
        assertEquals(0, PowerPolicy.targetFps(plugged = false, visible = true, transitioning = false))
        assertFalse(PowerPolicy.shouldScheduleChoreographer(plugged = false, visible = true, transitioning = false))

        assertEquals(60, PowerPolicy.targetFps(plugged = false, visible = true, transitioning = true))
        assertTrue(PowerPolicy.shouldScheduleChoreographer(plugged = false, visible = true, transitioning = true))
    }

    @Test
    fun planTransitionRespectsPluggedAndUnpluggedPolicies() {
        val defaultUnplugged = UnpluggedPolicy(
            fps = 0,
            manualTransition = "short",
            shortMs = 420,
            scheduledTransition = "snap"
        )

        val pluggedManual = PowerPolicy.planTransition(
            plugged = true,
            manual = true,
            requestedShader = "osc_line",
            requestedDurationMs = 3400,
            unpluggedPolicy = defaultUnplugged
        )
        assertTrue(pluggedManual.animate)
        assertEquals("osc_line", pluggedManual.shader)
        assertEquals(3400, pluggedManual.durationMs)

        val pluggedScheduled = PowerPolicy.planTransition(
            plugged = true,
            manual = false,
            requestedShader = "shadow_hour",
            requestedDurationMs = 4000,
            unpluggedPolicy = defaultUnplugged
        )
        assertTrue(pluggedScheduled.animate)
        assertEquals("shadow_hour", pluggedScheduled.shader)
        assertEquals(4000, pluggedScheduled.durationMs)

        val batteryManualShort = PowerPolicy.planTransition(
            plugged = false,
            manual = true,
            requestedShader = "pixel_collapse",
            requestedDurationMs = 3000,
            unpluggedPolicy = defaultUnplugged
        )
        assertTrue(batteryManualShort.animate)
        assertEquals("crossfade", batteryManualShort.shader)
        assertEquals(420, batteryManualShort.durationMs)

        val batteryScheduledSnap = PowerPolicy.planTransition(
            plugged = false,
            manual = false,
            requestedShader = "osc_line",
            requestedDurationMs = 3400,
            unpluggedPolicy = defaultUnplugged
        )
        assertFalse(batteryScheduledSnap.animate)
        assertEquals(0, batteryScheduledSnap.durationMs)

        val batteryManualSnap = PowerPolicy.planTransition(
            plugged = false,
            manual = true,
            requestedShader = "riso_register",
            requestedDurationMs = 2800,
            unpluggedPolicy = defaultUnplugged.copy(manualTransition = "snap")
        )
        assertFalse(batteryManualSnap.animate)
        assertEquals(0, batteryManualSnap.durationMs)

        val batteryManualFull = PowerPolicy.planTransition(
            plugged = false,
            manual = true,
            requestedShader = "radar_sweep",
            requestedDurationMs = 2800,
            unpluggedPolicy = defaultUnplugged.copy(manualTransition = "full")
        )
        assertTrue(batteryManualFull.animate)
        assertEquals("radar_sweep", batteryManualFull.shader)
        assertEquals(2800, batteryManualFull.durationMs)
    }
}
