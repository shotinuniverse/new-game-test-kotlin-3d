package game.shared

import kotlin.math.*

/** Deterministic exterior furniture shared by movement and rendering. */
object CityDecor {
    const val VERSION=1
    enum class Kind(val radius: Float,val spacing: Float) {
        LAMP(.22f,.45f), TREE(.48f,1.25f), BENCH(.85f,1.15f), WELL(1.05f,1.4f),
        FOUNTAIN(2.2f,2.8f), STALL(1.25f,1.7f), BANNER(.22f,.5f), NOTICE(.55f,.8f),
        WOODPILE(.9f,1.2f), CLOTHES(1.5f,1.7f), COOP(.9f,1.3f), FENCE(.9f,1.1f), HITCH(.85f,1f), DOGHOUSE(.9f,1.3f)
    }
    data class Prop(val id: Int,val kind: Kind,val x: Float,val z: Float,val angle: Float)
    private data class Edge(val a: CityPoint,val b: CityPoint,val width: Float,val carriage: Float) {
        fun distance(x: Float,z: Float): Float {
            val dx=b.x-a.x
            val dz=b.z-a.z
            val t=(((x-a.x)*dx+(z-a.z)*dz)/(dx*dx+dz*dz).coerceAtLeast(.001f)).coerceIn(0f,1f)
            return hypot(x-a.x-dx*t,z-a.z-dz*t)
        }
    }
    private fun cell(v: Float) = floor(v/8f).toInt()
    private val layout: Map<Pair<Int,Int>,List<Prop>> by lazy {
        val roads=mutableMapOf<Pair<Int,Int>,MutableList<Edge>>()
        fun register(a: CityPoint,b: CityPoint,width: Float,carriage: Float) {
            val edge=Edge(a,b,width,carriage)
            for (z in cell(min(a.z,b.z)-width-4)..cell(max(a.z,b.z)+width+4))
                for (x in cell(min(a.x,b.x)-width-4)..cell(max(a.x,b.x)+width+4))
                    roads.getOrPut(x to z) { mutableListOf() }.add(edge)
        }
        for (s in CityStreets.streets) for ((a,b) in s.points.zipWithNext())
            register(a,b,s.halfWidth,s.halfWidth*(if (s.primary) .70f else .77f))
        for (p in CityStreets.yards) for ((a,b) in p.zipWithNext()) register(a,b,.65f,.65f)
        val result=mutableMapOf<Pair<Int,Int>,MutableList<Prop>>()
        val places=CityPlaces.all
        var id=0
        fun add(kind: Kind,x: Float,z: Float,angle: Float): Boolean {
            if (!x.isFinite() || !z.isFinite() || !CityBuildings.canStand(x,z,kind.radius+.15f)) return false
            if (CitySites.all.any { hypot(it.worldX-x,it.worldZ-z)<18f+kind.spacing }) return false
            if (places.any { listOf(it.door,it.work,it.waiting,it.delivery).any { p ->
                hypot(p.x-x,p.z-z)<kind.spacing+1f
            } }) return false
            // Keep the approach to each entrance visible and walkable.
            if (places.any {
                val dx=x-it.door.x
                val dz=z-it.door.z
                val forward=dx*it.nx+dz*it.nz
                val side=dx*it.nz-dz*it.nx
                forward in 0f..6f && abs(side)<1.2f+kind.radius
            }) return false
            val key=cell(x) to cell(z)
            val onSidewalk=kind==Kind.LAMP || kind==Kind.TREE || kind==Kind.BANNER
            if (roads[key].orEmpty().any {
                it.distance(x,z)<(if (onSidewalk) it.carriage else it.width)+kind.radius+.05f
            }) return false
            for (cz in key.second-1..key.second+1) for (cx in key.first-1..key.first+1)
                if (result[cx to cz].orEmpty().any {
                    hypot(it.x-x,it.z-z)<it.kind.spacing+kind.spacing
                }) return false
            result.getOrPut(key) { mutableListOf() }.add(Prop(id++,kind,x,z,angle))
            return true
        }
        // Civic and market furniture takes precedence over the regular street rhythm.
        for (place in places) {
            val kinds=when (place.kind) {
                CityPlaces.Kind.TOWN_HALL, CityPlaces.Kind.CATHEDRAL -> listOf(Kind.FOUNTAIN,Kind.BENCH,Kind.BANNER,Kind.NOTICE)
                CityPlaces.Kind.OFFICE, CityPlaces.Kind.ACADEMY, CityPlaces.Kind.CHURCH -> listOf(Kind.BANNER,Kind.BENCH,Kind.NOTICE)
                CityPlaces.Kind.BAKERY, CityPlaces.Kind.FISH, CityPlaces.Kind.CLOTH, CityPlaces.Kind.HOUSEWARES ->
                    listOf(Kind.STALL,Kind.STALL,Kind.NOTICE)
                CityPlaces.Kind.FORGE, CityPlaces.Kind.ARMOURER, CityPlaces.Kind.ARMS ->
                    listOf(Kind.WOODPILE,Kind.HITCH,Kind.BANNER)
                else -> listOf(Kind.HITCH,Kind.BENCH,Kind.BANNER)
            }
            val tx=place.nz
            val tz=-place.nx
            val angle=atan2(place.nx,place.nz)
            for ((i,kind) in kinds.withIndex()) {
                search@ for (out in 0..8) for (side in 0..8) for (sign in listOf(-1f,1f)) {
                    val forward=4f+out*1.8f
                    val lateral=sign*(2.5f+i*2f+side*1.3f)
                    val x=place.door.x+place.nx*forward+tx*lateral
                    val z=place.door.z+place.nz*forward+tz*lateral
                    if (add(kind,x,z,angle)) break@search
                }
            }
        }
        for ((i,street) in CityStreets.streets.withIndex()) {
            var travelled=0f
            val spacing=if (street.primary) 24f else 43f
            var next=8f+Math.floorMod(i*17,13)
            var ordinal=0
            for ((a,b) in street.points.zipWithNext()) {
                val length=hypot(b.x-a.x,b.z-a.z)
                if (length<.01f) continue
                val ux=(b.x-a.x)/length
                val uz=(b.z-a.z)/length
                while (next<=travelled+length) {
                    val t=(next-travelled)/length
                    val x=a.x+(b.x-a.x)*t
                    val z=a.z+(b.z-a.z)*t
                    val side=if ((ordinal+i) and 1==0) 1f else -1f
                    val nx=-uz*side
                    val nz=ux*side
                    val angle=atan2(nx,nz)
                    fun at(kind: Kind,extra: Float,along: Float=0f) {
                        val offset=if (kind==Kind.LAMP || kind==Kind.TREE)
                            street.halfWidth*.92f else street.halfWidth+kind.radius+extra
                        add(kind,x+nx*offset+ux*along,z+nz*offset+uz*along,angle)
                    }
                    at(Kind.LAMP,.2f)
                    if (street.primary) at(Kind.TREE,.65f,spacing*.48f)
                    if (street.primary && ordinal%2==1) at(Kind.BENCH,.5f,spacing*.72f)
                    ordinal++
                    next+=spacing
                }
                travelled+=length
            }
        }
        for ((i,path) in CityStreets.yards.withIndex()) {
            val end=path.last()
            if (places.any { it.kind in setOf(CityPlaces.Kind.TOWN_HALL,CityPlaces.Kind.CATHEDRAL,
                    CityPlaces.Kind.OFFICE,CityPlaces.Kind.CHURCH) && hypot(it.door.x-end.x,it.door.z-end.z)<24f }) continue
            val kind=listOf(Kind.WELL,Kind.WOODPILE,Kind.CLOTHES,Kind.COOP,Kind.FENCE,Kind.DOGHOUSE)[i%6]
            val center=CityPoint(path.map { it.x }.average().toFloat(),path.map { it.z }.average().toFloat())
            val anchor=if (kind==Kind.WELL) center else end
            val well=kind==Kind.WELL
            search@ for (r in 2..(if (well) 10 else 6)) for (a in 0 until (if (well) 16 else 8)) {
                val angle=a*PI.toFloat()/(if (well) 8 else 4)
                if (add(kind,anchor.x+cos(angle)*r,anchor.z+sin(angle)*r,angle)) break@search
            }
        }
        result
    }
    fun inChunk(x: Int,z: Int): List<Prop> = buildList {
        for (cz in z*8 until z*8+8) for (cx in x*8 until x*8+8)
            addAll(layout[cx to cz].orEmpty())
    }
    fun blocked(x: Float,z: Float,radius: Float): Boolean {
        val cx=cell(x)
        val cz=cell(z)
        for (j in cz-1..cz+1) for (i in cx-1..cx+1)
            if (layout[i to j].orEmpty().any { hypot(it.x-x,it.z-z)<it.kind.radius+radius }) return true
        return false
    }
    fun canStand(x: Float,z: Float,radius: Float = .3f) =
        CityBuildings.canStand(x,z,radius) && !blocked(x,z,radius)
}
