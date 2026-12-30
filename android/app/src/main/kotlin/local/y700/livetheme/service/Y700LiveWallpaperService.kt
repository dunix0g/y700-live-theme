package local.y700.livetheme.service

import android.app.WallpaperColors
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import local.y700.livetheme.core.MonetColors
import local.y700.livetheme.core.PackParser
import local.y700.livetheme.core.PowerPolicy
import local.y700.livetheme.core.ResolvedEndpoint
import local.y700.livetheme.core.RuleEngine
import local.y700.livetheme.core.RuleProfile
import local.y700.livetheme.data.BridgeClient
import local.y700.livetheme.data.PackRepository
import local.y700.livetheme.data.StateStore
import local.y700.livetheme.gl.GlWallpaperThread
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Native Android WallpaperService hosting one dedicated GlWallpaperThread per Engine instance.
 *
 * Bridges Y700 power monitoring, minute-level schedule evaluation, WallpaperColors notification,
 * and localhost loopback bridge reporting (non-preview instances only).
 */
class Y700LiveWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = LiveThemeEngine()

    inner class LiveThemeEngine : Engine() {

        private val appContext = applicationContext
        private val repo: PackRepository = PackRepository.get(appContext)
        private val stateStore: StateStore = StateStore.get(appContext)
        private val mainHandler = Handler(Looper.getMainLooper())

        private var glThread: GlWallpaperThread? = null
        private var powerMonitor: PowerMonitor? = null
        private var clockTicker: ClockAlarmTicker? = null

        @Volatile
        private var activeEndpoint: ResolvedEndpoint = resolveInitialEndpoint()

        @Volatile
        private var destroyed = false

        @Volatile
        private var lastColorsNotified: MonetColors? = null

        @Volatile
        private var lastStatusPushMs: Long = 0L

        @Volatile
        private var lastStatusKey: String = ""

        private val glCallbacks = object : GlWallpaperThread.Callbacks {
            override fun onTransitionSettled(endpoint: ResolvedEndpoint, manual: Boolean) {
                activeEndpoint = endpoint
                lastColorsNotified = endpoint.colors
                mainHandler.post {
                    if (!destroyed) {
                        notifyColorsChanged()
                    }
                }
                if (!isPreview) {
                    ColorBlendrBroadcaster.dispatch(appContext, endpoint.monet)
                    val profile = currentProfile()
                    if (profile.iconRefresh) {
                        BridgeClient.postTransitionDoneAsync(
                            packId = endpoint.packId,
                            variantId = endpoint.variantId,
                            primaryHex = endpoint.monet.seed,
                            manual = manual,
                            darkTheme = endpoint.colors.darkTheme,
                            monetJson = endpoint.monet.toBridgeEventJson(),
                            baseUrl = profile.bridgeUrl,
                        )
                    }
                }
            }

            override fun onTelemetry(
                endpoint: ResolvedEndpoint,
                plugged: Boolean,
                batteryPct: Int,
                visible: Boolean,
                targetFps: Int,
                measuredFps: Int,
                framesRenderedTotal: Long,
            ) {
                if (isPreview) return
                stateStore.updateTelemetry { prev ->
                    prev.copy(
                        packId = endpoint.packId,
                        variantId = endpoint.variantId,
                        artworkId = endpoint.artworkId,
                        plugged = plugged,
                        batteryPct = batteryPct,
                        visible = visible,
                        targetFps = targetFps,
                        measuredFps = measuredFps,
                        framesRenderedTotal = framesRenderedTotal,
                    )
                }

                val nowMs = SystemClock.elapsedRealtime()
                val statusKey = "${endpoint.packId}|${endpoint.variantId}|${endpoint.artworkId}|$plugged|$visible|$targetFps"
                if (statusKey != lastStatusKey || (nowMs - lastStatusPushMs) >= STATUS_PUSH_INTERVAL_MS) {
                    lastStatusKey = statusKey
                    lastStatusPushMs = nowMs
                    BridgeClient.postStatusAsync(
                        packId = endpoint.packId,
                        variantId = endpoint.variantId,
                        artworkId = endpoint.artworkId,
                        plugged = plugged,
                        visible = visible,
                        targetFps = targetFps,
                        framesRenderedTotal = framesRenderedTotal,
                        baseUrl = currentProfile().bridgeUrl,
                    )
                }
            }
        }

        private val stateListener = object : StateStore.Listener {
            override fun onStateChanged(command: StateStore.SwitchCommand?) {
                if (destroyed) return
                val thread = glThread ?: return
                thread.setHudEnabled(stateStore.hudEnabled)

                val profile = currentProfile()
                if (command != null) {
                    val target = repo.resolve(command.target, stateStore.gradeOverride)
                    val cmdShader = command.transitionShader
                    val (resolvedShader, resolvedDuration) = if (!cmdShader.isNullOrBlank()) {
                        cmdShader to (command.durationMs ?: 2600)
                    } else {
                        RuleEngine.resolveManualTransition(profile, activeEndpoint.packId, target.packId)
                    }
                    val plugged = powerMonitor?.isPlugged ?: false
                    val plan = PowerPolicy.planTransition(
                        plugged = plugged,
                        manual = command.manual,
                        requestedShader = resolvedShader,
                        requestedDurationMs = command.durationMs ?: resolvedDuration,
                        unpluggedPolicy = profile.unplugged,
                    )
                    thread.switchTo(target, plan, command.manual)
                } else {
                    val refreshed = repo.resolve(stateStore.currentEndpoint, stateStore.gradeOverride)
                    activeEndpoint = refreshed
                    thread.updateEndpointInPlace(refreshed)
                    if (lastColorsNotified != refreshed.colors) {
                        lastColorsNotified = refreshed.colors
                        mainHandler.post {
                            if (!destroyed) notifyColorsChanged()
                        }
                    }
                }
            }

            override fun onPacksReloaded() {
                if (destroyed) return
                val refreshed = repo.resolve(stateStore.currentEndpoint, stateStore.gradeOverride)
                activeEndpoint = refreshed
                glThread?.onPacksReloaded(refreshed)
                if (lastColorsNotified != refreshed.colors) {
                    lastColorsNotified = refreshed.colors
                    mainHandler.post {
                        if (!destroyed) notifyColorsChanged()
                    }
                }
            }

            override fun onTelemetryUpdated(snapshot: StateStore.TelemetrySnapshot) {
                // Service is the telemetry producer; no action needed here.
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder?) {
            super.onCreate(surfaceHolder)
            destroyed = false
            activeEndpoint = resolveInitialEndpoint()
            lastColorsNotified = activeEndpoint.colors

            val thread = GlWallpaperThread(
                repo = repo,
                initialEndpoint = activeEndpoint,
                initialHudEnabled = stateStore.hudEnabled,
                callbacks = glCallbacks,
            )
            glThread = thread
            thread.start()

            val pm = PowerMonitor(appContext) { plugged, pct ->
                glThread?.setPowerState(plugged, pct)
            }
            powerMonitor = pm
            pm.start()

            val ticker = ClockAlarmTicker(appContext) { minuteOfDay ->
                handleMinuteTick(minuteOfDay)
            }
            clockTicker = ticker
            ticker.start()

            stateStore.addListener(stateListener)

            if (!isPreview) {
                ColorBlendrBroadcaster.dispatch(appContext, activeEndpoint.monet)
            }

            maybeTriggerInitialBridgeSync()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder?, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            if (holder != null && width > 0 && height > 0) {
                glThread?.onSurfaceChanged(holder, width, height)
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder?) {
            super.onSurfaceDestroyed(holder)
            glThread?.onSurfaceDestroyed()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            glThread?.onVisibilityChanged(visible)
        }

        override fun onComputeColors(): WallpaperColors {
            val c = activeEndpoint.colors
            val primaryHex = activeEndpoint.monet.seed.ifBlank { c.primary }
            val primary = Color.valueOf(PackParser.hexToArgbInt(primaryHex, 0xFF1A1E26.toInt()))
            val secondary = Color.valueOf(PackParser.hexToArgbInt(c.secondary, 0xFF8D99AE.toInt()))
            val tertiary = Color.valueOf(PackParser.hexToArgbInt(c.tertiary, 0xFFE8A23A.toInt()))

            var hints = 0
            if (c.darkTheme) {
                hints = hints or WallpaperColors.HINT_SUPPORTS_DARK_THEME
            }
            if (c.darkText) {
                hints = hints or WallpaperColors.HINT_SUPPORTS_DARK_TEXT
            }
            return WallpaperColors(primary, secondary, tertiary, hints)
        }

        override fun onDestroy() {
            destroyed = true
            stateStore.removeListener(stateListener)
            clockTicker?.stop()
            clockTicker = null
            powerMonitor?.stop()
            powerMonitor = null
            glThread?.shutdown()
            glThread = null
            super.onDestroy()
        }

        private fun currentProfile(): RuleProfile {
            return repo.getProfileOrDefault(stateStore.profileId)
        }

        private fun resolveInitialEndpoint(): ResolvedEndpoint {
            val spec = stateStore.ensureInitialEndpoint(repo, ClockAlarmTicker.currentMinuteOfDay())
            return repo.resolve(spec, stateStore.gradeOverride)
        }

        private fun handleMinuteTick(minuteOfDay: Int) {
            if (destroyed) return
            val profile = currentProfile()
            val (rule, nextHold) = RuleEngine.evaluateTick(
                profile = profile,
                minuteOfDay = minuteOfDay,
                currentActivePack = activeEndpoint.packId,
                manualHoldForRuleId = stateStore.manualHoldForRuleId,
                shadowHourOverride = stateStore.shadowHourOverride,
            )

            if (!isPreview && stateStore.manualHoldForRuleId != null && nextHold == null) {
                stateStore.clearManualHold()
            }

            if (rule != null) {
                val alreadyOnTarget = rule.target.packId == activeEndpoint.packId &&
                    rule.target.variantId == activeEndpoint.variantId &&
                    (rule.target.artworkId.isEmpty() || rule.target.artworkId == activeEndpoint.artworkId)
                if (!alreadyOnTarget) {
                    if (!isPreview) {
                        stateStore.applyScheduledRule(rule)
                    } else {
                        val resolved = repo.resolve(rule.target, stateStore.gradeOverride)
                        val plan = PowerPolicy.planTransition(
                            plugged = powerMonitor?.isPlugged ?: false,
                            manual = false,
                            requestedShader = rule.transitionShader,
                            requestedDurationMs = rule.durationMs,
                            unpluggedPolicy = profile.unplugged,
                        )
                        glThread?.switchTo(resolved, plan, manual = false)
                    }
                    return
                }
            }

            glThread?.requestMinuteOverlayRefresh()
        }

        private fun maybeTriggerInitialBridgeSync() {
            if (stateStore.telemetry.hasInitialBridgeSync) return
            if (!initialSyncInFlight.compareAndSet(false, true)) return

            BridgeClient.syncPacksAsync(appContext, currentProfile().bridgeUrl) { report ->
                initialSyncInFlight.set(false)
                if (report.ok) {
                    repo.reload()
                    stateStore.markBridgeSyncCompleted(report.message)
                    stateStore.notifyPacksReloaded()
                } else {
                    stateStore.updateTelemetry { it.copy(bridgeSyncNote = report.message) }
                }
            }
        }
    }

    companion object {
        private const val STATUS_PUSH_INTERVAL_MS = 5_000L
        private val initialSyncInFlight = AtomicBoolean(false)
    }
}
