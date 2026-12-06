package com.qstats.originos

import org.junit.Assert.*
import org.junit.Test

class RenderingLayersTest {
    @Test fun originOsBlastPriorityAndExactName() {
        val blast = "33711d6 SurfaceView[com.noodlecake.altosadventure/com.unity3d.player.UnityPlayerActivity](BLAST) 12-06 12:02:11.890#369591"
        val dump = """
            RequestedLayerState{VRI-com.noodlecake.altosadventure/.Main 12-06 12:02:11.800#369590 parentId=17}
            RequestedLayerState{SurfaceView - com.noodlecake.altosadventure/.Main#11 parentId=17}
            RequestedLayerState{$blast parentId=369580 relativeParentId=12 z=-1}
            RequestedLayerState{Surface(name=$blast)/@0x123 - animation-leash z=1}
            RequestedLayerState{Bounds for - $blast parentId=12}
            RequestedLayerState{SurfaceView[com.noodlecake.altosadventure.other/.Main](BLAST)#22}
            RequestedLayerState{$blast parentId=369580}
            RequestedLayerState{ActivityRecord{abc u0 com.noodlecake.altosadventure/.Main t3} parentId=7}
        """.trimIndent()
        val candidates = RenderingLayers.candidates(dump,"com.noodlecake.altosadventure")
        assertEquals(listOf(blast,"SurfaceView - com.noodlecake.altosadventure/.Main#11",
            "VRI-com.noodlecake.altosadventure/.Main 12-06 12:02:11.800#369590"),candidates)
        assertEquals("ActivityRecord{abc u0 game.first/.Main t3} 12-06#8",
            RenderingLayers.name("RequestedLayerState{ActivityRecord{abc u0 game.first/.Main t3} 12-06#8 parentId=7 z=-1}"))
    }
    @Test fun rawSurfaceAndVriFallback() {
        assertEquals(listOf("SurfaceView[game.first/.Main](BLAST)#7"),
            RenderingLayers.candidates("SurfaceView[game.first/.Main](BLAST)#7","game.first"))
        assertEquals(listOf("VRI-game.first/.Main#8"),
            RenderingLayers.candidates("VRI-game.first/.Main#8","game.first"))
        assertTrue(RenderingLayers.candidates("SurfaceView[game.first.beta/.Main](BLAST)#7","game.first").isEmpty())
    }
}
