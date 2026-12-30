package local.y700.livetheme.data

import android.content.Context
import android.content.SharedPreferences
import local.y700.livetheme.core.EndpointSpec
import local.y700.livetheme.core.GradeOverride
import local.y700.livetheme.core.RuleEngine
import local.y700.livetheme.core.ScheduleRule
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicLong

class StateStore private constructor(appContext: Context) {

    data class SwitchCommand(
        val target: EndpointSpec,
        val manual: Boolean,
        val transitionShader: String?,
        val durationMs: Int?,
        val seq: Long
    )

    data class TelemetrySnapshot(
        val packId: String = "gallery",
        val variantId: String = "twilight",
        val artworkId: String = "",
        val plugged: Boolean = false,
        val batteryPct: Int = 100,
        val visible: Boolean = false,
        val targetFps: Int = 0,
        val measuredFps: Int = 0,
        val framesRenderedTotal: Long = 0L,
        val bridgeSyncNote: String = "未同步",
        val hasInitialBridgeSync: Boolean = false
    )

    interface Listener {
        fun onStateChanged(command: SwitchCommand?)
        fun onPacksReloaded()
        fun onTelemetryUpdated(snapshot: TelemetrySnapshot)
    }

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val listeners = CopyOnWriteArraySet<Listener>()
    private val commandSeq = AtomicLong(0L)
    private val lock = Any()

    @Volatile
    var profileId: String = prefs.getString(KEY_PROFILE_ID, "default") ?: "default"
        private set

    @Volatile
    var currentEndpoint: EndpointSpec = EndpointSpec(
        packId = prefs.getString(KEY_PACK_ID, "gallery") ?: "gallery",
        variantId = prefs.getString(KEY_VARIANT_ID, "twilight") ?: "twilight",
        artworkId = prefs.getString(KEY_ARTWORK_ID, "") ?: ""
    )
        private set

    @Volatile
    var manualHoldForRuleId: String? = prefs.getString(KEY_MANUAL_HOLD, null)?.takeIf { it.isNotBlank() }
        private set

    @Volatile
    var hudEnabled: Boolean = prefs.getBoolean(KEY_HUD_ENABLED, true)
        private set

    @Volatile
    var shadowHourOverride: Boolean? = when (prefs.getString(KEY_SHADOW_OVERRIDE, null)) {
        "true" -> true
        "false" -> false
        else -> null
    }
        private set

    @Volatile
    var gradeOverride: GradeOverride = GradeOverride(
        saturationDelta = prefs.getFloat(KEY_GRADE_SAT, 0.0f),
        exposureDelta = prefs.getFloat(KEY_GRADE_EXP, 0.0f),
        temperatureDelta = prefs.getFloat(KEY_GRADE_TEMP, 0.0f)
    )
        private set

    @Volatile
    var telemetry: TelemetrySnapshot = TelemetrySnapshot(
        packId = currentEndpoint.packId,
        variantId = currentEndpoint.variantId,
        artworkId = currentEndpoint.artworkId
    )
        private set

    fun addListener(l: Listener) {
        listeners.add(l)
    }

    fun removeListener(l: Listener) {
        listeners.remove(l)
    }

    fun ensureInitialEndpoint(repo: PackRepository, minuteOfDay: Int): EndpointSpec {
        val resolvedSpec = synchronized(lock) {
            val hasSaved = prefs.contains(KEY_PACK_ID) && prefs.contains(KEY_VARIANT_ID)
            val candidate = if (hasSaved) {
                currentEndpoint
            } else {
                val profile = repo.getProfileOrDefault(profileId)
                RuleEngine.activeRuleAt(profile, minuteOfDay, null, shadowHourOverride)?.target
                    ?: currentEndpoint
            }

            val resolved = if (repo.packs.isNotEmpty()) {
                val ep = repo.resolve(candidate, gradeOverride)
                EndpointSpec(ep.packId, ep.variantId, ep.artworkId)
            } else {
                candidate
            }

            if (!hasSaved || resolved != currentEndpoint) {
                currentEndpoint = resolved
                persistEndpointLocked(resolved)
                telemetry = telemetry.copy(
                    packId = resolved.packId,
                    variantId = resolved.variantId,
                    artworkId = resolved.artworkId
                )
            }
            resolved
        }
        return resolvedSpec
    }

