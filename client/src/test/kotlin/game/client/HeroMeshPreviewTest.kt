package game.client

import org.junit.jupiter.api.Assumptions.assumeTrue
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

class HeroMeshPreviewTest {
    @Test fun preview() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        check(glfwInit())
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
        val window = glfwCreateWindow(800, 800, "hero mesh", 0, 0)
        check(window != 0L)
        glfwMakeContextCurrent(window)
        GL.createCapabilities()
        try {
            glEnable(GL_DEPTH_TEST)
            glClearColor(.25f,.26f,.27f,1f)
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            glMatrixMode(GL_PROJECTION)
            glLoadIdentity()
            glOrtho(-.85,.85,-.85,.85,-8.0,8.0)
            glMatrixMode(GL_MODELVIEW)
            glLoadIdentity()
            val eye=Vector3f(0f,.8f,3.5f)
            val view=Matrix4f().lookAt(eye,Vector3f(0f,.7f,0f),Vector3f(0f,1f,0f))
            glLoadMatrixf(view.get(FloatArray(16)))
            Materials.frame(eye,defaultSkyState(),defaultWeatherState())
            glRotatef(-20f,0f,1f,0f)
            val hero=SkeletalModel().apply { meshPreview=true }
            hero.draw()
            val still=ByteBuffer.allocateDirect(800*800*4)
            glReadPixels(0,0,800,800,GL_RGBA,GL_UNSIGNED_BYTE,still)
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            hero.leftArm.animRot.x=.3f
            hero.rightArm.animRot.x=-.3f
            hero.leftLeg.animRot.x=-.25f
            hero.rightLeg.animRot.x=.25f
            var weaponCalled=false
            hero.draw { weaponCalled=true; SwordModel.draw() }
            check(weaponCalled) { "Weapon attachment was not drawn" }
            assertEquals(GL_NO_ERROR,glGetError())
            val data=ByteBuffer.allocateDirect(800*800*4)
            glReadPixels(0,0,800,800,GL_RGBA,GL_UNSIGNED_BYTE,data)
            var changed=0
            for (i in 0 until 800*800*4 step 4) {
                if (still.get(i)!=data.get(i) || still.get(i+1)!=data.get(i+1) || still.get(i+2)!=data.get(i+2)) changed++
            }
            check(changed > 500) { "The posed model did not move" }
            val image=BufferedImage(800,800,BufferedImage.TYPE_INT_RGB)
            for (y in 0 until 800) for (x in 0 until 800) image.setRGB(x,799-y,data.int ushr 8)
            ImageIO.write(image,"png",File("build/hero-mesh-preview.png"))

            fun frame(name:String,weapon:(() -> Unit)? = null): FloatArray? {
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                var weaponMatrix:FloatArray?=null
                hero.draw(if(weapon==null) null else {
                    {
                        weaponMatrix=FloatArray(16).also { glGetFloatv(GL_MODELVIEW_MATRIX,it) }
                        weapon()
                    }
                })
                assertEquals(GL_NO_ERROR,glGetError(),"OpenGL error in $name")
                val shot=ByteBuffer.allocateDirect(800*800*4)
                glReadPixels(0,0,800,800,GL_RGBA,GL_UNSIGNED_BYTE,shot)
                val picture=BufferedImage(800,800,BufferedImage.TYPE_INT_RGB)
                for(y in 0 until 800) for(x in 0 until 800) picture.setRGB(x,799-y,shot.int ushr 8)
                ImageIO.write(picture,"png",File("build/hero-$name.png"))
                return weaponMatrix
            }
            SkeletalAnimator.animate(hero,SkeletalAnimator.State.WALK,1.2f,0f)
            frame("walk")
            SkeletalAnimator.animate(hero,SkeletalAnimator.State.SPRINT,1.2f,0f)
            frame("sprint")
            SkeletalAnimator.animate(hero,SkeletalAnimator.State.JUMP,1.2f,0f)
            frame("jump")
            SkeletalAnimator.ride(hero,1.2f,true,1f,false)
            frame("ride")
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            glMatrixMode(GL_PROJECTION)
            glPushMatrix()
            glLoadIdentity()
            glOrtho(-1.7,1.7,-1.5,1.5,-8.0,8.0)
            glMatrixMode(GL_MODELVIEW)
            glLoadIdentity()
            val rideEye=Vector3f(3f,1.7f,3f)
            val rideView=Matrix4f().lookAt(rideEye,Vector3f(0f,1.25f,0f),Vector3f(0f,1f,0f))
            glLoadMatrixf(rideView.get(FloatArray(16)))
            Materials.frame(rideEye,defaultSkyState(),defaultWeatherState())
            val seat = HorseModel.draw(0x814D2A,1.2f,.8f,true,false,1L, mounted = true)
            glPushMatrix()
            HorseModel.placeRider(seat)
            hero.draw()
            glPopMatrix()
            assertEquals(GL_NO_ERROR,glGetError(),"OpenGL error riding")
            val ride=ByteBuffer.allocateDirect(800*800*4)
            glReadPixels(0,0,800,800,GL_RGBA,GL_UNSIGNED_BYTE,ride)
            val rideImage=BufferedImage(800,800,BufferedImage.TYPE_INT_RGB)
            for(y in 0 until 800) for(x in 0 until 800) rideImage.setRGB(x,799-y,ride.int ushr 8)
            ImageIO.write(rideImage,"png",File("build/hero-mounted.png"))
            glMatrixMode(GL_PROJECTION)
            glPopMatrix()
            glMatrixMode(GL_MODELVIEW)
            glLoadMatrixf(view.get(FloatArray(16)))
            Materials.frame(eye,defaultSkyState(),defaultWeatherState())
            glRotatef(-20f,0f,1f,0f)
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            glPushMatrix()
            glScalef(.756f,.756f,.756f)
            GlbModels.drawAnimated("/meshes/hero_reference_study.glb",0f)
            glPopMatrix()
            val reference=ByteBuffer.allocateDirect(800*800*4)
            glReadPixels(0,0,800,800,GL_RGBA,GL_UNSIGNED_BYTE,reference)
            val referenceImage=BufferedImage(800,800,BufferedImage.TYPE_INT_RGB)
            for(y in 0 until 800) for(x in 0 until 800) referenceImage.setRGB(x,799-y,reference.int ushr 8)
            ImageIO.write(referenceImage,"png",File("build/hero-reference-study.png"))
            SkeletalAnimator.animate(hero,SkeletalAnimator.State.IDLE,0f,0f)
            SkeletalAnimator.readyWeapon(hero,game.shared.Weapon.PISTOL,1f,false,0f)
            val pistol=checkNotNull(frame("pistol",PistolModel::draw))
            hero.wrist.animRot.y += .5f
            val turned=checkNotNull(frame("pistol-wrist",PistolModel::draw))
            check(!pistol.contentEquals(turned)) { "Wrist rotation did not reach weapon" }
            SkeletalAnimator.animate(hero,SkeletalAnimator.State.IDLE,0f,0f)
            SkeletalAnimator.swordAttack(hero,.45f,1)
            frame("sword-attack",SwordModel::draw)
        } finally {
            GlbModels.dispose()
            ObjModels.dispose()
            Materials.dispose()
            glfwDestroyWindow(window)
            glfwTerminate()
        }
    }
}
