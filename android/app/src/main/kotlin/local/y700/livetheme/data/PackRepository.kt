package local.y700.livetheme.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import local.y700.livetheme.core.EndpointSpec
import local.y700.livetheme.core.GradeOverride
import local.y700.livetheme.core.ManualPolicy
import local.y700.livetheme.core.PackParser
import local.y700.livetheme.core.ResolvedEndpoint
import local.y700.livetheme.core.RuleProfile
import local.y700.livetheme.core.ScheduleRule
import local.y700.livetheme.core.ThemePack
import local.y700.livetheme.core.UnpluggedPolicy
import java.io.File
import java.io.FileNotFoundException

class PackRepository private constructor(private val appContext: Context) {

    @Volatile
    var packs: List<ThemePack> = emptyList()
        private set

    @Volatile
    var packMap: Map<String, ThemePack> = emptyMap()
        private set

    @Volatile
    var profiles: List<RuleProfile> = emptyList()
        private set

    @Volatile
    var profileMap: Map<String, RuleProfile> = emptyMap()
        private set

    @Volatile
    var packErrors: Map<String, String> = emptyMap()
        private set

    init {
        reload()
    }

    @Synchronized
    fun reload() {
        val mergedPacks = LinkedHashMap<String, ThemePack>()
        val mergedProfiles = LinkedHashMap<String, RuleProfile>()
        val errors = LinkedHashMap<String, String>()

        // Tier 3 (lowest priority): bundled assets/packs
        loadPacksFromAssets(mergedPacks, errors)
        loadProfilesFromAssets(mergedProfiles, errors)

        // Tier 2 (middle priority): app-scoped external storage for Slot 6+ drop-in packs
        val externalDir = try {
            appContext.getExternalFilesDir("packs")
        } catch (_: Exception) {
            null
        }
        if (externalDir != null && externalDir.isDirectory) {
            loadPacksFromDir(externalDir, source = "external", mergedPacks, errors)
            loadProfilesFromDir(File(externalDir, "_profiles"), mergedProfiles, errors)
        }

        // Tier 1 (highest priority): bridge-synced internal filesDir/packs
        val localDir = File(appContext.filesDir, "packs")
        if (localDir.isDirectory) {
            loadPacksFromDir(localDir, source = "local", mergedPacks, errors)
            loadProfilesFromDir(File(localDir, "_profiles"), mergedProfiles, errors)
        }

        val sortedPacks = mergedPacks.values.sortedWith(compareBy<ThemePack>({ it.order }, { it.id }))
        val sortedProfiles = mergedProfiles.values.sortedWith(
            compareBy<RuleProfile>({ if (it.id == "default") 0 else 1 }, { it.id })
        )

        packs = sortedPacks
        packMap = sortedPacks.associateBy { it.id }
        profiles = sortedProfiles
        profileMap = sortedProfiles.associateBy { it.id }
        packErrors = errors.toMap()
    }

