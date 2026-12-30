package local.y700.livetheme.gl

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Choreographer
import android.view.SurfaceHolder
import local.y700.livetheme.core.PowerPolicy
import local.y700.livetheme.core.ResolvedEndpoint
import local.y700.livetheme.data.PackRepository
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Per-Engine dedicated OpenGL ES 3.0 render thread backed by EGL14 and Choreographer.
 *
 * Strictly enforces Y700 power policy:
 * - visible == false: Choreographer immediately removed; 0 frames rendered.
 * - plugged == false && !transitioning: Choreographer never posted (true 0 FPS);
 *   only single on-demand frames render on surface change, visibility gain, minute tick, or switch.
 * - plugged == true && visible == true: 165Hz display throttled to 60 FPS via
 *   PowerPolicy.PLUGGED_FRAME_INTERVAL_NANOS.
 */
class GlWallpaperThread(
    private val repo: PackRepository,
    initialEndpoint: ResolvedEndpoint,
    initialHudEnabled: Boolean,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onTransitionSettled(endpoint: ResolvedEndpoint, manual: Boolean)
        fun onTelemetry(
            endpoint: ResolvedEndpoint,
            plugged: Boolean,
            batteryPct: Int,
            visible: Boolean,
            targetFps: Int,
            measuredFps: Int,
            framesRenderedTotal: Long,
        )
    }

    private val instanceId = NEXT_INSTANCE_ID.incrementAndGet()
    private val thread = HandlerThread("Y700LiveGL-$instanceId")
    private lateinit var handler: Handler
    private var choreographer: Choreographer? = null
    private var choreographerScheduled = false

    @Volatile
    private var started = false

    @Volatile
    private var shutdownRequested = false

    // EGL state (GL thread only)
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglConfig: EGLConfig? = null
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var renderer: SceneTransitionRenderer? = null

    // Surface & render state (GL thread only)
    private var surfaceHolder: SurfaceHolder? = null
    private var surfaceWidth: Int = 0
    private var surfaceHeight: Int = 0
    private var visible: Boolean = false
    private var plugged: Boolean = false
    private var batteryPct: Int = 100
    private var hudEnabled: Boolean = initialHudEnabled

    private var currentEndpoint: ResolvedEndpoint = initialEndpoint
    private var transitioning: Boolean = false
    private var fromEndpoint: ResolvedEndpoint? = null
    private var toEndpoint: ResolvedEndpoint? = null
    private var transitionShader: String = "crossfade"
    private var transitionDurationMs: Int = 0
    private var transitionStartNanos: Long = 0L
    private var transitionManual: Boolean = false

    // Clock & frame counters (GL thread only)
    private var continuousTimeSec: Float = 12.5f
    private var lastFrameClockNanos: Long = 0L
    private var lastRenderNanos: Long = 0L
    private var framesRenderedTotal: Long = 0L
    private var fpsSampleCount: Int = 0
    private var fpsWindowStartNanos: Long = 0L
    private var measuredFps: Int = 0

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            choreographerScheduled = false
            if (shutdownRequested) return

            if (!hasActiveSurface() || !PowerPolicy.shouldScheduleChoreographer(plugged, visible, transitioning)) {
                measuredFps = 0
                emitTelemetry()
                return
            }

            if (lastRenderNanos != 0L && (frameTimeNanos - lastRenderNanos) < PowerPolicy.PLUGGED_FRAME_INTERVAL_NANOS) {
                scheduleChoreographerIfNeeded()
                return
            }

            renderFrameInternal(frameTimeNanos)
            updateFrameLoop()
        }
    }

    fun start() {
        if (started) return
        started = true
        thread.start()
        handler = Handler(thread.looper)
        handler.post {
            choreographer = Choreographer.getInstance()
            initEglDisplayAndContext()
        }
    }

    fun onSurfaceChanged(holder: SurfaceHolder, width: Int, height: Int) {
        postToGl {
            surfaceHolder = holder
            surfaceWidth = width.coerceAtLeast(1)
            surfaceHeight = height.coerceAtLeast(1)
            ensureEglSurface(holder)
            if (visible && hasActiveSurface()) {
                renderFrameInternal(System.nanoTime())
            }
            updateFrameLoop()
            emitTelemetry()
        }
    }

    fun onSurfaceDestroyed() {
        postToGl {
            removeChoreographerCallback()
            surfaceHolder = null
            surfaceWidth = 0
            surfaceHeight = 0
            destroyEglSurface()
            measuredFps = 0
            emitTelemetry()
        }
    }

    fun onVisibilityChanged(isVisible: Boolean) {
        postToGl {
            if (visible == isVisible) return@postToGl
            visible = isVisible
            if (!visible) {
                removeChoreographerCallback()
                measuredFps = 0
                if (transitioning) {
                    val settled = toEndpoint
                    val wasManual = transitionManual
                    transitioning = false
                    fromEndpoint = null
                    toEndpoint = null
                    if (settled != null) {
                        currentEndpoint = settled
                        renderer?.releaseUnusedTransitionFbos(currentEndpoint, plugged, false)
                        callbacks.onTransitionSettled(settled, wasManual)
                    }
                } else {
                    renderer?.releaseUnusedTransitionFbos(currentEndpoint, plugged, false)
                }
                emitTelemetry()
            } else {
                lastFrameClockNanos = 0L
                fpsWindowStartNanos = System.nanoTime()
                fpsSampleCount = 0
                if (hasActiveSurface()) {
                    renderFrameInternal(System.nanoTime())
                }
                updateFrameLoop()
                emitTelemetry()
            }
        }
    }

    fun setPowerState(isPlugged: Boolean, batteryPercent: Int) {
        postToGl {
            val pluggedChanged = plugged != isPlugged
            val pctChanged = batteryPct != batteryPercent
            plugged = isPlugged
            batteryPct = batteryPercent.coerceIn(0, 100)

            if (pluggedChanged) {
                lastFrameClockNanos = 0L
                if (!plugged && !transitioning) {
                    removeChoreographerCallback()
                    measuredFps = 0
                    renderer?.releaseUnusedTransitionFbos(currentEndpoint, plugged = false, transitioning = false)
                }
            }

            if (visible && hasActiveSurface() && (pluggedChanged || (pctChanged && hudEnabled && currentEndpoint.overlay.enabled))) {
                if (!PowerPolicy.shouldScheduleChoreographer(plugged, visible, transitioning)) {
                    renderFrameInternal(System.nanoTime())
                }
            }
            updateFrameLoop()
            if (pluggedChanged || pctChanged) {
                emitTelemetry()
            }
        }
    }

    fun setHudEnabled(enabled: Boolean) {
        postToGl {
            if (hudEnabled == enabled) return@postToGl
            hudEnabled = enabled
            if (visible && hasActiveSurface() && !PowerPolicy.shouldScheduleChoreographer(plugged, visible, transitioning)) {
                renderFrameInternal(System.nanoTime())
            }
        }
    }

    fun requestMinuteOverlayRefresh() {
        postToGl {
            if (!visible || !hasActiveSurface()) return@postToGl
            if (!hudEnabled || !currentEndpoint.overlay.enabled) return@postToGl
            if (!PowerPolicy.shouldScheduleChoreographer(plugged, visible, transitioning)) {
                renderFrameInternal(System.nanoTime())
            }
        }
    }

    fun switchTo(
        target: ResolvedEndpoint,
        plan: PowerPolicy.TransitionPlan,
        manual: Boolean,
    ) {
        postToGl {
            if (!plan.animate || plan.durationMs <= 0 || !visible || !hasActiveSurface()) {
                transitioning = false
                fromEndpoint = null
                toEndpoint = null
                currentEndpoint = target
                renderer?.releaseUnusedTransitionFbos(currentEndpoint, plugged, false)
                if (visible && hasActiveSurface()) {
                    renderFrameInternal(System.nanoTime())
                }
                callbacks.onTransitionSettled(target, manual)
                updateFrameLoop()
                emitTelemetry()
            } else {
                fromEndpoint = currentEndpoint
                toEndpoint = target
                transitionShader = plan.shader
                transitionDurationMs = plan.durationMs
                transitionStartNanos = System.nanoTime()
                transitionManual = manual
                transitioning = true
                lastFrameClockNanos = transitionStartNanos

                renderFrameInternal(transitionStartNanos)
                updateFrameLoop()
                emitTelemetry()
            }
        }
    }

    fun updateEndpointInPlace(updated: ResolvedEndpoint) {
        postToGl {
            if (transitioning && toEndpoint != null) {
                toEndpoint = updated
            } else {
                currentEndpoint = updated
            }
            if (visible && hasActiveSurface() && !PowerPolicy.shouldScheduleChoreographer(plugged, visible, transitioning)) {
                renderFrameInternal(System.nanoTime())
            }
            emitTelemetry()
        }
    }

    fun onPacksReloaded(updated: ResolvedEndpoint) {
        postToGl {
            renderer?.invalidatePackCaches()
            if (transitioning && toEndpoint != null) {
                toEndpoint = updated
            } else {
                currentEndpoint = updated
            }
            if (visible && hasActiveSurface()) {
                renderFrameInternal(System.nanoTime())
            }
            emitTelemetry()
        }
    }

    fun shutdown() {
        if (!started || shutdownRequested) return
        shutdownRequested = true
        val latch = CountDownLatch(1)
        handler.post {
            try {
                removeChoreographerCallback()
                releaseAllGlResources()
            } finally {
                latch.countDown()
                thread.quitSafely()
            }
        }
        try {
            latch.await(1500, TimeUnit.MILLISECONDS)
            thread.join(500)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun postToGl(block: () -> Unit) {
        if (!started || shutdownRequested) return
        handler.post {
            if (!shutdownRequested) {
                block()
            }
        }
    }

    private fun hasActiveSurface(): Boolean {
        return eglDisplay != EGL14.EGL_NO_DISPLAY &&
            eglContext != EGL14.EGL_NO_CONTEXT &&
            eglSurface != EGL14.EGL_NO_SURFACE &&
            surfaceWidth > 0 &&
            surfaceHeight > 0
    }

    private fun updateFrameLoop() {
        if (hasActiveSurface() && PowerPolicy.shouldScheduleChoreographer(plugged, visible, transitioning)) {
            scheduleChoreographerIfNeeded()
        } else {
            removeChoreographerCallback()
            if (!visible || (!plugged && !transitioning)) {
                measuredFps = 0
            }
        }
    }

    private fun scheduleChoreographerIfNeeded() {
        val ch = choreographer ?: return
        if (!choreographerScheduled) {
            ch.postFrameCallback(frameCallback)
            choreographerScheduled = true
        }
    }

    private fun removeChoreographerCallback() {
        if (choreographerScheduled) {
            choreographer?.removeFrameCallback(frameCallback)
            choreographerScheduled = false
        }
    }

    private fun renderFrameInternal(nowNanos: Long) {
        if (!hasActiveSurface()) return
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            val err = EGL14.eglGetError()
            Log.w(TAG, "eglMakeCurrent failed: 0x${err.toString(16)}")
            if (err == EGL14.EGL_CONTEXT_LOST) {
                recreateEglAfterContextLost()
            }
            return
        }

        val r = renderer ?: SceneTransitionRenderer(repo).also { renderer = it }

        if (plugged || transitioning) {
            if (lastFrameClockNanos != 0L) {
                val dtSec = ((nowNanos - lastFrameClockNanos) / 1_000_000_000.0).toFloat().coerceIn(0.0f, 0.1f)
                continuousTimeSec += dtSec
            }
            lastFrameClockNanos = nowNanos
        }
        val frameTimeSec = continuousTimeSec

        var settledNow: ResolvedEndpoint? = null
        var settledManual = false

        try {
            val from = fromEndpoint
            val to = toEndpoint
            if (transitioning && from != null && to != null) {
                val elapsedMs = (nowNanos - transitionStartNanos) / 1_000_000.0f
                val progress = if (transitionDurationMs <= 0) 1.0f else (elapsedMs / transitionDurationMs.toFloat()).coerceIn(0.0f, 1.0f)

                if (progress >= 1.0f) {
                    settledNow = to
                    settledManual = transitionManual
                    currentEndpoint = to
                    fromEndpoint = null
                    toEndpoint = null
                    transitioning = false
                    r.renderSteadyFrame(
                        endpoint = currentEndpoint,
                        surfaceW = surfaceWidth,
                        surfaceH = surfaceHeight,
                        uTimeSec = frameTimeSec,
                        plugged = plugged,
                        batteryPct = batteryPct,
                        hudEnabled = hudEnabled,
                    )
                    r.releaseUnusedTransitionFbos(currentEndpoint, plugged, false)
                } else {
                    r.renderTransitionFrame(
                        fromEndpoint = from,
                        toEndpoint = to,
                        transitionName = transitionShader,
                        progress = progress,
                        surfaceW = surfaceWidth,
                        surfaceH = surfaceHeight,
                        uTimeSec = frameTimeSec,
                        plugged = plugged,
                        batteryPct = batteryPct,
                        hudEnabled = hudEnabled,
                    )
                }
            } else {
                r.renderSteadyFrame(
                    endpoint = currentEndpoint,
                    surfaceW = surfaceWidth,
                    surfaceH = surfaceHeight,
                    uTimeSec = frameTimeSec,
                    plugged = plugged,
                    batteryPct = batteryPct,
                    hudEnabled = hudEnabled,
                )
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error rendering frame", t)
            return
        }

        val swapped = EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        if (!swapped) {
            val err = EGL14.eglGetError()
            Log.w(TAG, "eglSwapBuffers failed: 0x${err.toString(16)}")
            if (err == EGL14.EGL_CONTEXT_LOST) {
                recreateEglAfterContextLost()
                return
            }
        }

        lastRenderNanos = nowNanos
        framesRenderedTotal += 1L

        val runningContinuous = PowerPolicy.shouldScheduleChoreographer(plugged, visible, transitioning)
        if (runningContinuous) {
            if (fpsWindowStartNanos == 0L) fpsWindowStartNanos = nowNanos
            fpsSampleCount += 1
            val elapsedNanos = nowNanos - fpsWindowStartNanos
            if (elapsedNanos >= 1_000_000_000L) {
                measuredFps = ((fpsSampleCount * 1_000_000_000.0) / elapsedNanos.toDouble()).toInt()
                fpsSampleCount = 0
                fpsWindowStartNanos = nowNanos
                emitTelemetry()
            }
        } else {
            measuredFps = 0
            fpsSampleCount = 0
            fpsWindowStartNanos = 0L
        }

        if (settledNow != null) {
            callbacks.onTransitionSettled(settledNow, settledManual)
            emitTelemetry()
        } else if (!runningContinuous) {
            emitTelemetry()
        }
    }

    private fun emitTelemetry() {
        val active = if (transitioning && toEndpoint != null) toEndpoint!! else currentEndpoint
        val targetFps = PowerPolicy.targetFps(plugged, visible, transitioning)
        callbacks.onTelemetry(
            endpoint = active,
            plugged = plugged,
            batteryPct = batteryPct,
            visible = visible,
            targetFps = targetFps,
            measuredFps = measuredFps,
            framesRenderedTotal = framesRenderedTotal,
        )
    }

    private fun initEglDisplayAndContext() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglContext != EGL14.EGL_NO_CONTEXT) return

        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) {
            Log.e(TAG, "eglGetDisplay returned EGL_NO_DISPLAY")
            return
        }
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
            Log.e(TAG, "eglInitialize failed: 0x${EGL14.eglGetError().toString(16)}")
            return
        }

        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] <= 0) {
            Log.e(TAG, "eglChooseConfig for GLES3 failed: 0x${EGL14.eglGetError().toString(16)}")
            EGL14.eglTerminate(display)
            return
        }

        val config = configs[0] ?: return
        val contextAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
            EGL14.EGL_NONE,
        )
        val context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
        if (context == null || context == EGL14.EGL_NO_CONTEXT) {
            Log.e(TAG, "eglCreateContext GLES3 failed: 0x${EGL14.eglGetError().toString(16)}")
            EGL14.eglTerminate(display)
            return
        }

        eglDisplay = display
        eglConfig = config
        eglContext = context
    }

    private fun ensureEglSurface(holder: SurfaceHolder) {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglContext == EGL14.EGL_NO_CONTEXT) {
            initEglDisplayAndContext()
        }
        val config = eglConfig ?: return
        destroyEglSurface()

        val surface = holder.surface
        if (surface == null || !surface.isValid) return

        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        val created = EGL14.eglCreateWindowSurface(eglDisplay, config, surface, surfaceAttribs, 0)
        if (created == null || created == EGL14.EGL_NO_SURFACE) {
            Log.e(TAG, "eglCreateWindowSurface failed: 0x${EGL14.eglGetError().toString(16)}")
            return
        }
        eglSurface = created
        EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
        // Swap interval 1 prevents unnecessary backpressure bursts on high-refresh panels
        EGL14.eglSwapInterval(eglDisplay, 1)
    }

    private fun destroyEglSurface() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(eglDisplay, eglSurface)
        }
        eglSurface = EGL14.EGL_NO_SURFACE
    }

    private fun recreateEglAfterContextLost() {
        val savedHolder = surfaceHolder
        releaseAllGlResources()
        initEglDisplayAndContext()
        if (savedHolder != null) {
            ensureEglSurface(savedHolder)
        }
    }

    private fun releaseAllGlResources() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglContext != EGL14.EGL_NO_CONTEXT) {
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
            }
            renderer?.release()
            renderer = null
        } else {
            renderer = null
        }

        destroyEglSurface()

        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
            }
            EGL14.eglTerminate(eglDisplay)
        }
        eglContext = EGL14.EGL_NO_CONTEXT
        eglConfig = null
        eglDisplay = EGL14.EGL_NO_DISPLAY
    }

    companion object {
        private const val TAG = "Y700GlThread"
        private val NEXT_INSTANCE_ID = AtomicInteger(0)
    }
}
