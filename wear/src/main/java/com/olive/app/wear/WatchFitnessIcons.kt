// Watch fitness users: small icons that pair with the words on tabs, buttons, and readings.
package com.olive.app.wear

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Builds one 24 by 24 icon that takes its colour from the caller.
 *
 * @param name Name used by layout tools.
 * @param path Outline of the icon in SVG path form.
 * @return The finished icon.
 */
private fun watchIcon(name: String, path: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes(path), fill = SolidColor(Color.Black)).build()

internal object WatchIcons {
    val Home = watchIcon("Home", "M10,20v-6h4v6h5v-8h3L12,3 2,12h3v8z")
    val Move = watchIcon(
        "Move",
        "M13.5,5.5c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2zM9.8,8.9L7,23h2.1l1.8,-8 2.1,2v6h2v-7.5" +
            "l-2.1,-2 0.6,-3C14.8,12 16.8,13 19,13v-2c-1.9,0 -3.5,-1 -4.3,-2.4l-1,-1.6c-0.4,-0.6 -1,-1 -1.7,-1 " +
            "-0.3,0 -0.5,0.1 -0.8,0.1L6,8.3V13h2V9.6l1.8,-0.7z",
    )
    val Heart = watchIcon(
        "Heart",
        "M12,21.35l-1.45,-1.32C5.4,15.36 2,12.28 2,8.5 2,5.42 4.42,3 7.5,3c1.74,0 3.41,0.81 4.5,2.09" +
            "C13.09,3.81 14.76,3 16.5,3 19.58,3 22,5.42 22,8.5c0,3.78 -3.4,6.86 -8.55,11.54L12,21.35z",
    )
    val Food = watchIcon(
        "Food",
        "M11,9H9V2H7v7H5V2H3v7c0,2.12 1.66,3.84 3.75,3.97V22h2.5v-9.03C11.34,12.84 13,11.12 13,9V2h-2v7z" +
            "M16,6v8h2.5v8H21V2c-2.76,0 -5,2.24 -5,4z",
    )
    val Start = watchIcon("Start", "M8,5v14l11,-7z")
    val Finish = watchIcon("Finish", "M6,6h12v12H6z")
}
