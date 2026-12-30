package local.y700.livetheme.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLUtils
import local.y700.livetheme.core.PackParser
import local.y700.livetheme.core.ResolvedEndpoint
import local.y700.livetheme.gl.GlProgram
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Calendar
import java.util.Locale

/**
 * Lightweight native-Canvas HUD overlay compositor for OpenGL ES 3.0.
 *
 * Redraws a compact ARGB_8888 Bitmap strictly when visible content or geometry changes,
 * uploads via GLUtils.texImage2D, and composites with premultiplied alpha while respecting
 * ZUXOS status bar and bottom taskbar safe margins.
 */
class InfoOverlayRenderer {

    private data class CacheKey(
        val minuteText: String,
        val dateText: String,
        val batteryPct: Int,
        val plugged: Boolean,
        val packId: String,
        val variantId: String,
        val darkText: Boolean,
        val fpsTag: String,
        val anchor: String,
        val style: String,
        val itemsKey: String,
        val surfaceW: Int,
        val surfaceH: Int,
    )

    private var program: GlProgram? = null
    private var vaoId: Int = 0
    private var vboId: Int = 0
    private var textureId: Int = 0
    private var texWidth: Int = 0
    private var texHeight: Int = 0
    private var lastKey: CacheKey? = null

    private fun ensureGlResources() {
        if (program != null && vaoId != 0) return

        program = GlProgram.compile(
            tag = "info_overlay",
            fragmentSource = OVERLAY_FRAG_SRC,
            vertexSource = OVERLAY_VERT_SRC,
        )

        val vaos = IntArray(1)
        val vbos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, vbos, 0)
        vaoId = vaos[0]
        vboId = vbos[0]

        val quad = floatArrayOf(
            0.0f, 0.0f,
            1.0f, 0.0f,
            0.0f, 1.0f,
            1.0f, 1.0f,
        )
        val buf = ByteBuffer
            .allocateDirect(quad.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buf.put(quad).position(0)

        GLES30.glBindVertexArray(vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindVertexArray(0)
    }

    fun render(
        endpoint: ResolvedEndpoint,
        surfaceW: Int,
        surfaceH: Int,
        batteryPct: Int,
        plugged: Boolean,
        transitioning: Boolean,
    ) {
        val overlay = endpoint.overlay
        if (!overlay.enabled || surfaceW <= 0 || surfaceH <= 0) return

        ensureGlResources()

        val cal = Calendar.getInstance()
        val minuteText = String.format(
            Locale.US,
            "%02d:%02d",
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
        )
        val dow = DAY_NAMES[cal.get(Calendar.DAY_OF_WEEK).coerceIn(1, 7) - 1]
        val mon = MONTH_NAMES[cal.get(Calendar.MONTH).coerceIn(0, 11)]
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val dateText = String.format(Locale.US, "%s · %s %02d", dow, mon, day)

        val fpsTag = when {
            plugged -> "60FPS"
            transitioning -> "SHORT"
            else -> "0FPS"
        }

        val items = if (overlay.items.isEmpty()) DEFAULT_ITEMS else overlay.items
        val key = CacheKey(
            minuteText = minuteText,
            dateText = dateText,
            batteryPct = batteryPct.coerceIn(0, 100),
            plugged = plugged,
            packId = endpoint.packId,
            variantId = endpoint.variantId,
            darkText = endpoint.colors.darkText,
            fpsTag = fpsTag,
            anchor = overlay.anchor,
            style = overlay.style,
            itemsKey = items.joinToString(","),
            surfaceW = surfaceW,
            surfaceH = surfaceH,
        )

        if (key != lastKey || textureId == 0) {
            rebuildTexture(key, endpoint, items)
            lastKey = key
        }

        if (textureId == 0 || texWidth <= 0 || texHeight <= 0) return

        val marginX = surfaceW * SAFE_MARGIN_HORIZONTAL_FRAC
        val marginTop = surfaceH * SAFE_MARGIN_TOP_FRAC
        val marginBottom = surfaceH * SAFE_MARGIN_BOTTOM_FRAC

        val wPx = texWidth.toFloat().coerceAtMost(surfaceW - marginX * 2f)
        val hPx = texHeight.toFloat().coerceAtMost(surfaceH - marginTop - marginBottom)

        val anchorLower = overlay.anchor.lowercase(Locale.US)
        val xPx = if (anchorLower.contains("right")) {
            surfaceW - marginX - wPx
        } else {
            marginX
        }
        // OpenGL y=0 is bottom of screen, y=surfaceH is top of screen
        val yGlPx = if (anchorLower.contains("top")) {
            surfaceH - marginTop - hPx
        } else {
            marginBottom
        }

        val ndcX = (xPx / surfaceW.toFloat()) * 2.0f - 1.0f
        val ndcY = (yGlPx / surfaceH.toFloat()) * 2.0f - 1.0f
        val ndcW = (wPx / surfaceW.toFloat()) * 2.0f
        val ndcH = (hPx / surfaceH.toFloat()) * 2.0f

        val prog = program ?: return
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, surfaceW, surfaceH)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        prog.use()
        prog.set4f("uRectNdc", ndcX, ndcY, ndcW, ndcH)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        prog.set1i("uTex", 0)

        GLES30.glBindVertexArray(vaoId)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun rebuildTexture(
        key: CacheKey,
        endpoint: ResolvedEndpoint,
        items: List<String>,
    ) {
        val baseDim = minOf(key.surfaceW, key.surfaceH).toFloat().coerceAtLeast(360f)
        val scale = (baseDim / 1080f).coerceIn(0.65f, 2.2f)

        val showTime = items.contains("time")
        val showDate = items.contains("date")
        val showBattery = items.contains("battery")
        val showTag = items.contains("tag")

        val isPixelStyle = key.style.equals("pixel", ignoreCase = true)
        val isTelemetryStyle = key.style.equals("telemetry", ignoreCase = true)

        val timeTextSize = 54f * scale
        val metaTextSize = 16.5f * scale
        val tagTextSize = 14.5f * scale
        val padH = 22f * scale
        val padV = 16f * scale
        val lineGap = 7f * scale

        val accentArgb = PackParser.hexToArgbInt(endpoint.colors.tertiary, 0xFFE8A23A.toInt())
        val primaryTextColor = if (key.darkText) 0xEB14181F.toInt() else 0xF2F4F7FA.toInt()
        val secondaryTextColor = if (key.darkText) 0xB8252C38.toInt() else 0xC2C8D2DF.toInt()
        val plateFillColor = if (key.darkText) 0xB8F5F3EE.toInt() else 0x9E0D1118.toInt()
        val plateStrokeColor = if (key.darkText) 0x381B2230.toInt() else 0x42DCE5F2.toInt()

        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = timeTextSize
            color = primaryTextColor
            letterSpacing = if (isPixelStyle) 0.08f else 0.04f
            if (!key.darkText) {
                setShadowLayer(4f * scale, 0f, 1.5f * scale, 0x66000000)
            }
        }

        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT
            textSize = metaTextSize
            color = secondaryTextColor
            letterSpacing = 0.06f
        }

