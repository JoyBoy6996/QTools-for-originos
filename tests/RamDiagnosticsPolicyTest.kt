package com.qtools.originos

import org.junit.Test
import org.junit.Assert.*

class RamDiagnosticsPolicyTest {
    @Test fun parsesObservedOriginOsData(){
        assertEquals(RamDiagnosticsPolicy.Swap(8388604,3546188),
            RamDiagnosticsPolicy.swap("SwapTotal:       8388604 kB\nSwapFree:        4842416 kB"))
        assertEquals(RamDiagnosticsPolicy.Zram(1147588,3120168,8388604),
            RamDiagnosticsPolicy.zram(" Lost RAM: -2,601,278K\n ZRAM: 1,147,588K physical used for 3,120,168K in swap (8,388,604K total swap)"))
        assertEquals("NORMAL",RamDiagnosticsPolicy.factor("NORMAL\n"))
        assertEquals(mapOf("pswpin" to 363188707L,"pswpout" to 648920925L,"pgmajfault" to 405694577L,"oom_kill" to 0L),
            RamDiagnosticsPolicy.vmstat("pswpin 363188707\npswpout 648920925\npgmajfault 405694577\noom_kill 0"))
    }
    @Test fun malformedAndMissingDataRemainUnavailable(){
        assertNull(RamDiagnosticsPolicy.swap("SwapTotal: 1 kB\nSwapFree: 2 kB"))
        assertNull(RamDiagnosticsPolicy.swap("Permission denied"))
        assertNull(RamDiagnosticsPolicy.swap("SwapTotal: 1 kB\nSwapTotal: 2 kB\nSwapFree: 0 kB"))
        assertNull(RamDiagnosticsPolicy.zram("ZRAM: 1K physical used for 3K in swap (2K total swap)"))
        assertNull(RamDiagnosticsPolicy.zram("ZRAM: 1K physical used for 1K in swap (2K total swap)\nZRAM: 1K physical used for 1K in swap (2K total swap)"))
        assertNull(RamDiagnosticsPolicy.factor("Permission denied"))
        assertTrue(RamDiagnosticsPolicy.vmstat("pswpin -1\npswpout 4\npswpout 5").isEmpty())
    }
}
