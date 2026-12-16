package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test

class SessionVisualReportTest {
    @Test fun portraitDimensionsPreserveContentAspect(){
        val d=SessionVisualReport.pngDimensions(393f,3400f,256_000_000L)
        assertEquals(1179,d.width)
        assertEquals(10200,d.height)
        assertEquals(393.0/3400,d.width.toDouble()/d.height,.001)
        val limited=SessionVisualReport.pngDimensions(393f,15000f,64_000_000L)
        assertTrue(limited.height>limited.width*10)
        assertTrue(limited.width.toLong()*limited.height<=8_010_000)
        assertEquals(393.0/15000,limited.width.toDouble()/limited.height,.001)
        assertTrue(runCatching{SessionVisualReport.pngDimensions(393f,3400f,1)}.isFailure)
    }
    @Test fun allBlocksSurvivePagination(){
        val heights=listOf(124f,216f,200f,440f,300f,450f)
        val pages=SessionVisualReport.pageGroups(heights,900f)
        assertEquals(heights.indices.toList(),pages.flatten())
        for(page in pages)assertTrue(32+page.sumOf{heights[it].toDouble()}+12*(page.size-1)<=900)
    }
}
