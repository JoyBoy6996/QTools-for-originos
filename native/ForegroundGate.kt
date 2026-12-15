package com.qtools.originos

/** Parse only resumed-activity records; never infer focus from a layer or a task list. */
internal object ForegroundParser {
    private val component = Regex("""ActivityRecord\{[^}\n]*?\bu\d+\s+([a-zA-Z_][a-zA-Z0-9_]*(?:\.[a-zA-Z_][a-zA-Z0-9_]*)+)/[^\s}]+""")
    private val prefixes = listOf("ResumedActivity", "topResumedActivity", "mResumedActivity").map { marker ->
        Regex("""^\s*""" + marker + """\s*[:=]\s*""")
    }
    fun packageName(dump: String): String? {
        val seen=BooleanArray(prefixes.size)
        val matches=Array(prefixes.size){linkedSetOf<String?>()}
        for(line in dump.lineSequence()){
            for(i in prefixes.indices){
                if(prefixes[i].containsMatchIn(line)){
                    seen[i]=true
                    matches[i].add(component.find(line)?.groupValues?.get(1))
                    break
                }
            }
        }
        for(i in prefixes.indices)if(seen[i])return matches[i].singleOrNull()
        return null
    }
    private val taskStart = Regex("""^\s*\*?\s*Task\{""")
    private val taskHeader = Regex("""^\s*\*?\s*Task\{[^}]*?#(\d+)\b[^}]*\}""")
    private val taskId = Regex("""\bt(\d+)\b""")
    private val history = Regex("""^\s*\*?\s*Hist #\d+:""")
    private val mode = Regex("""\b(?:mode|windowingMode)=([a-zA-Z0-9_-]+)""")
    private val visible = Regex("""\b(?:visible|isVisible)=true\b""")
    private val hidden = Regex("""\b(?:visible|isVisible)=false\b""")
    private val keyguard = Regex("""\b(?:mKeyguardShowing|mAodShowing)=true\b""")
    private data class TaskInfo(val mode: String?, val visible: Boolean)

    /** CLI fallback retains the same task/activity evidence as the Binder route. */
    fun retainedLine(line: String): String? = line.takeIf {
        taskStart.containsMatchIn(it) || history.containsMatchIn(it) ||
            prefixes.any { marker -> marker.containsMatchIn(it) } ||
            keyguard.containsMatchIn(it) || it.contains("ACTIVITY MANAGER ACTIVITIES", true)
    }

    /**
     * Resolve focus separately from the primary rendering target. Only an explicitly
     * visible fullscreen task is proof that a freeform/PiP window is secondary.
     * Never select a task from affinity, layer existence, or a stale task list.
     * Unrecognized OEM formats retain legacy focus behavior; known floating focus
     * without an unambiguous primary task is unavailable rather than misattributed.
     */
    fun observation(dump: String): ForegroundObservation {
        if (keyguard.containsMatchIn(dump)) return ForegroundObservation(null, screenBlocked = true)
        // Prefer an explicit top-resumed record in multi-resume dumps. The
        // legacy packageName API retains its historical precedence for callers
        // that do not request window evidence.
        val topResumed = dump.lineSequence().filter { prefixes[1].containsMatchIn(it) }.toList()
        val focus = (if (topResumed.isNotEmpty())
            topResumed.map { component.find(it)?.groupValues?.get(1) }.distinct().singleOrNull()
            else packageName(dump)) ?: return ForegroundObservation(null)
        val tasks = linkedMapOf<String, TaskInfo>()
        val top = linkedMapOf<String, String>()
        val resumed = Array(prefixes.size) { linkedSetOf<String>() }
        var incomplete = false
        for (line in dump.lineSequence()) {
            if (line.endsWith("[line clipped]")) { incomplete = true; continue }
            val task = taskHeader.find(line)
            if (task != null) {
                val info = TaskInfo(mode.find(task.value)?.groupValues?.get(1)?.lowercase(),
                    visible.containsMatchIn(task.value) && !hidden.containsMatchIn(task.value))
                val id = task.groupValues[1]
                if (tasks[id] != null && tasks[id] != info) return ForegroundObservation(focus, null)
                tasks[id] = info
            }
            val record = component.find(line)
            if (record != null) {
                val id = taskId.find(line.substring(record.range.last + 1).substringBefore('}'))?.groupValues?.get(1)
                if (id != null) {
                    if (history.containsMatchIn(line)) top.putIfAbsent(id, record.groupValues[1])
                    for (i in prefixes.indices) {
                        if (prefixes[i].containsMatchIn(line) && record.groupValues[1] == focus) resumed[i].add(id)
                    }
                }
            }
        }
        if (incomplete) return ForegroundObservation(focus, null)
        val focusedId = (if (topResumed.isNotEmpty()) resumed[1]
            else resumed.firstOrNull { it.isNotEmpty() })?.singleOrNull()
        val focusedMode = tasks[focusedId]?.mode
        if (focusedMode !in setOf("freeform", "pinned", "5", "2")) return ForegroundObservation(focus)
        val primary = tasks.filter { (id, info) ->
            id != focusedId && info.visible && info.mode in setOf("fullscreen", "1")
        }.keys.mapNotNull { top[it] }.distinct().singleOrNull()
        return ForegroundObservation(focus, primary)
    }

}

internal data class ForegroundObservation(val focusedPackage: String?, val primaryPackage: String? = focusedPackage, val screenBlocked: Boolean = false)

internal data class ForegroundReading(val packageName: String?, val changedAt: Long, val checkedAt: Long, val epoch: Long,
    val focusedPackage: String? = packageName, val screenBlocked: Boolean = false)

/** The probe is a single writer. Consumers receive immutable, atomically published readings. */
internal class ForegroundGate(private val maxAgeNs: Long = 2_500_000_000L) {
    @Volatile private var reading = ForegroundReading(null, 0L, 0L, 0L)

    fun update(packageName: String?, now: Long) = updateObservation(ForegroundObservation(packageName), now)

    fun updateObservation(observation: ForegroundObservation, now: Long) {
        val old = reading
        val primary = observation.primaryPackage.takeUnless { observation.screenBlocked }
        val changed = old.packageName != primary || old.screenBlocked != observation.screenBlocked ||
            now - old.checkedAt > maxAgeNs
        reading = ForegroundReading(primary, if (changed) now else old.changedAt, now,
            if (changed) old.epoch + 1 else old.epoch, observation.focusedPackage, observation.screenBlocked)
    }

    fun current(now: Long): ForegroundReading {
        val value = reading
        return if (value.checkedAt == 0L || now - value.checkedAt > maxAgeNs)
            value.copy(packageName = null, focusedPackage = null, epoch = -1L) else value
    }
}
