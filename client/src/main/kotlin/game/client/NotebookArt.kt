package game.client

import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11.*
import javax.imageio.ImageIO

/** Textures belong to the current OpenGL context and are released with the UI. */
internal object NotebookArt {
    private data class Texture(val id: Int, val width: Int, val height: Int)
    private val textures = mutableMapOf<String, Texture>()

    fun drawContained(name: String, x: Float, y: Float, w: Float, h: Float) {
        val texture = texture(name)
        val scale = minOf(w / texture.width, h / texture.height)
        val width = texture.width * scale
        val height = texture.height * scale
        draw(name, x + (w - width) / 2f, y + (h - height) / 2f, width, height)
    }

    fun drawRegionContained(name: String, x: Float, y: Float, w: Float, h: Float,
                            u0: Float, v0: Float, u1: Float, v1: Float) {
        val texture = texture(name)
        val sourceWidth = texture.width * (u1 - u0)
        val sourceHeight = texture.height * (v1 - v0)
        val scale = minOf(w / sourceWidth, h / sourceHeight)
        val width = sourceWidth * scale
        val height = sourceHeight * scale
        draw(name, x + (w - width) / 2f, y + (h - height) / 2f, width, height, u0, v0, u1, v1)
    }

    fun draw(name: String, x: Float, y: Float, w: Float, h: Float,
             u0: Float = 0f, v0: Float = 0f, u1: Float = 1f, v1: Float = 1f) {
        val id = texture(name).id
        glEnable(GL_TEXTURE_2D)
        glBindTexture(GL_TEXTURE_2D, id)
        glColor4f(1f, 1f, 1f, 1f)
        glBegin(GL_QUADS)
        glTexCoord2f(u0, v0); glVertex2f(x, y)
        glTexCoord2f(u1, v0); glVertex2f(x + w, y)
        glTexCoord2f(u1, v1); glVertex2f(x + w, y + h)
        glTexCoord2f(u0, v1); glVertex2f(x, y + h)
        glEnd()
        glDisable(GL_TEXTURE_2D)
    }

    private fun texture(name: String): Texture =
        textures.getOrPut(name) {
            val image = requireNotNull(javaClass.getResourceAsStream("/interface/$name.png")) {
                "Missing interface image: $name"
            }.use { ImageIO.read(it) }
            val pixels = BufferUtils.createByteBuffer(image.width * image.height * 4)
            for (iy in 0 until image.height) for (ix in 0 until image.width) {
                val c = image.getRGB(ix, iy)
                pixels.put((c shr 16).toByte()).put((c shr 8).toByte()).put(c.toByte()).put((c ushr 24).toByte())
            }
            pixels.flip()
            val id = glGenTextures().also {
                glBindTexture(GL_TEXTURE_2D, it)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
                glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, image.width, image.height, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
            }
            Texture(id, image.width, image.height)
        }

    fun dispose() {
        textures.values.forEach { glDeleteTextures(it.id) }
        textures.clear()
    }
}
