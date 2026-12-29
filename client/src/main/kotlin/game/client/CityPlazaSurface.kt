package game.client

import game.shared.CityPlaces
import game.shared.CityTerrain
import org.lwjgl.opengl.GL11.*
import kotlin.math.*

/** Stone forecourts in front of civic buildings. Streets are drawn over these. */
internal object CityPlazaSurface {
    private val civicKinds=setOf(CityPlaces.Kind.TOWN_HALL,CityPlaces.Kind.OFFICE,
        CityPlaces.Kind.CATHEDRAL,CityPlaces.Kind.CHURCH,CityPlaces.Kind.FISH)
    private fun contains(p: CityPlaces.Place,x: Float,z: Float): Boolean {
        val dx=x-p.door.x
        val dz=z-p.door.z
        val forward=dx*p.nx+dz*p.nz
        val side=dx*p.nz-dz*p.nx
        val width=if (p.kind==CityPlaces.Kind.TOWN_HALL) 22f else 13f
        return forward in 0f..16f && abs(side)<width
    }
    fun contains(x: Float,z: Float) = CityPlaces.all.any { it.kind in civicKinds && contains(it,x,z) }

    fun draw(key: CityKey) {
        val places=CityPlaces.all.filter { it.kind in civicKinds &&
            abs(CityKey.at(it.door.x,it.door.z).x-key.x)<=1 &&
            abs(CityKey.at(it.door.x,it.door.z).z-key.z)<=1 }
        if (places.isEmpty()) return
        val x0=key.x*64f
        val z0=key.z*64f
        val heights=Array(33) { z -> FloatArray(33) { x -> CityTerrain.height(x0+x*2,z0+z*2) } }
        fun height(x: Float,z: Float): Float {
            val gx=((x-x0)/2).coerceIn(0f,32f)
            val gz=((z-z0)/2).coerceIn(0f,32f)
            val ix=floor(gx).toInt().coerceAtMost(31)
            val iz=floor(gz).toInt().coerceAtMost(31)
            val u=gx-ix
            val v=gz-iz
            val a=heights[iz][ix]
            val b=heights[iz][ix+1]
            val c=heights[iz+1][ix]
            return if (u+v<=1) a+(b-a)*u+(c-a)*v else {
                val d=heights[iz+1][ix+1]
                d+(c-d)*(1-u)+(b-d)*(1-v)
            }
        }
        fun quad(x: Float,z: Float,w: Float,lift: Float) {
            for ((px,pz) in listOf(x to z,x to z+w,x+w to z+w,x+w to z))
                glVertex3f(px,height(px,pz)+lift,pz)
        }
        glBegin(GL_QUADS)
        for (iz in 0..63) for (ix in 0..63) {
            val x=key.x*64f+ix
            val z=key.z*64f+iz
            if (places.none { contains(it,x+.5f,z+.5f) }) continue
            if (CityTerrain.isWater(x+.5f,z+.5f)) continue
            glColor3f(.32f,.30f,.26f)
            quad(x,z,1f,.035f)
            val shade=Math.floorMod((key.x*64+ix)*31+(key.z*64+iz)*17,13)/13f
            glColor3f(.42f+shade*.05f,.40f+shade*.045f,.35f+shade*.04f)
            quad(x+.015f,z+.015f,.47f,.052f)
            quad(x+.515f,z+.015f,.47f,.052f)
            quad(x+.015f,z+.515f,.47f,.052f)
            quad(x+.515f,z+.515f,.47f,.052f)
        }
        glEnd()
    }
}
