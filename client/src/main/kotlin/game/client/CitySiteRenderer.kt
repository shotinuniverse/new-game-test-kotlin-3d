package game.client

import game.shared.CitySites
import game.shared.Laboratory
import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import kotlin.math.PI

internal class CitySiteRenderer {
    private val merchant = Merchant()

    fun draw(camera: Vector3f, laboratory: Int = Laboratory.UNSTARTED) {
        for (site in CitySites.all) {
            val dx = camera.x-site.worldX
            val dz = camera.z-site.worldZ
            if (dx*dx+dz*dz > 190f*190f) continue
            glPushMatrix()
            glTranslatef(site.worldX,site.baseY,site.worldZ)
            glRotatef((-site.angle*180f/PI).toFloat(),0f,1f,0f)
            glTranslatef(-site.building.x,0f,-44f)
            TownRenderer.drawSite(site.building)
            when (site) {
                CitySites.shop -> merchant.draw(camera)
                CitySites.lab -> LaboratoryRenderer.draw(laboratory)
            }
            glPopMatrix()
        }
    }
}
