package local.y700.livetheme.ui

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import local.y700.livetheme.core.ArtworkEntry
import local.y700.livetheme.core.EndpointSpec
import local.y700.livetheme.core.GradeOverride
import local.y700.livetheme.core.MonetPaletteDeriver
import local.y700.livetheme.core.PackParser
import local.y700.livetheme.core.ResolvedEndpoint
import local.y700.livetheme.core.RuleEngine
import local.y700.livetheme.core.ThemePack
import local.y700.livetheme.core.ThemeVariant
import local.y700.livetheme.data.BridgeClient
import local.y700.livetheme.data.PackRepository
import local.y700.livetheme.data.StateStore
import local.y700.livetheme.service.ClockAlarmTicker
import local.y700.livetheme.service.Y700LiveWallpaperService
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Native programmatic dark-instrument dual-pane cockpit for Y700 Live Theme (v1.2.0).
 * Implements the Stitch DESIGN.md obsidian-slate design system and Option 1 split-pane
 * architecture (4:8 landscape / stacked portrait) with zero AndroidX dependencies.
 */
class SwitcherActivity : Activity() {

    private lateinit var repo: PackRepository
    private lateinit var stateStore: StateStore
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var rootScroll: ScrollView
    private lateinit var pluggedBadge: LinearLayout
    private lateinit var pluggedBadgeDot: View
    private lateinit var pluggedBadgeText: TextView
    private lateinit var ecoBadgeText: TextView
    private lateinit var telemetryPrimaryText: TextView
    private lateinit var telemetrySecondaryText: TextView
    private lateinit var syncButton: Button

    private lateinit var profileListContainer: LinearLayout
    private lateinit var holdStatusRow: LinearLayout
    private lateinit var holdStatusText: TextView
    private lateinit var hudSwitch: Switch
    private lateinit var shadowSwitch: Switch

    private lateinit var satValueText: TextView
    private lateinit var expValueText: TextView
    private lateinit var tempValueText: TextView
    private lateinit var satSeekBar: SeekBar
    private lateinit var expSeekBar: SeekBar
    private lateinit var tempSeekBar: SeekBar

    private lateinit var monetStyleBadge: TextView
    private val monetSwatchViews = ArrayList<View>(5)
    private lateinit var monetStageStrip: LinearLayout
    private lateinit var monetHudPillText: TextView
    private val monetPreviewIcons = ArrayList<MonetLineIconView>(4)
    private lateinit var diagnosticsLeftText: TextView
    private lateinit var diagnosticsRightText: TextView

    private lateinit var packsCountBadge: TextView
    private lateinit var packsMatrixContainer: LinearLayout
    private lateinit var artworksHeaderTitle: TextView
    private lateinit var artworksSelectionBadge: TextView
    private lateinit var artworksGridContainer: LinearLayout

    private var lastWideCockpit: Boolean = false
    private var syncing = false
    private var suppressSwitchCallbacks = false
    private var suppressSeekCallbacks = false

    private val telemetryTicker = object : Runnable {
        override fun run() {
            refreshTelemetryViews()
            mainHandler.postDelayed(this, TELEMETRY_REFRESH_MS)
        }
    }

