package local.y700.livetheme.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.Executors

object BridgeClient {
    const val DEFAULT_BASE_URL = "http://127.0.0.1:47700"

    private val ALLOWED_LOOPBACK_HOSTS = setOf("127.0.0.1", "localhost", "::1", "[::1]")
    private val HEX_CHARS = "0123456789abcdef".toCharArray()

    private val executor = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "y700-bridge-io").apply { isDaemon = true }
    }

    data class SyncReport(
        val ok: Boolean,
        val packsSynced: Int,
        val filesUpdated: Int,
        val filesUnchanged: Int,
        val artworksTotal: Int,
        val message: String
    )

    fun syncPacksBlocking(
        context: Context,
        baseUrl: String = DEFAULT_BASE_URL
    ): SyncReport {
        val cleanBase = try {
            normalizeLoopbackBaseUrl(baseUrl)
        } catch (e: Exception) {
            return SyncReport(
                ok = false,
                packsSynced = 0,
                filesUpdated = 0,
                filesUnchanged = 0,
                artworksTotal = 0,
                message = "地址被拒绝：${e.message}"
            )
        }

        return try {
            val indexText = httpGetText("$cleanBase/packs/index.json")
            val indexJson = JSONObject(indexText)
            val packsArr = indexJson.optJSONArray("packs") ?: JSONArray()
            val profilesArr = indexJson.optJSONArray("profiles") ?: JSONArray()

            val localPacksRoot = File(context.applicationContext.filesDir, "packs")
            if (!localPacksRoot.exists() && !localPacksRoot.mkdirs()) {
                throw IOException("Unable to create local packs directory")
            }

            var packsSynced = 0
            var filesUpdated = 0
            var filesUnchanged = 0
            var artworksTotal = 0
            val activePackIds = HashSet<String>()

            for (i in 0 until packsArr.length()) {
                val entry = packsArr.optJSONObject(i) ?: continue
                val packId = entry.optString("id", "").trim()
                if (!isSafeSingleName(packId) || packId.startsWith("_") || packId.startsWith(".")) {
                    continue
                }
                activePackIds.add(packId)

                val packDir = File(localPacksRoot, packId)
                if (!packDir.exists() && !packDir.mkdirs()) {
                    throw IOException("Unable to create directory for pack $packId")
                }

                val filesArr = entry.optJSONArray("files") ?: JSONArray()
                val expectedFiles = HashSet<String>()

                for (j in 0 until filesArr.length()) {
                    val fileObj = filesArr.optJSONObject(j) ?: continue
                    val relPath = fileObj.optString("path", "").trim()
                    val expectedSha = fileObj.optString("sha256", "").trim().lowercase()
                    if (!isSafeRelPath(relPath)) continue

                    expectedFiles.add(relPath)
                    if (relPath.startsWith("art/")) {
                        artworksTotal++
                    }

                    val destFile = File(packDir, relPath)
                    val destCanonical = destFile.canonicalPath
                    val packCanonical = packDir.canonicalPath
                    if (!destCanonical.startsWith("$packCanonical${File.separator}")) {
                        continue
                    }

                    val upToDate = destFile.isFile &&
                        expectedSha.isNotEmpty() &&
                        computeFileSha256(destFile).equals(expectedSha, ignoreCase = true)

                    if (upToDate) {
                        filesUnchanged++
                    } else {
                        val fileUrl = "$cleanBase/packs/${encodePath(packId)}/${encodePath(relPath)}"
                        downloadVerifiedFile(fileUrl, destFile, expectedSha)
                        filesUpdated++
                    }
                }

                pruneStalePackFiles(packDir, expectedFiles)
                packsSynced++
            }

            // Clean stale pack directories no longer served by bridge
            localPacksRoot.listFiles()?.forEach { child ->
                if (child.isDirectory && child.name != "_profiles" && child.name !in activePackIds) {
                    child.deleteRecursively()
                }
            }

            // Sync _profiles/*.json atomically
            val profilesDir = File(localPacksRoot, "_profiles")
            if (!profilesDir.exists()) {
                profilesDir.mkdirs()
            }
            val expectedProfileFiles = HashSet<String>()
            for (i in 0 until profilesArr.length()) {
                val pEntry = profilesArr.optJSONObject(i) ?: continue
                val profId = pEntry.optString("id", "").trim()
                val profObj = pEntry.optJSONObject("profile") ?: continue
                if (!isSafeSingleName(profId) || profId.startsWith(".")) continue

                val fileName = "$profId.json"
                expectedProfileFiles.add(fileName)
                val destFile = File(profilesDir, fileName)
                val payloadBytes = profObj.toString(2).toByteArray(Charsets.UTF_8)
                val targetSha = computeBytesSha256(payloadBytes)
                if (!destFile.isFile || !computeFileSha256(destFile).equals(targetSha, ignoreCase = true)) {
                    writeAtomicBytes(destFile, payloadBytes)
                }
            }
            profilesDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.endsWith(".json") && file.name !in expectedProfileFiles) {
                    file.delete()
                }
            }

            SyncReport(
                ok = true,
                packsSynced = packsSynced,
                filesUpdated = filesUpdated,
                filesUnchanged = filesUnchanged,
                artworksTotal = artworksTotal,
                message = "同步完成：$packsSynced 包 / $artworksTotal 原画（更新 $filesUpdated，复用 $filesUnchanged）"
            )
        } catch (e: Exception) {
            SyncReport(
                ok = false,
                packsSynced = 0,
                filesUpdated = 0,
                filesUnchanged = 0,
                artworksTotal = 0,
                message = "回环桥不可达或同步失败：${e.message ?: e.javaClass.simpleName}"
            )
        }
    }

    fun syncPacksAsync(
        context: Context,
        baseUrl: String = DEFAULT_BASE_URL,
        onComplete: ((SyncReport) -> Unit)? = null
    ) {
        val appCtx = context.applicationContext
        executor.execute {
            val report = syncPacksBlocking(appCtx, baseUrl)
            onComplete?.invoke(report)
        }
    }

    fun postTransitionDoneAsync(
        packId: String,
        variantId: String,
        primaryHex: String,
        manual: Boolean,
        darkTheme: Boolean? = null,
        monetJson: JSONObject? = null,
        baseUrl: String = DEFAULT_BASE_URL,
        onResult: ((Boolean) -> Unit)? = null
    ) {
        executor.execute {
            val ok = try {
                val cleanBase = normalizeLoopbackBaseUrl(baseUrl)
                val payload = JSONObject().apply {
                    put("type", "transition_done")
                    put("pack", packId)
                    put("variant", variantId)
                    put("primary", primaryHex)
                    put("manual", manual)
                    if (darkTheme != null) {
                        put("dark_theme", darkTheme)
                    }
                    if (monetJson != null) {
                        put("monet", monetJson)
                    }
                    put("ts", System.currentTimeMillis() / 1000L)
                }
                httpPostJson("$cleanBase/events", payload)
            } catch (_: Exception) {
                false
            }
            onResult?.invoke(ok)
        }
    }

    fun postStatusAsync(
        packId: String,
        variantId: String,
        artworkId: String,
        plugged: Boolean,
        visible: Boolean,
        targetFps: Int,
        framesRenderedTotal: Long,
        baseUrl: String = DEFAULT_BASE_URL
    ) {
        executor.execute {
            try {
                val cleanBase = normalizeLoopbackBaseUrl(baseUrl)
                val payload = JSONObject().apply {
                    put("pack", packId)
                    put("variant", variantId)
                    put("artwork", artworkId)
                    put("plugged", plugged)
                    put("visible", visible)
                    put("target_fps", targetFps)
                    put("frames_rendered_total", framesRenderedTotal)
                    put("ts", System.currentTimeMillis() / 1000L)
                }
                httpPostJson("$cleanBase/status", payload)
            } catch (_: Exception) {
                // Bridge may be stopped; ignore telemetry post errors silently.
            }
        }
    }

    private fun normalizeLoopbackBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        val uri = URI.create(trimmed)
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http") {
            throw IllegalArgumentException("Only loopback http:// URLs are allowed")
        }
        val host = uri.host?.lowercase()
            ?: throw IllegalArgumentException("Missing host in bridge URL")
        if (host !in ALLOWED_LOOPBACK_HOSTS) {
            throw IllegalArgumentException("Non-loopback bridge host '$host' is forbidden")
        }
        return trimmed
    }

    private fun httpGetText(urlStr: String): String {
        val conn = URI.create(urlStr).toURL().openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 4000
            conn.readTimeout = 10000
            conn.useCaches = false
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("HTTP $code for $urlStr")
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun httpPostJson(urlStr: String, payload: JSONObject): Boolean {
        val bytes = payload.toString().toByteArray(Charsets.UTF_8)
        val conn = URI.create(urlStr).toURL().openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.useCaches = false
            conn.connectTimeout = 2000
            conn.readTimeout = 3000
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            // Mandatory: bridge.py enforces explicit Content-Length header
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { out ->
                out.write(bytes)
                out.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            stream?.use { it.readBytes() }
            code in 200..299
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadVerifiedFile(urlStr: String, destFile: File, expectedSha256: String) {
        val parent = destFile.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw IOException("Cannot create parent dir for ${destFile.name}")
        }
        val tmpFile = File(parent, "${destFile.name}.tmp")
        val conn = URI.create(urlStr).toURL().openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 4000
            conn.readTimeout = 20000
            conn.useCaches = false
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("HTTP $code downloading ${destFile.name}")
            }

            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(16384)
            conn.inputStream.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        digest.update(buf, 0, n)
                        output.write(buf, 0, n)
                    }
                    output.fd.sync()
                }
            }

            val actualSha = bytesToHex(digest.digest())
            if (expectedSha256.isNotEmpty() && !actualSha.equals(expectedSha256, ignoreCase = true)) {
                tmpFile.delete()
                throw IOException("SHA-256 mismatch for ${destFile.name}")
            }

            atomicReplace(tmpFile, destFile)
        } catch (e: Exception) {
            if (tmpFile.exists()) tmpFile.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }

    private fun writeAtomicBytes(destFile: File, bytes: ByteArray) {
        val parent = destFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tmpFile = File(parent, "${destFile.name}.tmp")
        try {
            FileOutputStream(tmpFile).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            atomicReplace(tmpFile, destFile)
        } catch (e: Exception) {
            if (tmpFile.exists()) tmpFile.delete()
            throw e
        }
    }

    private fun atomicReplace(tmpFile: File, destFile: File) {
        if (tmpFile.renameTo(destFile)) return
        if (destFile.exists() && destFile.delete() && tmpFile.renameTo(destFile)) return
        throw IOException("Failed to move temp file into ${destFile.name}")
    }

    private fun pruneStalePackFiles(packDir: File, expectedRelPaths: Set<String>) {
        val basePath = packDir.toPath().toAbsolutePath().normalize()
        fun walk(dir: File) {
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (child.isDirectory) {
                    walk(child)
                    if (child.listFiles().isNullOrEmpty()) {
                        child.delete()
                    }
                } else if (child.isFile) {
                    val rel = basePath.relativize(child.toPath().toAbsolutePath().normalize())
                        .toString()
                        .replace(File.separatorChar, '/')
                    if (rel !in expectedRelPaths) {
                        child.delete()
                    }
                }
            }
        }
        walk(packDir)
    }

    private fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16384)
        FileInputStream(file).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return bytesToHex(digest.digest())
    }

    private fun computeBytesSha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return bytesToHex(digest.digest(bytes))
    }

    private fun bytesToHex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[v ushr 4]
            out[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(out)
    }

    private fun isSafeSingleName(name: String): Boolean {
        return name.isNotEmpty() &&
            !name.contains('/') &&
            !name.contains('\\') &&
            !name.contains('\u0000') &&
            name != "." &&
            name != ".."
    }

    private fun isSafeRelPath(relPath: String): Boolean {
        if (relPath.isEmpty() || relPath.startsWith("/") || relPath.contains('\\') || relPath.contains('\u0000')) {
            return false
        }
        val parts = relPath.split('/')
        return parts.none { it.isEmpty() || it == "." || it == ".." }
    }

    private fun encodePath(relPath: String): String {
        return relPath.split('/').joinToString("/") { segment ->
            URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
        }
    }
}
