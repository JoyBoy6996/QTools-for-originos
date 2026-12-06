package com.qtools.originos

/** Pure parsing helpers. All kernel units are explicit; invalid or reset counters are missing. */
internal object HardwareMath {
    fun cpuIds(raw: String?): List<Int> {
        if (raw.isNullOrBlank()) return emptyList()
        val ids = sortedSetOf<Int>()
        for (part in raw.trim().split(',')) {
            val range = part.trim().split('-')
            val lo = range[0].toIntOrNull() ?: return emptyList()
            val hi = if (range.size == 1) lo else if (range.size == 2) range[1].toIntOrNull() ?: return emptyList() else return emptyList()
            if (lo !in 0..255 || hi !in lo..255) return emptyList()
            for (id in lo..hi) ids.add(id)
        }
        return ids.toList()
    }
    data class Cpu(val total: Long, val idle: Long)
    fun cpuCounters(raw: String?): Map<String,Cpu> = raw.orEmpty().lineSequence().mapNotNull { line ->
        val f = line.trim().split(Regex("\\s+"))
        if (!f[0].matches(Regex("cpu\\d*")) || f.size < 5) return@mapNotNull null
        val nums = f.drop(1).take(8).map { it.toLongOrNull() ?: return@mapNotNull null }
        if (nums.any { it < 0 }) return@mapNotNull null
        f[0] to Cpu(nums.sum(), nums[3] + (nums.getOrNull(4) ?: 0L))
    }.toMap()
    fun usage(old: Cpu?, next: Cpu): Double? {
        if (old == null || next.total <= old.total || next.idle < old.idle) return null
        val total = next.total - old.total
        val idle = next.idle - old.idle
        return if (idle > total) null else 100.0 * (total - idle) / total
    }
    fun frequency(raw: String?, divisor: Double, allowZero: Boolean = false): Double? =
        raw?.trim()?.toDoubleOrNull()?.div(divisor)?.takeIf { it.isFinite() && it <= 10000 && (it > 0 || allowZero && it == 0.0) }
    fun busy(raw: String?): Double? {
        val f = raw?.trim()?.split(Regex("\\s+")) ?: return null
        if (f.size != 2) return null
        val busy = f[0].toDoubleOrNull() ?: return null
        val total = f[1].toDoubleOrNull() ?: return null
        return if (busy.isFinite() && total.isFinite() && total > 0 && busy >= 0 && busy <= total) 100 * busy / total else null
    }
    fun percent(raw: String?): Double? = raw?.trim()?.removeSuffix("%")?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..100.0 }
    fun temp(raw: String?, divisor: Double): Double? =
        raw?.trim()?.toDoubleOrNull()?.div(divisor)?.takeIf { it.isFinite() && it in -40.0..180.0 }
    fun meminfo(raw: String?): Map<String,Long> = raw.orEmpty().lineSequence().mapNotNull {
        val m = Regex("^([A-Za-z_()]+):\\s+(\\d+)\\s+kB\\s*$").matchEntire(it.trim()) ?: return@mapNotNull null
        m.groupValues[1] to (m.groupValues[2].toLongOrNull() ?: return@mapNotNull null)
    }.toMap()
    fun gib(kib: Long?): Double? = kib?.takeIf { it >= 0 }?.div(1048576.0)
    data class Mount(val device:String,val fs:String)
    fun mountData(raw:String?):Mount? {
        val fields=raw.orEmpty().lineSequence().map { it.trim().split(Regex("\\s+")) }.firstOrNull { it.size>=10&&it[4]=="/data"&&it[2].matches(Regex("\\d+:\\d+")) }?:return null
        val separator=fields.indexOf("-")
        return if(separator>=6&&separator+2<fields.size)Mount(fields[2],fields[separator+1])else null
    }
    data class Disk(val read: Long, val write: Long)
    fun diskStats(raw:String?,device:String?,block:String?):Disk? {
        if(device==null&&block==null)return null
        val fields=raw.orEmpty().lineSequence().map { it.trim().split(Regex("\\s+")) }.firstOrNull {
            it.size>=10 && (if(device!=null) it[0]+":"+it[1]==device else it[2]==block)
        }?:return null
        return disk(fields.drop(3).joinToString(" "))
    }
    fun disk(raw: String?): Disk? {
        val f = raw?.trim()?.split(Regex("\\s+")) ?: return null
        val r = f.getOrNull(2)?.toLongOrNull() ?: return null
        val w = f.getOrNull(6)?.toLongOrNull() ?: return null
        return if (r >= 0 && w >= 0) Disk(r,w) else null
    }
    fun rate(old: Long, next: Long, dt: Long): Double? =
        if (dt > 0 && next >= old && old >= 0) (next-old).toDouble()*512*1000/dt/1048576 else null
    fun health(full: Double?, design: Double?): Double? =
        if (full != null && design != null && full.isFinite() && design.isFinite() && full > 0 && design > 0 && full/design <= 1.3) 100*full/design else null
    data class Thermal(val name: String,val type: Int,val c: Double)
    fun thermalDump(raw: String): List<Thermal> = Regex("Temperature\\{mValue=([^,}]+),\\s*mType=(\\d+),\\s*mName=([^,}]+),\\s*mStatus=\\d+\\}").findAll(raw.substringAfter("Current temperatures from HAL:", "").substringBefore("Current cooling devices")).take(128).mapNotNull {
        val c = temp(it.groupValues[1],1.0) ?: return@mapNotNull null
        Thermal(it.groupValues[3].trim().take(100),it.groupValues[2].toIntOrNull() ?: return@mapNotNull null,c)
    }.toList()
}
