package local.y700.livetheme.gl

import android.opengl.GLES30
import android.opengl.GLUtils
import android.util.Log
import local.y700.livetheme.core.OscConfig
import local.y700.livetheme.core.ResolvedEndpoint
import local.y700.livetheme.core.ShaderPreprocessor
import local.y700.livetheme.data.PackRepository
import local.y700.livetheme.overlay.InfoOverlayRenderer
import java.nio.ByteBuffer

/**
 * Single-source GLSL ES 3.00 scene and causal transition renderer matching preview/main.js 1:1.
 *
 * Key invariants:
 * - Same `uTime` passed to scene passes and transition pass within a frame.
 * - Artwork Bitmaps uploaded via GLUtils.texImage2D with NO vertical flip (shaders flip internally).
 * - Pixel scenes (`isNearest`) render to oriented logical FBO (380x238 / 238x380) with GL_NEAREST
 *   and blit to screen with GL_NEAREST.
 * - Artwork texture cache holds at most 3 textures in VRAM (LRU eviction).
 */
class SceneTransitionRenderer(
    private val repo: PackRepository,
) {
    private data class ArtTextureEntry(
        val texId: Int,
        val width: Int,
        val height: Int,
    )

    private val fullscreenTri = FullscreenTriangle()
    private val blitProgram = GlProgram.compile("blit", GlProgram.BLIT_FRAGMENT_SHADER)
    private val scenePrograms = HashMap<String, GlProgram>()
    private val transitionPrograms = HashMap<String, GlProgram>()
    private val fboFrom = OffscreenFbo()
    private val fboTo = OffscreenFbo()
    private val overlayRenderer = InfoOverlayRenderer()

    private val artCache = LinkedHashMap<String, ArtTextureEntry>(4, 0.75f, true)
    private val failedArtKeys = HashSet<String>()
    private var dummyTexId: Int = createDummyTexture()

    private val transitionParamsBuf = FloatArray(8)

    fun renderSteadyFrame(
        endpoint: ResolvedEndpoint,
        surfaceW: Int,
        surfaceH: Int,
        uTimeSec: Float,
        plugged: Boolean,
        batteryPct: Int,
        hudEnabled: Boolean,
    ) {
        if (surfaceW <= 0 || surfaceH <= 0) return
        val uPlugged = if (plugged) 1.0f else 0.0f

        if (endpoint.isNearest) {
            val (lw, lh) = endpoint.orientedLogicalSize(surfaceW, surfaceH)
            renderSceneToFbo(fboTo, endpoint, lw, lh, nearest = true, uTimeSec = uTimeSec, uPlugged = uPlugged)
            blitFboToScreen(fboTo, surfaceW, surfaceH)
        } else {
            val prog = getOrCompileSceneProgram(endpoint.scene, endpoint.packId)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, surfaceW, surfaceH)
            bindAndDrawScene(prog, endpoint, surfaceW, surfaceH, uTimeSec, uPlugged)
        }

        if (hudEnabled) {
            overlayRenderer.render(
                endpoint = endpoint,
                surfaceW = surfaceW,
                surfaceH = surfaceH,
                batteryPct = batteryPct,
                plugged = plugged,
                transitioning = false,
            )
        }
    }

    fun renderTransitionFrame(
        fromEndpoint: ResolvedEndpoint,
        toEndpoint: ResolvedEndpoint,
        transitionName: String,
        progress: Float,
        surfaceW: Int,
        surfaceH: Int,
        uTimeSec: Float,
        plugged: Boolean,
        batteryPct: Int,
        hudEnabled: Boolean,
    ) {
        if (surfaceW <= 0 || surfaceH <= 0) return
        val clampedProgress = progress.coerceIn(0.0f, 1.0f)
        val uPlugged = if (plugged) 1.0f else 0.0f

        val (fromW, fromH) = if (fromEndpoint.isNearest) {
            fromEndpoint.orientedLogicalSize(surfaceW, surfaceH)
        } else {
            surfaceW to surfaceH
        }
        val (toW, toH) = if (toEndpoint.isNearest) {
            toEndpoint.orientedLogicalSize(surfaceW, surfaceH)
        } else {
            surfaceW to surfaceH
        }

        renderSceneToFbo(
            slot = fboFrom,
            endpoint = fromEndpoint,
            targetW = fromW,
            targetH = fromH,
            nearest = fromEndpoint.isNearest,
            uTimeSec = uTimeSec,
            uPlugged = uPlugged,
        )
        renderSceneToFbo(
            slot = fboTo,
            endpoint = toEndpoint,
            targetW = toW,
            targetH = toH,
            nearest = toEndpoint.isNearest,
            uTimeSec = uTimeSec,
            uPlugged = uPlugged,
        )

        val transProg = getOrCompileTransitionProgram(transitionName)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, surfaceW, surfaceH)
        transProg.use()

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboFrom.textureId)
        transProg.set1i("uFrom", 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTo.textureId)
        transProg.set1i("uTo", 1)

        transProg.set1f("uProgress", clampedProgress)
        transProg.set1f("uTime", uTimeSec)
        transProg.set1f("uPlugged", uPlugged)
        transProg.set2f("uResolution", surfaceW.toFloat(), surfaceH.toFloat())

        transProg.set2f("uFocusFrom", fromEndpoint.focusGl.first, fromEndpoint.focusGl.second)
        transProg.set2f("uFocusTo", toEndpoint.focusGl.first, toEndpoint.focusGl.second)

        val activeOsc = toEndpoint.osc ?: fromEndpoint.osc ?: DEFAULT_OSC
        val oscCfg = activeOsc.toGlCfg()
        transProg.set4f("uOscCfg", oscCfg[0], oscCfg[1], oscCfg[2], oscCfg[3])
        transProg.set1f("uOscWidthPx", activeOsc.widthPx)

        transProg.set3fv("uAccentTo", toEndpoint.params.uAccent, 1)
        transProg.set3fv("uBgTo", toEndpoint.params.uBg, 1)
        transProg.set3fv("uInkTo", toEndpoint.params.uInk, 1)
        transProg.set3fv("uSubTo", toEndpoint.params.uSub, 1)

        val logicalSize = when {
            toEndpoint.isNearest -> toEndpoint.orientedLogicalSize(surfaceW, surfaceH)
            fromEndpoint.isNearest -> fromEndpoint.orientedLogicalSize(surfaceW, surfaceH)
            surfaceW >= surfaceH -> 380 to 238
            else -> 238 to 380
        }
        transProg.set2f("uLogicalSize", logicalSize.first.toFloat(), logicalSize.second.toFloat())

        val isReverse = transitionName.contains(":reverse")
        transitionParamsBuf[0] = if (isReverse) 1.0f else 0.0f
        transitionParamsBuf[1] = 1.0f
        transitionParamsBuf[2] = 0.0f
        transitionParamsBuf[3] = 0.0f
        transitionParamsBuf[4] = 0.0f
        transitionParamsBuf[5] = 0.0f
        transitionParamsBuf[6] = 0.0f
        transitionParamsBuf[7] = 0.0f
        transProg.set4fv("uParams", transitionParamsBuf, 2)

        fullscreenTri.draw()

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

        if (hudEnabled) {
            val activeEndpoint = if (clampedProgress >= 0.5f) toEndpoint else fromEndpoint
            overlayRenderer.render(
                endpoint = activeEndpoint,
                surfaceW = surfaceW,
                surfaceH = surfaceH,
                batteryPct = batteryPct,
                plugged = plugged,
                transitioning = true,
            )
        }
    }

    fun releaseUnusedTransitionFbos(
        currentEndpoint: ResolvedEndpoint,
        plugged: Boolean,
        transitioning: Boolean,
    ) {
        if (!transitioning) {
            fboFrom.release()
        }
        if (!plugged && !transitioning && !currentEndpoint.isNearest) {
            fboTo.release()
        }
    }

    fun invalidatePackCaches() {
        failedArtKeys.clear()
        for (entry in artCache.values) {
            if (entry.texId != 0) {
                GLES30.glDeleteTextures(1, intArrayOf(entry.texId), 0)
            }
        }
        artCache.clear()

        val customKeys = scenePrograms.keys.filter { it.startsWith("pack:") }
        for (key in customKeys) {
            scenePrograms.remove(key)?.release()
        }
        overlayRenderer.invalidate()
    }

    fun release() {
        fboFrom.release()
        fboTo.release()

        for (prog in scenePrograms.values) prog.release()
        scenePrograms.clear()

        for (prog in transitionPrograms.values) prog.release()
        transitionPrograms.clear()

        blitProgram.release()
        fullscreenTri.release()
        overlayRenderer.release()

        for (entry in artCache.values) {
            if (entry.texId != 0) {
                GLES30.glDeleteTextures(1, intArrayOf(entry.texId), 0)
            }
        }
        artCache.clear()
        failedArtKeys.clear()

        if (dummyTexId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(dummyTexId), 0)
            dummyTexId = 0
        }
    }

    private fun renderSceneToFbo(
        slot: OffscreenFbo,
        endpoint: ResolvedEndpoint,
        targetW: Int,
        targetH: Int,
        nearest: Boolean,
        uTimeSec: Float,
        uPlugged: Float,
    ) {
        val prog = getOrCompileSceneProgram(endpoint.scene, endpoint.packId)
        slot.ensure(targetW, targetH, nearest)
        slot.bind()
        bindAndDrawScene(prog, endpoint, targetW, targetH, uTimeSec, uPlugged)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun blitFboToScreen(fbo: OffscreenFbo, surfaceW: Int, surfaceH: Int) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, surfaceW, surfaceH)
        blitProgram.use()
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fbo.textureId)
        blitProgram.set1i("uTex", 0)
        fullscreenTri.draw()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    private fun bindAndDrawScene(
        prog: GlProgram,
        endpoint: ResolvedEndpoint,
        targetW: Int,
        targetH: Int,
        uTimeSec: Float,
        uPlugged: Float,
    ) {
        prog.use()
        prog.set2f("uResolution", targetW.toFloat(), targetH.toFloat())
        prog.set1f("uTime", uTimeSec)
        prog.set1f("uPlugged", uPlugged)
        prog.set2f("uFocus", endpoint.focusGl.first, endpoint.focusGl.second)

        prog.set3fv("uColorBg", endpoint.params.uBg, 1)
        prog.set3fv("uColorInk", endpoint.params.uInk, 1)
        prog.set3fv("uColorAccent", endpoint.params.uAccent, 1)
        prog.set3fv("uColorSub", endpoint.params.uSub, 1)

        val g = endpoint.grade
        prog.set4f("uGrade", g.saturation, g.exposure, g.temperature, g.contrast)
        prog.set1f("uVignette", g.vignette)

        val osc = endpoint.osc ?: DEFAULT_OSC
        val oscCfg = osc.toGlCfg()
        prog.set4f("uOscCfg", oscCfg[0], oscCfg[1], oscCfg[2], oscCfg[3])
        prog.set1f("uOscWidthPx", osc.widthPx)

        val ex = endpoint.extra
        prog.set4f(
            "uSceneExtra",
            ex.getOrElse(0) { 0.0f },
            ex.getOrElse(1) { 0.0f },
            ex.getOrElse(2) { 0.0f },
            ex.getOrElse(3) { 0.0f },
        )

        val pal = endpoint.paletteFlat
        if (pal != null && pal.size >= 48) {
            prog.set3fv("uPalette", pal, 16)
        }

        val artEntry = resolveArtworkTexture(endpoint)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        if (artEntry != null && artEntry.texId != 0) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, artEntry.texId)
            prog.set1i("uArtTex", 0)
            prog.set1f("uHasArt", 1.0f)
            prog.set2f("uArtSize", artEntry.width.toFloat(), artEntry.height.toFloat())
        } else {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, dummyTexId)
            prog.set1i("uArtTex", 0)
            prog.set1f("uHasArt", 0.0f)
            prog.set2f("uArtSize", 1.0f, 1.0f)
        }

        fullscreenTri.draw()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    private fun resolveArtworkTexture(endpoint: ResolvedEndpoint): ArtTextureEntry? {
        val key = endpoint.textureKey ?: return null
        artCache[key]?.let { return it }
        if (failedArtKeys.contains(key)) return null

        val bitmap = try {
            repo.decodeArtworkBitmap(endpoint)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to decode artwork $key", t)
            null
        }
        if (bitmap == null) {
            failedArtKeys.add(key)
            return null
        }

        return try {
            while (artCache.size >= MAX_ART_TEXTURES) {
                val eldestKey = artCache.entries.firstOrNull()?.key ?: break
                val evicted = artCache.remove(eldestKey)
                if (evicted != null && evicted.texId != 0) {
                    GLES30.glDeleteTextures(1, intArrayOf(evicted.texId), 0)
                }
            }

            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            val texId = ids[0]
            if (texId == 0) {
                failedArtKeys.add(key)
                return null
            }

            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            // Critical invariant: NO vertical flip; shaders sample vec2(artUv.x, 1.0 - artUv.y).
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

            val entry = ArtTextureEntry(texId, bitmap.width, bitmap.height)
            artCache[key] = entry
            entry
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to upload artwork texture $key", t)
            failedArtKeys.add(key)
            null
        } finally {
            bitmap.recycle()
        }
    }

    private fun getOrCompileSceneProgram(sceneName: String, packId: String): GlProgram {
        val relPath = if (sceneName.startsWith("pack:")) {
            val rest = sceneName.removePrefix("pack:")
            val parts = rest.split('/')
            val pid = if (parts.size > 1) parts[0] else packId
            val fname = (if (parts.size > 1) parts.drop(1).joinToString("/") else parts[0]).removeSuffix(".frag")
            "pack:$pid/$fname.frag"
        } else {
            "scenes/${sceneName.removeSuffix(".frag")}.frag"
        }

        scenePrograms[relPath]?.let { return it }

        return try {
            val expanded = ShaderPreprocessor.preprocess(relPath) { path -> repo.loadShaderSource(path) }
            val prog = GlProgram.compile("scene:$relPath", expanded)
            scenePrograms[relPath] = prog
            prog
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to compile scene shader $relPath, falling back to gallery", t)
            if (relPath == FALLBACK_SCENE_PATH) {
                throw t
            }
            scenePrograms[FALLBACK_SCENE_PATH] ?: run {
                val fallbackSrc = ShaderPreprocessor.preprocess(FALLBACK_SCENE_PATH) { path ->
                    repo.loadShaderSource(path)
                }
                val fallbackProg = GlProgram.compile("scene:$FALLBACK_SCENE_PATH", fallbackSrc)
                scenePrograms[FALLBACK_SCENE_PATH] = fallbackProg
                fallbackProg
            }
        }
    }

    private fun getOrCompileTransitionProgram(transitionName: String): GlProgram {
        val baseName = transitionName.substringBefore(':')
        val relPath = "transitions/$baseName.frag"

        transitionPrograms[relPath]?.let { return it }

        return try {
            val expanded = ShaderPreprocessor.preprocess(relPath) { path -> repo.loadShaderSource(path) }
            val prog = GlProgram.compile("transition:$relPath", expanded)
            transitionPrograms[relPath] = prog
            prog
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to compile transition shader $relPath, falling back to crossfade", t)
            if (relPath == FALLBACK_TRANSITION_PATH) {
                throw t
            }
            transitionPrograms[FALLBACK_TRANSITION_PATH] ?: run {
                val fallbackSrc = ShaderPreprocessor.preprocess(FALLBACK_TRANSITION_PATH) { path ->
                    repo.loadShaderSource(path)
                }
                val fallbackProg = GlProgram.compile("transition:$FALLBACK_TRANSITION_PATH", fallbackSrc)
                transitionPrograms[FALLBACK_TRANSITION_PATH] = fallbackProg
                fallbackProg
            }
        }
    }

    private fun createDummyTexture(): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val tex = ids[0]
        if (tex == 0) return 0

        val pixel = ByteBuffer.allocateDirect(4).apply {
            put(0)
            put(0)
            put(0)
            put(0xFF.toByte())
            position(0)
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_RGBA,
            1,
            1,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            pixel,
        )
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return tex
    }

    companion object {
        private const val TAG = "Y700SceneRenderer"
        private const val MAX_ART_TEXTURES = 3
        private const val FALLBACK_SCENE_PATH = "scenes/gallery.frag"
        private const val FALLBACK_TRANSITION_PATH = "transitions/crossfade.frag"
        private val DEFAULT_OSC = OscConfig()
    }
}
