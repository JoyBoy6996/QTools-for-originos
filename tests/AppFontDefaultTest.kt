package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class AppFontDefaultTest {
    @Test fun newInstallationUsesAndroidSystemFont(){
        val id=AppFontPolicy.preferredId(null)
        assertEquals(AppFontPolicy.SYSTEM,id)
        assertNull(AppFontPolicy.builtinAssets[id])
        assertEquals("fonts/LibreCaslonText.ttf",AppFontPolicy.builtinAssets["qtf_librecaslon"])
        assertTrue(AppFontPolicy.validId(id))
    }
    @Test fun savedSelectionsAreNotOverwritten(){
        for(id in listOf(AppFontPolicy.SYSTEM,"qtf_librecaslon","qtf_splash","qtf_"+"2".repeat(32),"unavailable")){
            assertEquals(id,AppFontPolicy.preferredId(id))
        }
    }
}
