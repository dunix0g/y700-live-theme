package local.y700.livetheme.core

object ShaderPreprocessor {
    private val INCLUDE_REGEX = Regex("""^\s*#include\s+"([^"]+)"\s*$""")
    private val VERSION_REGEX = Regex("""^\s*#version\b.*$""")

    fun resolveIncludePath(currentPath: String, includeTarget: String): String {
        val target = includeTarget.trim()
        if (target.isEmpty() || target.contains('\\') || target.contains('\u0000')) {
            throw IllegalArgumentException("Invalid #include path: '$includeTarget'")
        }

        val rawCombined = when {
            target.startsWith("/") -> target.trimStart('/')
            target.startsWith("lib/") ||
                target.startsWith("scenes/") ||
                target.startsWith("transitions/") -> target
            else -> {
                val slashIdx = currentPath.lastIndexOf('/')
                val baseDir = if (slashIdx >= 0) currentPath.substring(0, slashIdx + 1) else ""
                baseDir + target
            }
        }

        val segments = rawCombined.split('/').filter { it.isNotEmpty() && it != "." }
        if (segments.isEmpty() || segments.any { it == ".." }) {
            throw IllegalArgumentException("Unsafe #include path traversal: '$includeTarget' from '$currentPath'")
        }
        return segments.joinToString("/")
    }

    fun preprocess(entryPath: String, loader: (String) -> String): String {
        val included = LinkedHashSet<String>()
        val stack = ArrayList<String>()

        fun expand(path: String, isRoot: Boolean): String {
            if (stack.contains(path)) {
                val chain = (stack + path).joinToString(" -> ")
                throw IllegalArgumentException("Circular #include detected: $chain")
            }
            if (!isRoot && included.contains(path)) {
                return "// [dedup include skipped: $path]"
            }

            included.add(path)
            stack.add(path)

            val raw = loader(path)
            val lines = raw.replace("\r\n", "\n").replace("\r", "\n").split('\n')
            val out = ArrayList<String>(lines.size)

            for (line in lines) {
                if (!isRoot && VERSION_REGEX.matches(line)) {
                    continue
                }
                val match = INCLUDE_REGEX.matchEntire(line)
                if (match != null) {
                    val targetRel = resolveIncludePath(path, match.groupValues[1])
                    val child = expand(targetRel, isRoot = false)
                    out.add("// --- begin include $targetRel ---")
                    out.add(child)
                    out.add("// --- end include $targetRel ---")
                } else {
                    out.add(line)
                }
            }

            stack.removeAt(stack.lastIndex)
            return out.joinToString("\n")
        }

        return expand(entryPath, isRoot = true)
    }
}
