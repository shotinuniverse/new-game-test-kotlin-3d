package game.client

import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import org.lwjgl.system.MemoryStack
import kotlin.math.sqrt

/**
 * Per-vertex local lighting for the Blender-authored street. OpenGL 2.1 fixed-function lights are
 * enough for warm gas-lamp pools on stone, while the terrain shader keeps its own model.
 */
internal object UrbanLighting {
    private data class Lamp(val x: Float, val y: Float, val z: Float, val r: Float, val g: Float, val b: Float, val power: Float)

    private val warm = floatArrayOf(1.0f, 0.56f, 0.25f)
    private val lamps: List<Lamp> = buildList {
        // street lanterns
        for ((x, z) in StreetLighting.posts) add(Lamp(x, 2.75f, z, warm[0], warm[1], warm[2], 1.25f))
        // wall sconces on the four tall houses (see build_manor/add_sconce in the Blender kit)
        for ((x, z) in listOf(-4.48f to 30f, 4.48f to 30f, -4.48f to 24f, 4.48f to 24f)) {
            for (dz in listOf(-1.02f, 1.02f)) add(Lamp(x, 2.34f, z + dz, 1.0f, 0.62f, 0.31f, 0.50f))
        }
        // workshop wall sconces
        for ((x, z) in listOf(-12.73f to 24f, 12.73f to 24f, -12.73f to 30f, 12.73f to 30f)) {
            add(Lamp(x, 2.31f, z + 0.88f, 1.0f, 0.60f, 0.29f, 0.42f))
        }
        // shop and laboratory interiors
        add(Lamp(-9f, 2.7f, 44.2f, 1.0f, 0.66f, 0.34f, 0.85f))
        add(Lamp(9f, 2.7f, 44.2f, 0.78f, 0.88f, 0.82f, 0.75f))
        // the chapel's hanging brass corona and altar candles
        add(Lamp(0f, 4.2f, 50.9f, 1.0f, 0.72f, 0.42f, 1.05f))
        add(Lamp(0f, 2.2f, 52.2f, 1.0f, 0.68f, 0.39f, 0.65f))
    }

    fun begin(camera: Vector3f, daylight: Float, time: Float) {
        val night = (1f - daylight).coerceIn(0f, 1f)
        // keep the local light list tight so nearest lamps fit into the fixed-function light slots
        val nearest = lamps.withIndex().sortedBy { (_, lamp) ->
            val dx = lamp.x - camera.x; val dy = lamp.y - camera.y; val dz = lamp.z - camera.z
            dx * dx + dy * dy + dz * dz
        }.take(6)

        glPushAttrib(GL_ENABLE_BIT or GL_LIGHTING_BIT or GL_COLOR_BUFFER_BIT or GL_CURRENT_BIT)
        glPushMatrix()
        glEnable(GL_LIGHTING)
        glEnable(GL_COLOR_MATERIAL)
        glColorMaterial(GL_FRONT_AND_BACK, GL_AMBIENT_AND_DIFFUSE)
        glLightModeli(GL_LIGHT_MODEL_TWO_SIDE, GL_TRUE)
        glEnable(GL_NORMALIZE)
        glShadeModel(GL_SMOOTH)

        MemoryStack.stackPush().use { stack ->
            val ambR = lerp(0.58f, 0.085f, night)
            val ambG = lerp(0.57f, 0.105f, night)
            val ambB = lerp(0.53f, 0.145f, night)
            glLightModelfv(GL_LIGHT_MODEL_AMBIENT, stack.floats(ambR, ambG, ambB, 1f))

            glPushMatrix()
            glLoadIdentity()
            glEnable(GL_LIGHT0)
            // soft overcast key during the day, cool moon at night
            val sun = Vector3f(-0.42f, 0.72f, -0.55f).normalize()
            glLightfv(GL_LIGHT0, GL_POSITION, stack.floats(sun.x, sun.y, sun.z, 0f))
            glLightfv(GL_LIGHT0, GL_AMBIENT, stack.floats(0f, 0f, 0f, 1f))
            glLightfv(GL_LIGHT0, GL_SPECULAR, stack.floats(0f, 0f, 0f, 1f))
            glLightfv(GL_LIGHT0, GL_DIFFUSE, stack.floats(
                lerp(0.72f, 0.15f, night), lerp(0.64f, 0.21f, night), lerp(0.53f, 0.33f, night), 1f))

            val scale = lerp(0.24f, 1f, night)
            for (i in nearest.indices) {
                val light = GL_LIGHT1 + i
                val lamp = nearest[i].value
                glEnable(light)
                val flicker = 0.92f + 0.08f * kotlin.math.sin(time * 2.3f + lamp.x * 0.8f + lamp.z * 0.45f)
                val p = lamp.power * scale * flicker
                glLightfv(light, GL_POSITION, stack.floats(lamp.x, lamp.y, lamp.z, 1f))
                glLightfv(light, GL_AMBIENT, stack.floats(0f, 0f, 0f, 1f))
                glLightfv(light, GL_SPECULAR, stack.floats(0f, 0f, 0f, 1f))
                glLightfv(light, GL_DIFFUSE, stack.floats(lamp.r * p, lamp.g * p, lamp.b * p, 1f))
                glLightf(light, GL_CONSTANT_ATTENUATION, 0.22f)
                glLightf(light, GL_LINEAR_ATTENUATION, 0.16f)
                glLightf(light, GL_QUADRATIC_ATTENUATION, 0.32f)
            }
            // switch off leftover slots of a previous call
            for (i in nearest.size until 6) glDisable(GL_LIGHT1 + i)
            glPopMatrix()
        }
    }

    fun end() {
        glPopMatrix()
        glPopAttrib()
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}
