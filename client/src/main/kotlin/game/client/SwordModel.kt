package game.client

import org.lwjgl.opengl.GL11.*
import kotlin.math.cos
import kotlin.math.sin

/** Local origin is the centre of the closed fist. The blade points along +Y. */
internal object SwordModel {
    private const val BRASS = 0xD59A48
    private const val LEATHER = 0x502F25
    private const val STEEL = 0xA4B7C9
    private val xs = FloatArray(10) { cos(it * 0.62831855f) }
    private val zs = FloatArray(10) { sin(it * 0.62831855f) }

    private fun color(rgb: Int, shade: Float = 1f) {
        glColor3f((rgb shr 16)*shade/255f, ((rgb shr 8) and 255)*shade/255f, (rgb and 255)*shade/255f)
    }

    private fun band(y: Float, top: Float, radius: Float, end: Float, material: Int) {
        glBegin(GL_QUADS)
        for (i in xs.indices) {
            val j = (i+1) % xs.size
            color(material, 0.82f + xs[i]*0.21f - zs[i]*0.14f)
            glVertex3f(radius*xs[i], y, radius*zs[i])
            glVertex3f(end*xs[i], top, end*zs[i])
            glVertex3f(end*xs[j], top, end*zs[j])
            glVertex3f(radius*xs[j], y, radius*zs[j])
        }
        glEnd()
    }

    fun elbowCap() {
        band(-0.063f, 0f, 0.043f, 0.076f, 0x443631)
        band(0f, 0.063f, 0.076f, 0.043f, 0x443631)
    }

    private val profile = floatArrayOf(-1f, -0.73f, -0.27f, -0.16f, 0.16f, 0.27f, 0.73f, 1f)
    private val bevel = floatArrayOf(0f, 0.72f, 1f, 0.64f, 0.64f, 1f, 0.72f, 0f)
    private val finish = intArrayOf(0xFAFFFF, 0xBED1E3, 0x62778F, 0x8298B0, 0xF4FFFF, 0x91ACC7, 0xFFFFFF)

    private fun blade(y: Float, top: Float, width: Float, end: Float) {
        glBegin(GL_QUADS)
        for (side in -1..1 step 2) {
            fun vertex(i: Int, height: Float, w: Float) =
                glVertex3f(profile[i]*w*side, height, bevel[i]*w*0.3f*side)
            for (i in finish.indices) {
                color(finish[i])
                vertex(i,y,width); vertex(i+1,y,width)
                vertex(i+1,top,end); vertex(i,top,end)
            }
        }
        glEnd()
    }

    fun draw() {
        blade(0.115f,0.22f,0.033f,0.028f)
        blade(0.22f,0.76f,0.028f,0.019f)
        blade(0.76f,0.895f,0.019f,0f)
        // Tapered leather wrap and a weighted steel pommel.
        for (i in 0..13) {
            val y = -0.098f+i*0.013f
            band(y,y+0.013f,0.020f,0.017f,if (i%2 == 0) LEATHER else 0x693D2B)
        }
        band(-0.113f,-0.095f,0.024f,0.022f,BRASS)
        band(-0.166f,-0.14f,0f,0.036f,STEEL)
        band(-0.14f,-0.13f,0.036f,0.036f,BRASS)
        band(-0.13f,-0.108f,0.036f,0.019f,STEEL)
        band(0.078f,0.1f,0.022f,0.04f,BRASS)
        band(0.1f,0.125f,0.04f,0.032f,BRASS)
        band(0.125f,0.137f,0.032f,0.024f,STEEL)
        for (side in -1..1 step 2) {
            glPushMatrix()
            glTranslatef(0f,0.105f,0f)
            glRotatef(82f*side,0f,0f,1f)
            band(0f,0.117f,0.022f,0.011f,BRASS)
            band(0.117f,0.13f,0.011f,0.017f,STEEL)
            band(0.13f,0.143f,0.017f,0f,BRASS)
            glPopMatrix()
        }
        glColor3f(1f,1f,1f)
    }
}
