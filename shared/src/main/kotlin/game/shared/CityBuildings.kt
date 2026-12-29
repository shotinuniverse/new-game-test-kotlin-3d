package game.shared

import com.google.gson.Gson
import kotlin.math.*

/** Geometry is owned by the chunk containing its centre. Only nearby files are read. */
object CityBuildings {
    private data class Piece(val points: Array<FloatArray>, val h: Float, val color: FloatArray)
    private val gson = Gson()
    private val cache = object : LinkedHashMap<Pair<Int,Int>, List<Piece>>(128, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Int,Int>, List<Piece>>) = size > 16384
    }
    private val neighborhoods = object : LinkedHashMap<Pair<Int,Int>, Array<List<Piece>>>(128,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Int,Int>, Array<List<Piece>>>) = size > 2048
    }

    /** Eight-metre buckets include a metre of margin for the character radius. */
    @Synchronized
    private fun nearby(x: Float, z: Float): List<Piece> {
        val cx = floor(x/64f).toInt()
        val cz = floor(z/64f).toInt()
        val buckets = neighborhoods.getOrPut(cx to cz) {
            val cells = Array(64) { mutableListOf<Piece>() }
            for (iz in cz-2..cz+2) for (ix in cx-2..cx+2) for (piece in chunk(ix,iz)) {
                val p = piece.points
                val minX = floor((p.minOf { it[0] }-1f-cx*64f)/8f).toInt()
                val maxX = floor((p.maxOf { it[0] }+1f-cx*64f)/8f).toInt()
                val minZ = floor((p.minOf { it[2] }-1f-cz*64f)/8f).toInt()
                val maxZ = floor((p.maxOf { it[2] }+1f-cz*64f)/8f).toInt()
                for (bz in maxOf(0,minZ)..minOf(7,maxZ))
                    for (bx in maxOf(0,minX)..minOf(7,maxX)) cells[bz*8+bx].add(piece)
            }
            Array(64) { cells[it].toList() }
        }
        val bx = floor((x-cx*64f)/8f).toInt().coerceIn(0,7)
        val bz = floor((z-cz*64f)/8f).toInt().coerceIn(0,7)
        return buckets[bz*8+bx]
    }

    @Synchronized
    private fun chunk(x: Int, z: Int): List<Piece> = cache.getOrPut(x to z) {
        val stream = javaClass.getResourceAsStream("/city-full/${x}_${z}.json")
            ?: return@getOrPut emptyList()
        stream.bufferedReader().use { gson.fromJson(it, Array<Piece>::class.java).toList() }
            .filter {
                val x = (it.points[0][0]+it.points[3][0])*.5f
                val z = (it.points[0][2]+it.points[3][2])*.5f
                it.h > 0f && it.points[0][1] < .1f && !CitySites.replaces(x,z,it.color)
            }
    }

    /** Horizontal circle against the actual footprint, including rotated buildings. */
    fun blocked(x: Float, z: Float, radius: Float = .3f, y: Float? = null): Boolean {
        require(radius >= 0f)
        if (CitySites.all.any { if (y == null) it.blocked(x,z,radius) else it.solidAt(x,y,z) }) return true
        // Exported pieces span at most 180 m. Their owners can be two chunks away.
        val cx = floor(x/64f).toInt()
        val cz = floor(z/64f).toInt()
        val pieces = if (radius <= 1f) nearby(x,z) else
            (cz-2..cz+2).flatMap { iz -> (cx-2..cx+2).flatMap { ix -> chunk(ix,iz) } }
        for (piece in pieces) {
                val p = piece.points
                if (y != null) {
                    val cx = (p[0][0]+p[3][0])*.5f
                    val cz = (p[0][2]+p[3][2])*.5f
                    val localY = y-CityTerrain.height(cx,cz).coerceAtLeast(0f)
                    if (localY < p.minOf { it[1] } || localY > p.maxOf { it[1] }) continue
                }
                val order = intArrayOf(0,1,3,2)
                var positive = false
                var negative = false
                var near = false
                for (i in 0..3) {
                    val a = p[order[i]]
                    val b = p[order[(i+1)%4]]
                    val dx = b[0]-a[0]
                    val dz = b[2]-a[2]
                    val cross = dx*(z-a[2])-dz*(x-a[0])
                    if (cross > 0f) positive = true
                    if (cross < 0f) negative = true
                    val length = dx*dx+dz*dz
                    val t = if (length == 0f) 0f else (((x-a[0])*dx+(z-a[2])*dz)/length).coerceIn(0f,1f)
                    val ex = x-a[0]-t*dx
                    val ez = z-a[2]-t*dz
                    if (ex*ex+ez*ez <= radius*radius) near = true
                }
                if (near || !(positive && negative)) return true
        }
        return false
    }

    fun canStand(x: Float, z: Float, radius: Float = .3f) =
        !CityTerrain.isWater(x,z) && !blocked(x,z,radius)

    /** Footprints owned by this chunk, for the city overview. */
    fun footprints(x: Int,z: Int): List<List<CityPoint>> = chunk(x,z).map { piece ->
        listOf(0,1,3,2).map { i -> CityPoint(piece.points[i][0],piece.points[i][2]) }
    }
}
