package game.client

import game.shared.Terrain
import game.shared.CreepCamp
import game.shared.WorldCollision
import game.shared.SkyState
import game.shared.WeatherState
import game.shared.WindState
import game.shared.WetnessState
import org.joml.Vector3f
import org.joml.Matrix4f
import kotlin.math.*
import org.lwjgl.opengl.GL11.*

class CollisionBox(
    val minX: Float, val maxX: Float,
    val minY: Float, val maxY: Float,
    val minZ: Float, val maxZ: Float
) {
    fun centerX() = (minX + maxX) / 2f
    fun centerY() = (minY + maxY) / 2f
    fun centerZ() = (minZ + maxZ) / 2f
    fun topY() = maxY
    fun bottomY() = minY
}

internal class TerrainChunks {
    private data class Key(val x: Int, val z: Int)
    private val loaded = mutableMapOf<Key, Int>()
    private val pending = buildList {
        val limit = Terrain.EXTENT / Terrain.CHUNK_SIZE
        for (z in -limit until limit) for (x in -limit until limit) add(Key(x,z))
    }.toMutableList()
    private val ground = mutableMapOf<Key,Int>()
    private val waterView = Matrix4f()
    private var horizon = 0
    private var pier = 0
    private val shaders = LandscapeShaders()

    fun draw(camera: Vector3f, time: Float, viewProjection: Matrix4f, compileBudget: Int = 2,
             sky: SkyState = defaultSkyState(), weather: WeatherState = defaultWeatherState(),
             wind: WindState = defaultWindState(), wetness: WetnessState = WetnessState.NONE) {
        waterView.set(viewProjection)
        val quality=RenderQuality.current
        shaders.use("land",time,camera,sky,weather,wind,wetness)
        glTexCoord2f(0f,0f)
        if (horizon == 0) {
            horizon = glGenLists(1)
            check(horizon != 0)
            glNewList(horizon, GL_COMPILE)
            drawHorizon()
            glEndList()
        }
        val size = Terrain.CHUNK_SIZE
        fun distanceTo(key: Key): Float {
            val x = (key.x+0.5f)*size-camera.x
            val z = (key.z+0.5f)*size-camera.z
            return x*x+z*z
        }
        val expired = loaded.keys.filter { distanceTo(it) > 58f*58f }
        for (key in expired) {
            glDeleteLists(loaded.remove(key)!!,3)
            pending.add(key)
        }
        repeat(min(compileBudget,pending.size)) {
            var nearest = -1
            var nearestDistance = 52f * 52f
            for (i in pending.indices) {
                val distance = distanceTo(pending[i])
                if (distance <= nearestDistance && (nearest == -1 || distance < nearestDistance)) {
                    nearest = i
                    nearestDistance = distance
                }
            }
            if (nearest == -1) return@repeat
            val key = pending.removeAt(nearest)
            ground.remove(key)?.let { glDeleteLists(it,1) }
            loaded[key] = compile(key)
        }
        for ((key,list) in loaded) {
            val x = (key.x*size).toFloat()
            val z = (key.z*size).toFloat()
            // Include branches reaching past chunk edges and crowns on the highest hills.
            if (!viewProjection.testAab(x-3f,-2f,z-3f,x+size+3f,12f,z+size+3f)) continue
            val dx = camera.x - camera.x.coerceIn(x,x+size)
            val dz = camera.z - camera.z.coerceIn(z,z+size)
            val distance=dx*dx+dz*dz
            glCallList(if(distance<quality.trees*quality.trees) list else list+2)
            if (distance < quality.grass*quality.grass) glCallList(list+1)
        }
        // Draw ground while nearby vegetation lists are being prepared.
        if (pending.isNotEmpty()) {
            for (key in pending) {
                val x = key.x*size.toFloat()
                val z = key.z*size.toFloat()
                if (viewProjection.testAab(x,-2f,z,x+size,10f,z+size)) {
                    val id=ground.getOrPut(key) {
                        val mesh=glGenLists(1)
                        check(mesh!=0)
                        glNewList(mesh,GL_COMPILE)
                        glBegin(GL_TRIANGLES)
                        drawGround(key)
                        glEnd()
                        glEndList()
                        mesh
                    }
                    glCallList(id)
                }
            }
        }
        glCallList(horizon)
        // Let the depth buffer reject pixels hidden by the ground and canopies.
        shaders.use("sky",time,camera,sky,weather,wind,wetness)
        glPushAttrib(GL_DEPTH_BUFFER_BIT)
        glDepthFunc(GL_LEQUAL)
        glDepthMask(false)
        glBegin(GL_QUADS)
        glVertex3f(-1f,-1f,1f); glVertex3f(1f,-1f,1f)
        glVertex3f(1f,1f,1f); glVertex3f(-1f,1f,1f)
        glEnd()
        glPopAttrib()
        shaders.end()
        // Настил должен быть в буфере глубины до теней и ног персонажей.
        // Раньше он рисовался в drawWater уже после актёров: тень писала глубину
        // над досками и оставляла под героем квадратный «провал» с фоном.
        if (pier == 0) {
            pier = glGenLists(1)
            check(pier != 0)
            glNewList(pier,GL_COMPILE)
            pierGeometry()
            glEndList()
        }
        glPushAttrib(GL_CURRENT_BIT)
        Weathering.begin()
        glCallList(pier)
        Weathering.end()
        glPopAttrib()
    }

