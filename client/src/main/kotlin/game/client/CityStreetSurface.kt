package game.client

import game.shared.CityPoint
import game.shared.CityStreets
import game.shared.CityTerrain
import game.shared.CityBuildings
import org.lwjgl.opengl.GL11.*
import kotlin.math.*

/** Street and yard surfaces follow the surveyed block boundaries. */
internal object CityStreetSurface {
    private data class Segment(
        val a: CityPoint, val b: CityPoint, val width: Float, val primary: Boolean, val yard: Boolean,
        val street: Int
    ) {
        fun distance(x: Float,z: Float): Float {
            val dx=b.x-a.x
            val dz=b.z-a.z
            val t=(((x-a.x)*dx+(z-a.z)*dz)/(dx*dx+dz*dz).coerceAtLeast(.001f)).coerceIn(0f,1f)
            return hypot(x-a.x-dx*t,z-a.z-dz*t)
        }
    }
    private val segments by lazy {
        buildList {
            for ((id,street) in CityStreets.streets.withIndex()) for ((a,b) in street.points.zipWithNext())
                add(Segment(a,b,street.halfWidth,street.primary,false,id))
            for ((id,path) in CityStreets.yards.withIndex()) for ((a,b) in path.zipWithNext())
                add(Segment(a,b,.65f,false,true,CityStreets.streets.size+id))
        }
    }
    private data class Sample(val x: Float,val z: Float,val d: Float,val e: Float=0f)

    private fun smoothMin(a: Float,b: Float,radius: Float): Float {
        val h=(.5f+.5f*(b-a)/radius).coerceIn(0f,1f)
        return b+(a-b)*h-radius*h*(1f-h)
    }

    private fun clip(input: List<Sample>, second: Boolean): List<Sample> {
        if (input.isEmpty()) return input
        val output=ArrayList<Sample>(6)
        fun value(p: Sample) = if (second) p.e else p.d
        var prev=input.last()
        for (cur in input) {
            val a=value(prev)
            val b=value(cur)
            if ((a<=0f)!=(b<=0f)) {
                val t=a/(a-b)
                output.add(Sample(prev.x+(cur.x-prev.x)*t,prev.z+(cur.z-prev.z)*t,
                    prev.d+(cur.d-prev.d)*t,prev.e+(cur.e-prev.e)*t))
            }
            if (b<=0f) output.add(cur)
            prev=cur
        }
        return output
    }

    private fun band(a: Sample,b: Sample,c: Sample,vertex: (Float,Float)->Unit) {
        val points=clip(clip(listOf(a,b,c),false),true)
        for (i in 1 until points.lastIndex) {
            vertex(points[0].x,points[0].z)
            vertex(points[i].x,points[i].z)
            vertex(points[i+1].x,points[i+1].z)
        }
    }

    // Clip a triangle against the zero contour of a sampled distance field.
    private fun clipped(a: Sample,b: Sample,c: Sample,vertex: (Float,Float)->Unit) {
        val input=listOf(a,b,c)
        if (input.all { it.d>0f }) return
        val output=ArrayList<Sample>(4)
        var prev=c
        for (cur in input) {
            if ((prev.d<=0f)!=(cur.d<=0f)) {
                val t=prev.d/(prev.d-cur.d)
                output.add(Sample(prev.x+(cur.x-prev.x)*t,prev.z+(cur.z-prev.z)*t,0f))
            }
            if (cur.d<=0f) output.add(cur)
            prev=cur
        }
        for (i in 1 until output.lastIndex) {
            vertex(output[0].x,output[0].z)
            vertex(output[i].x,output[i].z)
            vertex(output[i+1].x,output[i+1].z)
        }
    }

