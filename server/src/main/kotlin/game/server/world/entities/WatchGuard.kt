package game.server.world.entities

import game.shared.CreepNavigation
import game.shared.CityWalker
import game.shared.CityRoutes
import game.shared.CityTerrain
import game.shared.Terrain

internal class WatchGuard(val id: Long, val homeX: Float, val route: CityRoutes.Route? = null) {
    class Navigation(city: Boolean) {
        private val legacy = CreepNavigation()
        private val walker = if (city) CityWalker() else null
        fun reset() { legacy.reset(); walker?.reset() }
        fun canReach(x: Float,z: Float,tx: Float,tz: Float) =
            walker?.canReach(x,z,tx,tz) ?: legacy.canReach(x,z,tx,tz)
        fun step(x: Float,z: Float,tx: Float,tz: Float,d: Float) =
            walker?.step(x,z,tx,tz,d) ?: legacy.step(x,z,tx,tz,d)
    }
    val navigation = Navigation(route != null)
    var initialized = false
    var lastCityUpdate: Long? = null
    fun ground() = if (route != null) CityTerrain.walkingHeight(x,z) else Terrain.walkingHeight(x,z)
    var x = homeX
    var z = 30f
    var yaw = 0f
    var target = 0L
    var warnings = 0
    var nextWarning = 0L
    var hostile = false
    var nextAttack = 0L
    var strikeAt: Long? = null
    var attackEndsAt = 0L
    var weaponReadyAt = 0L
    var missingSince: Long? = null
}