    fun dispose() {
        shaders.dispose()
        if (horizon != 0) glDeleteLists(horizon,1)
        horizon = 0
        if (pier != 0) glDeleteLists(pier,1)
        pier = 0
        ground.values.forEach { glDeleteLists(it,1) }
        ground.clear()
        loaded.values.forEach { glDeleteLists(it, 3) }
        pending.addAll(loaded.keys)
        loaded.clear()
    }

    private fun compile(key: Key): Int {
        val list = glGenLists(3)
        check(list != 0) { "Could not allocate terrain mesh" }
        val size = Terrain.CHUNK_SIZE
        glNewList(list, GL_COMPILE)
        glBegin(GL_TRIANGLES)
        drawGround(key)
        for (tree in WorldCollision.trees) {
            if (floor(tree.x / size).toInt() == key.x && floor(tree.z / size).toInt() == key.z) {
                drawTree(tree)
            }
        }
        glTexCoord2f(0f,0f)
        glEnd()
        glEndList()
        glNewList(list+1, GL_COMPILE)
        glBegin(GL_TRIANGLES)
        for (z in key.z * size until (key.z + 1) * size) {
            for (x in key.x * size until (key.x + 1) * size) drawTuft(x,z)
        }
        glTexCoord2f(0f,0f)
        glEnd()
        glEndList()
        glNewList(list+2,GL_COMPILE)
        glBegin(GL_TRIANGLES)
        drawGround(key)
        for(tree in WorldCollision.trees) {
            if(floor(tree.x/size).toInt()==key.x && floor(tree.z/size).toInt()==key.z) drawTree(tree,true)
        }
        glTexCoord2f(0f,0f)
        glEnd()
        glEndList()
        return list
    }

    private fun drawGround(key: Key) {
        val size = Terrain.CHUNK_SIZE
        for (z in key.z*size until (key.z+1)*size) for (x in key.x*size until (key.x+1)*size) {
            vertex(x,z)
            vertex(x,z+1)
            vertex(x+1,z)
            vertex(x+1,z)
            vertex(x,z+1)
            vertex(x+1,z+1)
        }
    }

    private fun vertex(x: Int, z: Int) {
        val h = Terrain.vertexHeight(x, z)
        val edge = Terrain.EXTENT
        val dx = Terrain.vertexHeight(min(x+1,edge), z) - Terrain.vertexHeight(max(x-1,-edge), z)
        val dz = Terrain.vertexHeight(x, min(z+1,edge)) - Terrain.vertexHeight(x, max(z-1,-edge))
        val light = (0.93f + 0.22f*dx + 0.14f*dz + 0.06f*sin(x*2f+z*4f)).coerceIn(0.58f,1.2f)
        val meadow = grass.mix(lime, 0.5f + 0.26f*sin(x*0.63f) + 0.24f*cos(z*0.81f+x*0.4f))
        val clearing = (4.7f-CreepCamp.radius(x.toFloat(),z.toFloat())+0.3f*sin(x*3f+z))*0.85f
        val color = meadow.mix(rock, (abs(dx)+abs(dz)-0.85f)*1.45f)
            .mix(earth, game.shared.Stable.yardMix(x.toFloat(),z.toFloat()))
            .mix(earth, clearing)
            .mix(sand, -h*5.5f).mix(bed, (Terrain.WATER_LEVEL-h)*1.5f)
        color.paint(light)
        glTexCoord4f(0f,0f,Terrain.roadDistance(x.toFloat(),z.toFloat()),0f)
        glVertex3f(x.toFloat(), h, z.toFloat())
    }

