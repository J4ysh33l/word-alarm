package com.wordalarm.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The few icons material-icons-core lacks, drawn on Material's 24-unit grid. */
object AppIcons {
    private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes(path), fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd)
        .build()

    val Mic = icon(
        "Mic",
        "M12,2a3,3 0 0,0 -3,3v6a3,3 0 0,0 6,0V5a3,3 0 0,0 -3,-3z" +
            "M19,11h-1.7c0,3 -2.5,5.1 -5.3,5.1S6.7,14 6.7,11H5c0,3.4 2.7,6.2 6,6.7V21h2v-3.3c3.3,-0.5 6,-3.3 6,-6.7z",
    )
    val Stop = icon("Stop", "M7,7h10v10H7z")
    val Pause = icon("Pause", "M6.5,5h3.5v14H6.5z M14,5h3.5v14H14z")
    val Speaker = icon("Speaker", "M4,9v6h4l5,4V5L8,9z M15.5,8.2c1.1,0.9 1.8,2.3 1.8,3.8s-0.7,2.9 -1.8,3.8l-1.1,-1.2c0.8,-0.6 1.3,-1.6 1.3,-2.6s-0.5,-2 -1.3,-2.6z")
    val Copy = icon("Copy", "M9,3h10v14H9z M11,5v10h6V5z M5,7h2v12h8v2H5z")
    val Alarm = icon(
        "Alarm",
        "M12,5a8,8 0 1,1 0,16a8,8 0 1,1 0,-16zM12,6.9a6.1,6.1 0 1,0 0,12.2a6.1,6.1 0 1,0 0,-12.2z" +
            "M11.2,9h1.6v4.1l3,1.8l-0.8,1.3L11.2,14z" +
            "M7.9,2.6L9,3.9L4.4,7.7L3.3,6.4z M16.1,2.6L20.7,6.4L19.6,7.7L15,3.9z",
    )
    val Help = icon(
        "Help",
        "M12,2a10,10 0 1,1 0,20a10,10 0 1,1 0,-20zM12,4a8,8 0 1,0 0,16a8,8 0 1,0 0,-16z" +
            "M11,16h2v2h-2z M12,6c-2.2,0 -4,1.8 -4,4h2c0,-1.1 0.9,-2 2,-2s2,0.9 2,2c0,2 -3,1.8 -3,5h2c0,-2.3 3,-2.5 3,-5c0,-2.2 -1.8,-4 -4,-4z",
    )
    val Chart =icon("Chart", "M5,13h3v7H5z M10.5,8h3v12h-3z M16,4h3v16h-3z")
}
