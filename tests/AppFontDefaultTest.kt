package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class AppFontDefaultTest {
    @Test fun newInstallationUsesBundledLibreCaslon(){
        val id=AppFontPolicy.preferredId(null)
        assertEquals("qtf_librecaslon",id)
        assertEquals("Libre Caslon Text",AppFontPolicy.builtins[id])
        assertEquals("fonts/LibreCaslonText.ttf",AppFontPolicy.builtinAssets[id])
        assertTrue(AppFontPolicy.validId(id))
    }
    @Test fun savedSelectionsAreNotOverwritten(){
        for(id in listOf(AppFontPolicy.SYSTEM,"qtf_splash","qtf_"+"2".repeat(32),"unavailable")){
            assertEquals(id,AppFontPolicy.preferredId(id))
        }
    }
}
