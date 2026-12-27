package game.client

import org.lwjgl.opengl.GL11.*
import org.joml.Vector3f
import kotlin.math.*

internal object HorseModel {
    private const val SCALE = .097f
    private const val CYCLE = 6.2831855f

    fun phaseRate(speed: Float, galloping: Boolean): Float = CYCLE * when {
        speed < .15f -> 1f / 5.95833f
        galloping -> speed / 5.15f
        speed > 2.5f -> speed / 2.25f
        else -> speed / 1.85f
    }

    fun draw(coat: Int, phase: Float, speed: Float, galloping: Boolean, airborne: Boolean,
             horseId: Long, jumpProgress: Float = .5f, mounted: Boolean = false): Vector3f {
        val path = if (coat == 0x814D2A) "/meshes/bay.glb" else "/meshes/black.glb"
        val cycle = phase / CYCLE
        val fraction = cycle - floor(cycle)
        val idleCycle = cycle + horseId % 13 * .137f
        val idle = idleCycle - floor(idleCycle)
        val gait = when {
            galloping -> "Gallop"
            speed > .28f -> "Trot"
            else -> "Walk"
        }
        val motion = (speed / .12f).coerceIn(0f, 1f)
        glPushMatrix()
        try {
            glScalef(SCALE, SCALE, SCALE)
            val seat = GlbModels.drawCycle(
                path, if (airborne) "S.Jump" else "Idle",
                if (airborne) .24f + .43f * jumpProgress else idle,
                "Seat", if (airborne) null else gait, fraction, motion
            ) { nodes, world ->
                val grip = world[nodes.indexOfFirst { it.name == "ReinGrip" }]
                if (mounted) {
                    // The leather ends share the spine's orientation. Keep their centre
                    // at the rider's reach as the saddle pitches underneath the torso.
                    val saddle = world[nodes.indexOfFirst { it.name == "Seat" }]
                    val reach = if (galloping && !airborne) 4.88f else 3.85f
                    val height = if (galloping && !airborne) 3.65f else 3.81f
                    val centre = grip.transformPosition(Vector3f(-.89232f, 60.65466f, -49.15072f))
                    grip.translateLocal(saddle.m30() - centre.x, saddle.m31() + height - centre.y,
                        saddle.m32() + reach - centre.z)
                } else {
                    grip.translateLocal(0f, -2.35f, -1.55f)
                }
            }
            return seat.mul(SCALE)
        } finally {
            glPopMatrix()
        }
    }

    fun placeRider(seat: Vector3f) {
        // Offset from the saddle surface to the hero's seated pelvis.
        glTranslatef(seat.x, seat.y - .49f, seat.z)
    }

    /** Мягкая овальная тень под свободной лошадью. */
    fun drawShadow() {
        glPushAttrib(GL_ENABLE_BIT or GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT or GL_CURRENT_BIT)
        try {
            glDisable(GL_TEXTURE_2D)
            glDisable(GL_ALPHA_TEST)
            glDisable(GL_FOG)
            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
            glDepthMask(false)
            val rx = 0.46f
            val rz = 0.92f
            val radii = floatArrayOf(0f, 0.42f, 0.72f, 0.9f, 1f)
            for (ring in 0 until radii.lastIndex) {
                val inner = radii[ring]
                val outer = radii[ring + 1]
                glBegin(GL_TRIANGLE_STRIP)
                for (i in 0..20) {
                    val a = i * 2f * kotlin.math.PI.toFloat() / 20f
                    val dx = cos(a)
                    val dz = sin(a)
                    glColor4f(0f, 0f, 0f, 0.37f * (1f - inner * inner) * (1f - inner * inner))
                    glVertex3f(dx * rx * inner, 0.021f, dz * rz * inner)
                    glColor4f(0f, 0f, 0f, 0.37f * (1f - outer * outer) * (1f - outer * outer))
                    glVertex3f(dx * rx * outer, 0.021f, dz * rz * outer)
                }
                glEnd()
            }
        } finally {
            glPopAttrib()
        }
    }
}
