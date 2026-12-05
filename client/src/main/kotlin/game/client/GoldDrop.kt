package game.client

import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Монета, выпавшая с убитого крипа. Лежит на земле, пока игрок по ней не пройдёт;
 * крутится и подпрыгивает, чтобы её было заметно.
 */
class GoldDrop(position: Vector3f, val amount: Int) {
    // Монета всегда на земле, даже если крип умер в прыжке
    val position = Vector3f(position.x, 0f, position.z)
    // Монеты крутятся не в лад
    private val phase = (position.x * 7.3f + position.z * 3.1f) % (2f * PI.toFloat())

    fun draw(time: Float) {
        val lift = 0.22f + (sin(time * 3f + phase) * 0.5f + 0.5f) * 0.12f
        glPushMatrix()
        glTranslatef(position.x, lift, position.z)
        glRotatef(time * 140f + phase * 40f, 0f, 1f, 0f)
        drawCoin(radius = 0.2f, halfThickness = 0.04f)
        glPopMatrix()
    }
}

/** Золотая монета — короткий цилиндр; рисуется вокруг начала координат, плашмя по XZ. */
fun drawCoin(radius: Float, halfThickness: Float) {
    val sides = 12
    val step = (2.0 * PI / sides).toFloat()
    glColor3f(1f, 0.86f, 0.15f)
    glBegin(GL_TRIANGLE_FAN)
    glVertex3f(0f, halfThickness, 0f)
    for (i in 0..sides) {
        glVertex3f(cos(i * step) * radius, halfThickness, sin(i * step) * radius)
    }
    glEnd()
    glColor3f(0.72f, 0.52f, 0f)
    glBegin(GL_TRIANGLE_FAN)
    glVertex3f(0f, -halfThickness, 0f)
    for (i in 0..sides) {
        glVertex3f(cos(i * step) * radius, -halfThickness, sin(i * step) * radius)
    }
    glEnd()
    glColor3f(1f, 0.72f, 0f)
    glBegin(GL_QUADS)
    for (i in 0 until sides) {
        glVertex3f(cos(i * step) * radius, -halfThickness, sin(i * step) * radius)
        glVertex3f(cos((i + 1) * step) * radius, -halfThickness, sin((i + 1) * step) * radius)
        glVertex3f(cos((i + 1) * step) * radius, halfThickness, sin((i + 1) * step) * radius)
        glVertex3f(cos(i * step) * radius, halfThickness, sin(i * step) * radius)
    }
    glEnd()
    glColor3f(1f, 1f, 1f)
}
