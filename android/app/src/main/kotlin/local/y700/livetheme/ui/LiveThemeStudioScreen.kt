package local.y700.livetheme.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import local.y700.livetheme.core.ArtworkEntry
import local.y700.livetheme.core.DerivedMonetPreview
import local.y700.livetheme.core.EndpointSpec
import local.y700.livetheme.core.GradeOverride
import local.y700.livetheme.core.PackParser
import local.y700.livetheme.core.ResolvedEndpoint
import local.y700.livetheme.core.RuleProfile
import local.y700.livetheme.core.ThemePack
import local.y700.livetheme.core.ThemeVariant
import local.y700.livetheme.data.StateStore
import local.y700.livetheme.ui.components.Ad2BrandEmblem
import local.y700.livetheme.ui.components.Ad2MiniIconsPreview
import local.y700.livetheme.ui.components.PackSceneBanner
import java.io.File
import java.util.Calendar
import java.util.Locale

data class StudioUiState(
    val packs: List<ThemePack>,
    val profiles: List<RuleProfile>,
    val packErrors: Map<String, String>,
    val currentSpec: EndpointSpec,
    val resolved: ResolvedEndpoint,
    val derivedMonet: DerivedMonetPreview,
    val profileId: String,
    val manualHoldForRuleId: String?,
    val hudEnabled: Boolean,
    val shadowHourOverride: Boolean,
    val gradeOverride: GradeOverride,
    val telemetry: StateStore.TelemetrySnapshot,
    val syncing: Boolean,
    val externalPacksDir: String,
)

private data class IndexedArtwork(
    val pack: ThemePack,
    val variant: ThemeVariant,
    val entry: ArtworkEntry,
    val oneBasedIndex: Int,
)

private val ARTWORK_THUMB_CACHE = LruCache<String, ImageBitmap>(24)

