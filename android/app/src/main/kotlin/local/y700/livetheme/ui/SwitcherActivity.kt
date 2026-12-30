package local.y700.livetheme.ui

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import local.y700.livetheme.core.ArtworkEntry
import local.y700.livetheme.core.EndpointSpec
import local.y700.livetheme.core.GradeOverride
import local.y700.livetheme.core.PackParser
import local.y700.livetheme.core.RuleEngine
import local.y700.livetheme.core.ThemePack
import local.y700.livetheme.core.ThemeVariant
import local.y700.livetheme.data.BridgeClient
import local.y700.livetheme.data.PackRepository
import local.y700.livetheme.data.StateStore
import local.y700.livetheme.service.ClockAlarmTicker
import local.y700.livetheme.service.Y700LiveWallpaperService
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Native programmatic dark-instrument control console for Y700 Live Theme.
 * Zero AndroidX or XML layout dependencies.
 */
class SwitcherActivity : Activity() {

    private lateinit var repo: PackRepository
    private lateinit var stateStore: StateStore
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var rootScroll: ScrollView
    private lateinit var contentColumn: LinearLayout
    private lateinit var telemetryPrimaryText: TextView
    private lateinit var telemetrySecondaryText: TextView
    private lateinit var telemetryPowerBadge: TextView
    private lateinit var syncButton: Button
    private lateinit var profileChipGroup: FlowWrapLayout
    private lateinit var holdStatusRow: LinearLayout
    private lateinit var holdStatusText: TextView
    private lateinit var hudSwitch: Switch
    private lateinit var shadowSwitch: Switch
    private lateinit var packsContainer: LinearLayout
    private lateinit var satValueText: TextView
    private lateinit var expValueText: TextView
    private lateinit var tempValueText: TextView
    private lateinit var satSeekBar: SeekBar
    private lateinit var expSeekBar: SeekBar
    private lateinit var tempSeekBar: SeekBar
    private lateinit var diagnosticsText: TextView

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
        buildUi()
        refreshTelemetryViews()
        refreshControlsAndPacks()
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

    private fun configureSystemBars() {
        window.decorView.setBackgroundColor(COLOR_BG)
        window.insetsController?.setSystemBarsAppearance(
            0,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
    }

    private fun buildUi() {
        rootScroll = ScrollView(this).apply {
            setBackgroundColor(COLOR_BG)
            isFillViewport = true
            clipToPadding = false
        }

        contentColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setPadding(dp(18), dp(16), dp(18), dp(28))
        }

        rootScroll.setOnApplyWindowInsetsListener { v, insets ->
            val sys = insets.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(sys.left, sys.top, sys.right, sys.bottom)
            insets
        }

        contentColumn.addView(buildHeaderAndTelemetryCard())
        contentColumn.addView(verticalGap(12))
        contentColumn.addView(buildPrimaryActionsRow())
        contentColumn.addView(verticalGap(14))
        contentColumn.addView(buildProfileAndTogglesCard())
        contentColumn.addView(verticalGap(14))
        contentColumn.addView(sectionTitle("主题包 · 变体与原画"))
        contentColumn.addView(verticalGap(8))

        packsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        contentColumn.addView(packsContainer)
        contentColumn.addView(verticalGap(14))
        contentColumn.addView(buildGradeCard())
        contentColumn.addView(verticalGap(14))
        contentColumn.addView(buildDiagnosticsCard())

        rootScroll.addView(contentColumn)
        setContentView(rootScroll)
    }

    private fun buildHeaderAndTelemetryCard(): View {
        val card = makeCardLayout()

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        val titleText = TextView(this).apply {
            text = "Y700 LIVE THEME"
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.08f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        telemetryPowerBadge = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = makeRoundedBg(COLOR_SURFACE_ALT, COLOR_AMBER, radiusDp = 12, strokeDp = 1)
            setTextColor(COLOR_AMBER)
        }

        topRow.addView(titleText)
        topRow.addView(telemetryPowerBadge)
        card.addView(topRow)
        card.addView(verticalGap(8))

        telemetryPrimaryText = TextView(this).apply {
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.MONOSPACE
        }
        telemetrySecondaryText = TextView(this).apply {
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(4), 0, 0)
        }

