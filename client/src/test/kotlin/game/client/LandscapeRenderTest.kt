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

class LandscapeRenderTest {
    @Test fun renderResourcesAreRecreatedWithTheContext() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        try {
            repeat(2) { index ->
                glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
                val window = glfwCreateWindow(64, 64, "context recreation", 0, 0)
                check(window != 0L)
                glfwMakeContextCurrent(window)
                GL.createCapabilities()
                try {
                    val eye = Vector3f(0f, 2f, 0f)
                    val sky = defaultSkyState()
                    val weather = defaultWeatherState()
                    SunMap.render(eye, sky, weather, emptyList())
                    assertEquals(GL_NO_ERROR, glGetError(), "Context $index / shadow map")
                    Materials.frame(eye, sky, weather)
                    assertEquals(GL_NO_ERROR, glGetError(), "Context $index / material shader")
                    ObjModels.draw(ObjModels.Asset.SWORD)
                    assertEquals(GL_NO_ERROR, glGetError(), "Context $index / OBJ mesh")
                } finally {
                    if (index == 1) {
                        ObjModels.dispose()
                        Materials.dispose()
                        SunMap.dispose()
                    }
                    glfwDestroyWindow(window)
                    GL.setCapabilities(null)
                }
            }
        } finally {
            glfwTerminate()
        }
    }

    @Test fun landscapes() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        glfwWindowHint(GLFW_SAMPLES, 4)
        val w = 1024
        val h = 576
        val win = glfwCreateWindow(w,h,"preview",0,0)
        check(win != 0L)
        glfwMakeContextCurrent(win)
        GL.createCapabilities()
        glEnable(GL_DEPTH_TEST)
        glMatrixMode(GL_PROJECTION)
        val projection = Matrix4f().perspective(1.134f,w.toFloat()/h,0.1f,200f)
        glLoadMatrixf(projection.get(FloatArray(16)))
        glMatrixMode(GL_MODELVIEW)
        val terrain = TerrainChunks()
        val scene = ScenePass()
        val swordsman = CombatEntity().apply {
            spawn(game.shared.Flintlock.bandit)
            position.set(-2f, 0f, -7f)
            yaw = kotlin.math.PI.toFloat()
        }
        fun checkGl(scene: String, stage: String) {
            val error = glGetError()
            assertEquals(GL_NO_ERROR, error, "$scene / $stage: OpenGL error 0x${error.toString(16)}")
        }
        fun shot(name: String, eye: Vector3f, look: Vector3f, time: Float, player: Player? = null): BufferedImage {
            val graded=name in setOf("town","laboratory","square","church","river-camp","academy","shop","portal","priest","street-night")
            val sky=if(name=="street-night") game.shared.SkyCycle.state(0L) else defaultSkyState()
            if(graded) scene.begin(w,h,sky.daylight,0f)
            checkGl(name, "begin")
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            val view = Matrix4f().lookAt(eye,look,Vector3f(0f,1f,0f))
            glLoadMatrixf(view.get(FloatArray(16)))
            val vp=Matrix4f(projection).mul(view)
            if(graded) SunMap.render(eye,sky,defaultWeatherState(),emptyList())
            checkGl(name, "shadow map")
            terrain.draw(eye,time,vp,compileBudget = 64,sky=sky)
            checkGl(name, "terrain")
            if(graded) Materials.frame(eye,sky,defaultWeatherState())
            checkGl(name, "material shader")
            if (name in listOf("street-night","laboratory","town","square","shop","church","portal","priest")) {
                TownRenderer.draw(if (name == "portal" || name == "priest") 90f else 0f)
                checkGl(name, "town")
                Residents().apply { update(11.0); draw(time,view=vp) }
                checkGl(name, "residents")
                LaboratoryRenderer.draw(game.shared.Laboratory.BRIEFED)
                Merchant().draw(eye)
                checkGl(name, "laboratory and merchant")
            }
            if (name == "river-camp") CampRenderer.draw(time)
            if (name.startsWith("bandit-")) swordsman.drawBody()
            if (name == "academy") {
                InteractableObject(Vector3f(3f,0f,-3f)).draw(eye)
            }
            if (player == null) terrain.drawWater(time,eye,sky)
            else if (name == "remote-bars") drawActors(terrain,time,eye,
                Player().apply { position.set(20f,0f,20f) }, listOf(player),emptyList(),emptyList())
            else drawActors(terrain,time,eye,player,emptyList(),emptyList(),emptyList())
            checkGl(name, "water and actors")
            if (name == "street-night") StreetLighting.draw(eye,0f,time)
            checkGl(name, "street lighting")
            if (name == "powder-smoke") {
                val feedback = BattleFeedback()
                feedback.record(game.shared.CombatEvent(1,game.shared.CombatKind.SHOT,0,-2f,1.1f,-7f),eye)
                feedback.update(0.8f)
                feedback.draw(eye)
            }
            if(graded) {
                scene.finish()
                checkGl(name, "finish")
                Materials.dispose()
                SunMap.dispose()
            }
            if (name in listOf("street-night", "menu", "atlas", "controls")) {
                Ui.init()
                glMatrixMode(GL_PROJECTION)
                glPushMatrix()
                glLoadIdentity()
                glOrtho(0.0,w.toDouble(),h.toDouble(),0.0,-1.0,1.0)
                glMatrixMode(GL_MODELVIEW)
                glLoadIdentity()
                glDisable(GL_DEPTH_TEST)
                glEnable(GL_BLEND)
                glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA)
                if (name == "street-night") {
                    Ui.rect(0f,0f,w.toFloat(),h.toFloat(),0.025f,0.035f,0.085f,0.60f)
                } else if (name == "atlas") {
                    val map = WorldMap()
                    map.drawFull(w.toFloat(),h.toFloat(),listOf(WorldMap.Point(0f,0f,WorldMap.Marker.SELF)))
                    map.dispose()
                } else {
                    val menu = OverlayMenu(true,{},{},{},{},GraphicsOptions(),{},{})
                    if (name == "controls") menu.controls.show()
                    menu.draw(w.toFloat(),h.toFloat(),150f,275f)
                    checkGl(name, "menu")
                }
                glDisable(GL_BLEND)
                glEnable(GL_DEPTH_TEST)
                glMatrixMode(GL_PROJECTION)
                glPopMatrix()
                glMatrixMode(GL_MODELVIEW)
            }
            checkGl(name, "before readback")
            val data = ByteBuffer.allocateDirect(w*h*4)
            glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,data)
            val img = BufferedImage(w,h,BufferedImage.TYPE_INT_RGB)
            for(y in 0 until h) for(x in 0 until w) img.setRGB(x,h-y-1,data.int ushr 8)
            ImageIO.write(img,"png",File("build/$name.png"))
            return img
        }
        try {
            val eye = Vector3f(0f,1.75f,-7f)
            val look = Vector3f(-6f,0.9f,-16f)
            val start = shot("shore",eye,look,5f)
            shot("menu",eye,look,5f)
            shot("street-night",Vector3f(1f,2.6f,22f),Vector3f(-1f,2.4f,40f),5f)
            shot("controls",eye,look,5f)
            shot("atlas",eye,look,5f)
            shot("town",Vector3f(0f,2.2f,25f),Vector3f(0f,3f,44f),5f)
            shot("river-camp",Vector3f(-30f,3f,-10f),Vector3f(-33f,0f,-17f),5f)
            shot("pier",Vector3f(-3f,2f,-6f),Vector3f(-3f,0f,-16f),5f)
            val later = shot("shore-later",eye,look,25f)
            fun changed(rows: IntRange) = rows.sumOf { y ->
                (280..750).count { x -> start.getRGB(x,y) != later.getRGB(x,y) }
            }
            assertTrue(changed(5..75) > 1000, "Clouds should drift across a fixed view")
            assertTrue(changed(330..375) > 1000, "Water should move at the lake centre")
            shot("woods",Vector3f(-6f,1.5f,1f),Vector3f(-13f,1f,6f),12f)
            shot("spawn",Vector3f(0f,2.2f,4f),Vector3f(0f,1.24f,0f),1f)
            val defender = Player().apply { position.set(-2f, 0f, -6f) }
            val camera = Vector3f(-1.3f, 1.4f, -5.3f)
            val focus = Vector3f(-2f, 0.92f, -7f)
            assertEquals(game.shared.BanditArms.Action.WAIT, swordsman.actArmed(0.01f, defender, 8f, 0L))
            swordsman.update(0.35f)
            val raised = shot("bandit-windup", camera, focus, 5f)
            assertEquals(0, swordsman.tryAttack(defender, 350_000_000L))
            swordsman.update(0.25f)
            assertEquals(10, swordsman.tryAttack(defender, 600_000_000L))
            assertEquals(0, swordsman.tryAttack(defender, 600_000_000L))
            val contact = shot("bandit-contact", camera, focus, 5f)
            assertTrue((50..420).sumOf { y -> (240..780).count { x ->
                raised.getRGB(x, y) != contact.getRGB(x, y)
            } } > 1000)
            val hero = Player().apply { position.set(-2f,0f,-7f) }
            val local = shot("lake-bars",Vector3f(0f,2.64f,-4f),Vector3f(-2f,1.76f,-7f),5f,hero)
            val smoke = shot("powder-smoke",Vector3f(0f,2.64f,-4f),Vector3f(-2f,1.76f,-7f),5f,hero)
            assertTrue((180..390).any { y -> (300..700).any { x -> local.getRGB(x,y) != smoke.getRGB(x,y) } })
            val bars = shot("remote-bars",Vector3f(0f,2.64f,-4f),Vector3f(-2f,1.76f,-7f),5f,hero)
            hero.blocking = true
            shot("guard",Vector3f(-1.3f,1.4f,-5.3f),Vector3f(-2f,0.92f,-7f),5f,hero)
            val visitor = Player().apply { position.set(1.5f,0f,-2f) }
            shot("academy",Vector3f(0.45f,1.44f,0.35f),Vector3f(2.2f,0.98f,-2.6f),5f,visitor)
            shot("laboratory",Vector3f(9f,1.65f,40.5f),Vector3f(9f,1f,46f),5f)
            shot("shop",Vector3f(-9f,1.65f,40.5f),Vector3f(-9f,1f,46f),5f)
            shot("portal",Vector3f(0f,1.55f,46f),Vector3f(0f,1.5f,52f),5f)
            shot("priest",Vector3f(0f,1.62f,49.25f),Vector3f(0f,1.1f,52f),5f)
            shot("church",Vector3f(0f,2f,35f),Vector3f(0f,6f,50f),5f)
            shot("square",Vector3f(0f,2.3f,27f),Vector3f(0f,2.1f,45f),5f)
            val benchmarkTerrain = TerrainChunks()
            try {
                val durations = DoubleArray(90) { index ->
                    val angle = index * 0.045f
                    val aim = Vector3f(eye.x + kotlin.math.sin(angle),eye.y-0.13f,eye.z-kotlin.math.cos(angle))
                    val view = Matrix4f().lookAt(eye,aim,Vector3f(0f,1f,0f))
                    glLoadMatrixf(view.get(FloatArray(16)))
                    val started = System.nanoTime()
                    glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                    benchmarkTerrain.draw(eye,index/60f,Matrix4f(projection).mul(view))
                    LaboratoryRenderer.draw(game.shared.Laboratory.CONNECTED)
                    benchmarkTerrain.drawWater(index/60f,eye)
                    glFinish()
                    (System.nanoTime()-started)/1e6
                }
                val steady = durations.drop(32).sorted()
                File("build/landscape-timing.txt").writeText(
                    "1024x576 OpenGL render, no swap or network\n" +
                    "cold_ms=${durations.first()} steady_fps=${1000/steady.average()} " +
                    "p95_ms=${steady[(steady.lastIndex*0.95).toInt()]}\n"
                )
            } finally {
                benchmarkTerrain.dispose()
            }
            for (y in h/2-3..h/2+3) for (x in w/2-45..w/2+45) {
                val color = java.awt.Color(bars.getRGB(x,y))
                assertTrue(color.green > 150 && color.red < 100, "Lake obscured HP at ($x,$y)")
                assertTrue(local.getRGB(x,y) != bars.getRGB(x,y), "Local player should have no overhead bar")
            }
        } finally {
            Ui.dispose()
            scene.dispose()
            Materials.dispose()
            SunMap.dispose()
            GlbModels.dispose()
            ObjModels.dispose()
            terrain.dispose()
            glfwDestroyWindow(win)
            glfwTerminate()
        }
    }
}
