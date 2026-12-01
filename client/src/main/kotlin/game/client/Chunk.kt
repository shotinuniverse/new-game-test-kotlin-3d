package game.client

import org.lwjgl.opengl.GL11.*

class CollisionBox(
    val minX: Float, val maxX: Float,
    val minY: Float, val maxY: Float,
    val minZ: Float, val maxZ: Float
) {
    fun centerX() = (minX + maxX) / 2f
    fun centerY() = (minY + maxY) / 2f
    fun centerZ() = (minZ + maxZ) / 2f
    fun topY() = maxY
    fun bottomY() = minY
}

object Chunk {
    val solidChunks: MutableList<CollisionBox> = mutableListOf()

    fun createGround() {
        val chunk = CollisionBox(-30f, 30f, -1f, 0f, -30f, 30f)
        solidChunks.add(chunk)
    }

    fun drawAll() {
        for (chunk in solidChunks) draw(chunk)
    }

    fun draw(chunk: CollisionBox) {
        glBegin(GL_QUADS)
        glColor3f(0.25f, 0.45f, 0.2f)
        glVertex3f(chunk.minX, chunk.maxY, chunk.minZ)
        glVertex3f(chunk.maxX, chunk.maxY, chunk.minZ)
        glVertex3f(chunk.maxX, chunk.maxY, chunk.maxZ)
        glVertex3f(chunk.minX, chunk.maxY, chunk.maxZ)
        glColor3f(0.15f, 0.25f, 0.1f)
        glVertex3f(chunk.minX, chunk.minY, chunk.maxZ)
        glVertex3f(chunk.maxX, chunk.minY, chunk.maxZ)
        glVertex3f(chunk.maxX, chunk.minY, chunk.minZ)
        glVertex3f(chunk.minX, chunk.minY, chunk.minZ)
        glColor3f(0.2f, 0.35f, 0.15f)
        glVertex3f(chunk.minX, chunk.minY, chunk.minZ)
        glVertex3f(chunk.minX, chunk.maxY, chunk.minZ)
        glVertex3f(chunk.maxX, chunk.maxY, chunk.minZ)
        glVertex3f(chunk.maxX, chunk.minY, chunk.minZ)
        glColor3f(0.2f, 0.35f, 0.15f)
        glVertex3f(chunk.maxX, chunk.minY, chunk.maxZ)
        glVertex3f(chunk.maxX, chunk.maxY, chunk.maxZ)
        glVertex3f(chunk.minX, chunk.maxY, chunk.maxZ)
        glVertex3f(chunk.minX, chunk.minY, chunk.maxZ)
        glColor3f(0.18f, 0.3f, 0.12f)
        glVertex3f(chunk.minX, chunk.minY, chunk.maxZ)
        glVertex3f(chunk.minX, chunk.maxY, chunk.maxZ)
        glVertex3f(chunk.minX, chunk.maxY, chunk.minZ)
        glVertex3f(chunk.minX, chunk.minY, chunk.minZ)
        glColor3f(0.18f, 0.3f, 0.12f)
        glVertex3f(chunk.maxX, chunk.minY, chunk.minZ)
        glVertex3f(chunk.maxX, chunk.maxY, chunk.minZ)
        glVertex3f(chunk.maxX, chunk.maxY, chunk.maxZ)
        glVertex3f(chunk.maxX, chunk.minY, chunk.maxZ)
        glEnd()

        glBegin(GL_LINES)
        glColor4f(0.15f, 0.3f, 0.1f, 0.5f)
        val step = 2f
        for (x in chunk.minX.toInt()..chunk.maxX.toInt() step step.toInt()) {
            glVertex3f(x.toFloat(), chunk.maxY + 0.005f, chunk.minZ)
            glVertex3f(x.toFloat(), chunk.maxY + 0.005f, chunk.maxZ)
        }
        for (z in chunk.minZ.toInt()..chunk.maxZ.toInt() step step.toInt()) {
            glVertex3f(chunk.minX, chunk.maxY + 0.005f, z.toFloat())
            glVertex3f(chunk.maxX, chunk.maxY + 0.005f, z.toFloat())
        }
        glEnd()
    }
}
