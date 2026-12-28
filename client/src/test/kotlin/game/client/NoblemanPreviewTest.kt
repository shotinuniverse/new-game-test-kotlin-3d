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
import kotlin.test.assertTrue

class NoblemanPreviewTest {
    private val resource = "/meshes/hero-nobleman-underwear-preview.glb"

    @Test fun `preview has skinned face and fingers`() {
        val bytes = requireNotNull(javaClass.getResourceAsStream(resource)).use { it.readBytes() }
        val asset = GlbAnimatedAsset.read(bytes)
        val joints = asset.parts.flatMap { it.skeleton.joints.toList() }.map { asset.nodes[it].name }.toSet()
        assertTrue(setOf("root", "head", "wrist", "leftWrist", "rightIndex1", "leftIndex1", "leftLeg", "rightLeg").all { it in joints })
        assertTrue(asset.parts.any { it.mesh.material?.baseColorImage != null })
        val fingerJoints = asset.parts.flatMap { part ->
            part.influences.joints.indices.filter { part.influences.weights[it] > 0f }.map {
                asset.nodes[part.skeleton.joints[part.influences.joints[it]]].name
            }
        }.toSet()
        assertTrue("rightIndex1" in fingerJoints && "leftIndex1" in fingerJoints)
    }

    @Test fun `render preview while walking and holding sword`() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit()); glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(800, 800, "Nobleman preview", 0, 0); check(window != 0L)
        glfwMakeContextCurrent(window); GL.createCapabilities()
        try {
            glEnable(GL_DEPTH_TEST); glClearColor(.25f,.26f,.27f,1f)
            glMatrixMode(GL_PROJECTION);glLoadIdentity();glOrtho(-.85,.85,-.85,.85,-8.0,8.0)
            glMatrixMode(GL_MODELVIEW);glLoadIdentity()
            val eye=Vector3f(0f,.8f,3.5f)
            glLoadMatrixf(Matrix4f().lookAt(eye,Vector3f(0f,.7f,0f),Vector3f(0f,1f,0f)).get(FloatArray(16)))
            Materials.frame(eye,defaultSkyState(),defaultWeatherState());glRotatef(-20f,0f,1f,0f)
            val hero=SkeletalModel().apply { investigatorResource=resource }
            for (name in listOf("stand","walk","sprint","jump","ride","sword","pistol")) {
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                when (name) {
                    "walk" -> SkeletalAnimator.animate(hero,SkeletalAnimator.State.WALK,1.2f,0f)
                    "sprint" -> SkeletalAnimator.animate(hero,SkeletalAnimator.State.SPRINT,1.2f,0f)
                    "jump" -> SkeletalAnimator.animate(hero,SkeletalAnimator.State.JUMP,1.2f,0f)
                    "ride" -> SkeletalAnimator.ride(hero,1.2f,true,1f,false)
                    "sword" -> { SkeletalAnimator.animate(hero,SkeletalAnimator.State.IDLE,0f,0f);SkeletalAnimator.swordAttack(hero,.45f,1) }
                    "pistol" -> { SkeletalAnimator.animate(hero,SkeletalAnimator.State.IDLE,0f,0f);SkeletalAnimator.readyWeapon(hero,game.shared.Weapon.PISTOL,1f,false,0f) }
                }
                when (name) {
                    "sword" -> hero.draw(true, false) { SwordModel.draw() }
                    "pistol" -> hero.draw(false, true) { PistolModel.draw() }
                    else -> hero.draw()
                }
                check(glGetError()==GL_NO_ERROR)
                val data=ByteBuffer.allocateDirect(800*800*4);glReadPixels(0,0,800,800,GL_RGBA,GL_UNSIGNED_BYTE,data)
                val picture=BufferedImage(800,800,BufferedImage.TYPE_INT_RGB)
                for(y in 0 until 800) for(x in 0 until 800) picture.setRGB(x,799-y,data.int ushr 8)
                val output=File("build/reports/nobleman-underwear-$name.png");output.parentFile.mkdirs();ImageIO.write(picture,"png",output)
            }
        } finally { GlbModels.dispose();Materials.dispose();glfwDestroyWindow(window);glfwTerminate() }
    }
}