    private fun loadPacksFromAssets(
        target: MutableMap<String, ThemePack>,
        errors: MutableMap<String, String>
    ) {
        val entries = try {
            appContext.assets.list("packs") ?: emptyArray()
        } catch (_: Exception) {
            emptyArray()
        }

        for (dirName in entries.sorted()) {
            if (dirName.startsWith("_") || dirName.startsWith(".")) continue
            val manifestPath = "packs/$dirName/pack.json"
            val jsonText = try {
                appContext.assets.open(manifestPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            } catch (_: FileNotFoundException) {
                continue
            } catch (e: Exception) {
                errors["$dirName (assets)"] = e.message ?: e.javaClass.simpleName
                continue
            }

            try {
                val parsed = PackParser.parsePack(jsonText, source = "assets", rootDir = null)
                target[parsed.id] = parsed
                errors.remove(parsed.id)
            } catch (e: Exception) {
                errors["$dirName (assets)"] = e.message ?: e.javaClass.simpleName
            }
        }
    }

    private fun loadProfilesFromAssets(
        target: MutableMap<String, RuleProfile>,
        errors: MutableMap<String, String>
    ) {
        val entries = try {
            appContext.assets.list("packs/_profiles") ?: emptyArray()
        } catch (_: Exception) {
            emptyArray()
        }

        for (fileName in entries.sorted()) {
            if (!fileName.endsWith(".json") || fileName.startsWith(".")) continue
            val assetPath = "packs/_profiles/$fileName"
            try {
                val text = appContext.assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
                val profile = PackParser.parseProfile(text)
                target[profile.id] = profile
            } catch (e: Exception) {
                errors["profile:$fileName (assets)"] = e.message ?: e.javaClass.simpleName
            }
        }
    }

    private fun loadPacksFromDir(
        rootDir: File,
        source: String,
        target: MutableMap<String, ThemePack>,
        errors: MutableMap<String, String>
    ) {
        val children = rootDir.listFiles()?.sortedBy { it.name } ?: return
        for (child in children) {
            if (!child.isDirectory) continue
            val dirName = child.name
            if (dirName.startsWith("_") || dirName.startsWith(".")) continue
            val manifestFile = File(child, "pack.json")
            if (!manifestFile.isFile) continue

            try {
                val jsonText = manifestFile.readText(Charsets.UTF_8)
                val parsed = PackParser.parsePack(jsonText, source = source, rootDir = child)
                target[parsed.id] = parsed
                errors.remove(parsed.id)
                errors.remove("$dirName ($source)")
            } catch (e: Exception) {
                errors["$dirName ($source)"] = e.message ?: e.javaClass.simpleName
            }
        }
    }

    private fun loadProfilesFromDir(
        profilesDir: File,
        target: MutableMap<String, RuleProfile>,
        errors: MutableMap<String, String>
    ) {
        if (!profilesDir.isDirectory) return
        val files = profilesDir.listFiles()?.sortedBy { it.name } ?: return
        for (file in files) {
            if (!file.isFile || !file.name.endsWith(".json") || file.name.startsWith(".")) continue
            try {
                val profile = PackParser.parseProfile(file.readText(Charsets.UTF_8))
                target[profile.id] = profile
            } catch (e: Exception) {
                errors["profile:${file.name}"] = e.message ?: e.javaClass.simpleName
            }
        }
    }

    fun loadShaderSource(relPath: String): String {
        val clean = relPath.trim()
        if (clean.isEmpty() || clean.contains('\\') || clean.contains('\u0000') || clean.contains("..")) {
            throw IllegalArgumentException("Unsafe shader path: '$relPath'")
        }

        if (clean.startsWith("pack:")) {
            val rest = clean.removePrefix("pack:")
            val slashIdx = rest.indexOf('/')
            if (slashIdx <= 0 || slashIdx == rest.lastIndex) {
                throw IllegalArgumentException("Invalid pack shader specifier: '$relPath'")
            }
            val packId = rest.substring(0, slashIdx)
            val rawName = rest.substring(slashIdx + 1)
            val fileName = if (rawName.endsWith(".frag")) rawName else "$rawName.frag"
            val shaderRel = "shaders/$fileName"

            val activePackDir = packMap[packId]?.rootDir
            if (activePackDir != null) {
                readSafeChildText(activePackDir, shaderRel)?.let { return it }
            }

            val localPackDir = File(File(appContext.filesDir, "packs"), packId)
            readSafeChildText(localPackDir, shaderRel)?.let { return it }

            val extPackDir = try {
                appContext.getExternalFilesDir("packs")?.let { File(it, packId) }
            } catch (_: Exception) {
                null
            }
            if (extPackDir != null) {
                readSafeChildText(extPackDir, shaderRel)?.let { return it }
            }

            val assetPath = "packs/$packId/$shaderRel"
            return appContext.assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }

        val normalized = clean.trimStart('/')
        if (normalized.isEmpty()) {
            throw IllegalArgumentException("Empty shader path: '$relPath'")
        }
        return appContext.assets.open("shaders/$normalized").bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    fun decodeArtworkBitmap(endpoint: ResolvedEndpoint): Bitmap? {
        val rel = endpoint.artworkRelFile?.trim() ?: return null
        if (rel.isEmpty() || rel.startsWith("/") || rel.contains('\\') || rel.contains('\u0000') || rel.contains("..")) {
            return null
        }

        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        return try {
            val rootDir = endpoint.rootDir
            if (rootDir != null) {
                val baseCanonical = rootDir.canonicalPath
                val targetFile = File(rootDir, rel)
                val targetCanonical = targetFile.canonicalPath
                if (targetCanonical != baseCanonical && !targetCanonical.startsWith("$baseCanonical${File.separator}")) {
                    return null
                }
                if (!targetFile.isFile) return null
                BitmapFactory.decodeFile(targetFile.absolutePath, opts)
            } else {
                appContext.assets.open("packs/${endpoint.packId}/$rel").use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    fun resolve(spec: EndpointSpec, gradeOverride: GradeOverride = GradeOverride()): ResolvedEndpoint {
        return PackParser.resolveEndpoint(packs, spec, gradeOverride)
    }

    fun getProfileOrDefault(profileId: String): RuleProfile {
        return profileMap[profileId]
            ?: profileMap["default"]
            ?: profiles.firstOrNull()
            ?: FALLBACK_PROFILE
    }

    private fun readSafeChildText(baseDir: File, relPath: String): String? {
        if (!baseDir.isDirectory) return null
        return try {
            val baseCanonical = baseDir.canonicalPath
            val candidate = File(baseDir, relPath)
            val candCanonical = candidate.canonicalPath
            if (candCanonical != baseCanonical && !candCanonical.startsWith("$baseCanonical${File.separator}")) {
                return null
            }
            if (candidate.isFile) candidate.readText(Charsets.UTF_8) else null
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        @Volatile
        private var instance: PackRepository? = null

        private val FALLBACK_PROFILE = RuleProfile(
            id = "default",
            name = "默认配置",
            rules = listOf(
                ScheduleRule(
                    id = "morning",
                    atMinutes = 7 * 60,
                    atText = "07:00",
                    enabled = true,
                    whenActivePack = null,
                    target = EndpointSpec("gallery", "day", ""),
                    transitionShader = "light_ripple",
                    durationMs = 2600,
                    nightMode = "light"
                ),
                ScheduleRule(
                    id = "dusk",
                    atMinutes = 17 * 60,
                    atText = "17:00",
                    enabled = true,
                    whenActivePack = null,
                    target = EndpointSpec("gallery", "twilight", ""),
                    transitionShader = "light_ripple",
                    durationMs = 2600,
                    nightMode = "light"
                ),
                ScheduleRule(
                    id = "night_telemetry",
                    atMinutes = 18 * 60,
                    atText = "18:00",
                    enabled = true,
                    whenActivePack = null,
                    target = EndpointSpec("telemetry", "night", ""),
                    transitionShader = "osc_line",
                    durationMs = 3400,
                    nightMode = "dark"
                )
            ),
            manual = ManualPolicy(
                hold = "until_next_rule",
                transitionByTarget = mapOf(
                    "gallery" to "light_ripple",
                    "riso" to "riso_register",
                    "telemetry" to "radar_sweep",
                    "tactical" to "radar_sweep",
                    "pixel" to "pixel_collapse"
                ),
                exitTransitionBySource = mapOf(
                    "pixel" to "pixel_collapse:reverse"
                )
            ),
            unplugged = UnpluggedPolicy(
                fps = 0,
                manualTransition = "short",
                shortMs = 420,
                scheduledTransition = "snap"
            )
        )

        fun get(context: Context): PackRepository {
            return instance ?: synchronized(this) {
                instance ?: PackRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
