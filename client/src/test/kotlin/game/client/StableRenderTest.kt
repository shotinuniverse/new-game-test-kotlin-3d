package game.client

import game.shared.PlayerSnapshot
import game.shared.SkyCycle
import game.shared.WeatherKind
import game.shared.WeatherState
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

class StableRenderTest {
    private val width = 1280
    private val height = 800

    @Test
    fun stableAndMountedHorseRenderWithoutGlErrors() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_SAMPLES, 4)
        val window = glfwCreateWindow(width, height, "stable render", 0, 0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        glEnable(GL_DEPTH_TEST)
        glMatrixMode(GL_PROJECTION)
        val projection = Matrix4f().perspective(Math.toRadians(65.0).toFloat(), width.toFloat() / height, 0.1f, 200f)
        glLoadMatrixf(projection.get(FloatArray(16)))
        glMatrixMode(GL_MODELVIEW)
        val scene = ScenePass()
        val terrain = TerrainChunks()
        try {
            Ui.init()
            if (GL.getCapabilities().OpenGL30) {
                scene.begin(64,64,1f,0f)
                assertTrue(scene.active)
                org.lwjgl.opengl.GL30.glClearBufferfv(org.lwjgl.opengl.GL30.GL_COLOR,0,floatArrayOf(4f,2f,1f,1f))
                val sample=FloatArray(4)
                glReadPixels(0,0,1,1,GL_RGBA,GL_FLOAT,sample)
                assertEquals(4f,sample[0],"Half-float target must preserve highlights")
                scene.finish()
                assertEquals(0,glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING))
            }
            val time = 11f
            var sky = SkyCycle.state(13L * 3_600_000L)
            var weather = WeatherState(WeatherKind.CLEAR, 0f, 0f, 1f, 1f)
            val casters = mutableListOf<DynamicShadows.Character>()
            fun begin(eye: Vector3f, look: Vector3f): Matrix4f {
                scene.begin(width,height,sky.daylight,weather.rainAmount)
                if (GL.getCapabilities().OpenGL30) assertTrue(scene.active)
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                val view = Matrix4f().lookAt(eye, look, Vector3f(0f, 1f, 0f))
                glLoadMatrixf(view.get(FloatArray(16)))
                val vp = Matrix4f(projection).mul(view)
                SunMap.render(eye,sky,weather,casters)
                terrain.draw(eye, time, vp, compileBudget = 64, sky = sky, weather = weather,
                    wetness = game.shared.WetnessState(weather.rainAmount,weather.rainAmount*.8f))
                Materials.frame(eye,sky,weather)
                return vp
            }
            fun capture(name: String, eye: Vector3f): BufferedImage {
                StreetLighting.draw(eye,sky.daylight,time)
                RainRenderer.draw(eye,time,weather.rainAmount,defaultWindState())
                scene.finish()
                assertEquals(GL_NO_ERROR, glGetError(), "GL error in $name")
                val data = ByteBuffer.allocateDirect(width * height * 4)
                glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, data)
                val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
                for (y in 0 until height) for (x in 0 until width) image.setRGB(x, height - y - 1, data.int ushr 8)
                ImageIO.write(image, "png", File("build/$name.png"))
                val colors = HashSet<Int>()
                for (y in 0 until height step 8) for (x in 0 until width step 8) colors += image.getRGB(x, y)
                assertTrue(colors.size > 300, "Frame $name looks empty (${colors.size} sampled colours)")
                return image
            }
            val horses = StableHorses()
            horses.update(0.1f)
            horses.all().mapTo(casters) { DynamicShadows.Character(it.x,it.y,it.z,.82f,2f) }

            // Общий вид с дороги: прямой подъезд упирается в ворота, сарай смотрит на запад.
            val yardEye = Vector3f(1.4f, 4.1f, 23.4f)
            begin(yardEye, Vector3f(11.7f, 1.65f, 14.7f)).also { _ ->
                StableRenderer.draw(time)
                horses.drawFree()
                terrain.drawWater(time, yardEye, sky, weather)
            }
            capture("stable-yard", yardEye)

            // Прямо по подъезду: открытые ворота и кони в загонах по сторонам.
            val barnEye = Vector3f(5.7f, 2.15f, 15.6f)
            begin(barnEye, Vector3f(15.4f, 1.95f, 15.6f)).also { _ ->
                StableRenderer.draw(time)
                horses.drawFree()
                terrain.drawWater(time, barnEye, sky, weather)
            }
            if (org.lwjgl.opengl.GL.getCapabilities().OpenGL30) {
                assertTrue(SunMap.active)
                fun depth(): java.nio.ByteBuffer {
                    val old=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE)
                    org.lwjgl.opengl.GL13.glActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE5)
                    val data=ByteBuffer.allocateDirect(1024*1024*2)
                    glGetTexImage(GL_TEXTURE_2D,0,GL_DEPTH_COMPONENT,GL_UNSIGNED_SHORT,data)
                    org.lwjgl.opengl.GL13.glActiveTexture(old)
                    return data
                }
                val original=depth()
                SunMap.render(barnEye,sky,weather,casters)
                assertEquals(original,depth(),"Identical frames must have stable depth")
                SunMap.render(barnEye,sky,weather,casters+DynamicShadows.Character(4f,0f,12f,.34f,1.8f))
                assertTrue(original!=depth(),"Moving actors must change sun depth")
                glFinish()
                val start=System.nanoTime()
                repeat(32) { SunMap.render(barnEye,sky,weather,casters) }
                glFinish()
                println("Sun map ms per frame = "+(System.nanoTime()-start)/32e6)
            }
            val dayImage = capture("stable-barn", barnEye)
            val clear = weather
            val noon = sky
            for (night in listOf(false,true)) {
                if (night) sky=SkyCycle.state(0L)
                weather=if(night) clear else clear.copy(cloudCover=1f,rainAmount=1f,brightness=.65f,sunVisibility=0f)
                begin(barnEye, Vector3f(15.4f, 1.95f, 15.6f))
                StableRenderer.draw(time)
                horses.drawFree()
                terrain.drawWater(time,barnEye,sky,weather)
                val shot=capture(if(night) "stable-night" else "stable-rain",barnEye)
                assertTrue((width/4 until width*3/4).count { shot.getRGB(it,height/2)!=dayImage.getRGB(it,height/2) }>width/10)
            }
            sky=noon
            weather=clear

            casters.clear()
            casters.add(DynamicShadows.Character(12.6f,0f,15.4f,.33f,1.75f))
            val portrait = Vector3f(12.6f,1.4f,18.1f)
            begin(portrait,Vector3f(12.6f,.98f,15.4f))
            glPushMatrix()
            glTranslatef(12.6f,0f,15.4f)
            Residents.drawPerson(2)
            glPopMatrix()
            capture("stable-citizen",portrait)
            // Всадник на Вьюге в галопе по дороге.
            val hero = Player().apply {
                initializeLocal(PlayerSnapshot(1L, 0f, 0f, 36f, 0f, ridingHorseId = 2L))
                onGround = true
                updateAnimations(0.1f)
            }
            horses.syncOwnRider(2L, hero)
            val seatedEye = Vector3f(hero.position).add(3.1f, 1.9f, 2.5f)
            begin(seatedEye, Vector3f(hero.position).add(0f, 1.33f, .18f))
            hero.drawBody()
            capture("horse-mounted-idle", seatedEye)
            repeat(102) { hero.update(1f / 60f, PlayerInput(forward = true, sprint = true), emptyList()) }
            horses.syncOwnRider(2L, hero)
            assertTrue(hero.gallopingNow)
            casters.clear()
            casters.add(DynamicShadows.Character(hero.position.x,hero.position.y,hero.position.z,.84f,2.55f))
            val rideEye = Vector3f(hero.position.x + 4.2f, 2.7f, hero.position.z + 1.5f)
            begin(rideEye, Vector3f(hero.position.x, hero.position.y + 1.45f, hero.position.z - 0.5f)).also { _ ->
                StableRenderer.draw(time)
                horses.drawFree()
                hero.drawBody()
                terrain.drawWater(time, rideEye, sky, weather)
            }
            val ride = capture("horse-riding", rideEye)
            repeat(6) { frame ->
                hero.update(1f/60f,PlayerInput(forward=true,sprint=true),emptyList())
                horses.syncOwnRider(2L,hero)
                casters[0]=DynamicShadows.Character(hero.position.x,hero.position.y,hero.position.z,.84f,2.55f)
                val eye=Vector3f(hero.position).add(4.2f,2.7f,1.5f)
                begin(eye,Vector3f(hero.position).add(0f,1.45f,-.5f))
                StableRenderer.draw(time)
                horses.drawFree()
                hero.drawBody()
                terrain.drawWater(time,eye,sky,weather)
                if(frame==5) {
                    val next=capture("horse-stride",eye)
                    val changed=(height/4 until height*3/4 step 8).sumOf { y ->
                        (width/4 until width*3/4 step 8).count { x -> ride.getRGB(x,y)!=next.getRGB(x,y) }
                    }
                    assertTrue(changed>100,"Gallop frame did not advance")
                } else scene.finish()
            }

            // Прыжок в воздухе: видны поджатые ноги и отдельная поза всадника.
            while (!hero.onGround) hero.update(1f / 60f, PlayerInput(), emptyList())
            hero.queueJump()
            repeat(18) { hero.update(1f / 60f, PlayerInput(sprint = true), emptyList()) }
            assertTrue(!hero.onGround && hero.position.y > 1f)
            horses.syncOwnRider(2L, hero)
            casters[0]=DynamicShadows.Character(hero.position.x,hero.position.y,hero.position.z,.84f,2.55f)
            val jumpEye = Vector3f(hero.position.x + 3.2f, 3.0f, hero.position.z + 2.2f)
            begin(jumpEye, Vector3f(hero.position.x, hero.position.y + 1.4f, hero.position.z)).also { _ ->
                hero.drawBody()
                terrain.drawWater(time, jumpEye, sky, weather)
            }
            capture("horse-jump", jumpEye)
        } finally {
            scene.dispose()
            Materials.dispose()
            GlbModels.dispose()
            terrain.dispose()
            Ui.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
