package com.stanaudio.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Minimal transport icons (24 dp grid), to avoid pulling in an icon library. */
object TransportIcons {
    private fun icon(name: String, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .apply { path(fill = SolidColor(Color.Black), pathBuilder = block) }
            .build()

    val Play = icon("play") { moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close() }
    val Pause = icon("pause") {
        moveTo(6f, 5f); lineTo(10f, 5f); lineTo(10f, 19f); lineTo(6f, 19f); close()
        moveTo(14f, 5f); lineTo(18f, 5f); lineTo(18f, 19f); lineTo(14f, 19f); close()
    }
    val Stop = icon("stop") { moveTo(6f, 6f); lineTo(18f, 6f); lineTo(18f, 18f); lineTo(6f, 18f); close() }
    val Scissors = icon("split") {
        // Two blades crossing at the playhead, with round handles.
        moveTo(11f, 3f); lineTo(13f, 3f); lineTo(13f, 21f); lineTo(11f, 21f); close()
        moveTo(4f, 7f); lineTo(10f, 12f); lineTo(4f, 17f); close()
        moveTo(20f, 7f); lineTo(14f, 12f); lineTo(20f, 17f); close()
    }
    val Plus = icon("plus") {
        moveTo(11f, 5f); lineTo(13f, 5f); lineTo(13f, 11f); lineTo(19f, 11f); lineTo(19f, 13f)
        lineTo(13f, 13f); lineTo(13f, 19f); lineTo(11f, 19f); lineTo(11f, 13f); lineTo(5f, 13f)
        lineTo(5f, 11f); lineTo(11f, 11f); close()
    }
    val Magnet = icon("magnet") {
        // U-shaped magnet.
        moveTo(5f, 4f); lineTo(9f, 4f); lineTo(9f, 12f)
        curveTo(9f, 15f, 15f, 15f, 15f, 12f)
        lineTo(15f, 4f); lineTo(19f, 4f); lineTo(19f, 12f)
        curveTo(19f, 21f, 5f, 21f, 5f, 12f); close()
    }
    val Import = icon("import") {
        moveTo(11f, 3f); lineTo(13f, 3f); lineTo(13f, 13f); lineTo(16f, 10f); lineTo(17.5f, 11.5f)
        lineTo(12f, 17f); lineTo(6.5f, 11.5f); lineTo(8f, 10f); lineTo(11f, 13f); close()
        moveTo(4f, 18f); lineTo(20f, 18f); lineTo(20f, 20f); lineTo(4f, 20f); close()
    }
    val Back = icon("back") {
        moveTo(20f, 11f); lineTo(7.8f, 11f); lineTo(13.4f, 5.4f); lineTo(12f, 4f); lineTo(4f, 12f)
        lineTo(12f, 20f); lineTo(13.4f, 18.6f); lineTo(7.8f, 13f); lineTo(20f, 13f); close()
    }
    val Undo = icon("undo") {
        // Curved arrow pointing left.
        moveTo(12.5f, 8f); curveTo(9.9f, 8f, 7.5f, 9f, 5.6f, 10.6f); lineTo(2f, 7f); lineTo(2f, 16f); lineTo(11f, 16f)
        lineTo(7.4f, 12.4f); curveTo(8.8f, 11.2f, 10.6f, 10.5f, 12.5f, 10.5f); curveTo(16f, 10.5f, 19f, 12.8f, 20.1f, 16f)
        lineTo(22.4f, 15.2f); curveTo(21.1f, 11.1f, 17.2f, 8f, 12.5f, 8f); close()
    }
    val Redo = icon("redo") {
        moveTo(11.5f, 8f); curveTo(14.1f, 8f, 16.5f, 9f, 18.4f, 10.6f); lineTo(22f, 7f); lineTo(22f, 16f); lineTo(13f, 16f)
        lineTo(16.6f, 12.4f); curveTo(15.2f, 11.2f, 13.4f, 10.5f, 11.5f, 10.5f); curveTo(8f, 10.5f, 5f, 12.8f, 3.9f, 16f)
        lineTo(1.6f, 15.2f); curveTo(2.9f, 11.1f, 6.8f, 8f, 11.5f, 8f); close()
    }
    val More = icon("more") {
        for (y in listOf(5f, 12f, 19f)) {
            moveTo(12f, y - 2f); curveTo(13.1f, y - 2f, 14f, y - 1.1f, 14f, y); curveTo(14f, y + 1.1f, 13.1f, y + 2f, 12f, y + 2f)
            curveTo(10.9f, y + 2f, 10f, y + 1.1f, 10f, y); curveTo(10f, y - 1.1f, 10.9f, y - 2f, 12f, y - 2f); close()
        }
    }
    val Export = icon("export") {
        // Arrow rising out of a tray.
        moveTo(11f, 16f); lineTo(13f, 16f); lineTo(13f, 7.8f); lineTo(16f, 10.8f); lineTo(17.4f, 9.4f)
        lineTo(12f, 4f); lineTo(6.6f, 9.4f); lineTo(8f, 10.8f); lineTo(11f, 7.8f); close()
        moveTo(4f, 15f); lineTo(6f, 15f); lineTo(6f, 18f); lineTo(18f, 18f); lineTo(18f, 15f); lineTo(20f, 15f)
        lineTo(20f, 20f); lineTo(4f, 20f); close()
    }
    val ToStart = icon("to_start") {
        moveTo(6f, 6f); lineTo(8f, 6f); lineTo(8f, 18f); lineTo(6f, 18f); close()
        moveTo(18f, 6f); lineTo(18f, 18f); lineTo(9f, 12f); close()
    }
}
