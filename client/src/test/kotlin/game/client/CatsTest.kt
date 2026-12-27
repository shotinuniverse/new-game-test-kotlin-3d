package game.client

import game.shared.AnimalState
import game.shared.EntitySnapshot
import game.shared.WorldRules
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import java.awt.image.BufferedImage
import java.nio.ByteBuffer
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CatsTest {
    private fun cat(x: Float, state: AnimalState) = EntitySnapshot(
        2300, x, 0f, 35f, 0f, WorldRules.CAT_TYPE, 1, 1, animalState = state,
    )

    @Test fun `cat view follows snapshots and disappears when removed`() {
        val cats = Cats()
        cats.applySnapshot(listOf(cat(0f, AnimalState.WALK)))
        cats.applySnapshot(listOf(cat(1f, AnimalState.SIT)))
        cats.update(0.1f)
        val view = cats.all().single()
        assertTrue(view.x > 0f && view.x < 1f)
        assertEquals(AnimalState.SIT, view.target.animalState)
        cats.applySnapshot(emptyList())
        assertTrue(cats.all().isEmpty())
    }

    @Test fun `cat completes transitions and loops while resting`() {
        val view = Cats.View(cat(0f, AnimalState.WALK))
        view.animate(.1f, .105f)
        assertEquals(.25f, view.time, .001f)
        view.target = cat(0f, AnimalState.SIT)
        view.animate(.1f, 0f)
        assertEquals("SitDown", view.clip)
        view.animate(4f, 0f)
        assertEquals("Sit", view.clip)
        assertEquals(.3f, view.time, .001f)
        view.target = cat(0f, AnimalState.WALK)
        view.animate(.1f, 0f)
        assertEquals("StandUp", view.clip)
        view.animate(.5f, 0f)
        assertEquals("Walk", view.clip)
    }

    @Test fun `actual cat GLB loads and renders in OpenGL`() {
        val bytes = requireNotNull(javaClass.getResourceAsStream("/meshes/cat-animated.glb")).use { it.readBytes() }
        val asset = GlbAnimatedAsset.read(bytes)
        assertEquals(mapOf("Walk" to .5f, "SitDown" to .8f, "Sit" to 3f, "StandUp" to .6f),
            asset.animations.associate { requireNotNull(it.name) to it.channels.maxOf { c -> c.times.last() } })
        val meshes = asset.parts.map { it.mesh }
        assertTrue(meshes.size >= 2)
        assertTrue(meshes.any { it.material?.baseColorImage != null && it.material.maps.containsKey("normal") })
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(512, 512, "Cat GLB", 0, 0)
        check(window != 0L)
        try {
            glfwMakeContextCurrent(window)
            GL.createCapabilities()
            glViewport(0, 0, 512, 512)
            glMatrixMode(GL_PROJECTION)
            glLoadIdentity()
            glOrtho(-.32, .32, -.08, .48, -2.0, 2.0)
            glMatrixMode(GL_MODELVIEW)
            glLoadIdentity()
            glRotatef(-18f, 1f, 0f, 0f)
            glRotatef(45f, 0f, 1f, 0f)
            glEnable(GL_DEPTH_TEST)
            glClearColor(.16f, .16f, .16f, 1f)
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            glTranslatef(0f, 0f, -35f)
            val cats = Cats()
            cats.applySnapshot(listOf(cat(0f, AnimalState.WALK)))
            for ((clip, seconds) in listOf("Walk" to .1f, "SitDown" to .1f, "StandUp" to .5f, "Sit" to 1f)) {
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                cats.all().single().apply { this.clip = clip; time = seconds }
                cats.draw()
                assertEquals(GL_NO_ERROR, glGetError())
                val data = ByteBuffer.allocateDirect(512 * 512 * 4)
                glReadPixels(0, 0, 512, 512, GL_RGBA, GL_UNSIGNED_BYTE, data)
                val image = BufferedImage(512, 512, BufferedImage.TYPE_INT_RGB)
                var different = 0
                for (y in 0 until 512) for (x in 0 until 512) {
                    val i = (y * 512 + x) * 4
                    val r = data.get(i).toInt() and 255
                    val g = data.get(i + 1).toInt() and 255
                    val b = data.get(i + 2).toInt() and 255
                    if (kotlin.math.abs(r - 41) + kotlin.math.abs(g - 41) + kotlin.math.abs(b - 41) > 15) different++
                    image.setRGB(x, 511-y, (r shl 16) or (g shl 8) or b)
                }
                assertTrue(different > 1000, "Cat must produce visible pixels")
                val output = java.io.File("build/reports/cat-$clip.png")
                output.parentFile.mkdirs()
                ImageIO.write(image, "png", output)
            }
        } finally {
            GlbModels.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
