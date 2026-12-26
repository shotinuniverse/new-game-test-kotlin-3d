package game.client

import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue

class HorseModelRenderTest {
    @Test fun hoofContactAcrossStrides() {
        for (speed in listOf(0f,.22f,.52f,1f)) {
            val contacts = IntArray(4)
            repeat(120) { frame ->
                for (leg in 0..3) {
                    val step = HorseModel.step(frame * 6.2831853f / 120f, speed, speed == 1f, false, leg < 2, leg%2 == 1)
                    assertTrue(step.lift >= 0f)
                    if (step.lift == 0f) contacts[leg]++
                }
            }
            for (count in contacts) when(speed) {
                0f -> assertEquals(120,count)
                .22f -> assertTrue(count in 74..77)
                .52f -> assertTrue(count in 56..59)
                else -> assertTrue(count in 36..39)
            }
        }
    }

    @Test
    fun horseModelReadsAsAHorseFromEverySideAndGait() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_SAMPLES, 4)
        val width = 960
        val height = 720
        val window = glfwCreateWindow(width, height, "horse studio", 0, 0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        glEnable(GL_DEPTH_TEST)
        glMatrixMode(GL_PROJECTION)
        val projection = Matrix4f().perspective(Math.toRadians(46.0).toFloat(), width.toFloat() / height, 0.1f, 80f)
        glLoadMatrixf(projection.get(FloatArray(16)))
        glMatrixMode(GL_MODELVIEW)
        try {
            fun shot(
                name: String, eye: Vector3f, look: Vector3f, coat: Int,
                phase: Float = 0f, speed: Float = 0f, gallop: Boolean = false, airborne: Boolean = false,
            ) {
                glClearColor(0.61f, 0.68f, 0.72f, 1f)
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                val view = Matrix4f().lookAt(eye, look, Vector3f(0f, 1f, 0f))
                glLoadMatrixf(view.get(FloatArray(16)))
                // Нейтральная земляная площадка, чтобы читались копыта и тени.
                glBegin(GL_QUADS)
                glColor3f(0.43f, 0.48f, 0.40f)
                glVertex3f(-12f, 0f, -12f); glVertex3f(12f, 0f, -12f)
                glVertex3f(12f, 0f, 12f); glVertex3f(-12f, 0f, 12f)
                glEnd()
                Materials.frame(eye,defaultSkyState(),defaultWeatherState())
                HorseModel.drawShadow()
                HorseModel.draw(coat, phase, speed, gallop, airborne, 1L)
                assertEquals(GL_NO_ERROR, glGetError(), "GL error in $name")
                val data = ByteBuffer.allocateDirect(width * height * 4)
                glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, data)
                val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
                for (y in 0 until height) for (x in 0 until width) image.setRGB(x, height - y - 1, data.int ushr 8)
                ImageIO.write(image, "png", File("build/$name.png"))
                val colors = HashSet<Int>()
                for (y in 0 until height step 6) for (x in 0 until width step 6) colors += image.getRGB(x, y)
                assertTrue(colors.size > 80, "Empty horse studio frame $name")
            }
            val bay = 0x814D2A
            val black = 0x2D2C33
            shot("horse-studio-side", Vector3f(4.6f, 1.55f, 0.15f), Vector3f(0f, 1.23f, 0.08f), bay)
            shot("horse-studio-front", Vector3f(3.0f, 1.9f, 4.5f), Vector3f(0f, 1.28f, 0.2f), bay)
            shot("horse-studio-rear", Vector3f(-3.0f, 2.0f, -4.2f), Vector3f(0f, 1.25f, -0.12f), black)
            shot("horse-studio-walk", Vector3f(4.6f, 1.55f, .15f), Vector3f(0f,1.23f,.08f),bay,1.6f,.22f)
            shot("horse-studio-trot", Vector3f(4.6f, 1.55f, 0.15f), Vector3f(0f, 1.23f, 0.08f), bay, 1.15f, 0.7f)
            shot("horse-studio-gallop", Vector3f(4.8f, 1.5f, 0.3f), Vector3f(0f, 1.24f, 0.05f), black, 1.2f, 1f, gallop = true)
            shot("horse-studio-jump", Vector3f(4.5f, 1.8f, 2.0f), Vector3f(0f, 1.25f, 0.05f), black, 0.9f, 1f, gallop = true, airborne = true)
        } finally {
            GlbModels.dispose()
            Materials.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
