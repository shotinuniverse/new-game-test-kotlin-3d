package game.server.world.entities

import game.shared.CombatStance
import game.shared.Flintlock

internal data class FlyingShot(
    val projectile: Flintlock.Projectile, val owner: SimPlayer?, val stance: CombatStance = CombatStance.NEUTRAL,
    val damageFactor: Float = 1f,
)