    private val lake = WaterSurface()
    fun drawWater(time: Float, camera: Vector3f, sky: SkyState = defaultSkyState(),
                  weather: WeatherState = defaultWeatherState(), wind: WindState = defaultWindState()) {
        shaders.use("water",time,camera,sky,weather,wind)
        glTexCoord2f(0f,0f)
        lake.draw(time, camera, waterView)
        shaders.end()
    }

}

private fun pierGeometry() {
    with(SceneGeometry) {
        for (i in 0 until 40) {
            val z = -8.125f-i*0.25f
            val width = if (i >= 32) 4.8f else 1.9f
            box(-3f,-0.04f,z,width,0.16f,0.242f,if (i%3 == 0) 0x966744 else 0x805638)
        }
        for (side in listOf(-1f,1f)) {
            for (i in 0..5) {
                val x = -3f+side*(if (i>=4) 2.24f else 0.86f)
                val z = -8.2f-i*1.92f
                box(x,-1.2f,z,0.17f,1.85f,0.17f,0x593C2A)
                box(x,0.52f,z,0.19f,0.06f,0.19f,0xBB9761)
                if (i==0 || i==5) {
                    box(x,0.65f,z,0.14f,0.24f,0.14f,0xFFCB66)
                    box(x,0.89f,z,0.23f,0.06f,0.23f,0x443629)
                }
            }
        }
    }
}

// Continue the outermost terrain vertices into foothills beyond the playable area.
private fun drawHorizon() {
    val edge = Terrain.EXTENT
    val random = kotlin.random.Random(653)
    fun heightAt(x: Int, z: Int, layer: Int, t: Float): Float {
        if (layer == 0) return Terrain.vertexHeight(x,z)
        val ridge = 0.7f + 0.24f*sin(t) + 0.12f*cos(t*2.3f) + 0.05f*sin(t*6f)
        return ridge * when (layer) {
            1 -> 2.6f
            2 -> 4.6f
            else -> 5.8f
        }
    }
    for (side in 0..3) {
        for (layer in 0..2) {
            glBegin(GL_TRIANGLE_STRIP)
            for (i in -edge..edge) {
                val x = when(side) { 0 -> i; 1 -> edge; 2 -> -i; else -> -edge }
                val z = when(side) { 0 -> -edge; 1 -> i; 2 -> edge; else -> -i }
                for (j in layer..layer+1) {
                    val scale = 1f + j*0.25f
                    val t = (x+z*1.3f)*0.25f+j*4f
                    val height = heightAt(x,z,j,t)
                    val base = if (j < 2) grass else rock
                    base.mix(TerrainColor(0.65f,0.82f,0.91f),j*0.24f)
                        .paint(0.78f+0.19f*cos(t))
                    glVertex3f(x*scale,height,z*scale)
                }
            }
            glEnd()
        }
        // Distant spruce silhouettes follow the same height samples as the foothills.
        glBegin(GL_TRIANGLES)
        for (j in 1..2) for (i in -edge until edge) {
            val x = when(side) { 0 -> i; 1 -> edge; 2 -> -i; else -> -edge }
            val z = when(side) { 0 -> -edge; 1 -> i; 2 -> edge; else -> -i }
            val t = (x+z*1.3f)*0.25f+j*4f
            val height = heightAt(x,z,j,t)
            repeat(3) {
                val scale = 1f+j*0.25f
                val cx = x*scale+random.nextFloat()*1.6f-0.8f
                val cz = z*scale+random.nextFloat()*1.6f-0.8f
                val h = 1.35f+random.nextFloat()*2.35f
                val green = 0.17f+random.nextFloat()*0.14f
                for (tier in 0..2) {
                    val y = height-0.64f+h*tier*0.21f
                    val r = h*(0.22f-tier*0.038f)
                    for (axis in 0..1) {
                        val dx = axis*r
                        val dz = (1-axis)*r
                        glColor3f(0.07f,green,0.17f)
                        glTexCoord4f(5f,0f,-1f,0f)
                        glVertex3f(cx-dx,y,cz-dz)
                        glTexCoord4f(5f,0f,1f,0f)
                        glVertex3f(cx+dx,y,cz+dz)
                        glColor3f(0.19f,green+0.14f,0.28f)
                        glTexCoord4f(5f,0f,0f,1f)
                        glVertex3f(cx,y+h*0.6f,cz)
                    }
                }
            }
        }
        glTexCoord2f(0f,0f)
        glEnd()
    }
}

