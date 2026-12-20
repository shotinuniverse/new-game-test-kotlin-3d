package game.client

import game.shared.Terrain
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
    val position = Vector3f(position.x, Terrain.height(position.x, position.z), position.z)
    // Монеты крутятся не в лад
    private val phase = (position.x * 7.3f + position.z * 3.1f) % (2f * PI.toFloat())

    fun draw(time: Float) {
        val lift = 0.22f + (sin(time * 3f + phase) * 0.5f + 0.5f) * 0.12f
        glPushMatrix()
        glTranslatef(position.x, position.y + lift, position.z)
        glRotatef(time * 140f + phase * 40f, 0f, 1f, 0f)
        drawCoin(radius = 0.2f, halfThickness = 0.04f)
        glPopMatrix()
    }
}

/** Золотая монета — короткий цилиндр; рисуется вокруг начала координат, плашмя по XZ. */
fun drawCoin(radius: Float, halfThickness: Float) {
    glPushMatrix()
    glScalef(radius, halfThickness, radius)
    ObjModels.draw(ObjModels.Asset.COIN)
    glPopMatrix()
}
