package local.y700.livetheme.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object PackParser {
    private val HEX_6_STRICT = Regex("^#[0-9A-Fa-f]{6}$")
    private val HEX_6_CLEAN = Regex("^[0-9A-Fa-f]{6}$")

    fun hexToRgbFloats(hex: String?, fallback: FloatArray = floatArrayOf(0.5f, 0.5f, 0.5f)): FloatArray {
        if (hex == null) return fallback.copyOf()
        val clean = hex.trim().removePrefix("#")
        if (!HEX_6_CLEAN.matches(clean)) return fallback.copyOf()
        val n = clean.toInt(16)
        return floatArrayOf(
            ((n shr 16) and 0xFF) / 255.0f,
            ((n shr 8) and 0xFF) / 255.0f,
            (n and 0xFF) / 255.0f
        )
    }

    fun hexToArgbInt(hex: String?, fallback: Int = 0xFF808080.toInt()): Int {
        if (hex == null) return fallback
        val clean = hex.trim().removePrefix("#")
        if (!HEX_6_CLEAN.matches(clean)) return fallback
        return (0xFF shl 24) or clean.toInt(16)
    }

    fun focusJsonToGl(focus: Pair<Float, Float>): Pair<Float, Float> {
        val fx = if (focus.first.isFinite()) focus.first else 0.5f
        val fy = if (focus.second.isFinite()) focus.second else 0.5f
        return fx to (1.0f - fy)
    }

    fun parsePack(jsonText: String, source: String = "packs", rootDir: File? = null): ThemePack {
        val root = try {
            JSONObject(jsonText)
        } catch (e: Exception) {
            throw IllegalArgumentException("Invalid pack JSON: ${e.message}", e)
        }

        val schema = root.optInt("schema", -1)
        if (schema != 1) {
            throw IllegalArgumentException("Unsupported pack schema: $schema")
        }

        val packId = root.optString("id", "").trim()
        if (packId.isEmpty()) {
            throw IllegalArgumentException("Pack id must be non-empty")
        }

        val packName = root.optString("name", "").trim()
        if (packName.isEmpty()) {
            throw IllegalArgumentException("Pack name must be non-empty")
        }

        val description = root.optString("description", "")
        val version = root.optString("version", "1.0.0")
        val order = root.optInt("order", 999)

        val variantsObj = root.optJSONObject("variants")
            ?: throw IllegalArgumentException("Pack '$packId': missing variants object")
        if (variantsObj.length() == 0) {
            throw IllegalArgumentException("Pack '$packId': variants must be non-empty")
        }

        val variants = LinkedHashMap<String, ThemeVariant>()
        val keyIter = variantsObj.keys()
        while (keyIter.hasNext()) {
            val variantId = keyIter.next()
            val varObj = variantsObj.optJSONObject(variantId)
                ?: throw IllegalArgumentException("Pack '$packId': variant '$variantId' must be an object")
            variants[variantId] = parseVariant(packId, variantId, varObj)
        }

        return ThemePack(
            id = packId,
            name = packName,
            description = description,
            version = version,
            order = order,
            source = source,
            rootDir = rootDir,
            variants = variants
        )
    }

    private fun parseVariant(packId: String, variantId: String, obj: JSONObject): ThemeVariant {
        val ctx = "$packId:$variantId"
        val label = obj.optString("label", variantId).ifBlank { variantId }
        val scene = obj.optString("scene", "").trim()
        if (scene.isEmpty()) {
            throw IllegalArgumentException("$ctx: missing scene")
        }

        val sampling = obj.optString("sampling", "linear").trim()
        if (sampling != "linear" && sampling != "nearest") {
            throw IllegalArgumentException("$ctx: invalid sampling '$sampling'")
        }

        val logicalSize = parseLogicalSize(obj.optJSONArray("logical_size"), ctx, required = (scene == "pixel_rooftop"))

        val paletteFlat = parsePalette(obj.optJSONArray("palette"), ctx, required = (scene == "pixel_rooftop"))

        if (scene == "pixel_rooftop") {
            if (sampling != "nearest") {
                throw IllegalArgumentException("$ctx: pixel_rooftop requires sampling='nearest'")
            }
            if (paletteFlat == null || paletteFlat.size != 48) {
                throw IllegalArgumentException("$ctx: pixel_rooftop requires 16-color palette")
            }
        }

        val colors = parseColors(obj.optJSONObject("colors"), ctx)
        val monet = if (obj.has("monet") && !obj.isNull("monet")) {
            parseMonet(obj.optJSONObject("monet"), colors, ctx)
        } else {
            MonetProfile(seed = colors.primary)
        }
        val focus = parseFocus(obj.optJSONArray("focus"), ctx)
        val params = parseSceneParams(obj.optJSONObject("params"), colors, ctx)
        val extra = parseExtra(obj.optJSONArray("extra"))
        val grade = parseGrade(obj.optJSONObject("grade"))
        val osc = if (obj.has("osc") && !obj.isNull("osc")) {
            parseOsc(obj.optJSONObject("osc"), ctx)
        } else {
            null
        }
        val overlay = parseOverlay(obj.optJSONObject("overlay"))

        val artworks = ArrayList<ArtworkEntry>()
        if (obj.has("artworks") && !obj.isNull("artworks")) {
            val artArr = obj.optJSONArray("artworks")
                ?: throw IllegalArgumentException("$ctx.artworks: must be an array")
            for (i in 0 until artArr.length()) {
                val artObj = artArr.optJSONObject(i)
                    ?: throw IllegalArgumentException("$ctx.artworks[$i]: must be an object")
                artworks.add(parseArtwork(artObj, "$ctx.artworks[$i]"))
            }
        }

        return ThemeVariant(
            id = variantId,
            label = label,
            scene = scene,
            sampling = sampling,
            logicalSize = logicalSize,
            params = params,
            extra = extra,
            paletteFlat = paletteFlat,
            grade = grade,
            focus = focus,
            osc = osc,
            colors = colors,
            monet = monet,
            overlay = overlay,
            artworks = artworks
        )
    }

    private fun parseLogicalSize(arr: JSONArray?, ctx: String, required: Boolean): Pair<Int, Int> {
        if (arr == null) {
            if (required) {
                throw IllegalArgumentException("$ctx: missing logical_size [w, h]")
            }
            return 380 to 238
        }
        if (arr.length() != 2) {
            throw IllegalArgumentException("$ctx: logical_size must have 2 positive integers")
        }
        val w = arr.optInt(0, -1)
        val h = arr.optInt(1, -1)
        if (w <= 0 || h <= 0) {
            throw IllegalArgumentException("$ctx: logical_size dimensions must be positive, got [$w, $h]")
        }
        return w to h
    }

    private fun parsePalette(arr: JSONArray?, ctx: String, required: Boolean): FloatArray? {
        if (arr == null) {
            if (required) {
                throw IllegalArgumentException("$ctx: pixel_rooftop requires 16-color palette")
            }
            return null
        }
        if (arr.length() != 16) {
            throw IllegalArgumentException("$ctx: palette must contain exactly 16 colors, got ${arr.length()}")
        }
        val flat = FloatArray(48)
        for (i in 0 until 16) {
            val hex = requireValidHex(arr.opt(i), "$ctx.palette[$i]")
            val rgb = hexToRgbFloats(hex)
            flat[i * 3] = rgb[0]
            flat[i * 3 + 1] = rgb[1]
            flat[i * 3 + 2] = rgb[2]
        }
        return flat
    }

    private fun parseColors(obj: JSONObject?, ctx: String): MonetColors {
        if (obj == null) {
            throw IllegalArgumentException("$ctx: missing colors object")
        }
        val primary = requireValidHex(obj.opt("primary"), "$ctx.colors.primary")
        val secondary = requireValidHex(obj.opt("secondary"), "$ctx.colors.secondary")
        val tertiary = requireValidHex(obj.opt("tertiary"), "$ctx.colors.tertiary")
        val darkTheme = requireBoolean(obj, "dark_theme", "$ctx.colors.dark_theme")
        val darkText = requireBoolean(obj, "dark_text", "$ctx.colors.dark_text")
        return MonetColors(
            primary = primary,
            secondary = secondary,
            tertiary = tertiary,
            darkTheme = darkTheme,
            darkText = darkText
        )
    }

    private fun parseMonet(obj: JSONObject?, fallbackColors: MonetColors, ctx: String): MonetProfile {
        if (obj == null) {
            throw IllegalArgumentException("$ctx.monet: must be an object")
        }
        val seed = if (obj.has("seed") && !obj.isNull("seed")) {
            requireValidHex(obj.opt("seed"), "$ctx.monet.seed")
        } else {
            fallbackColors.primary
        }
        val rawStyle = obj.optString("style", "TONAL_SPOT").trim().uppercase()
        if (rawStyle !in MonetProfile.VALID_STYLES) {
            throw IllegalArgumentException("$ctx.monet.style: unsupported style '$rawStyle'")
        }
        val accentSat = optBoundedInt(obj, "accent_saturation", 110, 0, 200, "$ctx.monet.accent_saturation")
        val bgSat = optBoundedInt(obj, "background_saturation", 90, 0, 200, "$ctx.monet.background_saturation")
        val bgLight = optBoundedInt(obj, "background_lightness", 100, 0, 200, "$ctx.monet.background_lightness")
        val pitchBlack = optStrictBoolean(obj, "pitch_black", false, "$ctx.monet.pitch_black")
        val accurateShades = optStrictBoolean(obj, "accurate_shades", true, "$ctx.monet.accurate_shades")
        return MonetProfile(
            seed = seed,
            style = rawStyle,
            accentSaturation = accentSat,
            backgroundSaturation = bgSat,
            backgroundLightness = bgLight,
            pitchBlack = pitchBlack,
            accurateShades = accurateShades
        )
    }

    private fun parseSceneParams(obj: JSONObject?, colors: MonetColors, ctx: String): SceneParams {
        val bgHex = readOptionalHex(obj, "uBg", "$ctx.params.uBg")
        val inkHex = readOptionalHex(obj, "uInk", "$ctx.params.uInk")
        val accentHex = readOptionalHex(obj, "uAccent", "$ctx.params.uAccent")
        val subHex = readOptionalHex(obj, "uSub", "$ctx.params.uSub")

        return SceneParams(
            uBg = hexToRgbFloats(bgHex, hexToRgbFloats(colors.primary, floatArrayOf(0.08f, 0.09f, 0.11f))),
            uInk = hexToRgbFloats(inkHex, hexToRgbFloats(colors.secondary, floatArrayOf(0.85f, 0.83f, 0.78f))),
            uAccent = hexToRgbFloats(accentHex, hexToRgbFloats(colors.tertiary, floatArrayOf(0.91f, 0.64f, 0.23f))),
            uSub = hexToRgbFloats(subHex, floatArrayOf(0.16f, 0.18f, 0.21f))
        )
    }

    private fun readOptionalHex(obj: JSONObject?, key: String, ctx: String): String? {
        if (obj == null || !obj.has(key) || obj.isNull(key)) return null
        return requireValidHex(obj.opt(key), ctx)
    }

    private fun parseFocus(arr: JSONArray?, ctx: String): Pair<Float, Float> {
        if (arr == null || arr.length() != 2) {
            throw IllegalArgumentException("$ctx: focus must be [fx, fy] in [0..1]")
        }
        val fx = requireFiniteNumber(arr.opt(0), "$ctx.focus[0]").toFloat()
        val fy = requireFiniteNumber(arr.opt(1), "$ctx.focus[1]").toFloat()
        if (fx !in 0.0f..1.0f || fy !in 0.0f..1.0f) {
            throw IllegalArgumentException("$ctx: focus must be in [0..1], got [$fx, $fy]")
        }
        return fx to fy
    }

    private fun parseExtra(arr: JSONArray?): FloatArray {
        val out = FloatArray(4)
        if (arr == null) return out
        val count = minOf(4, arr.length())
        for (i in 0 until count) {
            val v = arr.optDouble(i, 0.0)
            out[i] = if (v.isFinite()) v.toFloat() else 0.0f
        }
        return out
    }

    private fun parseGrade(obj: JSONObject?): GradeConfig {
        if (obj == null) return GradeConfig()
        return GradeConfig(
            saturation = optFiniteFloat(obj, "saturation", 1.0f),
            exposure = optFiniteFloat(obj, "exposure", 0.0f),
            temperature = optFiniteFloat(obj, "temperature", 0.0f),
            contrast = optFiniteFloat(obj, "contrast", 1.0f),
            vignette = optFiniteFloat(obj, "vignette", 0.0f)
        )
    }

    private fun parseOsc(obj: JSONObject?, ctx: String): OscConfig {
        if (obj == null) {
            throw IllegalArgumentException("$ctx.osc: must be an object")
        }
        val y = requireFiniteNumber(obj.opt("y"), "$ctx.osc.y").toFloat()
        if (y !in 0.0f..1.0f) {
            throw IllegalArgumentException("$ctx.osc.y: must be in [0, 1], got $y")
        }
        val amp = requireFiniteNumber(obj.opt("amp"), "$ctx.osc.amp").toFloat()
        val freq = requireFiniteNumber(obj.opt("freq"), "$ctx.osc.freq").toFloat()
        val speed = requireFiniteNumber(obj.opt("speed"), "$ctx.osc.speed").toFloat()
        val widthPx = requireFiniteNumber(obj.opt("width_px"), "$ctx.osc.width_px").toFloat()
        return OscConfig(y = y, amp = amp, freq = freq, speed = speed, widthPx = widthPx)
    }

    private fun parseOverlay(obj: JSONObject?): OverlayConfig {
        if (obj == null) return OverlayConfig()
        val enabled = obj.optBoolean("enabled", true)
        val style = obj.optString("style", "minimal").ifBlank { "minimal" }
        val anchor = obj.optString("anchor", "bottom-left").ifBlank { "bottom-left" }
        val itemsArr = obj.optJSONArray("items")
        val items = if (itemsArr != null) {
            val list = ArrayList<String>(itemsArr.length())
            for (i in 0 until itemsArr.length()) {
                val item = itemsArr.optString(i, "").trim()
                if (item.isNotEmpty()) list.add(item)
            }
            list
        } else {
            listOf("time", "battery", "tag")
        }
        return OverlayConfig(enabled = enabled, style = style, anchor = anchor, items = items)
    }

    private fun parseArtwork(obj: JSONObject, ctx: String): ArtworkEntry {
        val id = obj.optString("id", "").trim()
        if (id.isEmpty()) {
            throw IllegalArgumentException("$ctx: missing artwork id")
        }
        val title = obj.optString("title", id).ifBlank { id }
        val relFile = obj.optString("file", "").trim()
        validateSafeRelPath(relFile, "$ctx.file")
        val slot = obj.optString("slot", "")
        val focus = parseFocus(obj.optJSONArray("focus"), ctx)
        val grade = if (obj.has("grade") && !obj.isNull("grade")) {
            parseGrade(obj.optJSONObject("grade"))
        } else {
            null
        }
        val colors = parseColors(obj.optJSONObject("colors"), ctx)
        val monet = if (obj.has("monet") && !obj.isNull("monet")) {
            parseMonet(obj.optJSONObject("monet"), colors, ctx)
        } else {
            null
        }
        return ArtworkEntry(
            id = id,
            title = title,
            file = relFile,
            slot = slot,
            focus = focus,
            grade = grade,
            colors = colors,
            monet = monet
        )
    }

    fun parseProfile(jsonText: String): RuleProfile {
        val root = try {
            JSONObject(jsonText)
        } catch (e: Exception) {
            throw IllegalArgumentException("Invalid profile JSON: ${e.message}", e)
        }

        val schema = root.optInt("schema", -1)
        if (schema != 1) {
            throw IllegalArgumentException("Unsupported profile schema: $schema")
        }

        val id = root.optString("id", "").trim()
        if (id.isEmpty()) {
            throw IllegalArgumentException("Profile id must be non-empty")
        }
        val name = root.optString("name", id).ifBlank { id }

        val rulesArr = root.optJSONArray("rules")
            ?: throw IllegalArgumentException("Profile '$id': missing rules array")
        if (rulesArr.length() == 0) {
            throw IllegalArgumentException("Profile '$id': rules must be non-empty")
        }

        val rules = ArrayList<ScheduleRule>(rulesArr.length())
        for (i in 0 until rulesArr.length()) {
            val rObj = rulesArr.optJSONObject(i)
                ?: throw IllegalArgumentException("Profile '$id': rules[$i] must be an object")
            val rCtx = "Profile '$id': rules[$i]"
            val ruleId = rObj.optString("id", "rule_$i").ifBlank { "rule_$i" }
            val atText = rObj.optString("at", "").trim()
            val atMinutes = RuleEngine.parseTimeToMinutes(atText)
            val enabled = rObj.optBoolean("enabled", true)

            val whenActivePack = rObj.optJSONObject("when")
                ?.optString("active_pack", "")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

            val targetObj = rObj.optJSONObject("target")
                ?: throw IllegalArgumentException("$rCtx: missing target object")
            val targetPack = targetObj.optString("pack", "").trim()
            val targetVariant = targetObj.optString("variant", "").trim()
            val targetArtwork = targetObj.optString("artwork", "").trim()
            if (targetPack.isEmpty() || targetVariant.isEmpty()) {
                throw IllegalArgumentException("$rCtx: target pack and variant must be non-empty")
            }

            val transObj = rObj.optJSONObject("transition")
                ?: throw IllegalArgumentException("$rCtx: missing transition object")
            val shader = transObj.optString("shader", "").trim()
            if (shader.isEmpty()) {
                throw IllegalArgumentException("$rCtx: transition shader must be non-empty")
            }
            val durationMs = transObj.optInt("duration_ms", -1)
            if (durationMs !in 100..15000) {
                throw IllegalArgumentException("$rCtx: invalid duration_ms $durationMs (expected 100..15000)")
            }

            val nightMode = rObj.optJSONObject("system")
                ?.optString("night_mode", "")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

            rules.add(
                ScheduleRule(
                    id = ruleId,
                    atMinutes = atMinutes,
                    atText = atText,
                    enabled = enabled,
                    whenActivePack = whenActivePack,
                    target = EndpointSpec(targetPack, targetVariant, targetArtwork),
                    transitionShader = shader,
                    durationMs = durationMs,
                    nightMode = nightMode
                )
            )
        }

        val manualObj = root.optJSONObject("manual")
        val manual = if (manualObj != null) {
            ManualPolicy(
                hold = manualObj.optString("hold", "until_next_rule").ifBlank { "until_next_rule" },
                transitionByTarget = parseStringMap(manualObj.optJSONObject("transition_by_target")),
                exitTransitionBySource = parseStringMap(manualObj.optJSONObject("exit_transition_by_source"))
            )
        } else {
            ManualPolicy()
        }

        val unpluggedObj = root.optJSONObject("power")?.optJSONObject("unplugged")
        val unplugged = if (unpluggedObj != null) {
            UnpluggedPolicy(
                fps = unpluggedObj.optInt("fps", 0),
                manualTransition = unpluggedObj.optString("manual_transition", "short").ifBlank { "short" },
                shortMs = unpluggedObj.optInt("short_ms", 420),
                scheduledTransition = unpluggedObj.optString("scheduled_transition", "snap").ifBlank { "snap" }
            )
        } else {
            UnpluggedPolicy()
        }

        val bridgeObj = root.optJSONObject("bridge")
        val bridgeUrl = bridgeObj?.optString("url", "http://127.0.0.1:47700")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "http://127.0.0.1:47700"
        val iconRefresh = bridgeObj?.optBoolean("icon_refresh", true) ?: true

        return RuleProfile(
            id = id,
            name = name,
            rules = rules,
            manual = manual,
            unplugged = unplugged,
            bridgeUrl = bridgeUrl,
            iconRefresh = iconRefresh
        )
    }

    fun resolveEndpoint(
        packs: List<ThemePack>,
        spec: EndpointSpec,
        gradeOverride: GradeOverride = GradeOverride()
    ): ResolvedEndpoint {
        if (packs.isEmpty()) {
            throw IllegalStateException("No theme packs available to resolve $spec")
        }

        val pack = packs.firstOrNull { it.id == spec.packId } ?: packs.first()
        val variant = pack.variants[spec.variantId]
            ?: pack.variants.values.firstOrNull()
            ?: throw IllegalStateException("Pack '${pack.id}' contains no variants")

        val artwork = if (variant.artworks.isNotEmpty()) {
            variant.artworks.firstOrNull { it.id == spec.artworkId } ?: variant.artworks.first()
        } else {
            null
        }

        val focus = artwork?.focus ?: variant.focus
        val focusGl = focusJsonToGl(focus)
        val baseGrade = artwork?.grade ?: variant.grade
        val effectiveGrade = if (gradeOverride.isIdentity) baseGrade else gradeOverride.applyTo(baseGrade)
        val colors = artwork?.colors ?: variant.colors
        val monet = artwork?.monet ?: if (artwork != null) {
            variant.monet.copy(seed = artwork.colors.primary)
        } else {
            variant.monet
        }
        val isNearest = variant.scene == "pixel_rooftop" || variant.sampling == "nearest"
        val artworkRelFile = artwork?.file?.takeIf { it.isNotBlank() }

        return ResolvedEndpoint(
            packId = pack.id,
            packName = pack.name,
            source = pack.source,
            rootDir = pack.rootDir,
            variantId = variant.id,
            variantLabel = variant.label,
            artworkId = artwork?.id ?: "",
            artworkTitle = artwork?.title ?: "",
            artworkRelFile = artworkRelFile,
            scene = variant.scene,
            isNearest = isNearest,
            baseLogicalSize = variant.logicalSize,
            focus = focus,
            focusGl = focusGl,
            grade = effectiveGrade,
            params = variant.params,
            colors = colors,
            monet = monet,
            osc = variant.osc,
            extra = variant.extra.copyOf(),
            paletteFlat = variant.paletteFlat?.copyOf(),
            overlay = variant.overlay
        )
    }

    private fun parseStringMap(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        val iter = obj.keys()
        while (iter.hasNext()) {
            val k = iter.next()
            val v = obj.optString(k, "").trim()
            if (k.isNotEmpty() && v.isNotEmpty()) {
                out[k] = v
            }
        }
        return out
    }

    private fun validateSafeRelPath(rel: String, ctx: String) {
        if (rel.isEmpty()) {
            throw IllegalArgumentException("$ctx: path must be non-empty")
        }
        if (rel.startsWith("/") || rel.contains('\\') || rel.contains('\u0000') || rel.contains("..")) {
            throw IllegalArgumentException("$ctx: unsafe relative path '$rel'")
        }
    }

    private fun requireValidHex(value: Any?, ctx: String): String {
        val str = value as? String
            ?: throw IllegalArgumentException("$ctx: expected #RRGGBB hex string, got $value")
        val trimmed = str.trim()
        if (!HEX_6_STRICT.matches(trimmed)) {
            throw IllegalArgumentException("$ctx: invalid hex color '$str'")
        }
        return trimmed
    }

    private fun requireBoolean(obj: JSONObject, key: String, ctx: String): Boolean {
        val raw = obj.opt(key)
        if (raw is Boolean) return raw
        throw IllegalArgumentException("$ctx: must be boolean, got $raw")
    }

    private fun requireFiniteNumber(raw: Any?, ctx: String): Double {
        if (raw is Number) {
            val d = raw.toDouble()
            if (d.isFinite()) return d
        }
        throw IllegalArgumentException("$ctx: must be a finite number, got $raw")
    }

    private fun optFiniteFloat(obj: JSONObject, key: String, default: Float): Float {
        if (!obj.has(key) || obj.isNull(key)) return default
        val raw = obj.opt(key)
        if (raw is Number) {
            val d = raw.toDouble()
            if (d.isFinite()) return d.toFloat()
        }
        return default
    }

    private fun optBoundedInt(obj: JSONObject, key: String, default: Int, minVal: Int, maxVal: Int, ctx: String): Int {
        if (!obj.has(key) || obj.isNull(key)) return default
        val raw = obj.opt(key)
        if (raw is Int && raw in minVal..maxVal) return raw
        if (raw is Long && raw in minVal.toLong()..maxVal.toLong()) return raw.toInt()
        throw IllegalArgumentException("$ctx: must be integer in $minVal..$maxVal, got $raw")
    }

    private fun optStrictBoolean(obj: JSONObject, key: String, default: Boolean, ctx: String): Boolean {
        if (!obj.has(key) || obj.isNull(key)) return default
        val raw = obj.opt(key)
        if (raw is Boolean) return raw
        throw IllegalArgumentException("$ctx: must be boolean, got $raw")
    }
}
