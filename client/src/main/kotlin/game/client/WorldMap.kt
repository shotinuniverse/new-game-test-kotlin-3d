package game.client

import game.shared.Terrain
import game.shared.WorldCollision
import org.lwjgl.opengl.GL11.*
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

internal class WorldMap {
    enum class Marker(val r: Float, val g: Float, val b: Float, val size: Float) {
        SELF(1f, 1f, 1f, 7f),
        PLAYER(0.25f, 0.85f, 1f, 5f),
        ENEMY(1f, 0.28f, 0.25f, 5f),
        NPC(1f, 0.78f, 0.28f, 6f),
        CAMP(0.84f, 0.49f, 1f, 9f),
    }

    data class Point(val x: Float, val z: Float, val marker: Marker)

    private var centerX = 0f
    private var centerZ = 0f
    private var zoom = 1f

    fun reset() {
        centerX = 0f
        centerZ = 0f
        zoom = 1f
    }

    fun zoom(steps: Float, width: Float, height: Float, cursorX: Float, cursorY: Float) {
        val oldScale = scale(width, height, zoom)
        zoom = (zoom * 1.2f.pow(steps)).coerceIn(1f, 6f)
        val newScale = scale(width, height, zoom)
        val scaleDifference = 1f / oldScale - 1f / newScale
        centerX += (cursorX - width / 2f) * scaleDifference
        centerZ += (cursorY - height / 2f) * scaleDifference
        boundCenter(width, height)
    }

    fun pan(dx: Float, dz: Float, width: Float, height: Float) {
        val pixelsPerUnit = scale(width, height, zoom)
        centerX -= dx / pixelsPerUnit
        centerZ -= dz / pixelsPerUnit
        boundCenter(width, height)
    }

    private fun boundCenter(width: Float, height: Float) {
        val scale = scale(width, height, zoom)
        val limitX = (Terrain.EXTENT - width / (2f * scale)).coerceAtLeast(0f)
        val limitZ = (Terrain.EXTENT - height / (2f * scale)).coerceAtLeast(0f)
        centerX = centerX.coerceIn(-limitX, limitX)
        centerZ = centerZ.coerceIn(-limitZ, limitZ)
    }

    fun drawMini(x: Float, z: Float, markers: List<Point>) {
        drawView(12f, 12f, 150f, 150f, x, z, 150f / 28f, markers)
        drawNorth(20f, 16f)
    }

    fun drawFull(width: Float, height: Float, markers: List<Point>) {
        boundCenter(width, height)
        drawView(0f, 0f, width, height, centerX, centerZ, scale(width, height, zoom), markers)
        Ui.rect(12f, 12f, 255f, 110f, 0.04f, 0.06f, 0.09f, 0.91f)
        Ui.text("Карта мира", 24f, 20f, 24f, 1f, 1f, 1f)
        Ui.text("M / Esc: закрыть", 24f, 49f, 15f, 0.85f, 0.9f, 1f)
        Ui.text("Колесо: масштаб", 24f, 71f, 15f, 0.85f, 0.9f, 1f)
        Ui.text("ЛКМ: перемещение", 24f, 93f, 15f, 0.85f, 0.9f, 1f)
        drawNorth(width - 30f, 16f)

        val legend = listOf("Вы" to Marker.SELF, "Игроки" to Marker.PLAYER,
            "Враги" to Marker.ENEMY, "Торговец" to Marker.NPC, "Лагерь" to Marker.CAMP)
        Ui.rect(12f, height - 127f, 150f, 115f, 0.04f, 0.06f, 0.09f, 0.91f)
        legend.forEachIndexed { index, (label, marker) ->
            val y = height - 119f + index * 21f
            Ui.rect(24f, y + 5f, 7f, 7f, marker.r, marker.g, marker.b, 1f)
            Ui.text(label, 40f, y, 15f, 0.85f, 0.9f, 1f)
        }
    }

    private fun drawNorth(x: Float, y: Float) {
        Ui.rect(x - 3f, y, 19f, 22f, 0.04f, 0.06f, 0.09f, 0.85f)
        Ui.text("С", x, y + 2f, 15f, 1f, 1f, 1f)
    }

    private fun scale(width: Float, height: Float, zoom: Float): Float =
        minOf(width, height).coerceAtLeast(1f) * zoom / (2 * Terrain.EXTENT + 4)

    private fun drawView(
        left: Float, top: Float, width: Float, height: Float,
        centerX: Float, centerZ: Float, scale: Float, markers: List<Point>,
    ) {
        val right = left + width
        val bottom = top + height
        val originX = left + width / 2f - centerX * scale
        val originY = top + height / 2f - centerZ * scale
        Ui.rect(left, top, width, height, 0.06f, 0.08f, 0.12f, 1f)
        val minX = maxOf(-Terrain.EXTENT, floor((left - originX) / scale).toInt())
        val maxX = minOf(Terrain.EXTENT, ceil((right - originX) / scale).toInt())
        val minZ = maxOf(-Terrain.EXTENT, floor((top - originY) / scale).toInt())
        val maxZ = minOf(Terrain.EXTENT, ceil((bottom - originY) / scale).toInt())
        glBegin(GL_QUADS)
        for (z in minZ until maxZ) for (x in minX until maxX) {
            val color = terrainColor(Terrain.biome(x, z))
            val x0 = maxOf(left, originX + x * scale)
            val x1 = minOf(right, originX + (x + 1) * scale)
            val y0 = maxOf(top, originY + z * scale)
            val y1 = minOf(bottom, originY + (z + 1) * scale)
            glColor4f(color.r, color.g, color.b, 1f)
            glVertex2f(x0, y0)
            glVertex2f(x1, y0)
            glVertex2f(x1, y1)
            glVertex2f(x0, y1)
        }
        glEnd()
        val limit = WorldCollision.MAP_LIMIT * scale
        if (originX - limit >= left && originX + limit <= right &&
            originY - limit >= top && originY + limit <= bottom) {
            Ui.frame(originX - limit, originY - limit, limit * 2f, limit * 2f,
                0.9f, 0.9f, 0.95f, 0.65f, 1f)
        }
        for ((x, z, marker) in markers) {
            val px = originX + x * scale
            val py = originY + z * scale
            val size = marker.size
            if (px - size / 2f < left || px + size / 2f > right ||
                py - size / 2f < top || py + size / 2f > bottom) continue
            Ui.rect(px - size / 2f - 1f, py - size / 2f - 1f,
                size + 2f, size + 2f, 0.04f, 0.06f, 0.09f, 1f)
            Ui.rect(px - size / 2f, py - size / 2f, size, size, marker.r, marker.g, marker.b, 1f)
        }
        Ui.frame(left, top, width, height, 0.75f, 0.83f, 0.90f, 0.9f)
    }
}
