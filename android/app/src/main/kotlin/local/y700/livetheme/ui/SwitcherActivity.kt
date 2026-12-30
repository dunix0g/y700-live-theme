package local.y700.livetheme.ui

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import local.y700.livetheme.core.EndpointSpec
import local.y700.livetheme.core.GradeOverride
import local.y700.livetheme.core.MonetPaletteDeriver
import local.y700.livetheme.core.RuleEngine
import local.y700.livetheme.data.BridgeClient
import local.y700.livetheme.data.PackRepository
import local.y700.livetheme.data.StateStore
import local.y700.livetheme.service.ClockAlarmTicker
import local.y700.livetheme.service.Y700LiveWallpaperService
import local.y700.livetheme.ui.theme.LiveStudioTheme

/**
 * Jetpack Compose + Material 3 Expressive control studio for Y700 Live Theme (v1.3.0).
 * Composites directly over the live WallpaperService surface when windowShowWallpaper=true.
 */
class SwitcherActivity : ComponentActivity() {

    private lateinit var repo: PackRepository
    private lateinit var stateStore: StateStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )

        repo = PackRepository.get(applicationContext)
        stateStore = StateStore.get(applicationContext)
        stateStore.ensureInitialEndpoint(repo, ClockAlarmTicker.currentMinuteOfDay())

        setContent {
            var revision by remember { mutableIntStateOf(0) }
            var syncing by remember { mutableStateOf(false) }

            DisposableEffect(stateStore) {
                val listener = object : StateStore.Listener {
                    override fun onStateChanged(command: StateStore.SwitchCommand?) {
                        runOnUiThread { revision += 1 }
                    }

                    override fun onPacksReloaded() {
                        runOnUiThread { revision += 1 }
                    }

                    override fun onTelemetryUpdated(snapshot: StateStore.TelemetrySnapshot) {
                        runOnUiThread { revision += 1 }
                    }
                }
                stateStore.addListener(listener)
                onDispose {
                    stateStore.removeListener(listener)
                }
            }

            // Refresh live telemetry & HUD minute readout once per second while active
            LaunchedEffect(Unit) {
                while (true) {
                    delay(1_000L)
                    revision += 1
                }
            }

            val uiState = remember(revision, syncing) {
                val spec = stateStore.currentEndpoint
                val grade = stateStore.gradeOverride
                val resolved = repo.resolve(spec, grade)
                val derived = MonetPaletteDeriver.derive(resolved.monet, resolved.colors)
                StudioUiState(
                    packs = repo.packs,
                    profiles = repo.profiles,
                    packErrors = repo.packErrors,
                    currentSpec = spec,
                    resolved = resolved,
                    derivedMonet = derived,
                    profileId = stateStore.profileId,
                    manualHoldForRuleId = stateStore.manualHoldForRuleId,
                    hudEnabled = stateStore.hudEnabled,
                    shadowHourOverride = stateStore.shadowHourOverride == true,
                    gradeOverride = grade,
                    telemetry = stateStore.telemetry,
                    syncing = syncing,
                    externalPacksDir = getExternalFilesDir("packs")?.absolutePath ?: "(unavailable)",
                )
            }

            LiveStudioTheme(derived = uiState.derivedMonet) {
                LiveThemeStudioScreen(
                    state = uiState,
                    onSelectEndpoint = { target ->
                        selectManualTarget(target)
                    },
                    onSelectProfile = { profileId ->
                        stateStore.setProfile(profileId)
                    },
                    onClearManualHold = {
                        stateStore.clearManualHold()
                        Toast.makeText(this, "已恢复定时规则调度", Toast.LENGTH_SHORT).show()
                    },
                    onToggleHud = { enabled ->
                        stateStore.setHudEnabled(enabled)
                    },
                    onToggleShadowHour = { enabled ->
                        stateStore.setShadowHourOverride(if (enabled) true else null)
                    },
                    onUpdateGrade = { nextGrade ->
                        stateStore.updateGradeOverride(nextGrade)
                    },
                    onResetGrade = {
                        stateStore.updateGradeOverride(GradeOverride())
                    },
                    onNextTheme = {
                        val next = stateStore.cycleNextTheme(repo, ClockAlarmTicker.currentMinuteOfDay())
                        if (next != null) {
                            val ep = repo.resolve(next, stateStore.gradeOverride)
                            Toast.makeText(this, "已切换：${ep.packName} · ${ep.variantLabel}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onNextArtwork = {
                        val next = stateStore.cycleNextArtwork(repo)
                        if (next != null) {
                            val ep = repo.resolve(next, stateStore.gradeOverride)
                            val title = ep.artworkTitle.ifEmpty { ep.variantLabel }
                            Toast.makeText(this, "已切换原画：$title", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, "当前变体无外挂原画可轮换", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onSyncBridge = {
                        if (!syncing) {
                            syncing = true
                            val profile = repo.getProfileOrDefault(stateStore.profileId)
                            BridgeClient.syncPacksAsync(applicationContext, profile.bridgeUrl) { report ->
                                if (report.ok) {
                                    repo.reload()
                                    stateStore.markBridgeSyncCompleted(report.message)
                                    stateStore.notifyPacksReloaded()
                                } else {
                                    stateStore.updateTelemetry { it.copy(bridgeSyncNote = report.message) }
                                }
                                runOnUiThread {
                                    syncing = false
                                    revision += 1
                                    Toast.makeText(this@SwitcherActivity, report.message, Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    },
                    onOpenWallpaperPicker = {
                        launchLiveWallpaperPicker()
                    },
                )
            }
        }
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
}