    fun selectManualEndpoint(
        target: EndpointSpec,
        transitionShader: String? = null,
        durationMs: Int? = null,
        holdForRuleId: String? = null
    ) {
        val cmd = synchronized(lock) {
            val cleanHold = holdForRuleId?.takeIf { it.isNotBlank() }
            currentEndpoint = target
            manualHoldForRuleId = cleanHold
            val editor = prefs.edit()
                .putString(KEY_PACK_ID, target.packId)
                .putString(KEY_VARIANT_ID, target.variantId)
                .putString(KEY_ARTWORK_ID, target.artworkId)
            if (cleanHold != null) {
                editor.putString(KEY_MANUAL_HOLD, cleanHold)
            } else {
                editor.remove(KEY_MANUAL_HOLD)
            }
            editor.apply()

            SwitchCommand(
                target = target,
                manual = true,
                transitionShader = transitionShader,
                durationMs = durationMs,
                seq = commandSeq.incrementAndGet()
            )
        }
        notifyStateChanged(cmd)
    }

    fun applyScheduledRule(rule: ScheduleRule) {
        val cmd = synchronized(lock) {
            currentEndpoint = rule.target
            manualHoldForRuleId = null
            prefs.edit()
                .putString(KEY_PACK_ID, rule.target.packId)
                .putString(KEY_VARIANT_ID, rule.target.variantId)
                .putString(KEY_ARTWORK_ID, rule.target.artworkId)
                .remove(KEY_MANUAL_HOLD)
                .apply()

            SwitchCommand(
                target = rule.target,
                manual = false,
                transitionShader = rule.transitionShader,
                durationMs = rule.durationMs,
                seq = commandSeq.incrementAndGet()
            )
        }
        notifyStateChanged(cmd)
    }

    fun clearManualHold() {
        synchronized(lock) {
            if (manualHoldForRuleId == null) return
            manualHoldForRuleId = null
            prefs.edit().remove(KEY_MANUAL_HOLD).apply()
        }
        notifyStateChanged(null)
    }

    fun cycleNextTheme(repo: PackRepository, currentMinuteOfDay: Int): EndpointSpec? {
        val allPacks = repo.packs
        if (allPacks.isEmpty()) return null

        val cur = currentEndpoint
        val curIndex = allPacks.indexOfFirst { it.id == cur.packId }
        val nextPack = allPacks[if (curIndex >= 0) (curIndex + 1) % allPacks.size else 0]
        if (nextPack.variants.isEmpty()) return null

        val preferredVariant = nextPack.variants[cur.variantId]
            ?: pickVariantForTimeOfDay(nextPack.variants, currentMinuteOfDay)
            ?: nextPack.variants.values.first()

        val firstArtworkId = preferredVariant.artworks.firstOrNull()?.id ?: ""
        val target = EndpointSpec(nextPack.id, preferredVariant.id, firstArtworkId)

        val profile = repo.getProfileOrDefault(profileId)
        val (shader, dur) = RuleEngine.resolveManualTransition(profile, cur.packId, target.packId)
        val activeRuleId = RuleEngine.activeRuleAt(profile, currentMinuteOfDay, cur.packId, shadowHourOverride)?.id

        selectManualEndpoint(
            target = target,
            transitionShader = shader,
            durationMs = dur,
            holdForRuleId = activeRuleId
        )
        return target
    }

    fun cycleNextArtwork(repo: PackRepository): EndpointSpec? {
        val cur = currentEndpoint
        val pack = repo.packMap[cur.packId] ?: return null

        val allArtEndpoints = ArrayList<EndpointSpec>()
        for (variant in pack.variants.values) {
            for (art in variant.artworks) {
                allArtEndpoints.add(EndpointSpec(pack.id, variant.id, art.id))
            }
        }
        if (allArtEndpoints.size <= 1) return null

        val curIdx = allArtEndpoints.indexOfFirst {
            it.variantId == cur.variantId && it.artworkId == cur.artworkId
        }
        val nextTarget = allArtEndpoints[if (curIdx >= 0) (curIdx + 1) % allArtEndpoints.size else 0]

        val profile = repo.getProfileOrDefault(profileId)
        val (shader, dur) = RuleEngine.resolveManualTransition(profile, cur.packId, nextTarget.packId)

        selectManualEndpoint(
            target = nextTarget,
            transitionShader = shader,
            durationMs = dur,
            holdForRuleId = manualHoldForRuleId
        )
        return nextTarget
    }