        card.addView(telemetryPrimaryText)
        card.addView(telemetrySecondaryText)
        return card
    }

    private fun buildPrimaryActionsRow(): View {
        val wrap = FlowWrapLayout(this, horizontalGapPx = dp(8), verticalGapPx = dp(8))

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

        wrap.addView(setWallpaperBtn)
        wrap.addView(syncButton)
        wrap.addView(nextThemeBtn)
        wrap.addView(nextArtworkBtn)
        return wrap
    }

    private fun buildProfileAndTogglesCard(): View {
        val card = makeCardLayout()

        card.addView(cardHeading("调度策略 (Profile) 与开关"))
        card.addView(verticalGap(8))

        profileChipGroup = FlowWrapLayout(this, horizontalGapPx = dp(8), verticalGapPx = dp(8))
        card.addView(profileChipGroup)

        holdStatusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
            visibility = View.GONE
        }
        holdStatusText = TextView(this).apply {
            setTextColor(COLOR_AMBER)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val clearHoldBtn = makeSmallChipButton("恢复定时", selected = false) {
            stateStore.clearManualHold()
            Toast.makeText(this, "已恢复定时规则调度", Toast.LENGTH_SHORT).show()
        }
        holdStatusRow.addView(holdStatusText)
        holdStatusRow.addView(clearHoldBtn)
        card.addView(holdStatusRow)

        card.addView(verticalGap(10))
        card.addView(dividerLine())
        card.addView(verticalGap(8))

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
        card.addView(verticalGap(4))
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
        val resetBtn = makeSmallChipButton("重置调色", selected = false) {
            stateStore.updateGradeOverride(GradeOverride())
        }
        headerRow.addView(heading)
        headerRow.addView(resetBtn)
        card.addView(headerRow)
        card.addView(verticalGap(10))

        val satRow = buildSeekRow("饱和度 ΔSat", 100) { progress ->
            val delta = (progress - 50) / 100.0f // -0.50 .. +0.50
            satValueText.text = formatSigned(delta)
            if (!suppressSeekCallbacks) {
                val cur = stateStore.gradeOverride
                stateStore.updateGradeOverride(cur.copy(saturationDelta = delta))
            }
        }
        satValueText = satRow.valueText
        satSeekBar = satRow.seekBar
        card.addView(satRow.container)
        card.addView(verticalGap(8))

        val expRow = buildSeekRow("曝光度 ΔExp", 80) { progress ->
            val delta = (progress - 40) / 100.0f // -0.40 .. +0.40
            expValueText.text = formatSigned(delta)
            if (!suppressSeekCallbacks) {
                val cur = stateStore.gradeOverride
                stateStore.updateGradeOverride(cur.copy(exposureDelta = delta))
            }
        }
        expValueText = expRow.valueText
        expSeekBar = expRow.seekBar
        card.addView(expRow.container)
        card.addView(verticalGap(8))

        val tempRow = buildSeekRow("色温 ΔTemp", 80) { progress ->
            val delta = (progress - 40) / 100.0f // -0.40 .. +0.40
            tempValueText.text = formatSigned(delta)
            if (!suppressSeekCallbacks) {
                val cur = stateStore.gradeOverride
                stateStore.updateGradeOverride(cur.copy(temperatureDelta = delta))
            }
        }
        tempValueText = tempRow.valueText
        tempSeekBar = tempRow.seekBar
        card.addView(tempRow.container)

        return card
    }

    private fun buildDiagnosticsCard(): View {
        val card = makeCardLayout()
        card.addView(cardHeading("主题包诊断与扩展槽位"))
        card.addView(verticalGap(6))
        diagnosticsText = TextView(this).apply {
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            setLineSpacing(dp(3).toFloat(), 1.0f)
        }
        card.addView(diagnosticsText)
        return card
    }

    private fun refreshTelemetryViews() {
        val snap = stateStore.telemetry
        val resolved = repo.resolve(stateStore.currentEndpoint, stateStore.gradeOverride)

        val powerLabel = if (snap.plugged) {
            "PLUGGED · ${snap.measuredFps}/${snap.targetFps} FPS"
        } else {
            "ECO · ${snap.targetFps} FPS"
        }
        telemetryPowerBadge.text = powerLabel
        val badgeAccent = if (snap.plugged) COLOR_AMBER else COLOR_TEAL
        telemetryPowerBadge.setTextColor(badgeAccent)
        telemetryPowerBadge.background = makeRoundedBg(COLOR_SURFACE_ALT, badgeAccent, radiusDp = 12, strokeDp = 1)

        val artSegment = if (resolved.artworkTitle.isNotEmpty()) " / ${resolved.artworkTitle}" else ""
        telemetryPrimaryText.text = "ACTIVE  ${resolved.packName} · ${resolved.variantLabel}$artSegment"

        val visText = if (snap.visible) "VISIBLE" else "HIDDEN"
        telemetrySecondaryText.text =
            "PWR ${if (snap.plugged) "AC/USB" else "BAT"} ${snap.batteryPct}%  ·  $visText  ·  " +
                "FRAMES ${snap.framesRenderedTotal}  ·  BRIDGE ${snap.bridgeSyncNote}"
    }

    private fun refreshControlsAndPacks() {
        val currentSpec = stateStore.currentEndpoint
        val currentProfileId = stateStore.profileId

        // Profiles
        profileChipGroup.removeAllViews()
        for (profile in repo.profiles) {
            val selected = profile.id == currentProfileId
            val chip = makeSmallChipButton("${profile.name} (${profile.id})", selected = selected) {
                stateStore.setProfile(profile.id)
                refreshControlsAndPacks()
            }
            profileChipGroup.addView(chip)
        }

        // Manual hold indicator
        val holdId = stateStore.manualHoldForRuleId
        if (!holdId.isNullOrBlank()) {
            holdStatusRow.visibility = View.VISIBLE
            holdStatusText.text = "手动锁定中（至下一条规则，当前暂停：$holdId）"
        } else {
            holdStatusRow.visibility = View.GONE
        }

        // Switches
        suppressSwitchCallbacks = true
        hudSwitch.isChecked = stateStore.hudEnabled
        shadowSwitch.isChecked = stateStore.shadowHourOverride == true
        suppressSwitchCallbacks = false

        // Grade sliders
        val g = stateStore.gradeOverride
        suppressSeekCallbacks = true
        satSeekBar.progress = ((g.saturationDelta * 100f).roundToInt() + 50).coerceIn(0, 100)
        expSeekBar.progress = ((g.exposureDelta * 100f).roundToInt() + 40).coerceIn(0, 80)
        tempSeekBar.progress = ((g.temperatureDelta * 100f).roundToInt() + 40).coerceIn(0, 80)
        satValueText.text = formatSigned(g.saturationDelta)
        expValueText.text = formatSigned(g.exposureDelta)
        tempValueText.text = formatSigned(g.temperatureDelta)
        suppressSeekCallbacks = false

        // Packs & Variants & Artworks
        packsContainer.removeAllViews()
        for ((index, pack) in repo.packs.withIndex()) {
            if (index > 0) {
                packsContainer.addView(verticalGap(10))
            }
            packsContainer.addView(buildPackCard(pack, currentSpec))
        }

        // Diagnostics
        val totalArtworks = repo.packs.sumOf { p -> p.variants.values.sumOf { it.artworks.size } }
        val extDir = getExternalFilesDir("packs")?.absolutePath ?: "(unavailable)"
        val sb = StringBuilder()
        sb.append("已加载主题包: ${repo.packs.size}  ·  策略 Profile: ${repo.profiles.size}  ·  本地原画: $totalArtworks\n")
        sb.append("Slot 6+ 免权限扩展目录: $extDir\n")
        if (repo.packErrors.isEmpty()) {
            sb.append("包校验状态: OK（全部主题包解析通过）")
            diagnosticsText.setTextColor(COLOR_TEAL)
        } else {
            sb.append("发现 ${repo.packErrors.size} 个主题包异常:\n")
            for ((k, err) in repo.packErrors) {
                sb.append(" - $k: $err\n")
            }
            diagnosticsText.setTextColor(COLOR_ERROR)
        }
        diagnosticsText.text = sb.toString().trimEnd()
    }

    private fun buildPackCard(pack: ThemePack, currentSpec: EndpointSpec): View {
        val isActivePack = currentSpec.packId == pack.id
        val card = makeCardLayout(
            strokeColor = if (isActivePack) COLOR_AMBER else COLOR_BORDER,
        )

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val nameText = TextView(this).apply {
            text = "${pack.name}  [${pack.id}]"
            setTextColor(if (isActivePack) COLOR_AMBER else COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val firstVariant = pack.variants.values.firstOrNull()
        val isNearest = firstVariant != null && (firstVariant.scene == "pixel_rooftop" || firstVariant.sampling == "nearest")
        val badgeLabel = buildString {
            append(pack.source.uppercase(Locale.US))
            if (isNearest && firstVariant != null) {
                append(" · NEAREST ")
                append(firstVariant.logicalSize.first)
                append("×")
                append(firstVariant.logicalSize.second)
            }
        }
        val sourceBadge = TextView(this).apply {
            text = badgeLabel
            setTextColor(if (isNearest) COLOR_AMBER else COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.MONOSPACE
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = makeRoundedBg(COLOR_SURFACE_ALT, COLOR_BORDER, radiusDp = 8, strokeDp = 1)
        }

        headerRow.addView(nameText)
        headerRow.addView(sourceBadge)
        card.addView(headerRow)

        if (pack.description.isNotBlank()) {
            val descView = TextView(this).apply {
                text = pack.description
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, dp(4), 0, dp(8))
            }
            card.addView(descView)
        } else {
            card.addView(verticalGap(6))
        }

        // Variant buttons
        val variantFlow = FlowWrapLayout(this, horizontalGapPx = dp(8), verticalGapPx = dp(8))
        for (variant in pack.variants.values) {
            val selected = isActivePack && currentSpec.variantId == variant.id
            variantFlow.addView(buildVariantChip(pack, variant, selected))
        }
        card.addView(variantFlow)

        // Artwork chips across all variants of this pack that carry artworks (e.g., all 9 gallery artworks)
        val artworkPairs = ArrayList<Pair<ThemeVariant, ArtworkEntry>>()
        for (variant in pack.variants.values) {
            for (art in variant.artworks) {
                artworkPairs.add(variant to art)
            }
        }

        if (artworkPairs.isNotEmpty()) {
            card.addView(verticalGap(10))
            val artHeading = TextView(this).apply {
                text = "原画点选（共 ${artworkPairs.size} 张）"
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.MONOSPACE
            }
            card.addView(artHeading)
            card.addView(verticalGap(6))

            val artFlow = FlowWrapLayout(this, horizontalGapPx = dp(8), verticalGapPx = dp(8))
            for ((variant, art) in artworkPairs) {
                val artSelected = isActivePack &&
                    currentSpec.variantId == variant.id &&
                    (currentSpec.artworkId == art.id || (currentSpec.artworkId.isEmpty() && variant.artworks.firstOrNull()?.id == art.id))
                artFlow.addView(buildArtworkChip(pack, variant, art, artSelected))
            }
            card.addView(artFlow)
        }

        return card
    }

    private fun buildVariantChip(
        pack: ThemePack,
        variant: ThemeVariant,
        selected: Boolean,
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(11), dp(7), dp(12), dp(7))
            background = makeRoundedBg(
                fillColor = if (selected) COLOR_AMBER_TINT else COLOR_SURFACE_ALT,
                strokeColor = if (selected) COLOR_AMBER else COLOR_BORDER,
                radiusDp = 10,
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

        val swatchColor = PackParser.hexToArgbInt(variant.colors.primary, COLOR_AMBER)
        val dot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(10), dp(10)).apply {
                marginEnd = dp(7)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(swatchColor)
                setStroke(dp(1), 0x44FFFFFF)
            }
        }

        val label = TextView(this).apply {
            text = "${variant.label} (${variant.id})"
            setTextColor(if (selected) COLOR_AMBER else COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
        }

        row.addView(dot)
        row.addView(label)
        return row
    }

    private fun buildArtworkChip(
        pack: ThemePack,
        variant: ThemeVariant,
        art: ArtworkEntry,
        selected: Boolean,
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(6), dp(10), dp(6))
            background = makeRoundedBg(
                fillColor = if (selected) COLOR_AMBER_TINT else COLOR_BG,
                strokeColor = if (selected) COLOR_AMBER else COLOR_BORDER,
                radiusDp = 8,
                strokeDp = 1,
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

        val swatches = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = dp(7)
            }
        }
        val colors = listOf(art.colors.primary, art.colors.secondary, art.colors.tertiary)
        for (hex in colors) {
            val bar = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(5), dp(14)).apply {
                    marginEnd = dp(2)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(2).toFloat()
                    setColor(PackParser.hexToArgbInt(hex, COLOR_BORDER))
                }
            }
            swatches.addView(bar)
        }

        val text = TextView(this).apply {
            text = "${variant.label} · ${art.title}"
            setTextColor(if (selected) COLOR_AMBER else COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }

        row.addView(swatches)
        row.addView(text)
        return row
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
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val value = TextView(this).apply {
            text = "+0.00"
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.MONOSPACE
        }
        labelRow.addView(title)
        labelRow.addView(value)

        val seek = SeekBar(this).apply {
            max = maxProgress
            progressTintList = ColorStateList.valueOf(COLOR_AMBER)
            thumbTintList = ColorStateList.valueOf(COLOR_AMBER)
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
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = makeRoundedBg(COLOR_CARD, strokeColor, radiusDp = 14, strokeDp = 1)
        }
    }

    private fun makeActionButton(label: String, accent: Boolean, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(if (accent) COLOR_BG else COLOR_TEXT_PRIMARY)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            minHeight = dp(42)
            background = makeRoundedBg(
                fillColor = if (accent) COLOR_AMBER else COLOR_SURFACE_ALT,
                strokeColor = if (accent) COLOR_AMBER else COLOR_BORDER,
                radiusDp = 10,
                strokeDp = 1,
            )
            setOnClickListener { onClick() }
        }
    }

    private fun makeSmallChipButton(label: String, selected: Boolean, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(if (selected) COLOR_AMBER else COLOR_TEXT_PRIMARY)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            minHeight = dp(34)
            minWidth = 0
            background = makeRoundedBg(
                fillColor = if (selected) COLOR_AMBER_TINT else COLOR_SURFACE_ALT,
                strokeColor = if (selected) COLOR_AMBER else COLOR_BORDER,
                radiusDp = 9,
                strokeDp = 1,
            )
            setOnClickListener { onClick() }
        }
    }

    private fun makeInstrumentSwitch(label: String, onChecked: (Boolean) -> Unit): Switch {
        return Switch(this).apply {
            text = label
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setPadding(0, dp(6), 0, dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            setOnCheckedChangeListener { _, isChecked -> onChecked(isChecked) }
        }
    }

    private fun sectionTitle(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.08f
        }
    }

    private fun cardHeading(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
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

    /**
     * Lightweight horizontal wrapping ViewGroup for responsive chips on landscape and portrait screens.
     */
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

        private const val COLOR_BG = 0xFF0B0E13.toInt()
        private const val COLOR_CARD = 0xFF141922.toInt()
        private const val COLOR_SURFACE_ALT = 0xFF1C2330.toInt()
        private const val COLOR_BORDER = 0xFF283244.toInt()
        private const val COLOR_TEXT_PRIMARY = 0xFFECEFF4.toInt()
        private const val COLOR_TEXT_SECONDARY = 0xFF8D99AE.toInt()
        private const val COLOR_AMBER = 0xFFE8A23A.toInt()
        private const val COLOR_AMBER_TINT = 0x2AE8A23A
        private const val COLOR_TEAL = 0xFF3FB998.toInt()
        private const val COLOR_ERROR = 0xFFE06C75.toInt()
    }
}
