package game.shared

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/** A fixed, seeded height field shared by rendering and simulation. */
object Terrain {
    const val EXTENT = 64
    const val CHUNK_SIZE = 8
    private const val SIDE = 2 * EXTENT + 1
    const val WATER_LEVEL = -0.26f
    private const val BED = WATER_LEVEL - 0.8f

    enum class Biome { GRASS, SAND, ROCK, WATER }

    private val elevations = FloatArray(SIDE * SIDE) { index ->
        val x = index % SIDE - EXTENT
        val z = index / SIDE - EXTENT
        val distance = sqrt((x * x + z * z).toFloat())
        // Keep the existing spawn, training obstacles, chest and merchant on level ground.
        val envelope = fade(((distance - 12f) / 9f).coerceIn(0f, 1f))
        val hills = (5f * perlin(x / 15f + 2.7f, z / 15f - 1.3f) +
            1.25f * perlin(x / 6f - 8.2f, z / 6f + 4.1f)) * envelope
        val shore = kotlin.math.hypot((x + 8f) / 17f, (z + 22f) / 12f) +
            0.102f * perlin(x / 6f, z / 6f)
        val lake = (shore - 1f) * 12f
        val river = if (x <= -14) abs(z - riverZ(x.toFloat())) - 1.85f -
            0.35f * kotlin.math.sin(x*0.43f) else Float.MAX_VALUE
        val bank = minOf(lake,river)
        val clearing = fade(((CreepCamp.radius(x.toFloat(),z.toFloat()) - 5.5f) / 3f).coerceIn(0f,1f))
        val town = fade((max(abs(x)-18f,abs(z-37f)-17f)/5f).coerceIn(0f,1f))
        val yard = Stable.flatFactor(x.toFloat(), z.toFloat())
        val dry = (hills + 0.48f*abs(hills) + 0.9f*envelope).coerceAtLeast(0f) * clearing * town * yard
        if (bank < 0f) mix(WATER_LEVEL,BED,fade((-bank/1.8f).coerceAtMost(1f)))
        else mix(WATER_LEVEL,dry,fade((bank/2.6f).coerceAtMost(1f)))
    }

    fun riverZ(x: Float) = -22f + 4f*kotlin.math.sin((x+19f)*0.153f) +
        1.3f*kotlin.math.sin((x+19f)*0.37f)

    fun onPier(x: Float,z: Float) = z in -18f..-8f && abs(x+3f) <= if (z < -16f) 2.4f else 0.95f

    fun walkingHeight(x: Float,z: Float) = if (onPier(x,z)) 0.12f else height(x,z)

    fun roadDistance(x: Float,z: Float): Float {
        val south = z.coerceIn(0f,49f)
        val widening = ((z-15f)/6f).coerceIn(0f,1f)*2.7f
        val east = x.coerceIn(-11f,11f)
        val north = z.coerceIn(-9f,0f)
        // Прямой подъезд от главной дороги к воротам Северной конюшни.
        val stableDrive = maxOf(abs(x-6.7f)-6.9f, abs(z-14.6f)-1.15f)
        return minOf(
            kotlin.math.hypot(x,z-south)-widening,
            kotlin.math.hypot(x-east,z),
            max(abs(abs(x)-9f)-3f,abs(z-43f)-4f),
            kotlin.math.hypot(x+3f*((-north-5f)/3f).coerceIn(0f,1f),z-north),
            kotlin.math.hypot(x-x.coerceIn(-16f,16f),z-36f)-2.7f,
            kotlin.math.hypot(x*(0.65f),z-36f)-3.5f,
            stableDrive,
        )
    }

    private fun elevation(x: Int, z: Int): Float =
        elevations[(z + EXTENT) * SIDE + x + EXTENT]

    fun vertexHeight(x: Int, z: Int): Float = max(BED, elevation(x, z))

    /** Interpolate the same diagonal and triangles used by the terrain mesh. */
    fun height(x: Float, z: Float): Float {
        val clampedX = x.coerceIn(-EXTENT.toFloat(), EXTENT.toFloat())
        val clampedZ = z.coerceIn(-EXTENT.toFloat(), EXTENT.toFloat())
        val ix = floor(clampedX).toInt().coerceAtMost(EXTENT - 1)
        val iz = floor(clampedZ).toInt().coerceAtMost(EXTENT - 1)
        val u = clampedX - ix
        val v = clampedZ - iz
        val nw = vertexHeight(ix, iz)
        val ne = vertexHeight(ix + 1, iz)
        val sw = vertexHeight(ix, iz + 1)
        val se = vertexHeight(ix + 1, iz + 1)
        return if (u + v <= 1f) nw + u * (ne - nw) + v * (sw - nw)
        else se + (1f - u) * (sw - se) + (1f - v) * (ne - se)
    }

    private val biomes = Array((SIDE - 1) * (SIDE - 1)) { index ->
        val x = index % (SIDE - 1) - EXTENT
        val z = index / (SIDE - 1) - EXTENT
        val a = elevation(x, z)
        val b = elevation(x + 1, z)
        val c = elevation(x, z + 1)
        val d = elevation(x + 1, z + 1)
        val mean = (a + b + c + d) / 4f
        when {
            maxOf(a, b, c, d) <= WATER_LEVEL -> Biome.WATER
            mean < -0.08f -> Biome.SAND
            mean > 1.25f || maxOf(abs(a - b), abs(a - c), abs(d - b), abs(d - c)) > 0.65f -> Biome.ROCK
            else -> Biome.GRASS
        }
    }

    fun biome(x: Int, z: Int): Biome = biomes[(z + EXTENT) * (SIDE - 1) + x + EXTENT]

    private fun fade(t: Float) = t * t * t * (t * (t * 6f - 15f) + 10f)

    private fun perlin(x: Float, z: Float): Float {
        val ix = floor(x).toInt()
        val iz = floor(z).toInt()
        val u = x - ix
        val v = z - iz
        val north = mix(gradient(ix, iz, u, v), gradient(ix + 1, iz, u - 1f, v), fade(u))
        val south = mix(gradient(ix, iz + 1, u, v - 1f), gradient(ix + 1, iz + 1, u - 1f, v - 1f), fade(u))
        return mix(north, south, fade(v))
    }

    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun gradient(x: Int, z: Int, dx: Float, dz: Float): Float {
        var hash = x * 374761393 + z * 668265263 + 17431
        hash = (hash xor (hash ushr 13)) * 1274126177
        return when ((hash xor (hash ushr 16)) and 7) {
            0 -> dx
            1 -> -dx
            2 -> dz
            3 -> -dz
            4 -> (dx + dz) * 0.7071f
            5 -> (dx - dz) * 0.7071f
            6 -> (-dx + dz) * 0.7071f
            else -> (-dx - dz) * 0.7071f
        }
    }
}
