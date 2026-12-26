package game.client

import game.shared.Outfit
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import java.awt.image.BufferedImage
import java.nio.ByteBuffer
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*
import org.junit.jupiter.api.Assumptions.assumeTrue

class HeroDetailTest {
    @Test fun wardrobe() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_SAMPLES,4)
        val w=1200
        val h=800
        val window=glfwCreateWindow(w,h,"Wardrobe",0,0)
        check(window!=0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        try {
            glEnable(GL_DEPTH_TEST)
            glClearColor(.36f,.37f,.38f,1f)
            val model=SkeletalModel()
            for(mode in listOf("detail","face","uncovered")) {
                val close=mode!="detail"
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                glMatrixMode(GL_PROJECTION)
                glLoadIdentity()
                if(close) glOrtho(-.48,.48,.86,1.50,-4.0,4.0)
                else glOrtho(-1.2,1.2,-.045,1.555,-4.0,4.0)
                glMatrixMode(GL_MODELVIEW)
                for((i,outfit) in listOf(Outfit.DAILY,Outfit.STEALTH,Outfit.ARMOR).withIndex()) {
                    glLoadIdentity()
                    glTranslatef((i-1)*(if(close) .32f else .8f),0f,0f)
                    glRotatef(-23f,0f,1f,0f)
                    model.wardrobe=game.shared.Wardrobe().select(outfit)
                    if(mode=="uncovered") model.wardrobe=model.wardrobe.all(false)
                    model.leftArm.animRot.z=.44f
                    model.rightArm.animRot.z=-.44f
                    model.draw()
                }
                val bytes=ByteBuffer.allocateDirect(w*h*4)
                glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,bytes)
                assertEquals(GL_NO_ERROR,glGetError())
                val image=BufferedImage(w,h,BufferedImage.TYPE_INT_RGB)
                for(y in 0 until h) for(x in 0 until w) image.setRGB(x,h-1-y,bytes.int ushr 8)
                for(i in 0..2) assertTrue((0 until h step 5).count { image.getRGB(200+i*400,it)!=image.getRGB(0,0) }>32)
                ImageIO.write(image,"png",File("build/hero-$mode.png"))
            }
        } finally {
            Weathering.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
