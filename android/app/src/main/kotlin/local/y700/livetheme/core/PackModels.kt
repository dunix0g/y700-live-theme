package local.y700.livetheme.core

import org.json.JSONObject
import java.io.File

data class GradeConfig(
    val saturation: Float = 1.0f,
    val exposure: Float = 0.0f,
    val temperature: Float = 0.0f,
    val contrast: Float = 1.0f,
    val vignette: Float = 0.0f
)

data class GradeOverride(
    val saturationDelta: Float = 0.0f,
    val exposureDelta: Float = 0.0f,
    val temperatureDelta: Float = 0.0f
) {
    val isIdentity: Boolean
        get() = saturationDelta == 0f && exposureDelta == 0f && temperatureDelta == 0f

    fun applyTo(base: GradeConfig): GradeConfig = base.copy(
        saturation = (base.saturation + saturationDelta).coerceIn(0.0f, 2.0f),
        exposure = (base.exposure + exposureDelta).coerceIn(-1.0f, 1.0f),
        temperature = (base.temperature + temperatureDelta).coerceIn(-1.0f, 1.0f)
    )
}

data class OscConfig(
    val y: Float = 0.64f,
    val amp: Float = 0.028f,
    val freq: Float = 3.0f,
    val speed: Float = 0.24f,
    val widthPx: Float = 1.6f
) {
    fun toGlCfg(): FloatArray = floatArrayOf(1.0f - y, amp, freq, speed)
}

data class MonetColors(
    val primary: String,
    val secondary: String,
    val tertiary: String,
    val darkTheme: Boolean,
    val darkText: Boolean
)

data class MonetProfile(
    val seed: String,
    val style: String = "TONAL_SPOT",
    val accentSaturation: Int = 110,
    val backgroundSaturation: Int = 90,
    val backgroundLightness: Int = 100,
    val pitchBlack: Boolean = false,
    val accurateShades: Boolean = true
) {
    fun toColorBlendrConfigJson(): String = JSONObject().apply {
        put("seedColor", seed.uppercase())
        put("monetStyle", style.uppercase())
        put("accentSaturation", accentSaturation.coerceIn(0, 200))
        put("backgroundSaturation", backgroundSaturation.coerceIn(0, 200))
        put("backgroundLightness", backgroundLightness.coerceIn(0, 200))
        put("pitchBlack", pitchBlack)
        put("accurateShades", accurateShades)
    }.toString()

    fun toBridgeEventJson(): JSONObject = JSONObject().apply {
        put("seed", seed.uppercase())
        put("style", style.uppercase())
        put("accent_saturation", accentSaturation.coerceIn(0, 200))
        put("background_saturation", backgroundSaturation.coerceIn(0, 200))
        put("background_lightness", backgroundLightness.coerceIn(0, 200))
    }

    companion object {
        val VALID_STYLES = setOf(
            "TONAL_SPOT", "VIBRANT", "EXPRESSIVE", "RAINBOW", "FRUIT_SALAD",
            "SPRITZ", "MONOCHROMATIC", "FIDELITY", "CONTENT", "CMF"
        )
    }
}

data class OverlayConfig(
    val enabled: Boolean = true,
    val style: String = "minimal",
    val anchor: String = "bottom-left",
    val items: List<String> = listOf("time", "battery", "tag")
)

data class ArtworkEntry(
    val id: String,
    val title: String,
    val file: String,
    val slot: String = "",
    val focus: Pair<Float, Float>,
    val grade: GradeConfig?,
    val colors: MonetColors,
    val monet: MonetProfile? = null
)

data class SceneParams(
    val uBg: FloatArray,
    val uInk: FloatArray,
    val uAccent: FloatArray,
    val uSub: FloatArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SceneParams) return false
        return uBg.contentEquals(other.uBg) &&
            uInk.contentEquals(other.uInk) &&
            uAccent.contentEquals(other.uAccent) &&
            uSub.contentEquals(other.uSub)
    }

    override fun hashCode(): Int {
        var result = uBg.contentHashCode()
        result = 31 * result + uInk.contentHashCode()
        result = 31 * result + uAccent.contentHashCode()
        result = 31 * result + uSub.contentHashCode()
        return result
    }
}

data class ThemeVariant(
    val id: String,
    val label: String,
    val scene: String,
    val sampling: String,
    val logicalSize: Pair<Int, Int>,
    val params: SceneParams,
    val extra: FloatArray,
    val paletteFlat: FloatArray?,
    val grade: GradeConfig,
    val focus: Pair<Float, Float>,
    val osc: OscConfig?,
    val colors: MonetColors,
    val monet: MonetProfile = MonetProfile(seed = colors.primary),
    val overlay: OverlayConfig,
    val artworks: List<ArtworkEntry>
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ThemeVariant) return false
        return id == other.id &&
            label == other.label &&
            scene == other.scene &&
            sampling == other.sampling &&
            logicalSize == other.logicalSize &&
            params == other.params &&
            extra.contentEquals(other.extra) &&
            (paletteFlat?.contentEquals(other.paletteFlat) ?: (other.paletteFlat == null)) &&
            grade == other.grade &&
            focus == other.focus &&
            osc == other.osc &&
            colors == other.colors &&
            monet == other.monet &&
            overlay == other.overlay &&
            artworks == other.artworks
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + scene.hashCode()
        result = 31 * result + sampling.hashCode()
        result = 31 * result + logicalSize.hashCode()
        result = 31 * result + params.hashCode()
        result = 31 * result + extra.contentHashCode()
        result = 31 * result + (paletteFlat?.contentHashCode() ?: 0)
        result = 31 * result + grade.hashCode()
        result = 31 * result + focus.hashCode()
        result = 31 * result + (osc?.hashCode() ?: 0)
        result = 31 * result + colors.hashCode()
        result = 31 * result + monet.hashCode()
        result = 31 * result + overlay.hashCode()
        result = 31 * result + artworks.hashCode()
        return result
    }
}

