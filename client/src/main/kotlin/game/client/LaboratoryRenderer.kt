package game.client

import game.shared.Laboratory
import game.shared.Terrain
import game.shared.WorldCollision
import org.lwjgl.opengl.GL11.*

internal object LaboratoryRenderer {
    fun draw(stage: Int) {
        for (wall in WorldCollision.laboratoryWalls) {
            box(wall.x,wall.y,wall.z,wall.width,wall.height,wall.depth,0x66564B)
            for (row in 0..7) {
                val y = wall.y+row*0.43f
                box(wall.x,y,wall.z,wall.width+0.012f,0.026f,wall.depth+0.012f,0x383533)
            }
            box(wall.x,wall.y+wall.height,wall.z,wall.width+0.08f,0.14f,wall.depth+0.08f,0x42362D)
        }
        for (station in Laboratory.Station.entries) {
            val x = station.x
            val z = station.z
            val y = Terrain.height(x,z)
            when (station) {
                Laboratory.Station.KEEPER, Laboratory.Station.BUYER -> {
                    glPushMatrix()
                    glTranslatef(x,y,z)
                    glRotatef(180f,0f,1f,0f)
                    ObjModels.draw(ObjModels.Asset.MERCHANT)
                    glPopMatrix()
                }
                Laboratory.Station.SAMPLE, Laboratory.Station.RETORT -> {
                    box(x,y,z,1.16f,0.72f,0.74f,0x4A3228)
                    box(x,y+0.72f,z,1.24f,0.085f,0.82f,0x887158)
                    val liquid = when (stage) {
                        Laboratory.CONNECTED -> 0x77EED4
                        Laboratory.SOLD -> 0x424C48
                        else -> 0x8DAB65
                    }
                    for (side in listOf(-1f,1f)) {
                        box(x+0.24f*side,y+0.805f,z,0.22f,0.28f,0.22f,liquid)
                        box(x+0.24f*side,y+1.085f,z,0.13f,0.12f,0.13f,0xC69A51)
                    }
                    if (station == Laboratory.Station.RETORT)
                        box(x,y+1.15f,z,0.50f,0.065f,0.065f,0xAC7745)
                }
            }
        }
    }

    private fun box(x: Float,y: Float,z: Float,w: Float,h: Float,d: Float,rgb: Int) {
        glPushMatrix()
        glTranslatef(x,y+h/2f,z)
        glScalef(w,h,d)
        fun face(shade: Float) {
            glColor3f((rgb shr 16)*shade/255f,((rgb shr 8) and 255)*shade/255f,(rgb and 255)*shade/255f)
            glBegin(GL_QUADS)
            glVertex3f(-0.5f,-0.5f,0.5f)
            glVertex3f(0.5f,-0.5f,0.5f)
            glVertex3f(0.5f,0.5f,0.5f)
            glVertex3f(-0.5f,0.5f,0.5f)
            glEnd()
        }
        repeat(4) {
            face(if (it%2 == 0) 0.82f else 0.61f)
            glRotatef(90f,0f,1f,0f)
        }
        glRotatef(-90f,1f,0f,0f)
        face(1f)
        glPopMatrix()
    }
}
