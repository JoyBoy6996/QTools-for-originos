package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class AppFontDefaultTest {
    @Test fun newInstallationUsesSFProDisplayMedium(){
        val id=AppFontPolicy.preferredId(null)
        assertEquals("qtf_sfprodisplay",id)
        assertEquals("fonts/SFPRODISPLAYMEDIUM.ttf",AppFontPolicy.builtinAssets[id])
        assertEquals("SF Pro Display Medium",AppFontPolicy.builtins[id])
        assertEquals("fonts/LibreCaslonText.ttf",AppFontPolicy.builtinAssets["qtf_librecaslon"])
        assertTrue(AppFontPolicy.validId(id))
    }
    @Test fun savedSelectionsAreNotOverwritten(){
        for(id in listOf(AppFontPolicy.SYSTEM,AppFontPolicy.DEFAULT,"qtf_librecaslon","qtf_splash","qtf_"+"2".repeat(32),"unavailable")){
            assertEquals(id,AppFontPolicy.preferredId(id))
        }
    }
}