    fun draw(key: CityKey) {
        val x0=key.x*64f
        val z0=key.z*64f
        val nearby=segments.filter { s ->
            val r=s.width+3f
            max(s.a.x,s.b.x)+r>=x0 && min(s.a.x,s.b.x)-r<=x0+64 &&
                max(s.a.z,s.b.z)+r>=z0 && min(s.a.z,s.b.z)-r<=z0+64
        }
        if (nearby.isEmpty()) return
        val buckets=Array(64) { mutableListOf<Segment>() }
        for (s in nearby) for (bz in 0..7) for (bx in 0..7) {
            val x=x0+(bx+.5f)*8f
            val z=z0+(bz+.5f)*8f
            if (s.distance(x,z)<=s.width+9f) buckets[bz*8+bx].add(s)
        }
        val groups=Array(64) { buckets[it].groupBy { s -> s.street }.values.toList() }
        val heights=Array(33) { z -> FloatArray(33) { x -> CityTerrain.height(x0+x*2,z0+z*2) } }
        fun vertex(x: Float,z: Float,lift: Float) {
            val gx=((x-x0)/2f).coerceIn(0f,32f)
            val gz=((z-z0)/2f).coerceIn(0f,32f)
            val ix=floor(gx).toInt().coerceAtMost(31)
            val iz=floor(gz).toInt().coerceAtMost(31)
            val u=gx-ix
            val v=gz-iz
            val a=heights[iz][ix]
            val b=heights[iz][ix+1]
            val c=heights[iz+1][ix]
            val d=heights[iz+1][ix+1]
            val h=if (u+v<=1f) a+(b-a)*u+(c-a)*v else d+(c-d)*(1f-u)+(b-d)*(1f-v)
            glVertex3f(x,h+lift,z)
        }
        glBegin(GL_TRIANGLES)
        for (iz in 0..63) for (ix in 0..63) {
            val candidates=buckets[(iz/8)*8+ix/8]
            if (candidates.isEmpty()) continue
            val x=x0+ix
            val z=z0+iz
            val mx=x+.5f
            val mz=z+.5f
            if (CityTerrain.isWater(mx,mz) ||
                CityTerrain.bridges.any { it.edgeDistance(mx,mz)<1f }) continue
            var nearest: Segment?=null
            var best=Float.MAX_VALUE
            for (s in candidates) {
                val d=s.distance(mx,mz)-s.width
                if (d<best) { best=d; nearest=s }
            }
            if (best>1f) continue
            fun classField(px: Float,pz: Float,inner: Boolean,yard: Boolean,primary: Boolean): Float {
                var result=1000f
                for (group in groups[(iz/8)*8+ix/8]) {
                    val first=group.first()
                    if (first.yard!=yard || (!yard && first.primary!=primary)) continue
                    var distance=1000f
                    for (s in group) {
                        val width=if (!inner || s.yard) s.width else s.width*(if (s.primary) .70f else .77f)
                        distance=min(distance,s.distance(px,pz)-width)
                    }
                    result=if (yard || result==1000f) min(result,distance)
                        else smoothMin(result,distance,if (inner) 2.4f else .8f)
                }
                return result
            }
            fun field(px: Float,pz: Float,inner: Boolean,yard: Boolean): Float {
                if (yard) return classField(px,pz,inner,true,false)
                val main=classField(px,pz,inner,false,true)
                var side=classField(px,pz,inner,false,false)
                // Only the side street flares as it approaches the main carriageway.
                if (inner && main<4f && side<5f) {
                    val t=(abs(main)/4f).coerceIn(0f,1f)
                    side-=1.1f*(1f-t*t*(3f-2f*t))
                }
                return min(main,side)
            }
            fun polygon(xa: Float,za: Float,xb: Float,zb: Float,inner: Boolean,lift: Float,yard: Boolean=false) {
                val a=Sample(xa,za,field(xa,za,inner,yard))
                val b=Sample(xa,zb,field(xa,zb,inner,yard))
                val c=Sample(xb,za,field(xb,za,inner,yard))
                val d=Sample(xb,zb,field(xb,zb,inner,yard))
                clipped(a,b,c) { px,pz -> vertex(px,pz,lift) }
                clipped(c,b,d) { px,pz -> vertex(px,pz,lift) }
            }
            val s=nearest ?: continue
            if (s.yard && (CityBuildings.blocked(mx,mz,.1f) || CityPlazaSurface.contains(mx,mz))) continue
            if (s.yard) {
                glColor3f(.43f,.36f,.26f)
                polygon(x,z,x+1,z+1,false,.065f,true)
                continue
            }
            glColor3f(.46f,.43f,.37f)
            polygon(x,z,x+1,z+1,false,.075f)
            // The sidewalk occupies only the strip between the outer edge and the carriageway.
            // Lower it near a second street to form a gentle ramp at the junction.
            fun rampHeight(px: Float,pz: Float): Float {
                var first=Float.MAX_VALUE
                var second=Float.MAX_VALUE
                for (group in groups[(iz/8)*8+ix/8]) {
                    if (group.first().yard) continue
                    var d=Float.MAX_VALUE
                    for (part in group) d=min(d,part.distance(px,pz)-part.width)
                    if (d<first) { second=first; first=d } else second=min(second,d)
                }
                val t=(second/2.5f).coerceIn(0f,1f)
                return .115f+.045f*t*t*(3f-2f*t)
            }
            fun sidewalk(a: Sample,b: Sample,c: Sample) {
                band(a,b,c) { px,pz -> vertex(px,pz,rampHeight(px,pz)) }
                // A short vertical curb face follows the edge of the carriageway.
                val points=listOf(a,b,c)
                val edge=ArrayList<Sample>(2)
                for (i in 0..2) {
                    val p=points[i]
                    val q=points[(i+1)%3]
                    if ((p.e<=0f)!=(q.e<=0f)) {
                        val t=p.e/(p.e-q.e)
                        edge.add(Sample(p.x+(q.x-p.x)*t,p.z+(q.z-p.z)*t,p.d+(q.d-p.d)*t))
                    }
                }
                if (edge.size==2 && edge.all { it.d<=0f }) {
                    val p=edge[0]
                    val q=edge[1]
                    vertex(p.x,p.z,.10f); vertex(q.x,q.z,.10f); vertex(q.x,q.z,rampHeight(q.x,q.z))
                    vertex(p.x,p.z,.10f); vertex(q.x,q.z,rampHeight(q.x,q.z)); vertex(p.x,p.z,rampHeight(p.x,p.z))
                }
            }
            fun sidewalkPoint(px: Float,pz: Float) =
                Sample(px,pz,field(px,pz,false,false),-field(px,pz,true,false))
            val sa=sidewalkPoint(x,z)
            val sb=sidewalkPoint(x,z+1)
            val sc=sidewalkPoint(x+1,z)
            val sd=sidewalkPoint(x+1,z+1)
            sidewalk(sa,sb,sc)
            sidewalk(sc,sb,sd)
            glColor3f(.25f,.23f,.20f)
            polygon(x,z,x+1,z+1,true,.10f)
            fun tilePoint(px: Float,pz: Float,primary: Boolean): Sample {
                val main=classField(px,pz,true,false,true)
                return Sample(px,pz,field(px,pz,true,false),if (primary) main else -main)
            }
            fun tile(xa: Float,za: Float,xb: Float,zb: Float,primary: Boolean) {
                val a=tilePoint(xa,za,primary)
                val b=tilePoint(xa,zb,primary)
                val c=tilePoint(xb,za,primary)
                val d=tilePoint(xb,zb,primary)
                band(a,b,c) { px,pz -> vertex(px,pz,.13f) }
                band(c,b,d) { px,pz -> vertex(px,pz,.13f) }
            }
            for (row in 0..1) for (col in 0..1) {
                val u=x+col*.5f+.012f
                val v=z+row*.5f+.012f
                val shade=Math.floorMod((ix+key.x*64)*31+(iz+key.z*64)*17+row*3+col,17)/17f
                glColor3f(.34f+shade*.07f,.33f+shade*.06f,.30f+shade*.05f)
                tile(u,v,u+.476f,v+.476f,false)
                glColor3f(.38f+shade*.08f,.26f+shade*.06f,.17f+shade*.04f)
                tile(u,v,u+.476f,v+.476f,true)
            }
        }
        glEnd()
    }
}
