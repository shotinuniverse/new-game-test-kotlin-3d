package game.server.world.entities

import game.shared.Terrain
import game.shared.CityTerrain
import game.shared.CityBuildings
import game.shared.CreepNavigation
import game.shared.Laboratory
import game.shared.CreepCamp
import game.shared.CombatRules
import game.shared.Flintlock
import game.shared.ShotPoint
import game.shared.BanditArms
import kotlin.math.atan2

internal class SimCreep(val slot: CreepCamp.Spawn, val cityWorld: Boolean = false) : Positioned {
    var revision = 0L
    var respawnAt = 0L
    var looted = false
    var lootGold = 0
    val navigation = CreepNavigation(cityWorld = cityWorld)
    var x = slot.x
    var z = slot.z
    var yaw = 0f
    val bandit = slot == Flintlock.bandit
    val maxHp = if (bandit) Flintlock.BANDIT_HP else CreepCamp.HP
    var staggerUntil = Long.MIN_VALUE
    var arms = BanditArms()
    var hp = maxHp
    fun ground() = if (cityWorld) CityTerrain.walkingHeight(x,z) else Terrain.walkingHeight(x,z)
    override fun feet() = ShotPoint(x, ground(), z)
    val isDead get() = hp == 0
    var lastAttackAt: Long? = null
    var diedAt = 0L
    var strikeAt: Long? = null
    var victim = 0L
    /** Игрок, которого крип заметил или который его ударил; 0 — никого. */
    var alertPlayer: Long = 0L
    var alertUntil: Long = 0L

    fun beginSwing(player: SimPlayer, now: Long) {
        victim = player.id
        strikeAt = now + if (slot.id == Laboratory.GUARDIAN) (CombatRules.GUARDIAN_WINDUP_SECONDS * 1_000_000_000L).toLong() else CombatRules.WINDUP_NANOS
        yaw = atan2(player.x - x, z - player.z)
    }
}
