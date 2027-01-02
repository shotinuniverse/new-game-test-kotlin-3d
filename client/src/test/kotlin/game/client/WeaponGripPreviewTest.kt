package game.client

import org.joml.Matrix4f
import org.joml.Vector3f
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import javax.imageio.ImageIO
import kotlin.test.Test

/** A visual diagnostic, not an assertion of hand contact or artistic approval. */
class WeaponGripPreviewTest {
    @Test fun `render equipped H2 on hero using client attachment`() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(800, 800, "H2 grip diagnostic", 0, 0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        try {
            glEnable(GL_DEPTH_TEST)
            glClearColor(.25f, .26f, .27f, 1f)
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            val hero = SkeletalModel().apply { investigatorResource = "/meshes/hero-nobleman-underwear-preview.glb" }
            SkeletalAnimator.animate(hero, SkeletalAnimator.State.IDLE, 0f, 0f)
            for (close in listOf(false, true)) {
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                glMatrixMode(GL_PROJECTION)
                glLoadIdentity()
                val extent = if (close) .27 else .85
                glOrtho(-extent, extent, -extent, extent, -8.0, 8.0)
                glMatrixMode(GL_MODELVIEW)
                glLoadIdentity()
                val target = if (close) Vector3f(-.29f, .65f, 0f) else Vector3f(0f, .7f, 0f)
                val eye = Vector3f(target).add(0f, .1f, 3.5f)
                glLoadMatrixf(Matrix4f().lookAt(eye, target, Vector3f(0f, 1f, 0f)).get(FloatArray(16)))
                Materials.frame(eye, defaultSkyState(), defaultWeatherState())
                glRotatef(-20f, 0f, 1f, 0f)
                // Direct draw fails the test on resource errors instead of renderer's sword fallback.
                hero.draw(true, false) { GlbModels.draw("/meshes/weapons/h2.glb") }
                check(glGetError() == GL_NO_ERROR)
                val data = ByteBuffer.allocateDirect(800 * 800 * 4)
                glReadPixels(0, 0, 800, 800, GL_RGBA, GL_UNSIGNED_BYTE, data)
                val image = BufferedImage(800, 800, BufferedImage.TYPE_INT_RGB)
                for (y in 0 until 800) for (x in 0 until 800) image.setRGB(x, 799 - y, data.int ushr 8)
                val suffix = if (close) "close" else "preview"
                val output = File("build/reports/weapon-h2-grip-$suffix.png")
                output.parentFile.mkdirs()
                check(ImageIO.write(image, "png", output))
            }
        } finally {
            GlbModels.dispose()
            Materials.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
