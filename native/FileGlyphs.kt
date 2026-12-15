package com.qtools.originos

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Paths copied from Design.tsx; stroke geometry matches QTools Glyph. */
internal object FileGlyphs {
    private val paths=mapOf(
        "folder" to "M3 5 H10 L12 8 H21 V20 H3 Z",
        "file" to "M5 3 H14 L20 9 V21 H5 Z M14 3 V9 H20",
        "image" to "M3 4 H21 V20 H3 Z M3 17 L9 11 L14 16 L17 13 L21 17 M15 8 H16",
        "archive" to "M3 4 H21 V8 H3 Z M5 8 V21 H19 V8 M10 12 H14",
        "package" to "M3 7 L12 2 L21 7 V17 L12 22 L3 17 Z M3 7 L12 12 L21 7 M12 12 V22 M7 4.5 L16 9.5",
        "code" to "M8 6 L2 12 L8 18 M16 6 L22 12 L16 18 M14 3 L10 21",
        "storage" to "M3 4 H21 V20 H3 Z M3 15 H21 M7 17 H9",
        "back" to "M19 12 H5 M5 12 L12 5 M5 12 L12 19",
        "next" to "M9 5 L16 12 L9 19",
        "copy" to "M8 8 H21 V21 H8 Z M16 8 V3 H3 V16 H8",
        "trash" to "M3 6 H21 M9 6 V3 H15 V6 M5 6 L6 21 H18 L19 6 M10 10 V17 M14 10 V17",
        "note" to "M4 20 L5 15 L16 4 L20 8 L9 19 Z M14 6 L18 10",
        "plus" to "M12 5 V19 M5 12 H19",
        "check" to "M5 12 L10 17 L20 7",
        "refresh" to "M20 7v5h-5 M20 12a8 8 0 1 0-2 6 M20 12l-3-3",
        "more" to "M12 5 H12.1 M12 12 H12.1 M12 19 H12.1",
        "sliders" to "M4 6 H20 M4 12 H20 M4 18 H20 M9 3 V9 M15 9 V15 M7 15 V21",
        "transfer" to "M3 7 H21 L17 3 M21 7 L17 11 M21 17 H3 L7 13 M3 17 L7 21",
        "info" to "M12 2 A10 10 0 1 0 12 22 A10 10 0 1 0 12 2 M12 11 V17 M12 7 H12.1",
        "up" to "M12 19 V5 M5 12 L12 5 L19 12",
        "play" to "M7 4 L20 12 L7 20 Z",
        "download" to "M12 3 V15 M7 10 L12 15 L17 10 M4 16 V21 H20 V16",
        "close" to "M6 6 L18 18 M18 6 L6 18",
        "selectall" to "M3 3 H7 M3 3 V7 M17 3 H21 V7 M3 17 V21 H7 M17 21 H21 V17 M7 7 H17 V17 H7 Z",
        "cut" to "M6 3 A3 3 0 1 0 6 9 A3 3 0 1 0 6 3 M6 15 A3 3 0 1 0 6 21 A3 3 0 1 0 6 15 M8 8 L21 21 M8 16 L21 3",
        "paste" to "M9 4 H6 A2 2 0 0 0 4 6 V20 H20 V6 A2 2 0 0 0 18 4 H15 M9 2 H15 V6 H9 Z",
        "video" to "M3 5 H21 V19 H3 Z M3 9 H21 M7 5 L10 9 M14 5 L17 9 M10 12 L15 15 L10 18 Z",
        "audio" to "M9 18 V5 L20 3 V15 M9 8 L20 6 M9 18 A3 2 0 1 1 3 18 A3 2 0 1 1 9 18 M20 15 A3 2 0 1 1 14 15 A3 2 0 1 1 20 15",
        "font" to "M3 5 H17 M10 5 V20 M6 20 H14 M15 12 H22 M18.5 12 V20"
    )
    private val vectors by lazy {
        paths.mapValues { (name,path)->
            ImageVector.Builder(name=name,defaultWidth=24.dp,defaultHeight=24.dp,viewportWidth=24f,viewportHeight=24f)
                .addPath(pathData=PathParser().parsePathString(path).toNodes(),stroke=SolidColor(Color.Black),strokeLineWidth=1.8f,
                    strokeLineCap=StrokeCap.Round,strokeLineJoin=StrokeJoin.Round).build()
        }
    }
    fun icon(name:String):ImageVector=vectors.getValue(name)
}
