package game.shared

import kotlin.math.*

/** Rigid transforms from the existing building models to the city survey. */
object CitySites {
    private const val SCALE = 200f/366f
    private fun x(px: Float) = (px-1900f)*SCALE
    private fun z(pz: Float) = (pz-893f)*SCALE

    data class Site(
        val building: WorldCollision.Building,
        val worldX: Float,
        val worldZ: Float,
        val angle: Float
    ) {
        private val localX get() = building.x
        private val localZ get() = 44f
        val baseY get() = CityTerrain.height(worldX,worldZ).coerceAtLeast(0f)

        fun world(lx: Float, lz: Float): CityPoint {
            val dx = lx-localX
            val dz = lz-localZ
            val c = cos(angle)
            val s = sin(angle)
            return CityPoint(worldX+c*dx-s*dz,worldZ+s*dx+c*dz)
        }

        fun local(wx: Float, wz: Float): CityPoint {
            val dx = wx-worldX
            val dz = wz-worldZ
            val c = cos(angle)
            val s = sin(angle)
            return CityPoint(localX+c*dx+s*dz,localZ-s*dx+c*dz)
        }

        fun contains(wx: Float, wz: Float, radius: Float = 0f): Boolean {
            val p = local(wx,wz)
            return abs(p.x-localX) <= 4.15f+radius && abs(p.z-localZ) <= 4.15f+radius
        }

        fun blocked(wx: Float, wz: Float, radius: Float): Boolean {
            val p = local(wx,wz)
            return (building.walls() + if (building == WorldCollision.Building.SHOP)
                listOf(WorldCollision.MERCHANT) else emptyList()).any {
                it.y < 1.7f && it.y+it.height > .1f &&
                abs(p.x-it.x) <= it.width/2+radius && abs(p.z-it.z) <= it.depth/2+radius
            }
        }

        fun solidAt(wx: Float, y: Float, wz: Float): Boolean {
            val p = local(wx,wz)
            val ly = y-baseY
            return (building.walls() + if (building == WorldCollision.Building.SHOP)
                listOf(WorldCollision.MERCHANT) else emptyList()).any {
                ly >= it.minY && ly <= it.maxY && p.x in it.minX..it.maxX && p.z in it.minZ..it.maxZ
            }
        }
    }

    val shop = Site(WorldCollision.Building.SHOP,x(1859f),z(875f),atan2(41f,-18f))
    val lab = Site(WorldCollision.Building.LAB,x(3579f),z(725f),PI.toFloat())
    val all = listOf(shop,lab)

    fun merchantPosition() = shop.world(GameItems.MERCHANT_X,GameItems.MERCHANT_Z)

    fun clearPoint(origin: CityPoint): CityPoint {
        for (ring in 0..24) for (i in 0 until 16) {
            val a = i * PI.toFloat() / 8f
            val x = origin.x + ring * cos(a)
            val z = origin.z + ring * sin(a)
            if (CityBuildings.canStand(x,z)) return CityPoint(x,z)
        }
        error("No clear city point near $origin")
    }

    fun spawn() = clearPoint(merchantPosition())
    fun guardian() = clearPoint(lab.world(9f,51f))

    fun nearMerchant(x: Float, z: Float): Boolean {
        val p = shop.local(x,z)
        return GameItems.isNearMerchant(p.x,p.z)
    }

    fun nearStation(station: Laboratory.Station, x: Float, y: Float, z: Float): Boolean {
        val p = lab.local(x,z)
        return station.near(p.x,y-lab.baseY,p.z)
    }

    /** The red survey volumes replaced by the two existing building models. */
    fun replaces(x: Float, z: Float, color: FloatArray): Boolean {
        if (color.size < 3 || color[0] != 173f || color[1] != 86f || color[2] != 56f) return false
        return (abs(x-shop.worldX) < 1f && abs(z-shop.worldZ) < 1f) ||
            (abs(x-lab.worldX) < 1f && abs(z-lab.worldZ) < 1f)
    }
}

/** Site checks are selected by the world instance. */
enum class SiteProfile {
    LEGACY, CITY;

    companion object {
        fun configured(): SiteProfile = resolve(System.getProperty("game.world") ?: System.getenv("GAME_WORLD"))

        fun resolve(value: String?): SiteProfile = when (value?.lowercase() ?: "city") {
            "city" -> CITY
            "legacy" -> LEGACY
            else -> error("Unknown game.world. Expected legacy or city.")
        }
    }

    fun tradeMerchant(x: Float, y: Float, z: Float): Boolean =
        if (this == CITY) merchant(x,y,z) else GameItems.isNearMerchant(x,z)

    fun merchant(x: Float, y: Float, z: Float): Boolean =
        if (this == CITY) CitySites.nearMerchant(x,z) &&
            abs(y-CitySites.shop.baseY) <= WorldRules.INTERACTION_RANGE
        else GameItems.isNearMerchant(x,z) && abs(y) <= WorldRules.INTERACTION_RANGE

    fun station(station: Laboratory.Station, x: Float, y: Float, z: Float): Boolean =
        if (this == CITY) CitySites.nearStation(station,x,y,z) else station.near(x,y,z)
}
