package com.qtools.originos

/** Diagnostic only: never combine different layers or historical TimeStats with latency samples. */
internal object TimeStatsDiagnostic {
    private val layerLine = Regex("""^\s*layerName\s*=\s*(.+)$""")
    private val relevant = Regex("""^\s*(totalFrames|averageFPS|packageName|uid|statsStart|statsEnd)\s*=""")
    private val histogram = Regex("""^\s*(?:\d+ms=\d+\s*)+$""")
    fun report(dump: String, pkg: String): String {
        val packageToken = Regex("(?<![a-zA-Z0-9_.])" + Regex.escape(pkg) + "(?![a-zA-Z0-9_.])")
        val out = StringBuilder("TimeStats diagnostic (existing OS history, not this QTools session)\n")
        var included = false
        var present = false
        var matches = 0
        for (line in dump.lineSequence()) {
            val layer = layerLine.matchEntire(line)
            if (layer != null) {
                included = packageToken.containsMatchIn(layer.groupValues[1])
                present = false
                if (included) {
                    matches++
                    out.append("\n").append(line.trim()).append('\n')
                }
            } else if (included) {
                if (relevant.containsMatchIn(line)) {
                    out.append(line.trim()).append('\n')
                    present = false
                } else if (line.contains("presentToPresent", true) || line.contains("present2present", true)) {
                    present = true
                    out.append(line.trim()).append('\n')
                } else if (present && histogram.matches(line)) {
                    out.append(line.trim()).append('\n')
                } else if (line.isNotBlank()) present = false
            }
            if (out.length >= 24000) return out.take(24000).toString() + "\n[Output truncated]"
        }
        if (matches == 0) out.append("No matching layer records. OS collection may be disabled, cleared, or unavailable.")
        return out.toString()
    }
}
