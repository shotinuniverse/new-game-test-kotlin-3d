package game.server.world.entities

import game.shared.ShotPoint
import game.shared.WorldRules

internal interface Positioned {
    fun feet(): ShotPoint

    fun distanceSquaredTo(other: Positioned): Float {
        val target = other.feet()
        return distanceSquaredTo(target.x, target.y, target.z)
    }

    fun distanceSquaredTo(x: Float, y: Float, z: Float): Float {
        val position = feet()
        return WorldRules.distanceSquared(x - position.x, y - position.y, z - position.z)
    }
}
