package com.qtools.originos

/** Resolve the focused activity independently from the primary rendering task. */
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
    private val focusStart = Regex("""^\s*topDisplayFocusedRootTask\s*[:=]""")
    private val focusRoot = Regex("""^\s*topDisplayFocusedRootTask\s*[:=]\s*Task\{[^}]*?#(\d+)\b[^}]*\}""")
    private val taskId = Regex("""\bt(\d+)\b""")
    private val rootId = Regex("""\brootTaskId=(\d+)\b""")
    private val displayId = Regex("""\bdisplayId=(\d+)\b""")
    private val history = Regex("""^\s*\*?\s*Hist\s+#(\d+):""")
    private val mode = Regex("""\b(?:mode|windowingMode)=([a-zA-Z0-9_-]+)""")
    private val visibility = Regex("""\b(?:visible|isVisible)=(true|false)\b""")
    private val keyguard = Regex("""\b(?:mKeyguardShowing|mAodShowing)=true\b""")
    private val floatingModes = setOf("freeform", "pinned", "vivofreeform", "5", "2")
    private val fullscreenModes = setOf("fullscreen", "1")
    private data class TaskInfo(val mode: String?, val visible: Boolean, val root: String?, val display: String?)
    private data class ActivityInfo(val pkg: String, val task: String?)
    private data class HistoryInfo(val index: Int, val pkg: String)

    /** Keep explicit root focus on both transport routes, not arbitrary task references. */
    fun retainedLine(line: String): String? = line.takeIf {
        taskStart.containsMatchIn(it) || history.containsMatchIn(it) || focusStart.containsMatchIn(it) ||
            prefixes.any { marker -> marker.containsMatchIn(it) } ||
            keyguard.containsMatchIn(it) || it.contains("ACTIVITY MANAGER ACTIVITIES", true)
    }

    fun observation(dump: String): ForegroundObservation {
        if (keyguard.containsMatchIn(dump)) return ForegroundObservation(null, screenBlocked = true)
        val tasks = linkedMapOf<String, TaskInfo>()
        val top = linkedMapOf<String, HistoryInfo>()
        val resumed = Array(prefixes.size) { linkedSetOf<ActivityInfo?>() }
        val roots = linkedSetOf<String?>()
        var incomplete = false
        for (line in dump.lineSequence()) {
            if (line.endsWith("[line clipped]")) { incomplete = true; continue }
            if (focusStart.containsMatchIn(line)) roots.add(focusRoot.find(line)?.groupValues?.get(1))
            val task = taskHeader.find(line)
            if (task != null) {
                // Vivo places mode, visibility and display fields AFTER the Task braces.
                val modes = mode.findAll(line).map { it.groupValues[1].lowercase() }.toSet()
                val vis = visibility.findAll(line).map { it.groupValues[1] }.toSet()
                val parent = rootId.findAll(line).map { it.groupValues[1] }.toSet()
                val displays = displayId.findAll(line).map { it.groupValues[1] }.toSet()
                if (modes.size > 1 || vis.size > 1 || parent.size > 1 || displays.size > 1) incomplete = true
                val info = TaskInfo(modes.singleOrNull(), vis.singleOrNull() == "true", parent.singleOrNull(), displays.singleOrNull())
                val id = task.groupValues[1]
                if (tasks[id] != null && tasks[id] != info) incomplete = true
                tasks[id] = info
            } else if (taskStart.containsMatchIn(line)) incomplete = true
            val marker = prefixes.indexOfFirst { it.containsMatchIn(line) }
            val hist = history.find(line)
            if (marker < 0 && hist == null) continue
            val record = component.find(line)
            val activity = record?.let {
                ActivityInfo(it.groupValues[1], taskId.find(line.substring(it.range.last + 1).substringBefore('}'))?.groupValues?.get(1))
            }
            if (marker >= 0) resumed[marker].add(activity)
            if (hist != null && activity != null) {
                val id = activity.task
                val index = hist.groupValues[1].toIntOrNull()
                if (id != null && index != null) {
                    val previous = top[id]
                    if (previous == null || index > previous.index) top[id] = HistoryInfo(index, activity.pkg)
                    else if (index == previous.index && activity.pkg != previous.pkg) incomplete = true
                }
            }
        }
        // On OriginOS, topResumedActivity is per-task, not necessarily the input focus.
        // A focused root may itself contain the resumed child task (e.g. split-screen).
        val focusedRoot = roots.singleOrNull()
        val focus = if (roots.isNotEmpty()) {
            if (focusedRoot == null) return ForegroundObservation(null)
            val matching = resumed.map { records -> records.filterNotNull().filter {
                it.task == focusedRoot || (it.task != null && tasks[it.task]?.root == focusedRoot)
            }.distinct() }
            matching.firstOrNull { it.isNotEmpty() }?.singleOrNull()
        } else {
            // Preserve the old unique top-resumed behavior; if it is multi-resumed,
            // a unique display-level ResumedActivity can still establish focus.
            if (resumed[1].size == 1) resumed[1].singleOrNull()
            else if (resumed[1].isNotEmpty()) resumed[0].singleOrNull()
            else resumed.firstOrNull { it.isNotEmpty() }?.singleOrNull()
        } ?: return ForegroundObservation(null)
        if (incomplete) return ForegroundObservation(focus.pkg, null)
        val focusedTask = tasks[focus.task] ?: tasks[focusedRoot]
        if (focusedTask?.mode !in floatingModes) return ForegroundObservation(focus.pkg)
        val primary = tasks.filter { (id, info) ->
            id != focus.task && id != focusedRoot && info.visible && info.mode in fullscreenModes &&
                (focusedTask?.display == null || info.display == focusedTask.display)
        }.keys.mapNotNull { top[it]?.pkg }.distinct().singleOrNull()
        return ForegroundObservation(focus.pkg, primary)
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
