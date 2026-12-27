package game.client

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import java.awt.GraphicsEnvironment
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InvestigatorDrapeRenderTest {
    @Test fun previewRestAndWalk() {
        assumeTrue(!GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(640, 800, "Investigator study", 0, 0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        try {
            glEnable(GL_DEPTH_TEST)
            glClearColor(.25f,.26f,.27f,1f)
            glMatrixMode(GL_PROJECTION)
            glLoadIdentity()
            glOrtho(-.88,.88,-1.1,1.1,-8.0,8.0)
            glMatrixMode(GL_MODELVIEW)
            val eye=Vector3f(1.6f,1.05f,3.5f)
            glLoadMatrixf(Matrix4f().lookAt(eye,Vector3f(0f,.70f,0f),Vector3f(0f,1f,0f)).get(FloatArray(16)))
            Materials.frame(eye,defaultSkyState(),defaultWeatherState())
            val hero=SkeletalModel().apply { drapePreview=true }
            fun shot(name:String, weapon:Boolean=false):ByteArray {
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                var drawn=false
                hero.draw(if (weapon) { { drawn=true; SwordModel.draw() } } else null)
                if (weapon) assertTrue(drawn)
                assertEquals(GL_NO_ERROR,glGetError())
                val pixels=ByteBuffer.allocateDirect(640*800*4)
                glReadPixels(0,0,640,800,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
                val image=BufferedImage(640,800,BufferedImage.TYPE_INT_RGB)
                for (y in 0 until 800) for (x in 0 until 640) image.setRGB(x,799-y,pixels.int ushr 8)
                ImageIO.write(image,"png",File("build/investigator-drape-$name.png"))
                return ByteArray(pixels.capacity()).also { pixels.rewind(); pixels.get(it) }
            }
            val rest=shot("rest")
            SkeletalAnimator.animate(hero,SkeletalAnimator.State.WALK,1.2f,0f)
            val walk=shot("walk")
            assertTrue(rest.indices.count { rest[it]!=walk[it] }>500)
            SkeletalAnimator.block(hero)
            shot("block",true)
        } finally {
            GlbModels.dispose()
            Materials.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
