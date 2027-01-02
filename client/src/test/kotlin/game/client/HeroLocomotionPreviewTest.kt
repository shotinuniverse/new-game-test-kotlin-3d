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
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HeroLocomotionPreviewTest {
    private val resource = "/meshes/hero-nobleman-underwear-preview.glb"

    @Test fun `native locomotion clips exist with expected durations`() {
        val bytes = requireNotNull(javaClass.getResourceAsStream(resource)).use { it.readBytes() }
        val asset = GlbAnimatedAsset.read(bytes)
        val names = asset.animations.map { it.name }.toSet()
        assertTrue(names.containsAll(listOf("Idle", "Walk", "Sprint", "Jump", "WeaponStance", "Ready_Short")))
        fun duration(name: String) = asset.animations.single { it.name == name }.channels.maxOf { it.times.last() }
        assertTrue(duration("Idle") > 0.2f)
        assertTrue(duration("Walk") > 0.2f)
        assertTrue(duration("Sprint") > 0.2f)
        assertTrue(duration("Jump") > 0.2f)
        assertTrue(duration("WeaponStance") >= 0f)
        assertTrue(duration("Ready_Short") >= 0f)
        val parts = asset.parts.flatMap { it.skeleton.joints.toList() }.map { asset.nodes[it].name }.toSet()
        assertTrue(setOf("root", "head", "wrist", "leftWrist", "leftLeg", "rightLeg").all { it in parts })
        assertTrue(asset.parts.all { part -> part.mesh.material?.baseColorImage != null })
    }

    @Test fun `leg wound keeps procedural limp while holding a sword`() {
        val player = Player().apply {
            position.set(0f, game.shared.Terrain.walkingHeight(0f, 0f), 0f)
            onGround = true
            wounds = game.shared.Wounds(legSeconds = 12f)
        }
        repeat(30) { player.update(0.05f, PlayerInput(forward = true), emptyList()) }
        assertEquals(null, player.currentLocomotionClip())
        player.wounds = game.shared.Wounds.NONE
        assertEquals("Walk", player.currentLocomotionClip())
    }

    @Test fun `render long and short weapon stances`() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit()); glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(800, 800, "Hero carry stance", 0, 0); check(window != 0L)
        glfwMakeContextCurrent(window); GL.createCapabilities()
        try {
            glEnable(GL_DEPTH_TEST); glClearColor(.25f,.26f,.27f,1f)
            glMatrixMode(GL_PROJECTION);glLoadIdentity();glOrtho(-.75,.75,-.75,.75,-8.0,8.0)
            for ((key, name) in mapOf(game.shared.WeaponRules.DEFAULT_MODEL_KEY to "sword", "T1" to "axe", "H2" to "knife", "K3" to "dagger")) {
                val hero = SkeletalModel().apply { investigatorResource = resource }
                for ((view, yaw) in listOf("front" to 0f, "threequarter" to 35f, "side" to 75f, "grip" to 0f)) {
                    glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                    glMatrixMode(GL_MODELVIEW);glLoadIdentity()
                    val eye=Vector3f(0f,.8f,3.5f)
                    glLoadMatrixf(Matrix4f().lookAt(eye,Vector3f(0f,.7f,0f),Vector3f(0f,1f,0f)).get(FloatArray(16)))
                    Materials.frame(eye,defaultSkyState(),defaultWeatherState())
                    glRotatef(yaw, 0f, 1f, 0f)
                    if (view == "grip") {
                        glScalef(7f, 7f, 7f)
                        if (hero.nativeLocomotionClip == "Ready_Short") glTranslatef(.11f, -.60f, 0f)
                        else glTranslatef(.19f, -.44f, 0f)
                    }
                    hero.nativeLocomotionClip = SkeletalModel.carryClip(key)
                    hero.nativeLocomotionPhase = 0f
                    hero.draw(true, false) { MeleeWeaponRenderer.draw(key) }
                    check(glGetError()==GL_NO_ERROR)
                    val data=ByteBuffer.allocateDirect(800*800*4);glReadPixels(0,0,800,800,GL_RGBA,GL_UNSIGNED_BYTE,data)
                    val picture=BufferedImage(800,800,BufferedImage.TYPE_INT_RGB)
                    for(y in 0 until 800) for(x in 0 until 800) picture.setRGB(x,799-y,data.int ushr 8)
                    check(hero.nativeLocomotionClip == if (name in listOf("knife", "dagger")) "Ready_Short" else "WeaponStance")
                    val output=File("build/reports/hero-v77-stance-$name-$view.png");output.parentFile.mkdirs()
                    ImageIO.write(picture,"png",output)
                }
            }
        } finally { GlbModels.dispose();Materials.dispose();glfwDestroyWindow(window);glfwTerminate() }
    }

    @Test fun `render native walk sprint and jump phases with and without sword`() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit()); glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(800, 800, "Hero locomotion", 0, 0); check(window != 0L)
        glfwMakeContextCurrent(window); GL.createCapabilities()
        try {
            glEnable(GL_DEPTH_TEST); glClearColor(.25f,.26f,.27f,1f)
            glMatrixMode(GL_PROJECTION);glLoadIdentity();glOrtho(-.85,.85,-.85,.85,-8.0,8.0)
            val hero = SkeletalModel().apply { investigatorResource = resource }
            for ((clip, sword) in listOf("Walk" to false, "Sprint" to false, "Jump" to false, "Walk" to true, "Sprint" to true)) {
                val sheet = BufferedImage(800 * 4, 800, BufferedImage.TYPE_INT_RGB)
                for ((col, phase) in listOf(0f, .2f, .45f, .7f).withIndex()) {
                    glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                    glMatrixMode(GL_MODELVIEW);glLoadIdentity()
                    val eye=Vector3f(0f,.8f,3.5f)
                    glLoadMatrixf(Matrix4f().lookAt(eye,Vector3f(0f,.7f,0f),Vector3f(0f,1f,0f)).get(FloatArray(16)))
                    Materials.frame(eye,defaultSkyState(),defaultWeatherState())
                    glRotatef(35f, 0f, 1f, 0f)
                    if (clip != "Jump" || sword) {
                        val state = if (clip == "Sprint") SkeletalAnimator.State.SPRINT else SkeletalAnimator.State.WALK
                        SkeletalAnimator.animate(hero, state, phase * 2f * Math.PI.toFloat(), 0f)
                        if (sword) hero.draw(true, false) { SwordModel.draw() } else hero.draw()
                    } else {
                        glScalef(.716f, .716f, .716f)
                        GlbModels.drawCycle(resource, clip, phase, "root", null, 0f, 0f) { _, _ -> }
                    }
                    check(glGetError()==GL_NO_ERROR)
                    val data=ByteBuffer.allocateDirect(800*800*4);glReadPixels(0,0,800,800,GL_RGBA,GL_UNSIGNED_BYTE,data)
                    val picture=BufferedImage(800,800,BufferedImage.TYPE_INT_RGB)
                    for(y in 0 until 800) for(x in 0 until 800) picture.setRGB(x,799-y,data.int ushr 8)
                    val g = sheet.createGraphics()
                    g.drawImage(picture, col * 800, 0, null)
                    g.dispose()
                }
                val suffix = if (sword) "-sword" else ""
                val output=File("build/reports/hero-v77-${clip.lowercase()}$suffix-sheet.png");output.parentFile.mkdirs()
                ImageIO.write(sheet,"png",output)
            }
        } finally { GlbModels.dispose();Materials.dispose();glfwDestroyWindow(window);glfwTerminate() }
    }
}