private class WaterSurface {
    private class Sample(val x: Float, val z: Float) {
        val depth = Terrain.WATER_LEVEL - Terrain.height(x,z)
        val phase = 1.2f*x + 4.6f*z + sin(1.6f*x+z)*1.8f
        val cross = 2.6f*x - 3.8f*z + 2.2f*sin(0.7f*x-1.8f*z)
        fun emit(time: Float, camera: Vector3f) {
            val a = sin(phase + time*1.6f)
            val b = sin(cross - time*1.13f)
            val d = (depth*1.3f).coerceIn(0f,1f)
            val y = Terrain.WATER_LEVEL + (0.034f*a + 0.018f*b)*d
            val grazing = (1f - abs(camera.y-y)/max(0.01f,camera.distance(x,y,z))).coerceIn(0f,1f)
            val glint = 0.045f*(a+b) + max(0f,(a+b-1.83f)*2.5f)
            val foam = max(0f,1f-abs(depth-0.055f-0.035f*b)*10f)
            val reflection = grazing*grazing*0.32f + glint + foam*0.5f
            glColor4f(0.045f+reflection,0.72f-0.34f*d+reflection*0.72f,
                0.69f-0.14f*d+reflection*0.65f,0.42f+0.36f*d+0.15f*grazing+foam*0.3f)
            glVertex3f(x,y,z)
        }
    }

    // Only stream strips touching the shoreline or submerged ground.
    private val strips = buildList<List<Sample>> {
        val n = Terrain.EXTENT*4
        fun row(j: Int) = Array(n+1) { Sample(it*0.5f-Terrain.EXTENT,j*0.5f-Terrain.EXTENT) }
        var north = row(0)
        for (j in 1..n) {
            val south = row(j)
            var strip = mutableListOf<Sample>()
            for (i in 0 until n) {
                if (maxOf(north[i].depth,north[i+1].depth,south[i].depth,south[i+1].depth) >= 0f) {
                    if (strip.isEmpty()) {
                        strip.add(north[i]); strip.add(south[i])
                    }
                    strip.add(north[i+1]); strip.add(south[i+1])
                } else if (strip.isNotEmpty()) {
                    add(strip)
                    strip = mutableListOf()
                }
            }
            if (strip.isNotEmpty()) add(strip)
            north = south
        }
    }

    fun draw(time: Float, camera: Vector3f, view: Matrix4f) {
        glPushAttrib(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT or GL_CURRENT_BIT)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA)
        glDepthMask(false)
        for (strip in strips) {
            val start=strip.first()
            val end=strip.last()
            if (!view.testAab(start.x,Terrain.WATER_LEVEL-.06f,start.z,end.x,Terrain.WATER_LEVEL+.06f,end.z)) continue
            glBegin(GL_TRIANGLE_STRIP)
            for (sample in strip) sample.emit(time,camera)
            glEnd()
        }
        glPopAttrib()
    }
}

internal data class TerrainColor(val r: Float, val g: Float, val b: Float) {
    fun mix(other: TerrainColor, amount: Float): TerrainColor {
        val t = amount.coerceIn(0f,1f)
        return TerrainColor(r+(other.r-r)*t, g+(other.g-g)*t, b+(other.b-b)*t)
    }
    fun paint(light: Float) = glColor3f(r*light,g*light,b*light)
}

internal fun terrainColor(biome: Terrain.Biome): TerrainColor = when (biome) {
    Terrain.Biome.GRASS -> grass
    Terrain.Biome.SAND -> sand
    Terrain.Biome.ROCK -> rock
    Terrain.Biome.WATER -> water
}

private val earth = TerrainColor(0.34f,0.213f,0.155f)
private val grass = TerrainColor(0.135f, 0.18f, 0.156f)
private val lime = TerrainColor(0.34f, 0.305f, 0.191f)
private val bed = TerrainColor(0.059f, 0.091f, 0.111f)
private val sand = TerrainColor(0.52f, 0.43f, 0.34f)
private val rock = TerrainColor(0.29f, 0.283f, 0.32f)
private val water = TerrainColor(0.11f, 0.23f, 0.29f)
