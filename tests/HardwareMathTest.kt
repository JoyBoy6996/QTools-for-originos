package com.qtools.originos
import org.junit.Test
import org.junit.Assert.*
class HardwareMathTest {
    @Test fun topologyAndUnits() {
        assertEquals(listOf(0,1,2,3,6,7),HardwareMath.cpuIds("0-3,6-7"))
        assertTrue(HardwareMath.cpuIds("0-99999").isEmpty())
        assertEquals(1190.4,HardwareMath.frequency("1190400",1000.0)!!,0.0001)
        assertEquals(750.0,HardwareMath.frequency("750000000",1e6)!!,0.001)
        assertNull(HardwareMath.frequency("-1",1e6))
        assertEquals(0.0,HardwareMath.frequency("0",1e6,true)!!,0.001)
    }
    @Test fun cpuCounterValidation() {
        val a=HardwareMath.cpuCounters("cpu 10 0 10 80 0 0 0 0 100 0\ncpu0 5 0 5 40")
        val b=HardwareMath.cpuCounters("cpu 30 0 10 160 0 0 0 0 1000 0")
        assertEquals(20.0,HardwareMath.usage(a["cpu"],b.getValue("cpu"))!!,0.001)
        assertNull(HardwareMath.usage(b["cpu"],a.getValue("cpu")))
        assertTrue(HardwareMath.cpuCounters("cpu 1 x 2 3").isEmpty())
        assertNull(HardwareMath.usage(null,b.getValue("cpu")))
    }
    @Test fun gpuAndThermal() {
        assertEquals(25.0,HardwareMath.busy("25 100")!!,0.001)
        assertNull(HardwareMath.busy("101 100"))
        assertNull(HardwareMath.busy("0 0"))
        assertEquals(42.0,HardwareMath.temp("42000",1000.0)!!,0.001)
        assertNull(HardwareMath.temp("42000",1.0))
        assertEquals(0.0,HardwareMath.percent("0%")!!,0.001)
    }
    @Test fun memoryDiskBattery() {
        val m=HardwareMath.meminfo("MemTotal: 1048576 kB\nSwapFree: 0 kB\nBad: 1 MB")
        assertEquals(1.0,HardwareMath.gib(m["MemTotal"])!!,0.001)
        assertEquals(0.0,HardwareMath.gib(m["SwapFree"])!!,0.001)
        assertNull(m["Bad"])
        val mount=HardwareMath.mountData("10 1 253:5 / /data rw - f2fs /dev/block/mapper/data rw")!!
        assertEquals("253:5",mount.device)
        assertEquals("f2fs",mount.fs)
        val disk=HardwareMath.diskStats("253 5 dm-5 1 0 2048 1 2 0 4096 1",mount.device,"dm-5")!!
        assertEquals(1.0,HardwareMath.rate(0,disk.read,1000)!!,0.001)
        assertNull(HardwareMath.rate(100,1,1000))
        assertEquals(98.0,HardwareMath.health(6860.0,7000.0)!!,0.001)
        assertNull(HardwareMath.health(7000.0,0.0))
        assertNull(HardwareMath.health(7000.0,3500.0))
    }
    @Test fun currentThermalDumpOnly() {
        val d="Cached temperatures:\nTemperature{mValue=80.0, mType=0, mName=old, mStatus=0}\nCurrent temperatures from HAL:\nTemperature{mValue=41.0, mType=0, mName=cpu, mStatus=0}\nTemperature{mValue=42.0, mType=1, mName=gpu, mStatus=0}\nCurrent cooling devices:"
        assertEquals(listOf("cpu","gpu"),HardwareMath.thermalDump(d).map { it.name })
        assertTrue(HardwareMath.thermalDump("Temperature{mValue=41.0, mType=0, mName=cpu, mStatus=0}").isEmpty())
    }
}
