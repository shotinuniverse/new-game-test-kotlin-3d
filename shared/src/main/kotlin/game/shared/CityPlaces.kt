package game.shared

import com.google.gson.Gson
import kotlin.math.*

/** Exterior destinations. New places are scenery until a service is explicitly connected. */
object CityPlaces {
    enum class Kind(val label: String,val opens: Int,val closes: Int) {
        TOWN_HALL("Ратуша",8,18), OFFICE("Управа",8,18),
        CATHEDRAL("Собор",5,21), CHURCH("Приход",6,20), ACADEMY("Академия",8,19),
        BAKERY("Пекарня",5,19), FISH("Рыбный ряд",6,17), CLOTH("Ткани",8,19),
        HOUSEWARES("Утварь",8,18), FORGE("Кузница",7,18),
        ARMOURER("Бронная мастерская",8,18), ARMS("Оружейная",8,18), STORE("Лавка",8,20),
        SALOON("Салон",15,23), TAVERN("Кабак",12,24), BROTHEL("Гостевой дом",17,24)
    }
    data class Place(
        val id: Int,val kind: Kind,val door: CityPoint,val work: CityPoint,
        val waiting: CityPoint,val delivery: CityPoint,val nx: Float,val nz: Float,
        val center: CityPoint,val height: Float
    ) {
        val decorationOnly get() = true
    }
    private data class Parcel(
        val q: Array<FloatArray>,val front: Int,val exposed: IntArray,val open: IntArray,val id: Int,val h: Float
    )
    private val gson=Gson()
    private fun read(x: Int,z: Int): List<Parcel> {
        val stream=javaClass.getResourceAsStream("/city-facades/${x}_${z}.json") ?: return emptyList()
        return stream.bufferedReader().use { gson.fromJson(it,Array<Parcel>::class.java).toList() }
    }
    /** Find an exterior doorway of a residential parcel near a courtyard. */
    fun residentialDoors(anchors: List<CityPoint>): List<CityPoint> {
        val cache=mutableMapOf<Pair<Int,Int>,List<Parcel>>()
        val commercial=all.mapTo(hashSetOf()) { it.id }
        return anchors.mapNotNull { anchor ->
            var best: CityPoint?=null
            var distance=30f
            val cx=floor(anchor.x/64).toInt()
            val cz=floor(anchor.z/64).toInt()
            for (z in cz-1..cz+1) for (x in cx-1..cx+1)
                for (p in cache.getOrPut(x to z) { read(x,z) }) {
                    if (p.id in commercial || p.front !in p.exposed) continue
                    val a=p.q[p.front]
                    val b=p.q[(p.front+1)%4]
                    val length=hypot(b[0]-a[0],b[1]-a[1])
                    if (length<3f) continue
                    val ux=(b[0]-a[0])/length
                    val uz=(b[1]-a[1])/length
                    var nx=-uz
                    var nz=ux
                    val mx=(a[0]+b[0])/2
                    val mz=(a[1]+b[1])/2
                    if (nx*(p.q.sumOf { it[0].toDouble() }.toFloat()/4-mx)+
                        nz*(p.q.sumOf { it[1].toDouble() }.toFloat()/4-mz)>0) { nx=-nx; nz=-nz }
                    for (bay in 1..30) {
                        if ((p.open[p.front] ushr bay) and 1 == 0) continue
                        val u=(bay+.5f)/32f-.5f
                        val point=CityPoint(mx+ux*u*length+nx*.7f,mz+uz*u*length+nz*.7f)
                        val d=hypot(point.x-anchor.x,point.z-anchor.z)
                        if (d<distance && CityDecor.canStand(point.x,point.z)) {
                            distance=d
                            best=point
                        }
                    }
                }
            best
        }
    }
    private fun map(x: Float,z: Float) = CityPoint((x-1900f)*200f/366f,(z-893f)*200f/366f)
    private data class Request(val kind: Kind,val anchor: CityPoint)
    private val requests by lazy {
        listOf(
            Request(Kind.TOWN_HALL,map(1900f,817f)), Request(Kind.OFFICE,map(2077f,217f)),
            Request(Kind.CATHEDRAL,map(2010f,1966f)), Request(Kind.CHURCH,map(1456f,502f)),
            Request(Kind.ACADEMY,map(2232f,224f)), Request(Kind.BAKERY,map(1859f,875f)),
            Request(Kind.FISH,map(1885f,895f)), Request(Kind.CLOTH,map(1910f,900f)),
            Request(Kind.HOUSEWARES,map(1935f,900f)), Request(Kind.FORGE,map(1465f,579f)),
            Request(Kind.ARMOURER,map(1485f,585f)), Request(Kind.ARMS,map(1505f,590f)),
            Request(Kind.STORE,map(2330f,1104f)), Request(Kind.SALOON,map(2440f,1150f)),
            Request(Kind.TAVERN,map(2550f,1180f)), Request(Kind.BROTHEL,map(2640f,1210f))
        )
    }
    val all: List<Place> by lazy {
        val used=mutableSetOf<Int>()
        val cache=mutableMapOf<Pair<Int,Int>,List<Parcel>>()
        buildList {
            for ((kind,anchor) in requests) {
                // The original map has dedicated civic and church footprints.
                val monument=when (kind) {
                    Kind.TOWN_HALL -> floatArrayOf(1900f,817f,13f,10f)
                    Kind.OFFICE -> floatArrayOf(2077f,178f,10f,10f)
                    Kind.CATHEDRAL -> floatArrayOf(2010f,1966f,41f,12f)
                    Kind.CHURCH -> floatArrayOf(1456f,502f,27.5f,9f)
                    else -> null
                }
                if (monument!=null) {
                    val center=map(monument[0],monument[1])
                    val wall=map(monument[0],monument[1]+monument[2])
                    val door=CityPoint(wall.x,wall.z+.7f)
                    val work=CityPoint(wall.x,wall.z+1.4f)
                    val wait=CityPoint(wall.x+1f,wall.z+1.8f)
                    val delivery=CityPoint(wall.x-1f,wall.z+2.5f)
                    if (listOf(door,work,wait,delivery).all { CityBuildings.canStand(it.x,it.z,.3f) }) {
                        val id=Int.MIN_VALUE+kind.ordinal
                        add(Place(id,kind,door,work,wait,delivery,0f,1f,center,monument[3]))
                        used.add(id)
                        continue
                    }
                }
                val cx=floor(anchor.x/64).toInt()
                val cz=floor(anchor.z/64).toInt()
                var best: Place?=null
                var score=Float.MAX_VALUE
                for (z in cz-2..cz+2) for (x in cx-2..cx+2) for (p in cache.getOrPut(x to z) { read(x,z) }) {
                    if (p.id in used || p.front !in p.exposed) continue
                    val a=p.q[p.front]
                    val b=p.q[(p.front+1)%4]
                    val length=hypot(b[0]-a[0],b[1]-a[1])
                    if (length<7f) continue
                    val ux=(b[0]-a[0])/length
                    val uz=(b[1]-a[1])/length
                    var nx=-uz
                    var nz=ux
                    val mx=(a[0]+b[0])/2
                    val mz=(a[1]+b[1])/2
                    if (nx*(p.q.sumOf { it[0].toDouble() }.toFloat()/4-mx)+
                        nz*(p.q.sumOf { it[1].toDouble() }.toFloat()/4-mz)>0) { nx=-nx; nz=-nz }
                    for (bay in 1..30) {
                        if ((p.open[p.front] ushr bay) and 1 == 0) continue
                        val u=(bay+.5f)/32f-.5f
                        val dx=mx+ux*u*length
                        val dz=mz+uz*u*length
                        fun point(out: Float,along: Float=0f) = CityPoint(dx+nx*out+ux*along,dz+nz*out+uz*along)
                        val door=point(.65f)
                        val work=point(1.35f)
                        val wait=point(1.6f,1f)
                        val delivery=point(2.4f,-1f)
                        val distance=hypot(dx-anchor.x,dz-anchor.z)+abs(u)*2f
                        if (distance>=score) continue
                        if (listOf(door,work,wait,delivery).any { !CityBuildings.canStand(it.x,it.z,.3f) }) continue
                        if (distance<score) {
                            score=distance
                            val center=CityPoint(p.q.sumOf { it[0].toDouble() }.toFloat()/4,
                                p.q.sumOf { it[1].toDouble() }.toFloat()/4)
                            best=Place(p.id,kind,door,work,wait,delivery,nx,nz,center,p.h)
                        }
                    }
                }
                if (best!=null) { add(best); used.add(best.id) }
            }
        }
    }
}
