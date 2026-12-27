package game.shared

/** Prototype town boundary; building interiors are excluded even through open doors. */
object TownWalkArea {
    fun contains(x: Float, z: Float): Boolean {
        if (x !in -19f..19f || z !in 21f..53f) return false
        if (WorldCollision.Building.entries.any { it.inside(x, z) }) return false
        return WorldCollision.town.none { x >= it.minX && x <= it.maxX && z >= it.minZ && z <= it.maxZ }
    }
}
