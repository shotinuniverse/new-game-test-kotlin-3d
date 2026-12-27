package game.server.world.entities

import game.shared.CreepNavigation

internal class WatchGuard(val id: Long, val homeX: Float) {
    val navigation = CreepNavigation()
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
