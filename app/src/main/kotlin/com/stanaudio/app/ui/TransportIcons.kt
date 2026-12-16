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
    val ToStart = icon("to_start") {
        moveTo(6f, 6f); lineTo(8f, 6f); lineTo(8f, 18f); lineTo(6f, 18f); close()
        moveTo(18f, 6f); lineTo(18f, 18f); lineTo(9f, 12f); close()
    }
}
