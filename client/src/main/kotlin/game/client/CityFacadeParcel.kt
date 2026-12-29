package game.client

import com.google.gson.Gson
import game.shared.CityTerrain
import kotlin.math.*

/** The survey is independent of rendering and collision. Coordinates are in perimeter order. */
internal data class CityFacadeParcel(
    val q: Array<FloatArray>, val h: Float, val wood: Boolean, val front: Int,
    val exposed: IntArray, val open: IntArray, val id: Int
) {
    companion object {
        private val gson=Gson()
        fun read(key: CityKey): List<CityFacadeParcel> {
            val stream=CityFacadeParcel::class.java.getResourceAsStream("/city-facades/${key.x}_${key.z}.json")
                ?: return emptyList()
            return stream.bufferedReader().use { gson.fromJson(it,Array<CityFacadeParcel>::class.java).toList() }
        }
    }
    val x get() = q.sumOf { it[0].toDouble() }.toFloat()/4
    val z get() = q.sumOf { it[1].toDouble() }.toFloat()/4
    fun matches(piece: CityPiece): Boolean {
        if (abs(piece.h-h) > .025f || piece.points[0][1] > .03f) return false
        val px=(0..3).sumOf { piece.points[it][0].toDouble() }.toFloat()/4
        val pz=(0..3).sumOf { piece.points[it][2].toDouble() }.toFloat()/4
        return hypot(px-x,pz-z) < .05f
    }
    private fun distance(a: Int,b: Int) = hypot(q[a][0]-q[b][0],q[a][1]-q[b][1])
    fun plot(): CityFacade.Plot? {
        val f=front
        val w=(distance(f,(f+1)%4)+distance((f+3)%4,(f+2)%4))/2
        val d=(distance(f,(f+3)%4)+distance((f+1)%4,(f+2)%4))/2
        if (w < 4f || d < 3f || h !in 3f..15f) return null
        val sides=buildSet {
            if (f in this@CityFacadeParcel.exposed) add(CityFacade.Side.FRONT)
            if ((f+2)%4 in this@CityFacadeParcel.exposed) add(CityFacade.Side.BACK)
            if ((f+3)%4 in this@CityFacadeParcel.exposed) add(CityFacade.Side.LEFT)
            if ((f+1)%4 in this@CityFacadeParcel.exposed) add(CityFacade.Side.RIGHT)
        }
        val clearance=mapOf(
            CityFacade.Side.FRONT to open[f],
            CityFacade.Side.BACK to Integer.reverse(open[(f+2)%4]),
            CityFacade.Side.LEFT to Integer.reverse(open[(f+3)%4]),
            CityFacade.Side.RIGHT to open[(f+1)%4]
        )
        val n=Math.floorMod(id,8)
        val industrial=!wood && (hypot(x+240f,z+215f) < 135f || hypot(x-920f,z+90f) < 115f)
        val style=when {
            industrial -> CityFacade.Style.FACTORY
            wood -> if (n%3 == 0) CityFacade.Style.WING else CityFacade.Style.WOOD
            sides.size >= 3 -> CityFacade.Style.CORNER
            hypot(x,z) < 160f && n == 0 -> CityFacade.Style.SHOP
            else -> CityFacade.Style.STONE
        }
        val treatment=when {
            industrial -> CityFacade.Treatment.INDUSTRIAL
            wood -> CityFacade.Treatment.PROVINCIAL
            n == 0 -> CityFacade.Treatment.MERCHANT
            n <= 2 -> CityFacade.Treatment.CLASSICISM
            n == 3 -> CityFacade.Treatment.CAPITAL
            n == 4 -> CityFacade.Treatment.COURTYARD
            else -> CityFacade.Treatment.STANDARD
        }
        // A solid survey footprint cannot support a traversable gateway.
        val variant=listOf(CityFacade.Variant.CLASSIC,CityFacade.Variant.ARCADE,CityFacade.Variant.BALCONY,
            CityFacade.Variant.MANSARD,CityFacade.Variant.BRICK,CityFacade.Variant.RUSTIC,
            CityFacade.Variant.GABLE,CityFacade.Variant.SHUTTERS)[n]
        return CityFacade.Plot(id,w,d,if (h >= 8.3f) 3 else 2,style,sides,variant,treatment,clearance)
    }

    /** Bends local modules to the four surveyed corners without moving the collision footprint. */
    fun append(plot: CityFacade.Plot, model: CityFacade.Model, out: CityFacadeVertices) {
        val fl=q[front]; val fr=q[(front+1)%4]
        val bl=q[(front+3)%4]; val br=q[(front+2)%4]
        val ground=CityTerrain.height(x,z).coerceAtLeast(0f)
        val sy=h/(.62f+plot.floors*3.05f)
        fun world(p: CityFacade.Point): FloatArray {
            var u=p.x/plot.width+.5f
            var v=p.z/plot.depth+.5f
            if (CityFacade.Side.LEFT !in plot.exposed) u=max(0f,u)
            if (CityFacade.Side.RIGHT !in plot.exposed) u=min(1f,u)
            if (CityFacade.Side.FRONT !in plot.exposed) v=max(0f,v)
            if (CityFacade.Side.BACK !in plot.exposed) v=min(1f,v)
            fun clear(side: CityFacade.Side, t: Float, length: Float): Boolean =
                plot.allows(side,(t.coerceIn(.001f,.999f)-.5f)*length,length,0f)
            if (u < 0f && !clear(CityFacade.Side.LEFT,v,plot.depth)) u=0f
            if (u > 1f && !clear(CityFacade.Side.RIGHT,v,plot.depth)) u=1f
            if (v < 0f && !clear(CityFacade.Side.FRONT,u,plot.width)) v=0f
            if (v > 1f && !clear(CityFacade.Side.BACK,u,plot.width)) v=1f
            val ax=fl[0]+(fr[0]-fl[0])*u; val az=fl[1]+(fr[1]-fl[1])*u
            val bx=bl[0]+(br[0]-bl[0])*u; val bz=bl[1]+(br[1]-bl[1])*u
            return floatArrayOf(ax+(bx-ax)*v,ground+p.y*sy,az+(bz-az)*v)
        }
        for (face in model.faces) {
            val points=face.points.map(::world)
            val a=points[0]; val b=points[1]; val c=points[2]
            val ux=b[0]-a[0]; val uy=b[1]-a[1]; val uz=b[2]-a[2]
            val vx=c[0]-a[0]; val vy=c[1]-a[1]; val vz=c[2]-a[2]
            val nx=uy*vz-uz*vy; val ny=uz*vx-ux*vz; val nz=ux*vy-uy*vx
            val len=sqrt(nx*nx+ny*ny+nz*nz).coerceAtLeast(.001f)
            val shade=(.72f+.24f*abs(ny)/len+.10f*abs(nx)/len).coerceAtMost(1f)
            out.vertex(a,face.color,shade); out.vertex(b,face.color,shade); out.vertex(c,face.color,shade)
            if (points.size == 4) {
                out.vertex(a,face.color,shade); out.vertex(c,face.color,shade); out.vertex(points[3],face.color,shade)
            }
        }
    }
}

/** Packed position and colour triangles, released as soon as the GL list is compiled. */
internal class CityFacadeVertices {
    private var data=FloatArray(4096)
    private var size=0
    fun vertex(p: FloatArray,c: Int,s: Float) {
        if (size+6 > data.size) data=data.copyOf(data.size*2)
        data[size++]=(c shr 16 and 255)*s/255f
        data[size++]=(c shr 8 and 255)*s/255f
        data[size++]=(c and 255)*s/255f
        data[size++]=p[0]; data[size++]=p[1]; data[size++]=p[2]
    }
    fun finish() = data.copyOf(size)
}