    fun setProfile(profileId: String) {
        val clean = profileId.trim().ifEmpty { "default" }
        synchronized(lock) {
            this.profileId = clean
            prefs.edit().putString(KEY_PROFILE_ID, clean).apply()
        }
        notifyStateChanged(null)
    }

    fun setHudEnabled(enabled: Boolean) {
        synchronized(lock) {
            hudEnabled = enabled
            prefs.edit().putBoolean(KEY_HUD_ENABLED, enabled).apply()
        }
        notifyStateChanged(null)
    }

    fun setShadowHourOverride(enabled: Boolean?) {
        synchronized(lock) {
            shadowHourOverride = enabled
            val editor = prefs.edit()
            when (enabled) {
                true -> editor.putString(KEY_SHADOW_OVERRIDE, "true")
                false -> editor.putString(KEY_SHADOW_OVERRIDE, "false")
                null -> editor.remove(KEY_SHADOW_OVERRIDE)
            }
            editor.apply()
        }
        notifyStateChanged(null)
    }

    fun updateGradeOverride(override: GradeOverride) {
        synchronized(lock) {
            gradeOverride = override
            prefs.edit()
                .putFloat(KEY_GRADE_SAT, override.saturationDelta)
                .putFloat(KEY_GRADE_EXP, override.exposureDelta)
                .putFloat(KEY_GRADE_TEMP, override.temperatureDelta)
                .apply()
        }
        notifyStateChanged(null)
    }

    fun updateTelemetry(update: (TelemetrySnapshot) -> TelemetrySnapshot) {
        val snapshot = synchronized(lock) {
            val next = update(telemetry)
            telemetry = next
            next
        }
        for (l in listeners) {
            l.onTelemetryUpdated(snapshot)
        }
    }

    fun markBridgeSyncCompleted(note: String) {
        updateTelemetry { current ->
            current.copy(
                bridgeSyncNote = note,
                hasInitialBridgeSync = true
            )
        }
    }

    fun notifyPacksReloaded() {
        for (l in listeners) {
            l.onPacksReloaded()
        }
    }

    private fun persistEndpointLocked(spec: EndpointSpec) {
        prefs.edit()
            .putString(KEY_PACK_ID, spec.packId)
            .putString(KEY_VARIANT_ID, spec.variantId)
            .putString(KEY_ARTWORK_ID, spec.artworkId)
            .apply()
    }

    private fun notifyStateChanged(command: SwitchCommand?) {
        for (l in listeners) {
            l.onStateChanged(command)
        }
    }

    private fun <T> pickVariantForTimeOfDay(variants: Map<String, T>, minuteOfDay: Int): T? {
        val mod = ((minuteOfDay % 1440) + 1440) % 1440
        val candidates = when {
            mod in 360..479 -> listOf("dawn", "day")
            mod in 480..1019 -> listOf("day")
            mod in 1020..1139 -> listOf("twilight", "dusk", "night")
            else -> listOf("night", "twilight", "dusk")
        }
        for (key in candidates) {
            variants[key]?.let { return it }
        }
        return null
    }

    companion object {
        private const val PREFS_NAME = "y700_live_prefs"
        private const val KEY_PROFILE_ID = "profile_id"
        private const val KEY_PACK_ID = "pack_id"
        private const val KEY_VARIANT_ID = "variant_id"
        private const val KEY_ARTWORK_ID = "artwork_id"
        private const val KEY_MANUAL_HOLD = "manual_hold_rule_id"
        private const val KEY_HUD_ENABLED = "hud_enabled"
        private const val KEY_SHADOW_OVERRIDE = "shadow_hour_override"
        private const val KEY_GRADE_SAT = "grade_sat_delta"
        private const val KEY_GRADE_EXP = "grade_exp_delta"
        private const val KEY_GRADE_TEMP = "grade_temp_delta"

        @Volatile
        private var instance: StateStore? = null

        fun get(context: Context): StateStore {
            return instance ?: synchronized(this) {
                instance ?: StateStore(context.applicationContext).also { instance = it }
            }
        }
    }
}
