package game.client

import game.shared.CityStreets
import org.joml.Vector3f
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import java.io.File
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertTrue

/** Independent render caches sharing a GL context, exercised sequentially on its owning thread. */
@EnabledIfEnvironmentVariable(named = "CITY_ACCEPTANCE_FRAMES", matches = "1")
class CityTwoStreamAcceptanceTest {
    @Test fun separateEvictAndReturn() {
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(320, 200, "city stream acceptance", 0, 0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        try {
            val points = CityStreets.streets.flatMap { it.points }.filter {
                val key = CityKey.at(it.x,it.z)
                javaClass.getResource("/city-full/${key.x}_${key.z}.json") != null
            }
            val home = points.minBy { hypot(it.x,it.z) }
            val far = points.maxBy { hypot(it.x-home.x,it.z-home.z) }
            assertTrue(hypot(far.x-home.x,far.z-home.z)>430f)
            val homeKey=CityKey.at(home.x,home.z)
            val farKey=CityKey.at(far.x,far.z)
            fun camera(x: Float,z: Float) = Vector3f(x,12f,z)
            fun awaitLoaded(stream: CityStream,x: Float,z: Float) {
                val deadline=System.nanoTime()+15_000_000_000L
                while (!stream.isLoaded(x,z) && System.nanoTime()<deadline) {
                    stream.draw(camera(x,z),.1f,RenderQuality.LOW)
                    Thread.sleep(5)
                }
                assertTrue(stream.isLoaded(x,z),"Chunk did not load at $x,$z")
            }
            CityStream("city-full").use { first -> CityStream("city-full").use { second ->
                awaitLoaded(first,home.x,home.z)
                awaitLoaded(second,home.x,home.z)
                for (step in 1..12) {
                    val t=step/12f
                    val x=home.x+(far.x-home.x)*t
                    val z=home.z+(far.z-home.z)*t
                    first.draw(camera(home.x,home.z),.1f,RenderQuality.LOW)
                    second.draw(camera(x,z),.1f,RenderQuality.LOW)
                }
                awaitLoaded(second,far.x,far.z)
                repeat(8) { second.draw(camera(far.x,far.z),.1f,RenderQuality.LOW) }
                assertTrue(first.isLoaded(home.x,home.z))
                assertTrue(!second.isLoaded(home.x,home.z),"Departed client retained $homeKey")
                for (step in 11 downTo 0) {
                    val t=step/12f
                    second.draw(camera(home.x+(far.x-home.x)*t,home.z+(far.z-home.z)*t),.1f,RenderQuality.LOW)
                }
                awaitLoaded(second,home.x,home.z)
                repeat(8) { second.draw(camera(home.x,home.z),.1f,RenderQuality.LOW) }
                assertTrue(!second.isLoaded(far.x,far.z),"Returning client retained $farKey")
                assertTrue(first.failed==0 && second.failed==0)
                File("build/reports/city-acceptance").apply { mkdirs() }
                    .resolve("two-streams.txt").writeText(
                        "home=$homeKey far=$farKey; independent caches evicted and reloaded; failures=0\n")
            } }
        } finally {
            glfwDestroyWindow(window); GL.setCapabilities(null); glfwTerminate()
        }
    }
}
