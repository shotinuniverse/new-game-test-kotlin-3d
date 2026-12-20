package game.client

import game.shared.Laboratory
import game.shared.Terrain

import org.lwjgl.opengl.GL11.*

internal object LaboratoryRenderer {
    fun draw(stage: Int) {
        for (station in Laboratory.Station.entries) {
            val x = station.x
            val z = station.z
            val y = Terrain.height(x,z)
            when (station) {
                Laboratory.Station.KEEPER, Laboratory.Station.BUYER -> {
                    glPushMatrix()
                    glTranslatef(x,y,z)
                    glRotatef(180f,0f,1f,0f)
                    Residents.drawPerson(if (station == Laboratory.Station.KEEPER) 0 else 1)
                    glPopMatrix()
                }
                Laboratory.Station.SAMPLE -> {
                    box(x,y,z,1.25f,1.7f,0.72f,0x584035)
                    box(x,y+1.7f,z,1.4f,0.11f,0.82f,0x876348)
                    val emptied = stage in Laboratory.SAMPLED..Laboratory.SOLD
                    if (emptied) {
                        box(x,y+0.32f,z-0.37f,1.12f,1.22f,0.025f,0x302820)
                        box(x,y+0.86f,z-0.405f,1.10f,0.06f,0.075f,0x9B7552)
                        box(x-0.55f,y+0.28f,z-0.62f,0.075f,1.32f,0.50f,0x805939)
                        box(x+0.55f,y+0.28f,z-0.62f,0.075f,1.32f,0.50f,0x805939)
                    } else {
                        for (side in listOf(-1f,1f)) {
                            box(x+side*0.292f,y+0.18f,z-0.36f,0.565f,1.40f,0.08f,0x805939)
                            box(x+side*0.078f,y+0.83f,z-0.43f,0.065f,0.12f,0.08f,0xC69A51)
                        }
                    }
                }
                Laboratory.Station.RETORT -> {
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
                    box(x,y+1.15f,z,0.50f,0.065f,0.065f,0xAC7745)
                }
            }
        }
    }

    fun box(x: Float,y: Float,z: Float,w: Float,h: Float,d: Float,rgb: Int) {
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
        glRotatef(180f,1f,0f,0f)
        face(0.54f)
        glPopMatrix()
    }
}
