package game.client

import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GLCapabilities
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL14.GL_GENERATE_MIPMAP
import kotlin.random.Random

internal object Weathering {
    private var texture = 0
    private var context: GLCapabilities? = null
    private val warp = floatArrayOf(2f, 0f, 1.3f, 0f)
    private val weft = floatArrayOf(0f, 2f, 0.6f, 0f)

    fun begin() {
        val current = GL.getCapabilities()
        if (context !== current) {
            texture = 0
            context = current
        }
        glPushAttrib(GL_TEXTURE_BIT or GL_ENABLE_BIT)
        glEnable(GL_TEXTURE_2D)
        if (texture == 0) {
            texture = glGenTextures()
            glBindTexture(GL_TEXTURE_2D, texture)
            val random = Random(379)
            val pixels = BufferUtils.createByteBuffer(128 * 128)
            for (y in 0 until 128) {
                val thread = random.nextInt(15)
                for (x in 0 until 128) {
                    val grain = random.nextInt(42) + if ((x+y)%3 == 0) 30 else 0
                    pixels.put((255 - thread - grain).toByte())
                }
            }
            pixels.flip()
            glTexParameteri(GL_TEXTURE_2D, GL_GENERATE_MIPMAP, GL_TRUE)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
            glTexImage2D(GL_TEXTURE_2D, 0, GL_LUMINANCE, 128, 128, 0, GL_LUMINANCE, GL_UNSIGNED_BYTE, pixels)
        } else glBindTexture(GL_TEXTURE_2D, texture)
        glEnable(GL_TEXTURE_GEN_S)
        glEnable(GL_TEXTURE_GEN_T)
        glTexGeni(GL_S, GL_TEXTURE_GEN_MODE, GL_OBJECT_LINEAR)
        glTexGeni(GL_T, GL_TEXTURE_GEN_MODE, GL_OBJECT_LINEAR)
        glTexGenfv(GL_S, GL_OBJECT_PLANE, warp)
        glTexGenfv(GL_T, GL_OBJECT_PLANE, weft)
    }

    fun end() = glPopAttrib()

    fun dispose() {
        SkeletalModel.disposeClothing()
        TownRenderer.dispose()
        if (texture != 0 && context === GL.getCapabilities()) glDeleteTextures(texture)
        texture = 0
        context = null
    }
}