data class ThemePack(
    val id: String,
    val name: String,
    val description: String,
    val version: String,
    val order: Int,
    val source: String,
    val rootDir: File?,
    val variants: LinkedHashMap<String, ThemeVariant>
)

data class EndpointSpec(
    val packId: String,
    val variantId: String,
    val artworkId: String = ""
)

data class ResolvedEndpoint(
    val packId: String,
    val packName: String,
    val source: String,
    val rootDir: File?,
    val variantId: String,
    val variantLabel: String,
    val artworkId: String,
    val artworkTitle: String,
    val artworkRelFile: String?,
    val scene: String,
    val isNearest: Boolean,
    val baseLogicalSize: Pair<Int, Int>,
    val focus: Pair<Float, Float>,
    val focusGl: Pair<Float, Float>,
    val grade: GradeConfig,
    val params: SceneParams,
    val colors: MonetColors,
    val monet: MonetProfile = MonetProfile(seed = colors.primary),
    val osc: OscConfig?,
    val extra: FloatArray,
    val paletteFlat: FloatArray?,
    val overlay: OverlayConfig
) {
    fun orientedLogicalSize(surfaceW: Int, surfaceH: Int): Pair<Int, Int> {
        val longSide = maxOf(baseLogicalSize.first, baseLogicalSize.second)
        val shortSide = minOf(baseLogicalSize.first, baseLogicalSize.second)
        return if (surfaceW >= surfaceH) {
            longSide to shortSide
        } else {
            shortSide to longSide
        }
    }

    val textureKey: String?
        get() = artworkRelFile?.let { "$packId/$it@${rootDir?.absolutePath ?: "assets"}" }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ResolvedEndpoint) return false
        return packId == other.packId &&
            packName == other.packName &&
            source == other.source &&
            rootDir == other.rootDir &&
            variantId == other.variantId &&
            variantLabel == other.variantLabel &&
            artworkId == other.artworkId &&
            artworkTitle == other.artworkTitle &&
            artworkRelFile == other.artworkRelFile &&
            scene == other.scene &&
            isNearest == other.isNearest &&
            baseLogicalSize == other.baseLogicalSize &&
            focus == other.focus &&
            focusGl == other.focusGl &&
            grade == other.grade &&
            params == other.params &&
            colors == other.colors &&
            monet == other.monet &&
            osc == other.osc &&
            extra.contentEquals(other.extra) &&
            (paletteFlat?.contentEquals(other.paletteFlat) ?: (other.paletteFlat == null)) &&
            overlay == other.overlay
    }

    override fun hashCode(): Int {
        var result = packId.hashCode()
        result = 31 * result + packName.hashCode()
        result = 31 * result + source.hashCode()
        result = 31 * result + (rootDir?.hashCode() ?: 0)
        result = 31 * result + variantId.hashCode()
        result = 31 * result + variantLabel.hashCode()
        result = 31 * result + artworkId.hashCode()
        result = 31 * result + artworkTitle.hashCode()
        result = 31 * result + (artworkRelFile?.hashCode() ?: 0)
        result = 31 * result + scene.hashCode()
        result = 31 * result + isNearest.hashCode()
        result = 31 * result + baseLogicalSize.hashCode()
        result = 31 * result + focus.hashCode()
        result = 31 * result + focusGl.hashCode()
        result = 31 * result + grade.hashCode()
        result = 31 * result + params.hashCode()
        result = 31 * result + colors.hashCode()
        result = 31 * result + monet.hashCode()
        result = 31 * result + (osc?.hashCode() ?: 0)
        result = 31 * result + extra.contentHashCode()
        result = 31 * result + (paletteFlat?.contentHashCode() ?: 0)
        result = 31 * result + overlay.hashCode()
        return result
    }
}

data class ScheduleRule(
    val id: String,
    val atMinutes: Int,
    val atText: String,
    val enabled: Boolean = true,
    val whenActivePack: String? = null,
    val target: EndpointSpec,
    val transitionShader: String,
    val durationMs: Int,
    val nightMode: String? = null
)

data class ManualPolicy(
    val hold: String = "until_next_rule",
    val transitionByTarget: Map<String, String> = emptyMap(),
    val exitTransitionBySource: Map<String, String> = emptyMap()
)

data class UnpluggedPolicy(
    val fps: Int = 0,
    val manualTransition: String = "short",
    val shortMs: Int = 420,
    val scheduledTransition: String = "snap"
)

data class RuleProfile(
    val id: String,
    val name: String,
    val rules: List<ScheduleRule>,
    val manual: ManualPolicy,
    val unplugged: UnpluggedPolicy,
    val bridgeUrl: String = "http://127.0.0.1:47700",
    val iconRefresh: Boolean = true
)
