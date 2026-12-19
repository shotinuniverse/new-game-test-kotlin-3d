package game.client

import game.shared.WorldCollision
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.glfwGetTime
import org.lwjgl.opengl.GL11.*

/**
 * Лавка торговца: прилавок, стойки с полосатым навесом, торговец за прилавком
 * и монета над навесом — чтобы точку торговли было видно издалека.
 * Прилавок твёрдый; взаимодействие (E) открывает торговлю — его обрабатывает GameWindow.
 */
class Merchant : InteractableObject(
    position = Vector3f(WorldCollision.MERCHANT.x, WorldCollision.MERCHANT.y, WorldCollision.MERCHANT.z),
    width = WorldCollision.MERCHANT.width,
    height = WorldCollision.MERCHANT.height,
    depth = WorldCollision.MERCHANT.depth,
    name = WorldCollision.MERCHANT.name,
) {
    override fun draw(playerPos: Vector3f) {
        val x = position.x
        val z = position.z
        val halfW = width / 2f
        val halfD = depth / 2f

        // Прилавок
        box(x, z, width, height, depth, 0.32f, 0.196f, 0.11f)
        // Стойки по задним углам держат навес
        val post = 0.14f
        box(x - halfW + post / 2f, z + halfD - post / 2f, post, 2.45f, post, 0.36f, 0.24f, 0.12f)
        box(x + halfW - post / 2f, z + halfD - post / 2f, post, 2.45f, post, 0.36f, 0.24f, 0.12f)
        glPushMatrix()
        glTranslatef(x, position.y, z + halfD + 0.45f)
        glRotatef(180f, 0f, 1f, 0f)
        ObjModels.draw(ObjModels.Asset.MERCHANT)
        glPopMatrix()

        // Навес: полосы идут вдоль прилавка, край над покупателем ниже
        val stripes = 6
        val awningW = width + 0.6f
        val stripeW = awningW / stripes
        val x0 = x - awningW / 2f
        val zFront = z - halfD - 0.35f
        val zBack = z + halfD + 0.05f
        Weathering.begin()
        glBegin(GL_QUADS)
        for (i in 0 until stripes) {
            if (i % 2 == 0) glColor3f(0.12f, 0.29f, 0.27f) else glColor3f(0.78f, 0.679f, 0.48f)
            val sx0 = x0 + i * stripeW
            val sx1 = sx0 + stripeW
            glVertex3f(sx0, 2.15f, zFront)
            glVertex3f(sx1, 2.15f, zFront)
            glVertex3f(sx1, 2.45f, zBack)
            glVertex3f(sx0, 2.45f, zBack)
        }
        glEnd()

        Weathering.end()

        // Монета-указатель над лавкой
        glPushMatrix()
        glTranslatef(x, 3.1f, z)
        glRotatef(glfwGetTime().toFloat() * 90f, 0f, 1f, 0f)
        drawCoin(radius = 0.32f, halfThickness = 0.05f)
        glPopMatrix()
        glColor3f(1f, 1f, 1f)
    }

    /** Коробка от [bottom] до [bottom + h] вокруг (cx, cz); грани разного тона, чтобы читался объём. */
    private fun box(
        cx: Float, cz: Float, w: Float, h: Float, d: Float,
        r: Float, g: Float, b: Float, bottom: Float = 0f,
    ) {
        val x1 = cx - w / 2f
        val x2 = cx + w / 2f
        val z1 = cz - d / 2f
        val z2 = cz + d / 2f
        val y1 = bottom
        val y2 = bottom + h
        glBegin(GL_QUADS)
        glColor3f(r, g, b)
        glVertex3f(x1, y1, z1); glVertex3f(x2, y1, z1); glVertex3f(x2, y2, z1); glVertex3f(x1, y2, z1)
        glColor3f(r * 0.7f, g * 0.7f, b * 0.7f)
        glVertex3f(x2, y1, z2); glVertex3f(x1, y1, z2); glVertex3f(x1, y2, z2); glVertex3f(x2, y2, z2)
        glColor3f(r * 1.25f, g * 1.25f, b * 1.25f)
        glVertex3f(x1, y2, z1); glVertex3f(x2, y2, z1); glVertex3f(x2, y2, z2); glVertex3f(x1, y2, z2)
        glColor3f(r * 0.85f, g * 0.85f, b * 0.85f)
        glVertex3f(x2, y1, z1); glVertex3f(x2, y1, z2); glVertex3f(x2, y2, z2); glVertex3f(x2, y2, z1)
        glColor3f(r * 0.55f, g * 0.55f, b * 0.55f)
        glVertex3f(x1, y1, z2); glVertex3f(x1, y1, z1); glVertex3f(x1, y2, z1); glVertex3f(x1, y2, z2)
        glEnd()
    }
}
