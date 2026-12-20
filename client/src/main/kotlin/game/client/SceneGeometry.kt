package game.client

import org.lwjgl.opengl.GL11.*

internal object SceneGeometry {
    /** X and Z locate the centre of the bottom face. */
    fun box(x: Float, y: Float, z: Float, w: Float, h: Float, d: Float, rgb: Int) {
        glPushMatrix()
        glTranslatef(x, y + h / 2f, z)
        glScalef(w, h, d)
        cubeFaces(0.82f, 0.61f, 0.54f) { shade ->
            glColor3f((rgb shr 16) * shade / 255f, ((rgb shr 8) and 255) * shade / 255f,
                (rgb and 255) * shade / 255f)
        }
        glPopMatrix()
    }

    /** Caller saves and restores the model matrix around the cube. */
    inline fun cubeFaces(
        front: Float, side: Float, bottom: Float, textured: Boolean = false, color: (Float) -> Unit,
    ) {
        repeat(4) {
            color(if (it % 2 == 0) front else side)
            face(textured)
            glRotatef(90f, 0f, 1f, 0f)
        }
        glRotatef(-90f, 1f, 0f, 0f)
        color(1f)
        face(textured)
        glRotatef(180f, 1f, 0f, 0f)
        color(bottom)
        face(textured)
    }

    fun face(textured: Boolean) {
        glBegin(GL_QUADS)
        if (textured) glTexCoord2f(0f, 0f)
        glVertex3f(-0.5f, -0.5f, 0.5f)
        if (textured) glTexCoord2f(1f, 0f)
        glVertex3f(0.5f, -0.5f, 0.5f)
        if (textured) glTexCoord2f(1f, 1f)
        glVertex3f(0.5f, 0.5f, 0.5f)
        if (textured) glTexCoord2f(0f, 1f)
        glVertex3f(-0.5f, 0.5f, 0.5f)
        glEnd()
    }
}
