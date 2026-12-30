package com.qtools.originos

import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject

class HardwareProbeTest {
    private class Fake:HardwareFiles {
        val data=mutableMapOf<String,String>()
        val dirs=mutableMapOf<String,List<String>>()
        val aliases=mutableMapOf<String,String>()
        val denied=mutableSetOf<String>()
        override fun read(path:String,maxChars:Int):String? {
            if(path in denied)throw SecurityException("Permission denied")
            return data[path]?.takeIf { it.length<=maxChars }
        }
        override fun names(path:String)=dirs[path].orEmpty()
        override fun canonical(path:String)=aliases[path]?:path
    }
    @Test fun emptyGpuWindowRetainsOnlyRecentSameCounterSample(){
        var now=1000L
        val f=Fake()
        val busy="/sys/class/kgsl/kgsl-3d0/gpubusy"
        f.data[busy]="40 100"
        val probe=HardwareProbe({now},"Fixture",f)
        assertEquals(40.0,probe.collect("processor").getJSONObject("values").getDouble("gpuUsage"),0.001)
        now=2000L;f.data[busy]="0 0"
        val held=probe.collect("processor")
        assertEquals(40.0,held.getJSONObject("values").getDouble("gpuUsage"),0.001)
        assertEquals(1000L,held.getJSONObject("fieldSampledAt").getLong("gpuUsage"))
        now=4001L
        assertTrue(probe.collect("processor").getJSONObject("values").isNull("gpuUsage"))
        now=5000L;f.data[busy]="0 100"
        assertEquals(0.0,probe.collect("processor").getJSONObject("values").getDouble("gpuUsage"),0.001)
        now=6000L;f.denied.add(busy)
        assertTrue(probe.collect("processor").getJSONObject("values").isNull("gpuUsage"))
    }
    @Test fun processorSharedPolicyAndOfflineCore() {
        var now=1000L
        val f=Fake()
        val cpu="/sys/devices/system/cpu"
        f.data["$cpu/present"]="0-3"
        f.data["$cpu/online"]="0-2"
        f.dirs["$cpu/cpufreq"]=listOf("policy0","policy2")
        f.data["$cpu/cpufreq/policy0/related_cpus"]="0 1"
        f.data["$cpu/cpufreq/policy2/related_cpus"]="2 3"
        f.data["$cpu/cpufreq/policy0/scaling_cur_freq"]="1190400"
        f.data["$cpu/cpufreq/policy0/cpuinfo_max_freq"]="2000000"
        f.data["$cpu/cpufreq/policy2/scaling_cur_freq"]="2208000"
        f.data["/proc/stat"]="cpu 10 0 10 80 0 0 0 0\ncpu0 5 0 5 40"
        f.dirs["/sys/class/devfreq"]=listOf("kgsl-busmon","gpu")
        f.data["/sys/class/devfreq/kgsl-busmon/cur_freq"]="999000000"
        f.data["/sys/class/devfreq/gpu/cur_freq"]="750000000"
        f.data["/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage"]="32%"
        val probe=HardwareProbe({now},"Fixture",f)
        val first=probe.collect("processor")
        assertTrue(first.getJSONObject("values").isNull("cpuUsage"))
        now+=1000
        f.data["/proc/stat"]="cpu 30 0 10 160 0 0 0 0\ncpu0 15 0 5 80"
        val v=probe.collect("processor").getJSONObject("values")
        assertEquals(20.0,v.getDouble("cpuUsage"),0.001)
        assertEquals(750.0,v.getDouble("gpuFrequency"),0.001)
        assertEquals(32.0,v.getDouble("gpuUsage"),0.001)
        val cores=v.getJSONArray("cores")
        assertEquals(4,cores.length())
        assertEquals(1190.4,cores.getJSONObject(0).getDouble("mhz"),0.001)
        assertEquals(1190.4,cores.getJSONObject(1).getDouble("mhz"),0.001)
        assertFalse(cores.getJSONObject(3).getBoolean("online"))
        assertTrue(cores.getJSONObject(3).isNull("mhz"))
    }
    @Test fun delayedCpuSampleAndExplicitGpuDevfreqPercentage() {
        var now=1000L
        val f=Fake()
        f.data["/proc/stat"]="cpu 10 0 10 80 0 0 0 0"
        f.dirs["/sys/class/devfreq"]=listOf("gpu")
        f.data["/sys/class/devfreq/gpu/gpu_busy_percentage"]="42 %"
        val probe=HardwareProbe({now},"Fixture",f)
        assertTrue(probe.collect("processor").getJSONObject("values").isNull("cpuUsage"))
        now+=6000
        f.data["/proc/stat"]="cpu 30 0 10 160 0 0 0 0"
        val result=probe.collect("processor")
        assertEquals(20.0,result.getJSONObject("values").getDouble("cpuUsage"),0.001)
        assertEquals(42.0,result.getJSONObject("values").getDouble("gpuUsage"),0.001)
    }
    @Test fun deniedReadingAndCapacityPair() {
        val f=Fake()
        val base="/sys/class/power_supply/battery"
        f.dirs["/sys/class/power_supply"]=listOf("battery","bms")
        f.data["$base/charge_full"]="3430000"
        f.data["/sys/class/power_supply/bms/type"]="Battery"
        f.data["/sys/class/power_supply/bms/charge_full"]="6860000"
        f.data["/sys/class/power_supply/bms/charge_full_design"]="7000000"
        f.data["$base/voltage_now"]="3850000"
        f.data["$base/current_now"]="-350000"
        f.denied.add("$base/cycle_count")
        val result=HardwareProbe({1000L},"Fixture",f).collect("battery")
        val v=result.getJSONObject("values")
        assertEquals(98.0,v.getDouble("batteryHealthPercent"),0.001)
        assertEquals("bms",v.getString("batterySupply"))
        assertEquals(-1.3475,v.getDouble("batteryPowerW"),0.0001)
        assertEquals(350.0/3430*100,v.getDouble("batteryDrainRatePctH"),0.001)
        f.data.remove("$base/charge_full")
        assertTrue(HardwareProbe({1000L},"Fixture",f).collect("battery").getJSONObject("values").isNull("batteryDrainRatePctH"))
        assertTrue(v.isNull("batteryCycles"))
        assertEquals("Permission denied",result.getJSONObject("status").getString("batteryCycles"))
    }
    @Test fun storageUsesDataDeviceAndSectorDeltas() {
        var now=1000L
        val f=Fake()
        f.data["/proc/self/mountinfo"]="10 1 253:5 / /data rw - f2fs /dev/block/mapper/data rw"
        f.aliases["/sys/dev/block/253:5"]="/sys/devices/virtual/block/dm-5"
        f.data["/proc/diskstats"]="253 5 dm-5 1 0 2048 1 1 0 4096 1\n8 0 sda 1 0 99999 1 1 0 99999 1"
        val probe=HardwareProbe({now},"Fixture",f)
        val a=probe.collect("storage").getJSONObject("values")
        assertTrue(a.isNull("diskReadMiBs"))
        now+=1000
        f.data["/proc/diskstats"]="253 5 dm-5 2 0 4096 1 2 0 8192 1\n8 0 sda 1 0 99999 1 1 0 99999 1"
        val b=probe.collect("storage").getJSONObject("values")
        assertEquals("f2fs",b.getString("fileSystem"))
        assertEquals("dm-5",b.getString("dataDevice"))
        assertEquals(1.0,b.getDouble("diskReadMiBs"),0.001)
        assertEquals(2.0,b.getDouble("diskWriteMiBs"),0.001)
        // The recording cadence is five seconds plus scheduling/IPC jitter.
        now+=5500
        f.data["/proc/diskstats"]="253 5 dm-5 3 0 15360 1 3 0 30720 1"
        val delayed=probe.collect("storage").getJSONObject("values")
        assertEquals(1.0,delayed.getDouble("diskReadMiBs"),0.001)
        assertEquals(2.0,delayed.getDouble("diskWriteMiBs"),0.001)
        now+=13000
        f.data["/proc/diskstats"]="253 5 dm-5 4 0 20000 1 4 0 40000 1"
        assertTrue(probe.collect("storage").getJSONObject("values").isNull("diskReadMiBs"))
        now+=1000
        f.data["/proc/diskstats"]="253 5 dm-5 1 0 1 1 1 0 1 1"
        assertTrue(probe.collect("storage").getJSONObject("values").isNull("diskReadMiBs"))
    }
}
