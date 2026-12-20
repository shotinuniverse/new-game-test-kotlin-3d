package game.client

import game.shared.CreepCamp
import game.shared.WorldCollision
import org.lwjgl.opengl.GL11.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal object CampRenderer {
    private val canvas = TerrainColor(0.245f, 0.315f, 0.277f)
    private val braid = TerrainColor(0.83f, 0.69f, 0.43f)
    private val wood = TerrainColor(0.34f, 0.18f, 0.09f)
    private val stone = TerrainColor(0.44f, 0.40f, 0.37f)
    private val flame = TerrainColor(1f, 0.34f, 0.03f)
    private val ember = TerrainColor(1f, 0.88f, 0.2f)

    fun draw(time: Float) {
        Weathering.begin()
        for (tent in WorldCollision.tents) {
            glPushMatrix()
            glTranslatef(tent.x, tent.y, tent.z)
            glRotatef(180f,0f,1f,0f)
            glScalef(tent.width / 2, tent.height, tent.depth / 2)
            glBegin(GL_TRIANGLES)
            for (side in listOf(-1f, 1f)) {
                canvas.paint(0.84f)
                glVertex3f(side,0f,-1f); glVertex3f(side,1f,0f); glVertex3f(side,0f,1f)
            }
            glColor3f(0.14f,0.075f,0.06f)
            glVertex3f(-1.01f,0f,-0.6f); glVertex3f(-1.01f,0.84f,0f); glVertex3f(-1.01f,0f,0.6f)
            glEnd()
            glBegin(GL_QUADS)
            for (side in listOf(-1f, 1f)) {
                canvas.paint(if (side < 0) 1.12f else 0.67f)
                glVertex3f(-1.1f,0f,side); glVertex3f(1.1f,0f,side)
                glVertex3f(1.1f,1f,0f); glVertex3f(-1.1f,1f,0f)
                braid.paint(0.94f)
                glVertex3f(-1.1f,0.14f,side*0.87f); glVertex3f(1.1f,0.14f,side*0.87f)
                glVertex3f(1.1f,0.21f,side*0.8f); glVertex3f(-1.1f,0.21f,side*0.8f)
            }
            glEnd()
            glPopMatrix()
        }
        Weathering.end()
        glPushMatrix()
        glTranslatef(CreepCamp.X,0f,CreepCamp.Z)
        glBegin(GL_TRIANGLES)
        for (i in 0..10) {
            val angle = i * 2f * PI.toFloat() / 11
            taper(cos(angle)*0.66f,sin(angle)*0.66f,0.21f,0.13f,0.22f,stone)
        }
        taper(0f,0f,0.54f,0.4f,0.15f,wood)
        for (i in 0..5) {
            val a = i * PI.toFloat() / 3
            taper(0.27f*cos(a),0.27f*sin(a),0.2f,0f,0.56f+0.17f*sin(time*6f+i*4f),flame)
        }
        taper(0f,0f,0.31f,0f,0.95f+0.12f*sin(time*8f),ember)
        taper(2.8f,0f,0.085f,0.07f,3.6f,wood)
        canvas.paint(1f)
        glVertex3f(2.8f,3.55f,0f); glVertex3f(2.8f,2.73f,0f)
        glVertex3f(2.8f+0.18f*sin(time*3f),3.13f,1.4f)
        glEnd()
        glPopMatrix()
    }

    private fun taper(x: Float, z: Float, base: Float, top: Float, h: Float, color: TerrainColor) {
        fun point(a: Float, y: Float, r: Float) = glVertex3f(x+r*cos(a),y,z+r*sin(a))
        for (i in 0..5) {
            val a = i * PI.toFloat() / 3
            val b = a + PI.toFloat() / 3
            color.paint(0.94f - 0.18f*cos(a))
            point(a,0f,base); point(b,0f,base); point(a,h,top)
            if (top > 0f) {
                point(b,0f,base); point(b,h,top); point(a,h,top)
                point(a,h,top); point(b,h,top); glVertex3f(x,h,z)
            }
        }
    }
}
