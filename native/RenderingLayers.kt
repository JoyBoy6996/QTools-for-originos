package com.qtools.originos

/** Extract the exact name expected by SurfaceFlinger --latency, not a wrapper or a leash. */
internal object RenderingLayers {
    private val metadata = Regex("(?: (?:parentId|relativeParentId|z)=-?\\d+)+$")
    private val surfaceView = Regex("""(?:^|\s)SurfaceView(?:\[|\s|$)""", RegexOption.IGNORE_CASE)

    fun name(line: String): String {
        val value = line.trim()
        if (!value.startsWith("RequestedLayerState{")) return value
        return value.removePrefix("RequestedLayerState{").removeSuffix("}").replace(metadata, "")
    }

    fun candidates(dump: String, packageName: String): List<String> {
        val token = Regex("(?<![a-zA-Z0-9_.])" + Regex.escape(packageName) + "(?![a-zA-Z0-9_.])")
        val window = Regex("^(?:[0-9a-fA-F]+ )?" + Regex.escape(packageName) + "/[^ ]+")
        return dump.lineSequence().map(::name)
            .filter { token.containsMatchIn(it) }
            .filterNot {
                it.startsWith("Surface(name=") || it.startsWith("Bounds for") ||
                    it.startsWith("Background for") || it.contains("animation-leash") ||
                    it.contains("transition-leash") || it.contains("windowDraggingLeash")
            }
            .filter { surfaceView.containsMatchIn(it) || it.startsWith("VRI-") || window.containsMatchIn(it) }
            .distinct()
            .sortedByDescending {
                when {
                    surfaceView.containsMatchIn(it) && it.contains("BLAST", true) -> 2
                    surfaceView.containsMatchIn(it) -> 1
                    else -> 0
                }
            }.take(6).toList()
    }
}