    private val stateListener = object : StateStore.Listener {
        override fun onStateChanged(command: StateStore.SwitchCommand?) {
            mainHandler.post {
                refreshTelemetryViews()
                refreshControlsAndPacks()
            }
        }

        override fun onPacksReloaded() {
            mainHandler.post {
                refreshTelemetryViews()
                refreshControlsAndPacks()
            }
        }

        override fun onTelemetryUpdated(snapshot: StateStore.TelemetrySnapshot) {
            mainHandler.post {
                refreshTelemetryViews()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repo = PackRepository.get(applicationContext)
        stateStore = StateStore.get(applicationContext)
        stateStore.ensureInitialEndpoint(repo, ClockAlarmTicker.currentMinuteOfDay())

        configureSystemBars()
        lastWideCockpit = isWideCockpit()
        buildUi(lastWideCockpit)
        refreshTelemetryViews()
        refreshControlsAndPacks()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val wideNow = isWideCockpit()
        if (wideNow != lastWideCockpit) {
            lastWideCockpit = wideNow
            buildUi(wideNow)
            refreshTelemetryViews()
            refreshControlsAndPacks()
        }
    }

    override fun onResume() {
        super.onResume()
        stateStore.addListener(stateListener)
        refreshTelemetryViews()
        refreshControlsAndPacks()
        mainHandler.removeCallbacks(telemetryTicker)
        mainHandler.postDelayed(telemetryTicker, TELEMETRY_REFRESH_MS)
    }

    override fun onPause() {
        super.onPause()
        stateStore.removeListener(stateListener)
        mainHandler.removeCallbacks(telemetryTicker)
    }

    private fun isWideCockpit(): Boolean {
        val cfg = resources.configuration
        return cfg.screenWidthDp >= 720 && cfg.screenWidthDp > cfg.screenHeightDp
    }

    private fun configureSystemBars() {
        window.decorView.setBackgroundColor(COLOR_BG)
        window.insetsController?.setSystemBarsAppearance(
            0,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
    }

    private fun buildUi(wide: Boolean) {
        monetSwatchViews.clear()
        monetPreviewIcons.clear()

        rootScroll = ScrollView(this).apply {
            setBackgroundColor(COLOR_BG)
            isFillViewport = true
            clipToPadding = false
        }

        val pageRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setPadding(dp(12), dp(10), dp(12), dp(12))
        }

        rootScroll.setOnApplyWindowInsetsListener { v, insets ->
            val sys = insets.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(sys.left, sys.top, sys.right, sys.bottom)
            insets
        }

        pageRoot.addView(buildHeaderBar(wide))
        pageRoot.addView(verticalGap(8))

        val cockpitContainer = LinearLayout(this).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            isBaselineAligned = false
        }

        val leftColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = if (wide) {
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 4f).apply {
                    marginEnd = dp(8)
                }
            } else {
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    bottomMargin = dp(10)
                }
            }
        }
        leftColumn.addView(buildScheduleCard())
        leftColumn.addView(verticalGap(8))
        leftColumn.addView(buildGradeCard())
        leftColumn.addView(verticalGap(8))
        leftColumn.addView(buildMonetPreviewCard())

        val rightColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = if (wide) {
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 8f)
            } else {
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
        }
        rightColumn.addView(buildPacksMatrixCard())
        rightColumn.addView(verticalGap(8))
        rightColumn.addView(buildArtworksMatrixCard())

        cockpitContainer.addView(leftColumn)
        cockpitContainer.addView(rightColumn)

        pageRoot.addView(cockpitContainer)
        rootScroll.addView(pageRoot)
        setContentView(rootScroll)
    }

    private fun buildHeaderBar(wide: Boolean): View {
        val bar = LinearLayout(this).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = if (wide) Gravity.CENTER_VERTICAL else Gravity.START
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = makeRoundedBg(COLOR_CARD, COLOR_BORDER, radiusDp = 12, strokeDp = 1)
        }

        val leftCluster = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = if (wide) {
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(10)
                }
            } else {
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    bottomMargin = dp(8)
                }
            }
        }

        val brandIcon = BrandCubeIconView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                marginEnd = dp(7)
            }
        }

        val titleText = TextView(this).apply {
            text = "Y700 LIVE THEME"
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.04f
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = dp(10)
            }
        }

        pluggedBadgeDot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(6), dp(6)).apply {
                marginEnd = dp(5)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(COLOR_SUCCESS_DOT)
            }
        }

        pluggedBadgeText = TextView(this).apply {
            text = "PLUGGED · 60/60 FPS"
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            maxLines = 1
        }

        pluggedBadge = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(4), dp(9), dp(4))
            background = makeRoundedBg(COLOR_SUCCESS_BG, 0, radiusDp = 999, strokeDp = 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = dp(6)
            }
            addView(pluggedBadgeDot)
            addView(pluggedBadgeText)
        }

        ecoBadgeText = TextView(this).apply {
            text = "ECO · 0 FPS"
            setTextColor(COLOR_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            maxLines = 1
            setPadding(dp(9), dp(4), dp(9), dp(4))
            background = makeRoundedBg(COLOR_SURFACE_HIGHEST, COLOR_BORDER, radiusDp = 999, strokeDp = 1)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = dp(10)
            }
        }

        val readoutStack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        telemetryPrimaryText = TextView(this).apply {
            setTextColor(COLOR_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        telemetrySecondaryText = TextView(this).apply {
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.MONOSPACE
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        }

        readoutStack.addView(telemetryPrimaryText)
        readoutStack.addView(telemetrySecondaryText)

        leftCluster.addView(brandIcon)
        leftCluster.addView(titleText)
        leftCluster.addView(pluggedBadge)
        leftCluster.addView(ecoBadgeText)
        if (wide) {
            leftCluster.addView(readoutStack)
        }

        bar.addView(leftCluster)
        if (!wide) {
            readoutStack.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(8)
            }
            bar.addView(readoutStack)
        }

        val actionsGroup: ViewGroup = if (wide) {
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
        } else {
            FlowWrapLayout(this, horizontalGapPx = dp(6), verticalGapPx = dp(6))
        }

        val setWallpaperBtn = makeActionButton("设为动态壁纸", accent = true) {
            launchLiveWallpaperPicker()
        }
        syncButton = makeActionButton("同步本地画师包", accent = false) {
            triggerBridgeSync()
        }
        val nextThemeBtn = makeActionButton("下一风格", accent = false) {
            val next = stateStore.cycleNextTheme(repo, ClockAlarmTicker.currentMinuteOfDay())
            if (next != null) {
                val ep = repo.resolve(next, stateStore.gradeOverride)
                Toast.makeText(this, "已切换：${ep.packName} · ${ep.variantLabel}", Toast.LENGTH_SHORT).show()
            }
        }
        val nextArtworkBtn = makeActionButton("下一原画", accent = false) {
            val next = stateStore.cycleNextArtwork(repo)
            if (next != null) {
                val ep = repo.resolve(next, stateStore.gradeOverride)
                val title = ep.artworkTitle.ifEmpty { ep.variantLabel }
                Toast.makeText(this, "已切换原画：$title", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "当前变体无外挂原画可轮换", Toast.LENGTH_SHORT).show()
            }
        }

        val buttons = listOf(setWallpaperBtn, syncButton, nextThemeBtn, nextArtworkBtn)
        for ((idx, btn) in buttons.withIndex()) {
            if (wide && idx > 0) {
                btn.layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    marginStart = dp(6)
                }
            }
            actionsGroup.addView(btn)
        }
        bar.addView(actionsGroup)
        return bar
    }

    private fun buildScheduleCard(): View {
        val card = makeCardLayout()

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val heading = cardHeading("调度策略 (Profile) 与开关").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tag = TextView(this).apply {
            text = "CAUSAL SCHED"
            setTextColor(COLOR_TERTIARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.06f
        }
        headerRow.addView(heading)
        headerRow.addView(tag)
        card.addView(headerRow)
        card.addView(verticalGap(6))

        holdStatusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(5), dp(7), dp(5))
            background = makeRoundedBg(COLOR_SURFACE_HIGH, COLOR_SECONDARY, radiusDp = 8, strokeDp = 1)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(6)
            }
            visibility = View.GONE
        }
        holdStatusText = TextView(this).apply {
            setTextColor(COLOR_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
        }
        val clearHoldBtn = TextView(this).apply {
            text = "恢复定时"
            setTextColor(COLOR_ON_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = makeRoundedBg(COLOR_SECONDARY, 0, radiusDp = 6, strokeDp = 0)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                stateStore.clearManualHold()
                Toast.makeText(this@SwitcherActivity, "已恢复定时规则调度", Toast.LENGTH_SHORT).show()
            }
        }
        holdStatusRow.addView(holdStatusText)
        holdStatusRow.addView(clearHoldBtn)
        card.addView(holdStatusRow)

        profileListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        card.addView(profileListContainer)

        card.addView(verticalGap(6))
        card.addView(dividerLine())
        card.addView(verticalGap(4))

        hudSwitch = makeInstrumentSwitch("桌面信息叠层 (HUD 时钟 / 电量 / 模式)") { checked ->
            if (!suppressSwitchCallbacks) {
                stateStore.setHudEnabled(checked)
            }
        }
        shadowSwitch = makeInstrumentSwitch("00:00 影时间覆写（像素天台午夜彩蛋）") { checked ->
            if (!suppressSwitchCallbacks) {
                stateStore.setShadowHourOverride(if (checked) true else null)
            }
        }
        card.addView(hudSwitch)
        card.addView(shadowSwitch)
        return card
    }

    private fun buildGradeCard(): View {
        val card = makeCardLayout()

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val heading = cardHeading("实时调色微调覆写").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val resetBtn = TextView(this).apply {
            text = "重置调色"
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(9), dp(4), dp(9), dp(4))
            background = makeRoundedBg(COLOR_SURFACE_HIGH, COLOR_BORDER, radiusDp = 6, strokeDp = 1)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                stateStore.updateGradeOverride(GradeOverride())
            }
        }
        headerRow.addView(heading)
        headerRow.addView(resetBtn)
        card.addView(headerRow)
        card.addView(verticalGap(6))

        val satRow = buildSeekRow("饱和度 ΔSat", 100, COLOR_PRIMARY) { progress ->
            val delta = (progress - 50) / 100.0f
            satValueText.text = formatSigned(delta)
            if (!suppressSeekCallbacks) {
                stateStore.updateGradeOverride(stateStore.gradeOverride.copy(saturationDelta = delta))
            }
        }
        satValueText = satRow.valueText
        satSeekBar = satRow.seekBar
        card.addView(satRow.container)
        card.addView(verticalGap(4))

        val expRow = buildSeekRow("曝光度 ΔExp", 80, COLOR_TERTIARY) { progress ->
            val delta = (progress - 40) / 100.0f
            expValueText.text = formatSigned(delta)
            if (!suppressSeekCallbacks) {
                stateStore.updateGradeOverride(stateStore.gradeOverride.copy(exposureDelta = delta))
            }
        }
        expValueText = expRow.valueText
        expSeekBar = expRow.seekBar
        card.addView(expRow.container)
        card.addView(verticalGap(4))

        val tempRow = buildSeekRow("色温 ΔTemp", 80, COLOR_SECONDARY) { progress ->
            val delta = (progress - 40) / 100.0f
            tempValueText.text = formatSigned(delta)
            if (!suppressSeekCallbacks) {
                stateStore.updateGradeOverride(stateStore.gradeOverride.copy(temperatureDelta = delta))
            }
        }
        tempValueText = tempRow.valueText
        tempSeekBar = tempRow.seekBar
        card.addView(tempRow.container)
        return card
    }

    private fun buildMonetPreviewCard(): View {
        val card = makeCardLayout()

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val heading = cardHeading("莫奈色系与桌面联动预览").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        monetStyleBadge = TextView(this).apply {
            text = "EXPRESSIVE · ColorSpec 2026"
            setTextColor(COLOR_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(dp(7), dp(3), dp(7), dp(3))
            background = makeRoundedBg(COLOR_PRIMARY_TINT, COLOR_PRIMARY, radiusDp = 5, strokeDp = 1)
            maxLines = 1
        }
        headerRow.addView(heading)
        headerRow.addView(monetStyleBadge)
        card.addView(headerRow)
        card.addView(verticalGap(7))

        val swatchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        val labels = listOf("Seed", "Primary", "Secondary", "Tertiary", "Surface")
        for ((idx, label) in labels.withIndex()) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = dp(4)
                }
            }
            val swatch = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(16))
                background = makeRoundedBg(COLOR_SURFACE_HIGH, COLOR_BORDER, radiusDp = 4, strokeDp = 1)
            }
            val caption = TextView(this).apply {
                text = label
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                typeface = Typeface.MONOSPACE
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, dp(3), 0, 0)
            }
            monetSwatchViews.add(swatch)
            col.addView(swatch)
            col.addView(caption)
            swatchRow.addView(col)
        }
        card.addView(swatchRow)
        card.addView(verticalGap(7))

        monetStageStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(8), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            background = makeRoundedBg(COLOR_SURFACE_LOW, COLOR_BORDER, radiusDp = 8, strokeDp = 1)
        }

        val hudPillBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), dp(5), dp(7), dp(5))
            background = makeRoundedBg(0xE60E0D15.toInt(), COLOR_BORDER, radiusDp = 5, strokeDp = 1)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }
        monetHudPillText = TextView(this).apply {
            text = "13:58 · CHG 60% · GAL // TWILIGHT · 60FPS"
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            typeface = Typeface.MONOSPACE
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        hudPillBox.addView(monetHudPillText)
        monetStageStrip.addView(hudPillBox)

        val iconsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconKinds = intArrayOf(
            MonetLineIconView.ICON_HOME,
            MonetLineIconView.ICON_BROWSER,
            MonetLineIconView.ICON_GALLERY,
            MonetLineIconView.ICON_SETTINGS,
        )
        for ((idx, kind) in iconKinds.withIndex()) {
            val iconView = MonetLineIconView(this, kind).apply {
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply {
                    if (idx > 0) marginStart = dp(4)
                }
            }
            monetPreviewIcons.add(iconView)
            iconsRow.addView(iconView)
        }
        monetStageStrip.addView(iconsRow)
        card.addView(monetStageStrip)

        card.addView(verticalGap(6))
        card.addView(dividerLine())
        card.addView(verticalGap(5))

        val diagRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setOnClickListener { showDiagnosticsToast() }
        }
        diagnosticsLeftText = TextView(this).apply {
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            typeface = Typeface.MONOSPACE
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
        }
        diagnosticsRightText = TextView(this).apply {
            setTextColor(COLOR_TERTIARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            typeface = Typeface.MONOSPACE
            maxLines = 1
        }
        diagRow.addView(diagnosticsLeftText)
        diagRow.addView(diagnosticsRightText)
        card.addView(diagRow)
        return card
    }

    private fun buildPacksMatrixCard(): View {
        val card = makeCardLayout()

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val heading = cardHeading("5 大主题引擎包与变体矩阵").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        packsCountBadge = TextView(this).apply {
            text = "5 PACKS LOADED"
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.MONOSPACE
        }
        headerRow.addView(heading)
        headerRow.addView(packsCountBadge)
        card.addView(headerRow)
        card.addView(verticalGap(7))

        packsMatrixContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        card.addView(packsMatrixContainer)
        return card
    }

    private fun buildArtworksMatrixCard(): View {
        val card = makeCardLayout()

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        artworksHeaderTitle = cardHeading("画廊原画矩阵 (9 幅本地同步)").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        artworksSelectionBadge = TextView(this).apply {
            text = "01 / 09 SELECTED"
            setTextColor(COLOR_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        headerRow.addView(artworksHeaderTitle)
        headerRow.addView(artworksSelectionBadge)
        card.addView(headerRow)
        card.addView(verticalGap(7))

        artworksGridContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        card.addView(artworksGridContainer)
        return card
    }

    private fun refreshTelemetryViews() {
        val snap = stateStore.telemetry
        val resolved = repo.resolve(stateStore.currentEndpoint, stateStore.gradeOverride)

        pluggedBadgeText.text = "PLUGGED · ${snap.measuredFps}/${snap.targetFps} FPS"
        if (snap.plugged) {
            pluggedBadge.alpha = 1f
            pluggedBadge.background = makeRoundedBg(COLOR_SUCCESS_BG, 0, radiusDp = 999, strokeDp = 0)
            pluggedBadgeDot.visibility = View.VISIBLE
            ecoBadgeText.alpha = 0.55f
            ecoBadgeText.background = makeRoundedBg(COLOR_SURFACE_HIGHEST, COLOR_BORDER, radiusDp = 999, strokeDp = 1)
            ecoBadgeText.setTextColor(COLOR_SECONDARY)
        } else {
            pluggedBadge.alpha = 0.45f
            pluggedBadge.background = makeRoundedBg(COLOR_SURFACE_HIGHEST, COLOR_BORDER, radiusDp = 999, strokeDp = 1)
            pluggedBadgeDot.visibility = View.GONE
            ecoBadgeText.alpha = 1f
            ecoBadgeText.background = makeRoundedBg(COLOR_SECONDARY_TINT, COLOR_SECONDARY, radiusDp = 999, strokeDp = 1)
            ecoBadgeText.setTextColor(COLOR_SECONDARY)
        }

        val artSegment = if (resolved.artworkTitle.isNotEmpty()) " / ${resolved.artworkTitle}" else ""
        telemetryPrimaryText.text = "ACTIVE  ${resolved.packName} · ${resolved.variantLabel}$artSegment"

        val visText = if (snap.visible) "VISIBLE" else "HIDDEN"
        telemetrySecondaryText.text =
            "PWR ${if (snap.plugged) "AC/USB" else "BAT"} ${snap.batteryPct}%  ·  $visText  ·  " +
                "FRAMES ${snap.framesRenderedTotal}  ·  BRIDGE ${snap.bridgeSyncNote}"

        updateMonetPreviewCard(resolved, snap)
    }

    private fun updateMonetPreviewCard(
        resolved: ResolvedEndpoint,
        snap: StateStore.TelemetrySnapshot,
    ) {
        val derived = MonetPaletteDeriver.derive(resolved.monet, resolved.colors)
        monetStyleBadge.text = "${resolved.monet.style} · ColorSpec 2026"

        val swatchColors = intArrayOf(
            derived.seedArgb,
            derived.primaryArgb,
            derived.secondaryArgb,
            derived.tertiaryArgb,
            derived.surfaceArgb,
        )
        for (i in 0 until min(monetSwatchViews.size, swatchColors.size)) {
            monetSwatchViews[i].background = makeRoundedBg(
                fillColor = swatchColors[i],
                strokeColor = COLOR_BORDER,
                radiusDp = 4,
                strokeDp = 1,
            )
        }

        val gradEnd = PackParser.hexToArgbInt(resolved.colors.secondary, derived.secondaryArgb)
        monetStageStrip.background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(derived.surfaceArgb, derived.seedArgb, gradEnd),
        ).apply {
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), COLOR_BORDER)
        }

        val cal = Calendar.getInstance()
        val timeText = String.format(
            Locale.US,
            "%02d:%02d",
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
        )
        val pwrPrefix = if (snap.plugged) "CHG" else "BAT"
        val modeTag = shortHudModeTag(resolved, snap)
        monetHudPillText.text = "$timeText · $pwrPrefix ${snap.batteryPct}% · $modeTag"

        for (icon in monetPreviewIcons) {
            icon.setPalette(derived.iconBgArgb, derived.iconStrokeArgb)
        }
    }

    private fun shortHudModeTag(
        resolved: ResolvedEndpoint,
        snap: StateStore.TelemetrySnapshot,
    ): String {
        val packShort = when (resolved.packId) {
            "gallery" -> "GAL"
            "telemetry" -> "OSC"
            "riso" -> "RISO"
            "tactical" -> "TAC"
            "pixel" -> "PIXEL"
            else -> resolved.packId.take(4).uppercase(Locale.US)
        }
        val varUpper = resolved.variantId.uppercase(Locale.US)
        return if (snap.plugged) {
            "$packShort // $varUpper · ${snap.targetFps}FPS"
        } else {
            "ECO // STATIC · 0FPS"
        }
    }

    private fun refreshControlsAndPacks() {
        val currentSpec = stateStore.currentEndpoint
        val currentProfileId = stateStore.profileId
        val wide = isWideCockpit()

        // 1. Profile selectable radio rows
        profileListContainer.removeAllViews()
        for ((idx, profile) in repo.profiles.withIndex()) {
            val selected = profile.id == currentProfileId
            val row = buildProfileRadioRow(profile.name, selected) {
                stateStore.setProfile(profile.id)
                refreshControlsAndPacks()
            }
            if (idx > 0) {
                profileListContainer.addView(verticalGap(5))
            }
            profileListContainer.addView(row)
        }

        // 2. Manual hold amber banner
        val holdId = stateStore.manualHoldForRuleId
        if (!holdId.isNullOrBlank()) {
            holdStatusRow.visibility = View.VISIBLE
            holdStatusText.text = "手动锁定中（至下一条规则：$holdId）"
        } else {
            holdStatusRow.visibility = View.GONE
        }

        // 3. Switches
        suppressSwitchCallbacks = true
        hudSwitch.isChecked = stateStore.hudEnabled
        shadowSwitch.isChecked = stateStore.shadowHourOverride == true
        suppressSwitchCallbacks = false

        // 4. Grade sliders
        val g = stateStore.gradeOverride
        suppressSeekCallbacks = true
        satSeekBar.progress = ((g.saturationDelta * 100f).roundToInt() + 50).coerceIn(0, 100)
        expSeekBar.progress = ((g.exposureDelta * 100f).roundToInt() + 40).coerceIn(0, 80)
        tempSeekBar.progress = ((g.temperatureDelta * 100f).roundToInt() + 40).coerceIn(0, 80)
        satValueText.text = formatSigned(g.saturationDelta)
        expValueText.text = formatSigned(g.exposureDelta)
        tempValueText.text = formatSigned(g.temperatureDelta)
        suppressSeekCallbacks = false

        // 5. Right top: 5-column (or 2-column in portrait) Theme Pack matrix
        packsCountBadge.text = "${repo.packs.size} PACKS LOADED"
        packsMatrixContainer.removeAllViews()
        val packCols = if (wide) 5 else 2
        val packChunks = repo.packs.chunked(packCols)
        for ((rowIdx, chunk) in packChunks.withIndex()) {
            if (rowIdx > 0) {
                packsMatrixContainer.addView(verticalGap(6))
            }
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                isBaselineAligned = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            for (c in 0 until packCols) {
                val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (c > 0) marginStart = dp(6)
                }
                if (c < chunk.size) {
                    val tile = buildCockpitPackTile(chunk[c], currentSpec)
                    tile.layoutParams = lp
                    rowLayout.addView(tile)
                } else {
                    val spacer = View(this).apply { layoutParams = lp }
                    rowLayout.addView(spacer)
                }
            }
            packsMatrixContainer.addView(rowLayout)
        }

        // 6. Right bottom: Gallery 3x3 artworks matrix
        val allArtworks = ArrayList<Triple<ThemePack, ThemeVariant, ArtworkEntry>>()
        for (pack in repo.packs) {
            for (variant in pack.variants.values) {
                for (art in variant.artworks) {
                    allArtworks.add(Triple(pack, variant, art))
                }
            }
        }
        artworksHeaderTitle.text = "画廊原画矩阵 (${allArtworks.size} 幅本地同步)"
        artworksGridContainer.removeAllViews()

        if (allArtworks.isEmpty()) {
            artworksSelectionBadge.text = "00 / 00 SYNC NEEDED"
            val emptyNote = TextView(this).apply {
                text = "当前为内置程序化画廊兜底态。点击右上角「同步本地画师包」拉取本地原画池。"
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setPadding(dp(10), dp(14), dp(10), dp(14))
                background = makeRoundedBg(COLOR_SURFACE_LOW, COLOR_BORDER, radiusDp = 8, strokeDp = 1)
            }
            artworksGridContainer.addView(emptyNote)
        } else {
            var activeIndexOneBased = 0
            for ((idx, triple) in allArtworks.withIndex()) {
                val (pack, variant, art) = triple
                val selected = currentSpec.packId == pack.id &&
                    currentSpec.variantId == variant.id &&
                    (currentSpec.artworkId == art.id ||
                        (currentSpec.artworkId.isEmpty() && variant.artworks.firstOrNull()?.id == art.id))
                if (selected) {
                    activeIndexOneBased = idx + 1
                    break
                }
            }
            artworksSelectionBadge.text = if (activeIndexOneBased > 0) {
                String.format(Locale.US, "%02d / %02d SELECTED", activeIndexOneBased, allArtworks.size)
            } else {
                String.format(Locale.US, "TAP · %02d ARTWORKS", allArtworks.size)
            }

            val artCols = if (wide) 3 else 2
            val artRows = allArtworks.withIndex().toList().chunked(artCols)
            for ((rIdx, rowItems) in artRows.withIndex()) {
                if (rIdx > 0) {
                    artworksGridContainer.addView(verticalGap(6))
                }
                val rowLayout = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    isBaselineAligned = false
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
                }
                for (c in 0 until artCols) {
                    val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (c > 0) marginStart = dp(6)
                    }
                    if (c < rowItems.size) {
                        val indexed = rowItems[c]
                        val (pack, variant, art) = indexed.value
                        val selected = (indexed.index + 1) == activeIndexOneBased
                        val tile = buildArtworkTile(pack, variant, art, indexed.index + 1, selected)
                        tile.layoutParams = lp
                        rowLayout.addView(tile)
                    } else {
                        val spacer = View(this).apply { layoutParams = lp }
                        rowLayout.addView(spacer)
                    }
                }
                artworksGridContainer.addView(rowLayout)
            }
        }

        // 7. Diagnostics footer inside Card 3
        val totalArtworks = allArtworks.size
        val extraSlots = (repo.packs.size - 5).coerceAtLeast(0)
        if (repo.packErrors.isEmpty()) {
            diagnosticsLeftText.setTextColor(COLOR_TEXT_SECONDARY)
            diagnosticsLeftText.text = "校验 OK · ${repo.packs.size} 包 / $totalArtworks 原画"
        } else {
            diagnosticsLeftText.setTextColor(COLOR_ERROR)
            diagnosticsLeftText.text = "发现 ${repo.packErrors.size} 项包异常（点击查看）"
        }
        diagnosticsRightText.text = if (extraSlots > 0) {
            "ColorBlendr 就绪 · Slot 6+ 已挂载($extraSlots)"
        } else {
            "ColorBlendr 就绪 · Slot 6+ 空闲"
        }

        val resolved = repo.resolve(currentSpec, stateStore.gradeOverride)
        updateMonetPreviewCard(resolved, stateStore.telemetry)
    }

    private fun buildProfileRadioRow(
        label: String,
        selected: Boolean,
        onClick: () -> Unit,
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = makeRoundedBg(
                fillColor = if (selected) COLOR_SURFACE_HIGHEST else COLOR_SURFACE_LOW,
                strokeColor = if (selected) COLOR_PRIMARY else COLOR_BORDER,
                radiusDp = 8,
                strokeDp = 1,
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

        val text = TextView(this).apply {
            this.text = label
            setTextColor(if (selected) COLOR_TEXT_PRIMARY else COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }

        val radio = RadioRingView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(15), dp(15))
            setChecked(selected)
        }

        row.addView(text)
        row.addView(radio)
        return row
    }

    private fun buildCockpitPackTile(pack: ThemePack, currentSpec: EndpointSpec): View {
        val isActivePack = currentSpec.packId == pack.id
        val firstVariant = pack.variants.values.firstOrNull()
        val isNearest = firstVariant != null &&
            (firstVariant.scene == "pixel_rooftop" || firstVariant.sampling == "nearest")

        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = makeRoundedBg(
                fillColor = if (isActivePack) COLOR_SURFACE_HIGHEST else COLOR_SURFACE_LOW,
                strokeColor = if (isActivePack) COLOR_PRIMARY else COLOR_BORDER,
                radiusDp = 10,
                strokeDp = if (isActivePack) 2 else 1,
            )
            isClickable = true
            isFocusable = true
            setOnClickListener {
                if (firstVariant != null) {
                    selectManualTarget(
                        EndpointSpec(
                            packId = pack.id,
                            variantId = firstVariant.id,
                            artworkId = firstVariant.artworks.firstOrNull()?.id ?: "",
                        ),
                    )
                }
            }
        }

        val motif = PackMotifView(this, pack.id, firstVariant).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(38),
            )
        }
        tile.addView(motif)
        tile.addView(verticalGap(6))

        val title = TextView(this).apply {
            text = "${pack.name} [${pack.id}]"
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        tile.addView(title)

        if (isNearest && firstVariant != null) {
            val badge = TextView(this).apply {
                text = "NEAREST ${firstVariant.logicalSize.first}×${firstVariant.logicalSize.second}"
                setTextColor(COLOR_TERTIARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                setPadding(dp(5), dp(2), dp(5), dp(2))
                background = makeRoundedBg(COLOR_SURFACE_HIGHEST, COLOR_BORDER, radiusDp = 4, strokeDp = 1)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = dp(4)
                }
            }
            tile.addView(badge)
        }

        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        tile.addView(spacer)
        tile.addView(verticalGap(6))

        val variantFlow = FlowWrapLayout(this, horizontalGapPx = dp(4), verticalGapPx = dp(4))
        for (variant in pack.variants.values) {
            val selected = isActivePack && currentSpec.variantId == variant.id
            variantFlow.addView(buildVariantPill(pack, variant, selected))
        }
        tile.addView(variantFlow)
        return tile
    }

    private fun buildVariantPill(
        pack: ThemePack,
        variant: ThemeVariant,
        selected: Boolean,
    ): View {
        return TextView(this).apply {
            text = variant.label
            setTextColor(if (selected) COLOR_PRIMARY else COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.create(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
            setPadding(dp(6), dp(3), dp(6), dp(3))
            background = makeRoundedBg(
                fillColor = if (selected) COLOR_PRIMARY_TINT else COLOR_CARD,
                strokeColor = if (selected) COLOR_PRIMARY else COLOR_BORDER,
                radiusDp = 5,
                strokeDp = 1,
            )
            isClickable = true
            isFocusable = true
            setOnClickListener {
                selectManualTarget(
                    EndpointSpec(
                        packId = pack.id,
                        variantId = variant.id,
                        artworkId = variant.artworks.firstOrNull()?.id ?: "",
                    ),
                )
            }
        }
    }

    private fun buildArtworkTile(
        pack: ThemePack,
        variant: ThemeVariant,
        art: ArtworkEntry,
        indexOneBased: Int,
        selected: Boolean,
    ): View {
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), dp(7), dp(8), dp(7))
            background = makeRoundedBg(
                fillColor = if (selected) COLOR_SURFACE_HIGHEST else COLOR_SURFACE_LOW,
                strokeColor = if (selected) COLOR_PRIMARY else COLOR_BORDER,
                radiusDp = 8,
                strokeDp = if (selected) 2 else 1,
            )
            isClickable = true
            isFocusable = true
            setOnClickListener {
                selectManualTarget(
                    EndpointSpec(
                        packId = pack.id,
                        variantId = variant.id,
                        artworkId = art.id,
                    ),
                )
            }
        }

        val fallbackStart = PackParser.hexToArgbInt(art.colors.primary, COLOR_PRIMARY)
        val fallbackMid = PackParser.hexToArgbInt(art.colors.secondary, COLOR_SECONDARY)
        val fallbackEnd = PackParser.hexToArgbInt(art.colors.tertiary, COLOR_SURFACE_HIGHEST)

        val thumb = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(50), dp(36)).apply {
                marginEnd = dp(8)
            }
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(fallbackStart, fallbackMid, fallbackEnd),
            ).apply {
                cornerRadius = dp(5).toFloat()
            }
            outlineProvider = RoundedOutlineProvider(dp(5).toFloat())
            clipToOutline = true
        }
        bindArtworkThumbnailAsync(thumb, pack.rootDir, art.file)

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val titleView = TextView(this).apply {
            text = art.title
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        val subView = TextView(this).apply {
            text = if (selected) {
                "ACTIVE · ${variant.label}"
            } else {
                String.format(Locale.US, "%s · %02d", variant.label, indexOneBased)
            }
            setTextColor(if (selected) COLOR_PRIMARY else COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            typeface = Typeface.MONOSPACE
            maxLines = 1
            setPadding(0, dp(2), 0, 0)
        }

        textCol.addView(titleView)
        textCol.addView(subView)
        tile.addView(thumb)
        tile.addView(textCol)
        return tile
    }

    private fun bindArtworkThumbnailAsync(imageView: ImageView, rootDir: File?, relPath: String) {
        if (rootDir == null || relPath.isBlank()) return
        val file = File(rootDir, relPath)
        val cacheKey = file.absolutePath
        imageView.tag = cacheKey

        val cached = THUMB_CACHE.get(cacheKey)
        if (cached != null && !cached.isRecycled) {
            imageView.setImageBitmap(cached)
            return
        }

        THUMB_EXECUTOR.execute {
            if (!file.isFile) return@execute
            val bmp = runCatching {
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = 32
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                BitmapFactory.decodeFile(file.absolutePath, opts)
            }.getOrNull() ?: return@execute

            THUMB_CACHE.put(cacheKey, bmp)
            mainHandler.post {
                if (imageView.tag == cacheKey && !isDestroyed) {
                    imageView.setImageBitmap(bmp)
                }
            }
        }
    }

    private fun showDiagnosticsToast() {
        val extDir = getExternalFilesDir("packs")?.absolutePath ?: "(unavailable)"
        val msg = if (repo.packErrors.isEmpty()) {
            "Slot 6+ 免权限扩展目录：$extDir"
        } else {
            val first = repo.packErrors.entries.first()
            "包异常 ${first.key}: ${first.value}\n目录：$extDir"
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun selectManualTarget(target: EndpointSpec) {
        val profile = repo.getProfileOrDefault(stateStore.profileId)
        val activeRule = RuleEngine.activeRuleAt(
            profile = profile,
            minuteOfDay = ClockAlarmTicker.currentMinuteOfDay(),
            currentActivePack = stateStore.currentEndpoint.packId,
            shadowHourOverride = stateStore.shadowHourOverride,
        )
        stateStore.selectManualEndpoint(
            target = target,
            holdForRuleId = activeRule?.id,
        )
    }

    private fun launchLiveWallpaperPicker() {
        val component = ComponentName(this, Y700LiveWallpaperService::class.java)
        val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
        }
        try {
            startActivity(direct)
        } catch (_: Throwable) {
            try {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            } catch (_: Throwable) {
                Toast.makeText(this, "无法打开系统动态壁纸选择器", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun triggerBridgeSync() {
        if (syncing) return
        syncing = true
        syncButton.isEnabled = false
        syncButton.text = "同步中..."

        val profile = repo.getProfileOrDefault(stateStore.profileId)
        BridgeClient.syncPacksAsync(applicationContext, profile.bridgeUrl) { report ->
            if (report.ok) {
                repo.reload()
                stateStore.markBridgeSyncCompleted(report.message)
                stateStore.notifyPacksReloaded()
            } else {
                stateStore.updateTelemetry { it.copy(bridgeSyncNote = report.message) }
            }
            mainHandler.post {
                syncing = false
                syncButton.isEnabled = true
                syncButton.text = "同步本地画师包"
                refreshTelemetryViews()
                refreshControlsAndPacks()
                Toast.makeText(this, report.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private data class SeekRowHolder(
        val container: LinearLayout,
        val valueText: TextView,
        val seekBar: SeekBar,
    )

    private fun buildSeekRow(
        label: String,
        maxProgress: Int,
        accentColor: Int,
        onProgress: (Int) -> Unit,
    ): SeekRowHolder {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        val labelRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = label
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val value = TextView(this).apply {
            text = "+0.00"
            setTextColor(accentColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        labelRow.addView(title)
        labelRow.addView(value)

        val seek = SeekBar(this).apply {
            max = maxProgress
            progressTintList = ColorStateList.valueOf(accentColor)
            thumbTintList = ColorStateList.valueOf(accentColor)
            progressBackgroundTintList = ColorStateList.valueOf(COLOR_SURFACE_HIGHEST)
            setPadding(dp(8), dp(2), dp(8), dp(2))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    onProgress(progress)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }

        box.addView(labelRow)
        box.addView(seek)
        return SeekRowHolder(box, value, seek)
    }

    private fun makeCardLayout(strokeColor: Int = COLOR_BORDER): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            setPadding(dp(11), dp(9), dp(11), dp(9))
            background = makeRoundedBg(COLOR_CARD, strokeColor, radiusDp = 12, strokeDp = 1)
        }
    }

    private fun makeActionButton(label: String, accent: Boolean, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(if (accent) COLOR_ON_PRIMARY else COLOR_TEXT_PRIMARY)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            minHeight = dp(34)
            minimumHeight = dp(34)
            minWidth = 0
            minimumWidth = 0
            background = makeRoundedBg(
                fillColor = if (accent) COLOR_PRIMARY else COLOR_SURFACE_HIGH,
                strokeColor = if (accent) COLOR_PRIMARY else COLOR_BORDER,
                radiusDp = 8,
                strokeDp = 1,
            )
            setOnClickListener { onClick() }
        }
    }

    private fun makeInstrumentSwitch(label: String, onChecked: (Boolean) -> Unit): Switch {
        return Switch(this).apply {
            text = label
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(0, dp(3), 0, dp(3))
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(COLOR_ON_PRIMARY, COLOR_TEXT_SECONDARY),
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(COLOR_PRIMARY, COLOR_SURFACE_HIGHEST),
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            setOnCheckedChangeListener { _, isChecked -> onChecked(isChecked) }
        }
    }

    private fun cardHeading(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }

    private fun dividerLine(): View {
        return View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
            setBackgroundColor(COLOR_BORDER)
        }
    }

    private fun verticalGap(dpSize: Int): View {
        return View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(dpSize))
        }
    }

    private fun makeRoundedBg(
        fillColor: Int,
        strokeColor: Int,
        radiusDp: Int,
        strokeDp: Int,
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fillColor)
            if (strokeDp > 0) {
                setStroke(dp(strokeDp), strokeColor)
            }
        }
    }

    private fun formatSigned(value: Float): String {
        val prefix = if (value >= 0f) "+" else ""
        return String.format(Locale.US, "%s%.2f", prefix, value)
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).roundToInt()
    }

    private class RoundedOutlineProvider(private val radiusPx: Float) : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }

    /** Geometric cube brand mark matching Stitch Option 1 top-left icon (zero onDraw allocations). */
    private class BrandCubeIconView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = COLOR_PRIMARY
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val path = Path()

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val s = min(w, h).toFloat()
            paint.strokeWidth = (s * 0.09f).coerceAtLeast(2f)
            val cx = w * 0.5f
            val cy = h * 0.5f
            val r = s * 0.42f
            val dx = r * 0.866f
            val dy = r * 0.5f
            path.reset()
            path.moveTo(cx, cy - r)
            path.lineTo(cx + dx, cy - dy)
            path.lineTo(cx + dx, cy + dy)
            path.lineTo(cx, cy + r)
            path.lineTo(cx - dx, cy + dy)
            path.lineTo(cx - dx, cy - dy)
            path.close()
            path.moveTo(cx, cy)
            path.lineTo(cx, cy + r)
            path.moveTo(cx, cy)
            path.lineTo(cx + dx, cy - dy)
            path.moveTo(cx, cy)
            path.lineTo(cx - dx, cy - dy)
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawPath(path, paint)
        }
    }

    /** Crisp radio ring indicator for Profile selection rows (zero onDraw allocations). */
    private class RadioRingView(context: Context) : View(context) {
        private var checked = false
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = COLOR_PRIMARY
        }

        fun setChecked(value: Boolean) {
            checked = value
            ringPaint.color = if (checked) COLOR_PRIMARY else COLOR_TEXT_SECONDARY
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            ringPaint.strokeWidth = (min(w, h) * 0.12f).coerceAtLeast(2f)
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width * 0.5f
            val cy = height * 0.5f
            val r = min(width, height) * 0.42f
            canvas.drawCircle(cx, cy, r, ringPaint)
            if (checked) {
                canvas.drawCircle(cx, cy, r * 0.48f, dotPaint)
            }
        }
    }

    /**
     * Custom vector motif banner for each theme pack matching Stitch Option 1 SVG cards.
     * Pre-allocates all paints, gradients, and paths in onSizeChanged (zero onDraw allocations).
     */
    private class PackMotifView(
        context: Context,
        private val packId: String,
        firstVariant: ThemeVariant?,
    ) : View(context) {

        private val cornerRadiusPx = 5f * context.resources.displayMetrics.density
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val shapePaint1 = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val shapePaint2 = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val shapePaint3 = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val strokePaint1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val strokePaint2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val bounds = RectF()
        private val path1 = Path()
        private val path2 = Path()

        private val fallbackColor1 = PackParser.hexToArgbInt(firstVariant?.colors?.primary ?: "#8A56AC", COLOR_PRIMARY)
        private val fallbackColor2 = PackParser.hexToArgbInt(firstVariant?.colors?.secondary ?: "#FFB95F", COLOR_SECONDARY)
        private val fallbackColor3 = PackParser.hexToArgbInt(firstVariant?.colors?.tertiary ?: "#7BD0FF", COLOR_TERTIARY)

        init {
            outlineProvider = RoundedOutlineProvider(cornerRadiusPx)
            clipToOutline = true
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val fw = w.toFloat()
            val fh = h.toFloat()
            bounds.set(0f, 0f, fw, fh)
            path1.reset()
            path2.reset()

            when (packId) {
                "gallery" -> {
                    bgPaint.shader = LinearGradient(
                        0f, 0f, fw, fh,
                        intArrayOf(0xFF3B1D5E.toInt(), 0xFF9A3B7A.toInt(), 0xFFF59E0B.toInt()),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                    shapePaint1.color = 0xDC1C102B.toInt()
                    shapePaint2.color = 0xE6231336.toInt()
                    shapePaint3.color = 0xDCFDE68A.toInt()
                }
                "telemetry" -> {
                    bgPaint.shader = null
                    bgPaint.color = 0xFF0E141B.toInt()
                    strokePaint1.color = 0xFF38BDF8.toInt()
                    strokePaint1.strokeWidth = (fh * 0.055f).coerceAtLeast(2f)
                    strokePaint2.color = 0xB37C68EE.toInt()
                    strokePaint2.strokeWidth = (fh * 0.04f).coerceAtLeast(1.5f)
                    path1.moveTo(0f, fh * 0.64f)
                    path1.cubicTo(fw * 0.16f, fh * 0.18f, fw * 0.34f, fh * 0.78f, fw * 0.52f, fh * 0.48f)
                    path1.cubicTo(fw * 0.70f, fh * 0.16f, fw * 0.85f, fh * 0.62f, fw, fh * 0.44f)
                    path2.moveTo(0f, fh * 0.78f)
                    path2.cubicTo(fw * 0.22f, fh * 0.46f, fw * 0.45f, fh * 0.84f, fw * 0.70f, fh * 0.60f)
                    path2.cubicTo(fw * 0.85f, fh * 0.48f, fw * 0.94f, fh * 0.72f, fw, fh * 0.74f)
                }
                "riso" -> {
                    bgPaint.shader = null
                    bgPaint.color = 0xFF1F1D2B.toInt()
                    shapePaint1.color = 0xCCFB7185.toInt()
                    shapePaint2.color = 0xB338BDF8.toInt()
                    shapePaint3.color = 0xD9FBBF24.toInt()
                }
                "tactical" -> {
                    bgPaint.shader = null
                    bgPaint.color = 0xFF141619.toInt()
                    strokePaint1.color = 0xFFF59E0B.toInt()
                    strokePaint1.strokeWidth = (fh * 0.05f).coerceAtLeast(2f)
                    strokePaint2.color = 0xFF64748B.toInt()
                    strokePaint2.strokeWidth = (fh * 0.045f).coerceAtLeast(1.5f)
                    path1.moveTo(fw * 0.10f, fh * 0.22f)
                    path1.lineTo(fw * 0.33f, fh * 0.22f)
                    path1.lineTo(fw * 0.38f, fh * 0.36f)
                    path1.lineTo(fw * 0.38f, fh * 0.78f)
                    path1.lineTo(fw * 0.10f, fh * 0.78f)
                    path1.close()
                }
                "pixel" -> {
                    bgPaint.shader = null
                    bgPaint.color = 0xFF18122B.toInt()
                    shapePaint1.color = 0xFF443C68.toInt()
                    shapePaint2.color = 0xFF635985.toInt()
                    shapePaint3.color = 0xFFFBBF24.toInt()
                    strokePaint1.style = Paint.Style.FILL
                    strokePaint1.color = 0xFFE5DEFF.toInt()
                }
                else -> {
                    bgPaint.shader = LinearGradient(
                        0f, 0f, fw, fh,
                        intArrayOf(fallbackColor1, fallbackColor2, fallbackColor3),
                        floatArrayOf(0f, 0.5f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
            }
        }

        override fun onDraw(canvas: Canvas) {
            val fw = width.toFloat()
            val fh = height.toFloat()
            canvas.drawRect(bounds, bgPaint)
            when (packId) {
                "gallery" -> {
                    canvas.drawRect(fw * 0.09f, fh * 0.44f, fw * 0.22f, fh, shapePaint1)
                    canvas.drawRect(fw * 0.25f, fh * 0.28f, fw * 0.42f, fh, shapePaint2)
                    canvas.drawRect(fw * 0.47f, fh * 0.50f, fw * 0.58f, fh, shapePaint1)
                    canvas.drawCircle(fw * 0.80f, fh * 0.34f, fh * 0.17f, shapePaint3)
                }
                "telemetry" -> {
                    canvas.drawPath(path1, strokePaint1)
                    canvas.drawPath(path2, strokePaint2)
                }
                "riso" -> {
                    val r = fh * 0.36f
                    canvas.drawCircle(fw * 0.33f, fh * 0.50f, r, shapePaint1)
                    canvas.drawCircle(fw * 0.53f, fh * 0.50f, r, shapePaint2)
                    canvas.drawCircle(fw * 0.69f, fh * 0.44f, r * 0.72f, shapePaint3)
                }
                "tactical" -> {
                    canvas.drawPath(path1, strokePaint1)
                    canvas.drawLine(fw * 0.46f, fh * 0.32f, fw * 0.90f, fh * 0.32f, strokePaint2)
                    canvas.drawLine(fw * 0.46f, fh * 0.50f, fw * 0.78f, fh * 0.50f, strokePaint1)
                    canvas.drawLine(fw * 0.46f, fh * 0.68f, fw * 0.85f, fh * 0.68f, strokePaint2)
                }
                "pixel" -> {
                    canvas.drawRect(fw * 0.13f, fh * 0.57f, fw * 0.23f, fh, shapePaint1)
                    canvas.drawRect(fw * 0.23f, fh * 0.42f, fw * 0.38f, fh, shapePaint2)
                    canvas.drawRect(fw * 0.28f, fh * 0.54f, fw * 0.32f, fh * 0.66f, shapePaint3)
                    canvas.drawRect(fw * 0.45f, fh * 0.64f, fw * 0.58f, fh, shapePaint1)
                    canvas.drawRect(fw * 0.72f, fh * 0.18f, fw * 0.79f, fh * 0.37f, strokePaint1)
                }
            }
        }
    }

    /**
     * Simulated Arcticons Material You rounded-square line-art icon that updates live
     * with derived Monet iconBg and iconStroke colors (zero onDraw allocations).
     */
    private class MonetLineIconView(
        context: Context,
        private val kind: Int,
    ) : View(context) {

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = COLOR_SURFACE_LOWEST
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = COLOR_PRIMARY
        }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = COLOR_PRIMARY
        }
        private val roundRect = RectF()
        private val iconPath = Path()
        private var cornerPx = 0f

        fun setPalette(bgArgb: Int, strokeArgb: Int) {
            bgPaint.color = bgArgb
            borderPaint.color = (strokeArgb and 0x00FFFFFF) or 0x66000000
            strokePaint.color = strokeArgb
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val s = min(w, h).toFloat()
            cornerPx = s * 0.24f
            val inset = (s * 0.04f).coerceAtLeast(1f)
            roundRect.set(inset, inset, w - inset, h - inset)
            borderPaint.strokeWidth = (s * 0.045f).coerceAtLeast(1.2f)
            strokePaint.strokeWidth = (s * 0.065f).coerceAtLeast(1.6f)

            val cx = w * 0.5f
            val cy = h * 0.5f
            val u = s * 0.26f
            iconPath.reset()
            when (kind) {
                ICON_HOME -> {
                    iconPath.moveTo(cx - u, cy - u * 0.1f)
                    iconPath.lineTo(cx, cy - u)
                    iconPath.lineTo(cx + u, cy - u * 0.1f)
                    iconPath.moveTo(cx - u * 0.72f, cy - u * 0.25f)
                    iconPath.lineTo(cx - u * 0.72f, cy + u * 0.92f)
                    iconPath.lineTo(cx + u * 0.72f, cy + u * 0.92f)
                    iconPath.lineTo(cx + u * 0.72f, cy - u * 0.25f)
                }
                ICON_BROWSER -> {
                    iconPath.addCircle(cx, cy, u, Path.Direction.CW)
                    iconPath.moveTo(cx - u, cy)
                    iconPath.lineTo(cx + u, cy)
                    iconPath.addOval(cx - u * 0.48f, cy - u, cx + u * 0.48f, cy + u, Path.Direction.CW)
                }
                ICON_GALLERY -> {
                    iconPath.addRoundRect(
                        cx - u, cy - u * 0.85f, cx + u, cy + u * 0.85f,
                        u * 0.24f, u * 0.24f, Path.Direction.CW,
                    )
                    iconPath.moveTo(cx - u * 0.85f, cy + u * 0.55f)
                    iconPath.lineTo(cx - u * 0.2f, cy - u * 0.1f)
                    iconPath.lineTo(cx + u * 0.2f, cy + u * 0.3f)
                    iconPath.lineTo(cx + u * 0.55f, cy - u * 0.05f)
                    iconPath.lineTo(cx + u * 0.9f, cy + u * 0.5f)
                }
                else -> {
                    iconPath.addCircle(cx, cy, u * 0.42f, Path.Direction.CW)
                    for (i in 0 until 6) {
                        val a = Math.toRadians(i * 60.0)
                        val r0 = u * 0.68f
                        val r1 = u * 1.02f
                        iconPath.moveTo(cx + (cos(a) * r0).toFloat(), cy + (sin(a) * r0).toFloat())
                        iconPath.lineTo(cx + (cos(a) * r1).toFloat(), cy + (sin(a) * r1).toFloat())
                    }
                }
            }
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawRoundRect(roundRect, cornerPx, cornerPx, bgPaint)
            canvas.drawRoundRect(roundRect, cornerPx, cornerPx, borderPaint)
            canvas.drawPath(iconPath, strokePaint)
        }

        companion object {
            const val ICON_HOME = 0
            const val ICON_BROWSER = 1
            const val ICON_GALLERY = 2
            const val ICON_SETTINGS = 3
        }
    }

    /** Lightweight horizontal wrapping ViewGroup for responsive variant pills and portrait action bars. */
    private class FlowWrapLayout(
        context: Context,
        private val horizontalGapPx: Int,
        private val verticalGapPx: Int,
    ) : ViewGroup(context) {

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val maxWidth = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
            val widthMode = MeasureSpec.getMode(widthMeasureSpec)
            val availableW = (maxWidth - paddingLeft - paddingRight).coerceAtLeast(1)

            var lineW = 0
            var lineH = 0
            var totalH = paddingTop + paddingBottom
            var maxLineW = 0

            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == View.GONE) continue
                measureChild(
                    child,
                    MeasureSpec.makeMeasureSpec(availableW, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                )
                val cw = child.measuredWidth
                val ch = child.measuredHeight

                if (lineW > 0 && lineW + horizontalGapPx + cw > availableW) {
                    maxLineW = maxOf(maxLineW, lineW)
                    totalH += lineH + verticalGapPx
                    lineW = cw
                    lineH = ch
                } else {
                    lineW = if (lineW == 0) cw else lineW + horizontalGapPx + cw
                    lineH = maxOf(lineH, ch)
                }
            }
            maxLineW = maxOf(maxLineW, lineW)
            totalH += lineH

            val finalW = if (widthMode == MeasureSpec.EXACTLY) maxWidth else (maxLineW + paddingLeft + paddingRight)
            setMeasuredDimension(finalW, resolveSize(totalH, heightMeasureSpec))
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val availableW = (r - l - paddingLeft - paddingRight).coerceAtLeast(1)
            var x = paddingLeft
            var y = paddingTop
            var lineH = 0

            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == View.GONE) continue
                val cw = child.measuredWidth
                val ch = child.measuredHeight

                if (x > paddingLeft && (x - paddingLeft) + cw > availableW) {
                    x = paddingLeft
                    y += lineH + verticalGapPx
                    lineH = 0
                }
                child.layout(x, y, x + cw, y + ch)
                x += cw + horizontalGapPx
                lineH = maxOf(lineH, ch)
            }
        }
    }

    companion object {
        private const val TELEMETRY_REFRESH_MS = 1_000L

        private val THUMB_CACHE = LruCache<String, Bitmap>(24)
        private val THUMB_EXECUTOR = Executors.newSingleThreadExecutor()

        // Stitch DESIGN.md dark obsidian-slate tokens
        private const val COLOR_BG = 0xFF14121A.toInt()
        private const val COLOR_SURFACE_LOWEST = 0xFF0E0D15.toInt()
        private const val COLOR_SURFACE_LOW = 0xFF1C1B23.toInt()
        private const val COLOR_CARD = 0xFF201F27.toInt()
        private const val COLOR_SURFACE_HIGH = 0xFF2A2931.toInt()
        private const val COLOR_SURFACE_HIGHEST = 0xFF35343C.toInt()
        private const val COLOR_BORDER = 0xFF484554.toInt()
        private const val COLOR_TEXT_PRIMARY = 0xFFE5E0EC.toInt()
        private const val COLOR_TEXT_SECONDARY = 0xFFC9C4D6.toInt()

        private const val COLOR_PRIMARY = 0xFFC8BFFF.toInt()
        private const val COLOR_ON_PRIMARY = 0xFF2D009D.toInt()
        private const val COLOR_PRIMARY_TINT = 0x29C8BFFF

        private const val COLOR_SECONDARY = 0xFFFFB95F.toInt()
        private const val COLOR_ON_SECONDARY = 0xFF472A00.toInt()
        private const val COLOR_SECONDARY_TINT = 0x29FFB95F

        private const val COLOR_TERTIARY = 0xFF7BD0FF.toInt()
        private const val COLOR_SUCCESS_BG = 0xFF0F766E.toInt()
        private const val COLOR_SUCCESS_DOT = 0xFF34D399.toInt()
        private const val COLOR_ERROR = 0xFFFFB4AB.toInt()
    }
}
