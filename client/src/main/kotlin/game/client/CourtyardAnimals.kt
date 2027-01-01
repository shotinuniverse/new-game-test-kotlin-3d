package game.client

import game.shared.WorldRules
import org.lwjgl.opengl.GL11.*
import kotlin.math.*

/** Low-cost exterior models for animals without an animated mesh. */
internal fun drawCourtyardAnimal(type: String, stride: Float) {
    fun oval(x: Float,y: Float,z: Float,rx: Float,ry: Float,rz: Float,r: Float,g: Float,b: Float) {
        glColor3f(r,g,b)
        for (row in 0 until 6) {
            glBegin(GL_QUAD_STRIP)
            for (col in 0..10) for (v in listOf(row,row+1)) {
                val lat=PI*(-.5+v/6.0)
                val lon=2*PI*col/10
                val nx=(cos(lat)*cos(lon)).toFloat()
                val ny=sin(lat).toFloat()
                val nz=(cos(lat)*sin(lon)).toFloat()
                glNormal3f(nx/rx,ny/ry,nz/rz)
                glVertex3f(x+nx*rx,y+ny*ry,z+nz*rz)
            }
            glEnd()
        }
    }
    glPushAttrib(GL_CURRENT_BIT or GL_ENABLE_BIT)
    glEnable(GL_NORMALIZE)
    if (type == WorldRules.CHICKEN_TYPE) {
        val peck=(sin(stride*7f)*.5f+.5f).pow(4)*.16f
        oval(0f,.24f,0f,.15f,.18f,.22f,.65f,.48f,.29f)
        oval(0f,.39f-peck,.16f+peck*.4f,.10f,.12f,.10f,.76f,.58f,.36f)
        oval(0f,.49f-peck,.16f+peck*.4f,.045f,.07f,.08f,.65f,.12f,.08f)
        oval(0f,.38f-peck,.25f+peck*.4f,.06f,.04f,.09f,.8f,.53f,.13f)
        for (side in listOf(-1f,1f))
            oval(side*.06f,.08f,0f,.025f,.09f,.025f,.62f,.4f,.12f)
    } else if (type == WorldRules.CAT_TYPE) {
        oval(0f,.26f,0f,.13f,.15f,.27f,.51f,.36f,.23f)
        oval(0f,.37f,.23f,.15f,.15f,.15f,.57f,.41f,.26f)
        for (side in listOf(-1f,1f)) {
            oval(side*.085f,.51f,.23f,.05f,.11f,.055f,.51f,.36f,.23f)
            for (front in listOf(-1f,1f))
                oval(side*.08f,.12f,front*.17f,.05f,.13f,.055f,.47f,.32f,.20f)
        }
        oval(0f,.32f,-.32f,.045f,.07f,.19f,.47f,.32f,.20f)
    } else {
        oval(0f,.42f,0f,.22f,.24f,.44f,.39f,.25f,.14f)
        oval(0f,.55f,.35f,.20f,.22f,.21f,.46f,.30f,.17f)
        oval(0f,.48f,.52f,.15f,.12f,.19f,.53f,.37f,.22f)
        oval(0f,.50f,.66f,.09f,.07f,.06f,.12f,.09f,.07f)
        for (side in listOf(-1f,1f)) {
            oval(side*.18f,.53f,.31f,.075f,.19f,.11f,.27f,.17f,.10f)
            for (front in listOf(-1f,1f)) {
                val swing=sin(stride*12f+side*front)*.06f
                oval(side*.13f,.20f,front*.24f+swing,.075f,.21f,.075f,.38f,.24f,.13f)
            }
        }
        oval(0f,.48f,-.45f,.08f,.10f,.23f,.36f,.22f,.12f)
    }
    glPopAttrib()
}
