package game.client

import game.shared.Terrain
import game.client.SceneGeometry.box
import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import kotlin.math.*

/** Brass and iron street lamps. Glows retain depth testing against buildings. */
internal object StreetLighting {
    // Kept clear of the Blender high-street facades: earlier positions at ±5 fell inside the
    // wider townhouses, hiding the lanterns and leaving the street without its pools of light.
    internal val posts = listOf(
        -3.5f to 19.0f, 3.4f to 22.4f, -3.5f to 26.4f, 3.5f to 33.6f, -3.45f to 36.8f,
        -4.4f to 40.8f, 4.4f to 40.8f,
    )

    fun draw(camera: Vector3f, daylight: Float, time: Float) {
        val brightness = ((0.75f - daylight) / 0.55f).coerceIn(0f, 1f)
        glPushAttrib(GL_ENABLE_BIT or GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT or GL_CURRENT_BIT)
        glDisable(GL_TEXTURE_2D)
        // The ornate cast-iron bodies, glass lanterns and finials are part of the Blender mesh
        // (HeritageTown). This pass only adds the additive halos and warm wet-pavement pools.
        if (brightness > 0f) {
            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA,GL_ONE)
            glDepthMask(false)
            glDisable(GL_FOG)
            fun glow(x: Float,y: Float,z: Float,size: Float,alpha: Float) {
                glPushMatrix()
                glTranslatef(x,y,z)
                glRotatef(atan2(camera.x-x,camera.z-z)*180f/PI.toFloat(),0f,1f,0f)
                glBegin(GL_TRIANGLE_FAN)
                glColor4f(1f,0.56f,0.18f,alpha)
                glVertex3f(0f,0f,0f)
                glColor4f(1f,0.44f,0.12f,0f)
                for (i in 0..32) {
                    val angle = i*2f*PI.toFloat()/32
                    glVertex3f(cos(angle)*size,sin(angle)*size,0f)
                }
                glEnd()
                glPopMatrix()
            }
            for ((x,z) in posts) {
                val ground = Terrain.walkingHeight(x,z)
                val flicker = 0.94f + 0.06f*sin(time*2.7f+x)
                glow(x,ground+2.75f,z,0.75f,brightness*0.55f*flicker)
                // Follow the terrain so the warm pool does not float above sloping streets.
                glBegin(GL_TRIANGLE_FAN)
                glColor4f(1f,0.55f,0.19f,brightness*0.28f)
                glVertex3f(x,ground+0.035f,z)
                glColor4f(1f,0.44f,0.12f,0f)
                for (i in 0..48) {
                    val angle = i*2f*PI.toFloat()/48
                    val px = x+cos(angle)*2.8f
                    val pz = z+sin(angle)*2.8f
                    glVertex3f(px,Terrain.walkingHeight(px,pz)+0.035f,pz)
                }
                glEnd()
            }
            for (building in game.shared.WorldCollision.Building.entries) for (side in listOf(-1f,1f))
                glow(building.x+side*1.68f,2.43f,39.38f,0.55f,brightness*0.55f)
            glBegin(GL_QUADS)
            glColor4f(1f,0.53f,0.16f,brightness*0.46f)
            for (building in game.shared.WorldCollision.Building.entries) for (side in listOf(-1f,1f))
                for (i in 0..2) for (j in 0..2) {
                    val left = building.x+side*2.65f+(i-1)*0.57f-0.25f
                    val bottom = 0.85f+j*0.69f
                    glVertex3f(left,bottom,39.68f)
                    glVertex3f(left+0.5f,bottom,39.68f)
                    glVertex3f(left+0.5f,bottom+0.62f,39.68f)
                    glVertex3f(left,bottom+0.62f,39.68f)
                }
            glEnd()
        }
        glPopAttrib()
    }
}
