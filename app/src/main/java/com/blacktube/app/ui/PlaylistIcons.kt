package com.blacktube.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.graphics.asAndroidPath

/** The icons a user can pick for a playlist, keyed by the string stored in the database. */
object PlaylistIcons {
    const val DEFAULT = "queue_music"

    val all: List<Pair<String, ImageVector>> = listOf(
        DEFAULT to Icons.Default.QueueMusic,
        "music_note" to Icons.Default.MusicNote,
        "favorite" to Icons.Default.Favorite,
        "star" to Icons.Default.Star,
        "headphones" to Icons.Default.Headphones,
        "album" to Icons.Default.Album,
        "mic" to Icons.Default.Mic,
        "bedtime" to Icons.Default.Bedtime,
        "sun" to Icons.Default.WbSunny,
        "fitness" to Icons.Default.FitnessCenter,
        "car" to Icons.Default.DirectionsCar,
        "fire" to Icons.Default.LocalFireDepartment,
        "party" to Icons.Default.Celebration,
        "school" to Icons.Default.School,
        "coffee" to Icons.Default.Coffee,
        "pets" to Icons.Default.Pets,
    )

    fun get(key: String?): ImageVector = all.firstOrNull { it.first == key }?.second ?: all.first().second
}

/** Rasterises a Compose [ImageVector] so it can be shown in a RemoteViews (home-screen widget). */
fun ImageVector.toBitmap(sizePx: Int, color: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
    val scale = sizePx / viewportWidth
    fun draw(node: VectorNode) {
        when (node) {
            is VectorGroup -> node.forEach { draw(it) }
            is VectorPath -> {
                val path = node.pathData.toPath()
                path.fillType = node.pathFillType
                canvas.save()
                canvas.scale(scale, scale)
                canvas.drawPath(path.asAndroidPath(), paint)
                canvas.restore()
            }
        }
    }
    draw(root)
    return bitmap
}
