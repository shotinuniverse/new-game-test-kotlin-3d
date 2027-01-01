package game.client

import game.shared.CityTerrain
import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import org.lwjgl.system.MemoryStack
import kotlin.math.*

/** Bounded landscape preview. The old terrain renderer remains available. */
internal class CityLandscape : AutoCloseable {
    private data class Tile(val list: Int, var visibility: Float = 0f)
    private val tiles = mutableMapOf<CityKey, Tile>()
    private val size = CityTerrain.CHUNK_SIZE.toFloat()
    fun isLoaded(x: Float,z: Float) = tiles[CityKey.at(x,z)]?.visibility?.let { it>0f } == true

    fun draw(camera: Vector3f, dt: Float) {
        val center = CityKey.at(camera.x, camera.z)
        fun distance(key: CityKey) = key.distance(camera.x, camera.z)
        val iterator = tiles.iterator()
        while (iterator.hasNext()) {
            val (key, tile) = iterator.next()
            val distance = distance(key)
            tile.visibility = (tile.visibility + if (distance < 250f) dt*3f else -dt*3f).coerceIn(0f,1f)
            if (distance > 280f && tile.visibility == 0f) {
                glDeleteLists(tile.list,1)
                iterator.remove()
            }
        }
        val needed = buildList {
            for (z in center.z-4..center.z+4) for (x in center.x-4..center.x+4) {
                val key = CityKey(x,z)
                if (distance(key) < 245f && key !in tiles) add(key)
            }
        }.sortedBy { distance(it) }
        // Bound expensive GL compilation even when the camera moves quickly.
        for (key in needed.take(2)) {
            if (tiles.size >= 96) break
            val list = glGenLists(1)
            check(list != 0)
            glNewList(list,GL_COMPILE)
            mesh(key)
            glEndList()
            tiles[key] = Tile(list)
        }
        glEnable(GL_DEPTH_TEST)
        glEnable(GL_FOG)
        glFogi(GL_FOG_MODE, GL_LINEAR)
        glFogf(GL_FOG_START, 95f)
        glFogf(GL_FOG_END, 150f)
        MemoryStack.stackPush().use { stack ->
            glFogfv(GL_FOG_COLOR, stack.floats(.70f,.77f,.77f,1f))
        }
        for (tile in tiles.values) {
            if (tile.visibility <= 0f) continue
            if (tile.visibility < 1f) {
                val level = (tile.visibility*16).roundToInt().coerceIn(0,16)
                MemoryStack.stackPush().use { stack ->
                    val bytes = stack.malloc(128)
                    for (y in 0 until 32) for (group in 0 until 4) {
                        var bits = 0
                        for (bit in 0 until 8) if ((((group*8+bit)*5+y*3) and 15) < level)
                            bits = bits or (1 shl bit)
                        bytes.put(bits.toByte())
                    }
                    bytes.flip()
                    glPolygonStipple(bytes)
                }
                glEnable(GL_POLYGON_STIPPLE)
            }
            glCallList(tile.list)
            glDisable(GL_POLYGON_STIPPLE)
        }
        glDisable(GL_FOG)
    }

    private fun mesh(key: CityKey) {
        val x0 = key.x*size
        val z0 = key.z*size
        val step = 2f
        val n = (size/step).toInt()
        val heights = Array(n+1) { z -> FloatArray(n+1) { x ->
            CityTerrain.height(x0+x*step,z0+z*step)
        } }
        fun vertex(x: Int, z: Int) = glVertex3f(x0+x*step,heights[z][x],z0+z*step)
        glBegin(GL_TRIANGLES)
        for (z in 0 until n) for (x in 0 until n) {
            val mean = (heights[z][x]+heights[z+1][x]+heights[z][x+1]+heights[z+1][x+1])/4
            if (mean < -.06f) glColor3f(.53f,.49f,.36f) else {
                val variation = .025f*sin((x0+x*step)*.041f)*cos((z0+z*step)*.035f)
                glColor3f(.48f+variation,.49f+variation,.37f+variation)
            }
            vertex(x,z); vertex(x,z+1); vertex(x+1,z)
            vertex(x+1,z); vertex(x,z+1); vertex(x+1,z+1)
        }
        glEnd()
        CityPlazaSurface.draw(key)
        CityStreetSurface.draw(key)
        CityDecorRenderer.draw(key)
        // Ground above water naturally occludes the water plane.
        glColor3f(.26f,.47f,.51f)
        glBegin(GL_QUADS)
        glVertex3f(x0,CityTerrain.WATER_LEVEL,z0)
        glVertex3f(x0,CityTerrain.WATER_LEVEL,z0+size)
        glVertex3f(x0+size,CityTerrain.WATER_LEVEL,z0+size)
        glVertex3f(x0+size,CityTerrain.WATER_LEVEL,z0)
        glEnd()
        for (bridge in CityTerrain.bridges) {
            if (CityKey.at(bridge.x,bridge.z) != key) continue
            val l = bridge.x-bridge.width/2
            val r = bridge.x+bridge.width/2
            val t = bridge.z-bridge.depth/2
            val b = bridge.z+bridge.depth/2
            val y = CityTerrain.DECK_HEIGHT
            glColor3f(.64f,.43f,.24f)
            glBegin(GL_QUADS)
            glVertex3f(l,y,t); glVertex3f(l,y,b); glVertex3f(r,y,b); glVertex3f(r,y,t)
            glEnd()
            // Short approaches meet the same height field used by walkingHeight.
            glColor3f(.56f,.43f,.29f)
            glBegin(GL_QUADS)
            fun rampVertex(x: Float, z: Float) {
                glVertex3f(x,CityTerrain.walkingHeight(x,z)+.012f,z)
            }
            for (i in 0 until ceil(bridge.width/1.5f).toInt()) {
                val count = ceil(bridge.width/1.5f).toInt()
                val a = l+(r-l)*i/count
                val c = l+(r-l)*(i+1)/count
                for (z in listOf(t,b)) {
                    val outer = z + if (z == t) -3f else 3f
                    rampVertex(a,z); rampVertex(c,z); rampVertex(c,outer); rampVertex(a,outer)
                }
            }
            for (i in 0 until ceil(bridge.depth/1.5f).toInt()) {
                val count = ceil(bridge.depth/1.5f).toInt()
                val a = t+(b-t)*i/count
                val c = t+(b-t)*(i+1)/count
                for (x in listOf(l,r)) {
                    val outer = x + if (x == l) -3f else 3f
                    rampVertex(x,a); rampVertex(x,c); rampVertex(outer,c); rampVertex(outer,a)
                }
            }
            glEnd()
        }
    }

    fun status() = "Рельеф · ${tiles.size} чанков"
    override fun close() {
        for (tile in tiles.values) glDeleteLists(tile.list,1)
        tiles.clear()
    }
}
