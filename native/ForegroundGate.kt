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
}

internal data class ForegroundReading(val packageName: String?, val changedAt: Long, val checkedAt: Long, val epoch: Long)

/** The probe is a single writer. Consumers receive immutable, atomically published readings. */
internal class ForegroundGate(private val maxAgeNs: Long = 2_500_000_000L) {
    @Volatile private var reading = ForegroundReading(null, 0L, 0L, 0L)

    fun update(packageName: String?, now: Long) {
        val old = reading
        val changed = old.packageName != packageName || now - old.checkedAt > maxAgeNs
        reading = ForegroundReading(packageName, if (changed) now else old.changedAt, now,
            if (changed) old.epoch + 1 else old.epoch)
    }

    fun current(now: Long): ForegroundReading {
        val value = reading
        return if (value.checkedAt == 0L || now - value.checkedAt > maxAgeNs)
            value.copy(packageName = null, epoch = -1L) else value
    }
}
