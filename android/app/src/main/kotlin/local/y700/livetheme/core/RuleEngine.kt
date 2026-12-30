package local.y700.livetheme.core

object RuleEngine {
    private val TIME_REGEX = Regex("^([01]\\d|2[0-3]):([0-5]\\d)$")
    private const val MINUTES_PER_DAY = 24 * 60

    fun parseTimeToMinutes(hhmm: String): Int {
        val match = TIME_REGEX.matchEntire(hhmm.trim())
            ?: throw IllegalArgumentException("Invalid HH:MM time: '$hhmm'")
        val hours = match.groupValues[1].toInt()
        val minutes = match.groupValues[2].toInt()
        return hours * 60 + minutes
    }

    fun isRuleApplicable(
        rule: ScheduleRule,
        currentActivePack: String?,
        shadowHourOverride: Boolean? = null
    ): Boolean {
        val isShadowRule = rule.id == "shadow_hour" ||
            rule.transitionShader == "shadow_hour" ||
            (rule.target.packId == "pixel" && rule.target.variantId == "shadow")

        val effectiveEnabled = if (isShadowRule && shadowHourOverride != null) {
            shadowHourOverride
        } else {
            rule.enabled
        }

        if (!effectiveEnabled) return false

        val requiredPack = rule.whenActivePack
        if (requiredPack != null && currentActivePack != requiredPack) {
            return false
        }

        return true
    }

    fun activeRuleAt(
        profile: RuleProfile,
        minuteOfDay: Int,
        currentActivePack: String?,
        shadowHourOverride: Boolean? = null
    ): ScheduleRule? {
        val mod = ((minuteOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        val applicable = profile.rules.filter {
            isRuleApplicable(it, currentActivePack, shadowHourOverride)
        }
        if (applicable.isEmpty()) return null

        var bestPrior: ScheduleRule? = null
        var latestOverall: ScheduleRule? = null

        for (rule in applicable) {
            if (latestOverall == null || rule.atMinutes >= latestOverall.atMinutes) {
                latestOverall = rule
            }
            if (rule.atMinutes <= mod) {
                if (bestPrior == null || rule.atMinutes >= bestPrior.atMinutes) {
                    bestPrior = rule
                }
            }
        }

        return bestPrior ?: latestOverall
    }

    fun evaluateTick(
        profile: RuleProfile,
        minuteOfDay: Int,
        currentActivePack: String?,
        manualHoldForRuleId: String?,
        shadowHourOverride: Boolean? = null
    ): Pair<ScheduleRule?, String?> {
        val cleanHold = manualHoldForRuleId?.takeIf { it.isNotBlank() }
        val active = activeRuleAt(profile, minuteOfDay, currentActivePack, shadowHourOverride)
            ?: return null to cleanHold

        if (cleanHold != null) {
            val holdMode = profile.manual.hold.trim().lowercase()
            if (holdMode == "forever" || holdMode == "permanent") {
                return null to cleanHold
            }
            if (cleanHold == active.id) {
                return null to cleanHold
            }
            return active to null
        }

        return active to null
    }

    fun resolveManualTransition(
        profile: RuleProfile,
        fromPackId: String,
        toPackId: String
    ): Pair<String, Int> {
        val shader = if (fromPackId != toPackId) {
            profile.manual.exitTransitionBySource[fromPackId]
                ?: profile.manual.transitionByTarget[toPackId]
                ?: "crossfade"
        } else {
            profile.manual.transitionByTarget[toPackId]
                ?: "crossfade"
        }

        val durationMs = when (shader) {
            "osc_line" -> 3400
            "shadow_hour" -> 4000
            "pixel_collapse", "pixel_collapse:reverse" -> 3000
            "riso_register", "radar_sweep" -> 2800
            "light_ripple" -> 2600
            "crossfade" -> 1200
            else -> 2600
        }

        return shader to durationMs
    }
}
