package local.y700.livetheme.core

/**
 * Dual-tier power policy tuned for Y700 60% charging bypass protection.
 *
 * CRITICAL: Plugged state MUST be determined solely from BatteryManager.EXTRA_PLUGGED != 0.
 * Never inspect BATTERY_STATUS_CHARGING, because 60% bypass protection reports NOT_CHARGING
 * while AC power is connected.
 */
object PowerPolicy {
    const val PLUGGED_FRAME_INTERVAL_NANOS: Long = 16_000_000L

    data class TransitionPlan(
        val animate: Boolean,
        val shader: String,
        val durationMs: Int
    )

    fun isPlugged(extraPlugged: Int): Boolean = extraPlugged != 0

    fun targetFps(plugged: Boolean, visible: Boolean, transitioning: Boolean): Int {
        if (!visible) return 0
        if (plugged || transitioning) return 60
        return 0
    }

    fun shouldScheduleChoreographer(plugged: Boolean, visible: Boolean, transitioning: Boolean): Boolean {
        return visible && (plugged || transitioning)
    }

    fun planTransition(
        plugged: Boolean,
        manual: Boolean,
        requestedShader: String,
        requestedDurationMs: Int,
        unpluggedPolicy: UnpluggedPolicy
    ): TransitionPlan {
        val cleanShader = requestedShader.trim().ifEmpty { "crossfade" }
        val cleanDuration = requestedDurationMs.coerceIn(100, 15000)

        if (plugged) {
            return TransitionPlan(
                animate = true,
                shader = cleanShader,
                durationMs = cleanDuration
            )
        }

        val mode = if (manual) {
            unpluggedPolicy.manualTransition.trim().lowercase()
        } else {
            unpluggedPolicy.scheduledTransition.trim().lowercase()
        }

        return when (mode) {
            "full" -> TransitionPlan(
                animate = true,
                shader = cleanShader,
                durationMs = cleanDuration
            )
            "short" -> {
                if (unpluggedPolicy.shortMs <= 0) {
                    TransitionPlan(animate = false, shader = "crossfade", durationMs = 0)
                } else {
                    TransitionPlan(
                        animate = true,
                        shader = "crossfade",
                        durationMs = unpluggedPolicy.shortMs.coerceIn(100, 1500)
                    )
                }
            }
            else -> TransitionPlan(
                animate = false,
                shader = "crossfade",
                durationMs = 0
            )
        }
    }
}
