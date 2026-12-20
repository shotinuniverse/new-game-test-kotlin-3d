package game.client

import game.shared.Terrain
import game.shared.WorldCollision
import org.lwjgl.opengl.GL11.*
import org.lwjgl.BufferUtils
import kotlin.math.abs
import kotlin.math.pow

internal class WorldMap {
    private var texture = 0

    fun dispose() {
        if (texture != 0) glDeleteTextures(texture)
        texture = 0
    }

    private fun atlas(): Int {
        if (texture != 0) return texture
        val size = Terrain.EXTENT*16
        val image = java.awt.image.BufferedImage(size,size,java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (j in 0 until size) for (i in 0 until size) {
            val x = i/8f-Terrain.EXTENT
            val z = j/8f-Terrain.EXTENT
            val h = Terrain.height(x,z)
            val depth = Terrain.WATER_LEVEL-h
            val base = when {
                Terrain.onPier(x,z) -> 0xD49F60
                depth > 0.56f -> 0x25475A
                depth > 0.18f -> 0x326679
                depth > 0f -> 0x549496
                h < -0.08f -> 0xC9B687
                Terrain.roadDistance(x,z)<1.1f -> 0xAB916C
                h > 2.7f -> 0x978E78
                h > 1.45f -> 0x82805E
                else -> 0x596A49
            }
            val slope = Terrain.height(x-0.4f,z-0.4f)-Terrain.height(x+0.4f,z+0.4f)
            val contour = if (h>0.5f && h%0.5f < 0.044f) 19 else 0
            val light = (slope*37).toInt().coerceIn(-28,28)-contour
            image.setRGB(i,j,base+light*0x010101)
        }
        val g = image.createGraphics()
        g.translate(size/2,size/2)
        for (tree in WorldCollision.trees) {
            val x = (tree.x*8).toInt()
            val z = (tree.z*8).toInt()
            val radius = (tree.height*1.6f).toInt()
            g.color = java.awt.Color(0x273E31)
            g.fillOval(x-radius,z-radius,2*radius,2*radius)
            g.color = java.awt.Color(0x426049)
            g.fillOval(x-radius,z-radius,radius+3,radius+3)
        }
        for (solid in WorldCollision.obstacles) {
            if (solid in WorldCollision.trees) continue
            g.color = java.awt.Color(0xE0B97B)
            g.fillRect((solid.minX*8).toInt(),(solid.minZ*8).toInt(),
                (solid.width*8).toInt().coerceAtLeast(2),(solid.depth*8).toInt().coerceAtLeast(2))
        }
        g.dispose()
        val pixels = BufferUtils.createByteBuffer(size*size*4)
        for (j in 0 until size) for (i in 0 until size) {
            val rgb = image.getRGB(i,j)
            pixels.put((rgb shr 16).toByte()).put((rgb shr 8).toByte()).put(rgb.toByte()).put(255.toByte())
        }
        pixels.flip()
        texture = glGenTextures()
        glBindTexture(GL_TEXTURE_2D,texture)
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR)
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,size,size,0,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
        return texture
    }
    enum class Marker(val r: Float, val g: Float, val b: Float, val size: Float) {
        SELF(1f, 1f, 1f, 7f),
        PLAYER(0.25f, 0.85f, 1f, 5f),
        ENEMY(1f, 0.28f, 0.25f, 5f),
        BANDIT(1f, 0.16f, 0.08f, 9f),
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
        drawView(12f, 12f, 178f, 178f, x, z, 178f / 36f, markers)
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
        val radius = Terrain.EXTENT*scale
        val x0 = maxOf(left,originX-radius)
        val x1 = minOf(right,originX+radius)
        val y0 = maxOf(top,originY-radius)
        val y1 = minOf(bottom,originY+radius)
        fun vertex(x: Float,y: Float) {
            glTexCoord2f(0.5f+(x-originX)/(2*radius),0.5f+(y-originY)/(2*radius))
            glVertex2f(x,y)
        }
        glEnable(GL_TEXTURE_2D)
        glBindTexture(GL_TEXTURE_2D,atlas())
        glColor4f(1f,1f,1f,1f)
        glBegin(GL_QUADS)
        vertex(x0,y0)
        vertex(x1,y0)
        vertex(x1,y1)
        vertex(x0,y1)
        glEnd()
        glDisable(GL_TEXTURE_2D)
        fun label(name: String,x: Float,z: Float) {
            val px = originX+x*scale
            val py = originY+z*scale
            val size = if (width<200f) 11f else 14f
            val span = Ui.textWidth(name,size)
            if (px-span/2 < left+4 || px+span/2 > right-4 || py<top+4 || py+size+4>bottom) return
            Ui.rect(px-span/2-3,py-1,span+6,size+4,0.06f,0.09f,0.09f,0.81f)
            Ui.text(name,px-span/2,py,size,1f,0.88f,0.65f)
        }
        label("Причал",-3f,-15f)
        label("Церковь",0f,51f)
        label("Лавка",-10f,40f)
        label("Лаборатория",11f,40f)
        if (width>200f) label("Город",0f,30f)
        label("Лагерь",game.shared.CreepCamp.X,game.shared.CreepCamp.Z+3f)
        if (width>200f) {
            label("Озеро",-8f,-26f)
            label("Река",-41f,Terrain.riverZ(-41f))
        }
        val limit = WorldCollision.MAP_LIMIT * scale
        if (originX - limit >= left && originX + limit <= right &&
            originY - limit >= top && originY + limit <= bottom) {
            Ui.frame(originX - limit, originY - limit, limit * 2f, limit * 2f,
                0.9f, 0.9f, 0.95f, 0.65f, 1f)
        }
        for ((x, z, marker) in markers) {
            if (marker == Marker.BANDIT && width > 200f) label("Бандит", x, z - 25f / scale)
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