@Composable
fun LiveThemeStudioScreen(
    state: StudioUiState,
    onSelectEndpoint: (EndpointSpec) -> Unit,
    onSelectProfile: (String) -> Unit,
    onClearManualHold: () -> Unit,
    onToggleHud: (Boolean) -> Unit,
    onToggleShadowHour: (Boolean) -> Unit,
    onUpdateGrade: (GradeOverride) -> Unit,
    onResetGrade: () -> Unit,
    onNextTheme: () -> Unit,
    onNextArtwork: () -> Unit,
    onSyncBridge: () -> Unit,
    onOpenWallpaperPicker: () -> Unit,
) {
    var peekMode by remember { mutableStateOf(false) }
    var showDiagnosticsDialog by remember { mutableStateOf(false) }

    val cs = MaterialTheme.colorScheme
    val scrimAlpha by animateFloatAsState(
        targetValue = if (peekMode) 0f else 0.86f,
        animationSpec = tween(durationMillis = 360),
        label = "studio_scrim_alpha",
    )

    val allArtworks = remember(state.packs) {
        buildList {
            var idx = 1
            for (pack in state.packs) {
                for (variant in pack.variants.values) {
                    for (art in variant.artworks) {
                        add(IndexedArtwork(pack, variant, art, idx++))
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        cs.surfaceContainerLowest.copy(alpha = scrimAlpha),
                        cs.surface.copy(alpha = scrimAlpha * 0.96f),
                    ),
                ),
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        AnimatedContent(
            targetState = peekMode,
            transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(220)) },
            label = "studio_peek_transition",
        ) { isPeek ->
            if (isPeek) {
                PeekWallpaperOverlay(
                    state = state,
                    onNextTheme = onNextTheme,
                    onNextArtwork = onNextArtwork,
                    onResetGrade = onResetGrade,
                    onExitPeek = { peekMode = false },
                )
            } else {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    val isWide = maxWidth >= 720.dp && maxWidth > maxHeight
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StudioHeaderBar(
                            state = state,
                            isWide = isWide,
                            onEnterPeek = { peekMode = true },
                            onNextTheme = onNextTheme,
                            onNextArtwork = onNextArtwork,
                            onSyncBridge = onSyncBridge,
                            onOpenWallpaperPicker = onOpenWallpaperPicker,
                        )

                        if (isWide) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(4.3f)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ScheduleControlCard(
                                        state = state,
                                        onSelectProfile = onSelectProfile,
                                        onClearManualHold = onClearManualHold,
                                        onToggleHud = onToggleHud,
                                        onToggleShadowHour = onToggleShadowHour,
                                    )
                                    ColorGradingCard(
                                        grade = state.gradeOverride,
                                        onUpdateGrade = onUpdateGrade,
                                        onResetGrade = onResetGrade,
                                    )
                                    MonetLinkageCard(
                                        state = state,
                                        artworkCount = allArtworks.size,
                                        onOpenDiagnostics = { showDiagnosticsDialog = true },
                                    )
                                }

                                Column(
                                    modifier = Modifier
                                        .weight(7.7f)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ThemeEnginesCard(
                                        packs = state.packs,
                                        currentSpec = state.currentSpec,
                                        isWide = true,
                                        onSelectEndpoint = onSelectEndpoint,
                                    )
                                    ArtworksGalleryCard(
                                        artworks = allArtworks,
                                        currentSpec = state.currentSpec,
                                        columns = 3,
                                        onSelectEndpoint = onSelectEndpoint,
                                    )
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                ThemeEnginesCard(
                                    packs = state.packs,
                                    currentSpec = state.currentSpec,
                                    isWide = false,
                                    onSelectEndpoint = onSelectEndpoint,
                                )
                                ArtworksGalleryCard(
                                    artworks = allArtworks,
                                    currentSpec = state.currentSpec,
                                    columns = 2,
                                    onSelectEndpoint = onSelectEndpoint,
                                )
                                ScheduleControlCard(
                                    state = state,
                                    onSelectProfile = onSelectProfile,
                                    onClearManualHold = onClearManualHold,
                                    onToggleHud = onToggleHud,
                                    onToggleShadowHour = onToggleShadowHour,
                                )
                                ColorGradingCard(
                                    grade = state.gradeOverride,
                                    onUpdateGrade = onUpdateGrade,
                                    onResetGrade = onResetGrade,
                                )
                                MonetLinkageCard(
                                    state = state,
                                    artworkCount = allArtworks.size,
                                    onOpenDiagnostics = { showDiagnosticsDialog = true },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDiagnosticsDialog) {
        DiagnosticsDialog(
            state = state,
            artworkCount = allArtworks.size,
            onDismiss = { showDiagnosticsDialog = false },
        )
    }
}

@Composable
private fun PeekWallpaperOverlay(
    state: StudioUiState,
    onNextTheme: () -> Unit,
    onNextArtwork: () -> Unit,
    onResetGrade: () -> Unit,
    onExitPeek: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val snap = state.telemetry
    val artTitle = state.resolved.artworkTitle.ifBlank { state.resolved.variantLabel }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
    ) {
        Surface(
            modifier = Modifier.align(Alignment.BottomCenter),
            shape = RoundedCornerShape(28.dp),
            color = cs.surfaceContainerHigh.copy(alpha = 0.88f),
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Ad2BrandEmblem(
                    blade = Color(state.derivedMonet.ad2BladeArgb),
                    quartzFill = Color(state.derivedMonet.ad2QuartzFillArgb),
                    quartzRim = Color(state.derivedMonet.ad2QuartzRimArgb),
                    core = Color(state.derivedMonet.ad2CoreArgb),
                    modifier = Modifier.size(28.dp),
                )
                Column(modifier = Modifier.padding(end = 4.dp)) {
                    Text(
                        text = "${state.resolved.packName} · $artTitle",
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = if (snap.plugged) {
                            "实景透视 · ${snap.measuredFps}/${snap.targetFps} FPS · ${state.resolved.monet.style}"
                        } else {
                            "离电静默 · 0 FPS · ${state.resolved.monet.style}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }

                FilledTonalButton(
                    onClick = onNextTheme,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text("下一风格", style = MaterialTheme.typography.labelLarge)
                }
                FilledTonalButton(
                    onClick = onNextArtwork,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text("下一原画", style = MaterialTheme.typography.labelLarge)
                }
                if (!state.gradeOverride.isIdentity) {
                    FilledTonalButton(
                        onClick = onResetGrade,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text("重置调色", style = MaterialTheme.typography.labelLarge)
                    }
                }
                Button(
                    onClick = onExitPeek,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text("返回主控台", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun StudioHeaderBar(
    state: StudioUiState,
    isWide: Boolean,
    onEnterPeek: () -> Unit,
    onNextTheme: () -> Unit,
    onNextArtwork: () -> Unit,
    onSyncBridge: () -> Unit,
    onOpenWallpaperPicker: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val snap = state.telemetry
    val artPart = if (state.resolved.artworkTitle.isNotBlank()) " · ${state.resolved.artworkTitle}" else ""

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = cs.surfaceContainer.copy(alpha = 0.92f),
        tonalElevation = 2.dp,
    ) {
        if (isWide) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Ad2BrandEmblem(
                    blade = Color(state.derivedMonet.ad2BladeArgb),
                    quartzFill = Color(state.derivedMonet.ad2QuartzFillArgb),
                    quartzRim = Color(state.derivedMonet.ad2QuartzRimArgb),
                    core = Color(state.derivedMonet.ad2CoreArgb),
                    modifier = Modifier.size(30.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Y700 Live Theme",
                            style = MaterialTheme.typography.titleLarge,
                            color = cs.onSurface,
                            maxLines = 1,
                        )
                        PowerStatusPill(snap = snap)
                    }
                    Text(
                        text = "${state.resolved.packName} · ${state.resolved.variantLabel}$artPart",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                HeaderActionButtons(
                    syncing = state.syncing,
                    onEnterPeek = onEnterPeek,
                    onNextTheme = onNextTheme,
                    onNextArtwork = onNextArtwork,
                    onSyncBridge = onSyncBridge,
                    onOpenWallpaperPicker = onOpenWallpaperPicker,
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Ad2BrandEmblem(
                        blade = Color(state.derivedMonet.ad2BladeArgb),
                        quartzFill = Color(state.derivedMonet.ad2QuartzFillArgb),
                        quartzRim = Color(state.derivedMonet.ad2QuartzRimArgb),
                        core = Color(state.derivedMonet.ad2CoreArgb),
                        modifier = Modifier.size(32.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Y700 Live Theme", style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
                        Text(
                            text = "${state.resolved.packName} · ${state.resolved.variantLabel}$artPart",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    PowerStatusPill(snap = snap)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HeaderActionButtons(
                        syncing = state.syncing,
                        onEnterPeek = onEnterPeek,
                        onNextTheme = onNextTheme,
                        onNextArtwork = onNextArtwork,
                        onSyncBridge = onSyncBridge,
                        onOpenWallpaperPicker = onOpenWallpaperPicker,
                    )
                }
            }
        }
    }
}

@Composable
private fun PowerStatusPill(snap: StateStore.TelemetrySnapshot) {
    val cs = MaterialTheme.colorScheme
    val bg = if (snap.plugged) cs.tertiaryContainer else cs.secondaryContainer
    val fg = if (snap.plugged) cs.onTertiaryContainer else cs.onSecondaryContainer
    val dot = if (snap.plugged) cs.tertiary else cs.secondary
    val label = if (snap.plugged) {
        "插电 ${snap.batteryPct}% · ${snap.targetFps} FPS"
    } else {
        "离电 ${snap.batteryPct}% · 0 FPS 静默"
    }
    Surface(
        shape = CircleShape,
        color = bg,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dot),
            )
            Text(text = label, style = MaterialTheme.typography.labelMedium, color = fg)
        }
    }
}

@Composable
private fun HeaderActionButtons(
    syncing: Boolean,
    onEnterPeek: () -> Unit,
    onNextTheme: () -> Unit,
    onNextArtwork: () -> Unit,
    onSyncBridge: () -> Unit,
    onOpenWallpaperPicker: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val compactPad = PaddingValues(horizontal = 12.dp, vertical = 6.dp)

    FilledTonalButton(
        onClick = onEnterPeek,
        contentPadding = compactPad,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = cs.tertiaryContainer,
            contentColor = cs.onTertiaryContainer,
        ),
    ) {
        Text("实景透视", style = MaterialTheme.typography.labelLarge)
    }

    FilledTonalButton(
        onClick = onNextTheme,
        contentPadding = compactPad,
    ) {
        Text("下一风格", style = MaterialTheme.typography.labelLarge)
    }

    FilledTonalButton(
        onClick = onNextArtwork,
        contentPadding = compactPad,
    ) {
        Text("下一原画", style = MaterialTheme.typography.labelLarge)
    }

    FilledTonalButton(
        onClick = onSyncBridge,
        enabled = !syncing,
        contentPadding = compactPad,
    ) {
        if (syncing) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("同步中", style = MaterialTheme.typography.labelLarge)
        } else {
            Text("同步原画", style = MaterialTheme.typography.labelLarge)
        }
    }

    Button(
        onClick = onOpenWallpaperPicker,
        contentPadding = compactPad,
    ) {
        Text("设为壁纸", style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun ScheduleControlCard(
    state: StudioUiState,
    onSelectProfile: (String) -> Unit,
    onClearManualHold: () -> Unit,
    onToggleHud: (Boolean) -> Unit,
    onToggleShadowHour: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = cs.surfaceContainer.copy(alpha = 0.92f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "因果调度与桌面叠层",
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "SCHEDULE",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.tertiary,
                )
            }

            AnimatedVisibility(visible = !state.manualHoldForRuleId.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = cs.secondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "手动锁定中（至规则 ${state.manualHoldForRuleId ?: ""}）",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            onClick = onClearManualHold,
                            shape = CircleShape,
                            color = cs.secondary,
                        ) {
                            Text(
                                text = "恢复定时",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (profile in state.profiles) {
                    val selected = profile.id == state.profileId
                    val corner by animateDpAsState(
                        targetValue = if (selected) 18.dp else 12.dp,
                        animationSpec = tween(220),
                        label = "profile_corner",
                    )
                    val bgColor by animateColorAsState(
                        targetValue = if (selected) cs.primaryContainer else cs.surfaceContainerHigh,
                        animationSpec = tween(220),
                        label = "profile_bg",
                    )
                    val txtColor by animateColorAsState(
                        targetValue = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                        animationSpec = tween(220),
                        label = "profile_fg",
                    )
                    Surface(
                        onClick = { onSelectProfile(profile.id) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(corner),
                        color = bgColor,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = profile.name,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = txtColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (selected) cs.primary else cs.outlineVariant.copy(alpha = 0.55f),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(cs.onPrimary),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.45f))

            StudioSwitchRow(
                label = "桌面左下 HUD 叠层（时钟 / 电量 / 模式）",
                checked = state.hudEnabled,
                onCheckedChange = onToggleHud,
            )
            StudioSwitchRow(
                label = "00:00 影时间覆写（像素天台午夜彩蛋）",
                checked = state.shadowHourOverride,
                onCheckedChange = onToggleShadowHour,
            )
        }
    }
}

@Composable
private fun StudioSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.scale(0.80f),
        )
    }
}

@Composable
private fun ColorGradingCard(
    grade: GradeOverride,
    onUpdateGrade: (GradeOverride) -> Unit,
    onResetGrade: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = cs.surfaceContainer.copy(alpha = 0.92f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "实时画面调色",
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    onClick = onResetGrade,
                    enabled = !grade.isIdentity,
                    shape = CircleShape,
                    color = if (!grade.isIdentity) cs.secondaryContainer else cs.surfaceContainerHigh,
                ) {
                    Text(
                        text = "重置调色",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (!grade.isIdentity) cs.onSecondaryContainer else cs.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            GradeSliderRow(
                label = "饱和度 ΔSat",
                value = grade.saturationDelta,
                valueRange = -0.50f..0.50f,
                accentColor = cs.primary,
                onValueChange = { onUpdateGrade(grade.copy(saturationDelta = it)) },
            )
            GradeSliderRow(
                label = "曝光度 ΔExp",
                value = grade.exposureDelta,
                valueRange = -0.40f..0.40f,
                accentColor = cs.tertiary,
                onValueChange = { onUpdateGrade(grade.copy(exposureDelta = it)) },
            )
            GradeSliderRow(
                label = "色温 ΔTemp",
                value = grade.temperatureDelta,
                valueRange = -0.40f..0.40f,
                accentColor = cs.secondary,
                onValueChange = { onUpdateGrade(grade.copy(temperatureDelta = it)) },
            )
        }
    }
}

@Composable
private fun GradeSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    accentColor: Color,
    onValueChange: (Float) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = formatSigned(value),
                style = MaterialTheme.typography.labelMedium,
                color = accentColor,
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp),
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = cs.surfaceContainerHighest,
            ),
        )
    }
}

@Composable
private fun MonetLinkageCard(
    state: StudioUiState,
    artworkCount: Int,
    onOpenDiagnostics: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val derived = state.derivedMonet
    val snap = state.telemetry

    val cal = remember(snap.framesRenderedTotal) { Calendar.getInstance() }
    val timeText = String.format(
        Locale.US,
        "%02d:%02d",
        cal.get(Calendar.HOUR_OF_DAY),
        cal.get(Calendar.MINUTE),
    )
    val hudMode = remember(state.resolved, snap.plugged, snap.targetFps) {
        val packShort = when (state.resolved.packId) {
            "gallery" -> "GAL"
            "telemetry" -> "OSC"
            "riso" -> "RISO"
            "tactical" -> "TAC"
            "pixel" -> "PIXEL"
            else -> state.resolved.packId.take(4).uppercase(Locale.US)
        }
        val varUpper = state.resolved.variantId.uppercase(Locale.US)
        if (snap.plugged) "$packShort // $varUpper · ${snap.targetFps}FPS" else "ECO // STATIC · 0FPS"
    }

    val swatches = listOf(
        "Seed" to Color(derived.seedArgb),
        "Primary" to Color(derived.studioPrimaryArgb),
        "Second" to Color(derived.studioSecondaryArgb),
        "Core" to Color(derived.ad2CoreArgb),
        "Surface" to Color(derived.surfaceContainerArgb),
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = cs.surfaceContainer.copy(alpha = 0.92f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "莫奈色系与 AD-2 联动",
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = CircleShape,
                    color = cs.tertiaryContainer,
                ) {
                    Text(
                        text = "${state.resolved.monet.style} · 2026",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            }

            // Connected 5-segment M3 tonal palette bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                swatches.forEachIndexed { idx, (caption, rawColor) ->
                    val animatedSwatch by animateColorAsState(
                        targetValue = rawColor,
                        animationSpec = tween(360),
                        label = "monet_swatch_$idx",
                    )
                    val shape = when (idx) {
                        0 -> RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp, topEnd = 4.dp, bottomEnd = 4.dp)
                        swatches.lastIndex -> RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 12.dp, bottomEnd = 12.dp)
                        else -> RoundedCornerShape(4.dp)
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(14.dp)
                                .clip(shape)
                                .background(animatedSwatch),
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = caption,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Live AD-2 desktop preview stage
            val gradEnd = Color(PackParser.hexToArgbInt(state.resolved.colors.secondary, derived.secondaryArgb))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color(derived.surfaceLowestArgb),
                                Color(derived.seedArgb).copy(alpha = 0.45f),
                                gradEnd.copy(alpha = 0.35f),
                            ),
                        ),
                    )
                    .padding(horizontal = 9.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0x990D0D14),
                    ) {
                        Text(
                            text = "$timeText · ${if (snap.plugged) "CHG" else "BAT"} ${snap.batteryPct}%\n$hudMode",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFF0EDF7),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                        )
                    }
                    Ad2MiniIconsPreview(
                        blade = Color(derived.ad2BladeArgb),
                        quartzFill = Color(derived.ad2QuartzFillArgb),
                        quartzRim = Color(derived.ad2QuartzRimArgb),
                        core = Color(derived.ad2CoreArgb),
                        iconSize = 24.dp,
                    )
                }
            }

            // Compact clickable diagnostics row
            Surface(
                onClick = onOpenDiagnostics,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = cs.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val leftSummary = if (state.packErrors.isEmpty()) {
                        "校验 OK · ${state.packs.size} 包 / $artworkCount 原画 · ColorBlendr 就绪"
                    } else {
                        "发现 ${state.packErrors.size} 项主题包异常"
                    }
                    Text(
                        text = leftSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.packErrors.isEmpty()) cs.onSurfaceVariant else cs.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "引擎诊断 ▸",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemeEnginesCard(
    packs: List<ThemePack>,
    currentSpec: EndpointSpec,
    isWide: Boolean,
    onSelectEndpoint: (EndpointSpec) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = cs.surfaceContainer.copy(alpha = 0.92f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "5 大主题引擎与时段变体",
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${packs.size} PACKS",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }

            val cols = if (isWide) 5 else 2
            val rows = packs.chunked(cols)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (rowPacks in rows) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (c in 0 until cols) {
                            if (c < rowPacks.size) {
                                PackEngineTile(
                                    pack = rowPacks[c],
                                    currentSpec = currentSpec,
                                    onSelectEndpoint = onSelectEndpoint,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PackEngineTile(
    pack: ThemePack,
    currentSpec: EndpointSpec,
    onSelectEndpoint: (EndpointSpec) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val isActivePack = currentSpec.packId == pack.id
    val firstVariant = pack.variants.values.firstOrNull()
    val isNearest = firstVariant != null &&
        (firstVariant.scene == "pixel_rooftop" || firstVariant.sampling == "nearest")

    val corner by animateDpAsState(
        targetValue = if (isActivePack) 22.dp else 16.dp,
        animationSpec = tween(240),
        label = "pack_corner",
    )
    val bg by animateColorAsState(
        targetValue = if (isActivePack) cs.primaryContainer.copy(alpha = 0.52f) else cs.surfaceContainerHigh,
        animationSpec = tween(240),
        label = "pack_bg",
    )

    Surface(
        onClick = {
            if (firstVariant != null) {
                onSelectEndpoint(
                    EndpointSpec(
                        packId = pack.id,
                        variantId = firstVariant.id,
                        artworkId = firstVariant.artworks.firstOrNull()?.id ?: "",
                    ),
                )
            }
        },
        modifier = modifier,
        shape = RoundedCornerShape(corner),
        color = bg,
        border = if (isActivePack) BorderStroke(1.8.dp, cs.primary) else null,
    ) {
        Column(
            modifier = Modifier.padding(7.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            PackSceneBanner(
                packId = pack.id,
                firstVariant = firstVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = pack.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (isNearest) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = cs.tertiaryContainer,
                    ) {
                        Text(
                            text = "8×",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (variant in pack.variants.values) {
                    val selected = isActivePack && currentSpec.variantId == variant.id
                    Surface(
                        onClick = {
                            onSelectEndpoint(
                                EndpointSpec(
                                    packId = pack.id,
                                    variantId = variant.id,
                                    artworkId = variant.artworks.firstOrNull()?.id ?: "",
                                ),
                            )
                        },
                        shape = CircleShape,
                        color = if (selected) cs.primary else cs.surfaceContainerHighest.copy(alpha = 0.85f),
                    ) {
                        Text(
                            text = variant.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (selected) cs.onPrimary else cs.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtworksGalleryCard(
    artworks: List<IndexedArtwork>,
    currentSpec: EndpointSpec,
    columns: Int,
    onSelectEndpoint: (EndpointSpec) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val activeIdx = remember(artworks, currentSpec) {
        artworks.indexOfFirst { item ->
            currentSpec.packId == item.pack.id &&
                currentSpec.variantId == item.variant.id &&
                (currentSpec.artworkId == item.entry.id ||
                    (currentSpec.artworkId.isEmpty() && item.variant.artworks.firstOrNull()?.id == item.entry.id))
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = cs.surfaceContainer.copy(alpha = 0.92f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "画师原画典藏（${artworks.size} 幅本地同步）",
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = CircleShape,
                    color = if (activeIdx >= 0) cs.primaryContainer else cs.surfaceContainerHigh,
                ) {
                    Text(
                        text = if (activeIdx >= 0) {
                            String.format(Locale.US, "%02d / %02d ACTIVE", activeIdx + 1, artworks.size)
                        } else {
                            String.format(Locale.US, "%02d ARTWORKS", artworks.size)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (activeIdx >= 0) cs.onPrimaryContainer else cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            }

            if (artworks.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = cs.surfaceContainerHigh,
                ) {
                    Text(
                        text = "当前为内置程序化画廊兜底态，点击右上角「同步原画」即可增量拉取本地 9 幅高分原画。",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            } else {
                val rows = artworks.chunked(columns)
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    for (rowItems in rows) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            for (c in 0 until columns) {
                                if (c < rowItems.size) {
                                    val item = rowItems[c]
                                    val isSelected = activeIdx >= 0 && artworks[activeIdx].oneBasedIndex == item.oneBasedIndex
                                    ArtworkVisualTile(
                                        item = item,
                                        selected = isSelected,
                                        onClick = {
                                            onSelectEndpoint(
                                                EndpointSpec(
                                                    packId = item.pack.id,
                                                    variantId = item.variant.id,
                                                    artworkId = item.entry.id,
                                                ),
                                            )
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                } else {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtworkVisualTile(
    item: IndexedArtwork,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val corner by animateDpAsState(
        targetValue = if (selected) 20.dp else 15.dp,
        animationSpec = tween(220),
        label = "art_corner",
    )

    val bitmap = rememberArtworkThumbnail(item.pack.rootDir, item.entry.file)
    val seedColor = Color(
        PackParser.hexToArgbInt(
            item.entry.monet?.seed?.ifBlank { item.entry.colors.primary } ?: item.entry.colors.primary,
            0xFF8A56AC.toInt(),
        ),
    )
    val gradStart = Color(PackParser.hexToArgbInt(item.entry.colors.primary, 0xFF4A3668.toInt()))
    val gradEnd = Color(PackParser.hexToArgbInt(item.entry.colors.secondary, 0xFF1F2233.toInt()))

    Surface(
        onClick = onClick,
        modifier = modifier.height(76.dp),
        shape = RoundedCornerShape(corner),
        color = cs.surfaceContainerHigh,
        border = if (selected) BorderStroke(2.dp, cs.primary) else null,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = item.entry.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(listOf(gradStart, gradEnd))),
                )
            }

            // Bottom gradient scrim for guaranteed title contrast
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.42f to Color(0x28090910),
                            1.0f to Color(0xD80A0910),
                        ),
                    ),
            )

            // Top-right slot + Monet seed indicator
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp),
                shape = CircleShape,
                color = if (selected) cs.primary else Color(0xAA101018),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (selected) cs.onPrimary else seedColor),
                    )
                    Text(
                        text = if (selected) "当前" else item.variant.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) cs.onPrimary else Color(0xFFEBE7F5),
                    )
                }
            }

            // Bottom title + index
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.entry.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color(0xFFF6F3FC),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = String.format(Locale.US, "%02d", item.oneBasedIndex),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFD0C9DF),
                )
            }
        }
    }
}

@Composable
private fun rememberArtworkThumbnail(rootDir: File?, relPath: String): ImageBitmap? {
    val key = remember(rootDir, relPath) {
        if (rootDir != null && relPath.isNotBlank()) File(rootDir, relPath).absolutePath else ""
    }
    var image by remember(key) {
        mutableStateOf(if (key.isNotEmpty()) ARTWORK_THUMB_CACHE.get(key) else null)
    }

    LaunchedEffect(key) {
        if (key.isEmpty() || image != null) return@LaunchedEffect
        val decoded = withContext(Dispatchers.IO) {
            val file = File(key)
            if (!file.isFile) return@withContext null
            runCatching {
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = 12
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
            }.getOrNull()
        }
        if (decoded != null) {
            ARTWORK_THUMB_CACHE.put(key, decoded)
            image = decoded
        }
    }
    return image
}

@Composable
private fun DiagnosticsDialog(
    state: StudioUiState,
    artworkCount: Int,
    onDismiss: () -> Unit,
) {
    val snap = state.telemetry
    val cs = MaterialTheme.colorScheme
    val extraSlots = (state.packs.size - 5).coerceAtLeast(0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Y700 动态引擎诊断", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DiagRow("电源与帧率", "${if (snap.plugged) "插电 AC/USB" else "电池离电"} ${snap.batteryPct}% · ${snap.measuredFps}/${snap.targetFps} FPS")
                DiagRow("壁纸画布", "${if (snap.visible) "VISIBLE 渲染中" else "HIDDEN 挂起"} · 累计 ${snap.framesRenderedTotal} 帧")
                DiagRow("莫奈配置", "${state.resolved.monet.style} · Seed ${state.resolved.monet.seed}")
                DiagRow("回环桥同步", snap.bridgeSyncNote)
                DiagRow("已加载资产", "${state.packs.size} 主题包 · $artworkCount 原画 · Slot 6+ ${if (extraSlots > 0) "已挂载($extraSlots)" else "空闲"}")
                DiagRow("扩展目录", state.externalPacksDir)
                if (state.packErrors.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    state.packErrors.entries.take(3).forEach { (k, v) ->
                        Text("$k: $v", style = MaterialTheme.typography.bodySmall, color = cs.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}

@Composable
private fun DiagRow(label: String, value: String) {
    val cs = MaterialTheme.colorScheme
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = cs.primary)
        Text(value, style = MaterialTheme.typography.bodySmall, color = cs.onSurface)
    }
}

private fun formatSigned(value: Float): String {
    val prefix = if (value >= 0f) "+" else ""
    return String.format(Locale.US, "%s%.2f", prefix, value)
}