        val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = tagTextSize
            color = if (isTelemetryStyle) accentArgb else secondaryTextColor
            letterSpacing = 0.09f
        }

        val metaParts = ArrayList<String>(2)
        if (showDate) metaParts.add(key.dateText)
        if (showBattery) {
            val pwrPrefix = if (key.plugged) "CHG" else "BAT"
            metaParts.add("$pwrPrefix ${key.batteryPct}%")
        }
        val metaLine = metaParts.joinToString("  ·  ")

        val tagLine = if (showTag) {
            if (!key.plugged && key.fpsTag == "0FPS") {
                "ECO // STATIC · 0FPS"
            } else {
                val prefix = when (key.packId) {
                    "telemetry" -> "OSC"
                    "pixel" -> "PIXEL"
                    "riso" -> "RISO"
                    "tactical" -> "TAC"
                    "gallery" -> "GAL"
                    else -> key.packId.uppercase(Locale.US)
                }
                "$prefix // ${key.variantId.uppercase(Locale.US)} · ${key.fpsTag}"
            }
        } else {
            ""
        }

        val timeW = if (showTime) timePaint.measureText(key.minuteText) else 0f
        val metaW = if (metaLine.isNotEmpty()) metaPaint.measureText(metaLine) else 0f
        val tagW = if (tagLine.isNotEmpty()) tagPaint.measureText(tagLine) + 14f * scale else 0f
        val contentW = maxOf(timeW, metaW, tagW, 120f * scale)

        val timeFm = timePaint.fontMetrics
        val metaFm = metaPaint.fontMetrics
        val tagFm = tagPaint.fontMetrics

        val timeH = if (showTime) (timeFm.descent - timeFm.ascent) else 0f
        val metaH = if (metaLine.isNotEmpty()) (metaFm.descent - metaFm.ascent) else 0f
        val tagH = if (tagLine.isNotEmpty()) (tagFm.descent - tagFm.ascent) else 0f

        var totalH = padV * 2f
        var lineCount = 0
        if (showTime) {
            totalH += timeH
            lineCount++
        }
        if (metaLine.isNotEmpty()) {
            if (lineCount > 0) totalH += lineGap
            totalH += metaH
            lineCount++
        }
        if (tagLine.isNotEmpty()) {
            if (lineCount > 0) totalH += lineGap
            totalH += tagH
        }

        val accentBarW = if (isTelemetryStyle || isPixelStyle) 5f * scale else 3.5f * scale
        val bmpW = (contentW + padH * 2f + accentBarW + 10f * scale).toInt().coerceIn(64, key.surfaceW)
        val bmpH = totalH.toInt().coerceIn(48, key.surfaceH)

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            val cornerRadius = if (isPixelStyle) 4f * scale else 14f * scale
            val plateRect = RectF(1f, 1f, bmpW - 1f, bmpH - 1f)

            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = plateFillColor
            }
            canvas.drawRoundRect(plateRect, cornerRadius, cornerRadius, fillPaint)

            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.5f * scale
                color = plateStrokeColor
            }
            canvas.drawRoundRect(plateRect, cornerRadius, cornerRadius, strokePaint)

            // Subtle vertical accent bar on left edge of instrument plate
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = accentArgb
            }
            val barLeft = padH * 0.55f
            val barTop = padV * 0.9f
            val barBottom = bmpH - padV * 0.9f
            canvas.drawRoundRect(
                RectF(barLeft, barTop, barLeft + accentBarW, barBottom),
                accentBarW * 0.5f,
                accentBarW * 0.5f,
                barPaint,
            )

            val textX = barLeft + accentBarW + 12f * scale
            var cursorY = padV

            if (showTime) {
                canvas.drawText(key.minuteText, textX, cursorY - timeFm.ascent, timePaint)
                cursorY += timeH + lineGap
            }
            if (metaLine.isNotEmpty()) {
                canvas.drawText(metaLine, textX, cursorY - metaFm.ascent, metaPaint)
                cursorY += metaH + lineGap
            }
            if (tagLine.isNotEmpty()) {
                val dotR = 3.5f * scale
                val dotCx = textX + dotR
                val dotCy = cursorY + tagH * 0.52f
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = if (key.plugged) accentArgb else 0xFF3FB998.toInt()
                }
                canvas.drawCircle(dotCx, dotCy, dotR, dotPaint)
                canvas.drawText(tagLine, textX + dotR * 2f + 7f * scale, cursorY - tagFm.ascent, tagPaint)
            }

            uploadBitmapToGl(bitmap)
            texWidth = bmpW
            texHeight = bmpH
        } finally {
            bitmap.recycle()
        }
    }

    private fun uploadBitmapToGl(bitmap: Bitmap) {
        if (textureId == 0) {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            textureId = ids[0]
        }
        if (textureId == 0) return

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    fun invalidate() {
        lastKey = null
    }

    fun release() {
        if (textureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(textureId), 0)
            textureId = 0
        }
        if (vboId != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(vboId), 0)
            vboId = 0
        }
        if (vaoId != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
            vaoId = 0
        }
        program?.release()
        program = null
        lastKey = null
        texWidth = 0
        texHeight = 0
    }

    companion object {
        private const val SAFE_MARGIN_HORIZONTAL_FRAC = 0.036f
        private const val SAFE_MARGIN_TOP_FRAC = 0.056f
        private const val SAFE_MARGIN_BOTTOM_FRAC = 0.082f

        private val DEFAULT_ITEMS = listOf("time", "date", "battery", "tag")
        private val DAY_NAMES = arrayOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")
        private val MONTH_NAMES = arrayOf(
            "JAN", "FEB", "MAR", "APR", "MAY", "JUN",
            "JUL", "AUG", "SEP", "OCT", "NOV", "DEC",
        )

        private val OVERLAY_VERT_SRC = """
            #version 300 es
            precision highp float;
            layout(location = 0) in vec2 aPos;
            uniform vec4 uRectNdc;
            out vec2 vQuadUv;
            void main() {
                vQuadUv = aPos;
                vec2 ndc = uRectNdc.xy + aPos * uRectNdc.zw;
                gl_Position = vec4(ndc, 0.0, 1.0);
            }
        """.trimIndent()

        private val OVERLAY_FRAG_SRC = """
            #version 300 es
            precision highp float;
            in vec2 vQuadUv;
            out vec4 fragColor;
            uniform sampler2D uTex;
            void main() {
                fragColor = texture(uTex, vec2(vQuadUv.x, 1.0 - vQuadUv.y));
            }
        """.trimIndent()
    }
}
