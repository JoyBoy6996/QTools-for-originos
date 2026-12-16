package com.qtools.originos

import org.junit.Test
import org.junit.Assert.*
import java.nio.ByteBuffer

class AppFontPolicyTest {
    // Minimal Unicode cmap format 12 fixture, with a bounded OS/2 embedding flag.
    private fun font(start:Int=32,end:Int=126,flags:Int=0):ByteArray{
        val b=ByteBuffer.allocate(112)
        b.putInt(0x00010000).putShort(2).putShort(0).putShort(0).putShort(0)
        b.put("cmap".toByteArray()).putInt(0).putInt(44).putInt(40)
        b.put("OS/2".toByteArray()).putInt(0).putInt(84).putInt(28)
        b.position(44);b.putShort(0).putShort(1).putShort(3).putShort(10).putInt(12)
        b.putShort(12).putShort(0).putInt(28).putInt(0).putInt(1).putInt(start).putInt(end).putInt(1)
        b.position(92);b.putShort(flags.toShort())
        return b.array()
    }
    @Test fun ordinaryTextAndEmbedding(){
        assertTrue(AppFontPolicy.inspect(font()).pdfAllowed)
        assertFalse(AppFontPolicy.inspect(font(flags=2)).pdfAllowed)
        assertFalse(AppFontPolicy.inspect(font(flags=512)).pdfAllowed)
        assertFalse(AppFontPolicy.inspect(font(flags=256)).pdfAllowed)
        assertTrue(AppFontPolicy.inspect(font(flags=4)).pdfAllowed)
        assertTrue(runCatching{AppFontPolicy.inspect(font(65,90))}.isFailure)
        assertTrue(runCatching{AppFontPolicy.inspect(font().copyOf(80))}.isFailure)
        assertTrue(runCatching{AppFontPolicy.inspect(ByteArray(12))}.isFailure)
    }
    @Test fun identityAndPaths(){
        val id=AppFontPolicy.localId(font())
        assertTrue(AppFontPolicy.isLocal(id));assertTrue(AppFontPolicy.validId(id))
        assertFalse(AppFontPolicy.validId("../font"));assertTrue(AppFontPolicy.validId("system"))
        assertEquals(11,AppFontPolicy.builtins.size)
        assertEquals(9,AppFontPolicy.builtins.keys.count{AppFontPolicy.selectable(it)})
        assertFalse(AppFontPolicy.selectable("qtf_wingdings"))
        assertFalse(AppFontPolicy.selectable("qtf_soda"))
        assertEquals("Arial",AppFontPolicy.label("../../Arial.otf"))
        assertTrue(AppFontPolicy.isFont("UPPER.TTF"));assertFalse(AppFontPolicy.isFont("a.ttf.zip"))
    }
}
