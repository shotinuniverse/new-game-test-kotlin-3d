package game.server.world

import game.server.GameClock
import game.server.WorldPersistence.Companion.GLOBAL_OWNER
import game.server.repositories.CreepState
import game.server.world.entities.SimCreep
import game.server.world.entities.SimPlayer
import game.shared.BanditArms
import game.shared.CombatRules
import game.shared.Flintlock
import game.shared.Laboratory
import game.shared.StealthRules
import game.shared.Terrain
import game.shared.WorldCollision
import kotlin.math.atan2
import kotlin.math.sqrt

internal class CreepSystem(
    private val damageSystem: DamageSystem,
    private val creepCombat: CreepCombat,
    private val ranged: RangedCombatSystem,
    private val presence: PlayerPresence,
    private val players: Map<Long, SimPlayer>,
    private val creeps: List<SimCreep>,
) {
    fun restore(savedCreeps: List<CreepState>, clock: GameClock) {
        for (saved in savedCreeps) creeps.find {
            (if (it.cityWorld) CreepCombat.CITY_GUARDIAN_ID else it.slot.id) == saved.id
        }?.let { c ->
            c.hp = saved.hp.coerceIn(0, c.maxHp)
            val savedPositionFree = saved.x.isFinite() && saved.z.isFinite() &&
                (if (c.cityWorld) game.shared.CityBuildings.canStand(saved.x,saved.z) &&
                    kotlin.math.abs(saved.x) <= game.shared.CityMovement.LIMIT &&
                    kotlin.math.abs(saved.z) <= game.shared.CityMovement.LIMIT
                else !WorldCollision.blocked(saved.x, Terrain.walkingHeight(saved.x, saved.z), saved.z))
            c.x = if (savedPositionFree) saved.x else c.slot.x
            c.z = if (savedPositionFree) saved.z else c.slot.z
            c.yaw = if (savedPositionFree) saved.yaw else 0f
            c.lootGold = saved.lootGold
            c.looted = saved.looted
            c.revision = saved.revision
            c.respawnAt = saved.respawnAt
            if (c.isDead) c.diedAt = clock.nanoTime() - CREEP_RESPAWN_NANOS +
                ((saved.respawnAt - clock.epochMillis()).coerceAtLeast(0) * 1_000_000)
        }
    }

    private fun updateCreep(creep: SimCreep, now: Long, dt: Float) {
        if (creep.isDead) {
            if (now - creep.diedAt >= CREEP_RESPAWN_NANOS) {
                creep.hp = creep.maxHp
                creep.looted = false
                creep.lootGold = 0
                creep.arms = BanditArms()
                creep.navigation.reset()
                creep.strikeAt = null
                creep.x = creep.slot.x
                creep.z = creep.slot.z
                creep.yaw = 0f
                creep.lastAttackAt = null
                creep.alertPlayer = 0L
                creep.alertUntil = 0L
            }
            return
        }
        if (dt == 0f || now < creep.staggerUntil) return

        creep.strikeAt?.let { deadline ->
            if (now >= deadline) {
                creep.strikeAt = null
                creep.lastAttackAt = now
                val heavy = creep.slot.id == Laboratory.GUARDIAN
                val reach = when {
                    heavy -> CombatRules.GUARDIAN_STRIKE_RANGE
                    creep.bandit -> CombatRules.BANDIT_REACH
                    else -> CombatRules.CREEP_ATTACK_RANGE
                }
                val victim = players[creep.victim]
                if (victim != null && !victim.isDead && presence.sessionIsActive(victim,now) &&
                    victim.distanceSquaredTo(creep.x,creep.ground(),creep.z) <=
                        reach * reach &&
                    (if (creep.bandit) Flintlock.bladeClear(creep.feet(), victim.feet(),creep.cityWorld)
                     else creep.navigation.canReach(creep.x, creep.z, victim.x, victim.z)))
                    damageSystem.damagePlayer(victim, creep, now, heavy, deadline - CombatRules.WINDUP_NANOS)
            }
            return
        }
        val (player, distance) = creepTarget(creep, now) ?: run {
            if (creep.bandit) creep.arms.update(dt, Float.POSITIVE_INFINITY, false)
            moveCreep(creep, creep.slot.x, creep.slot.z, CombatRules.CREEP_SPEED * dt)
            return
        }
        if (creep.bandit) {
            val origin = Flintlock.muzzle(creep.feet())
            val goal = player.feet().let { it.copy(y = it.y + 1.05f) }
            val clear = Flintlock.clearLine(origin, goal,creep.cityWorld)
            creep.yaw = atan2(player.x - creep.x, creep.z - player.z)
            when (creep.arms.update(dt, sqrt(distance), clear)) {
                BanditArms.Action.APPROACH -> moveCreep(creep, player.x, player.z, CombatRules.CREEP_SPEED * dt)
                BanditArms.Action.SWING -> creep.beginSwing(player, now)
                BanditArms.Action.FIRE -> ranged.startShot(
                    creep.feet(), creep.yaw, Flintlock.pitch(origin, goal), CombatRules.BANDIT_SHOT_SPREAD, null,
                )
                BanditArms.Action.WAIT -> Unit
            }
            return
        }
        if (distance <= CombatRules.CREEP_ATTACK_RANGE * CombatRules.CREEP_ATTACK_RANGE &&
            creep.navigation.canReach(creep.x,creep.z,player.x,player.z)) {
            if (creep.lastAttackAt?.let { now - it < CREEP_ATTACK_COOLDOWN_NANOS } != true) {
                creep.beginSwing(player, now)
            }
        } else {
            moveCreep(creep, player.x, player.z, CombatRules.CREEP_SPEED * dt)
        }
    }

    /**
     * Кого крип замечает в этот тик. Видит в переднем секторе; присевшего — вдвое
     * ближе, а со спины его выдают лишь шаги вплотную. Замеченного игрока крип
      * помнит [ALERT_MEMORY_NANOS] секунд после того, как потерял из виду: за это
     * время он преследует его по последнему известному направлению (по текущей
     * позиции, как и раньше), но память не продлевает.
     */
    private fun creepTarget(creep: SimCreep, now: Long): Pair<SimPlayer, Float>? {
        val creepY = creep.ground()
        val lookX = creepLookX(creep)
        val lookZ = creepLookZ(creep)
        fun distanceSquared(player: SimPlayer) =
            player.distanceSquaredTo(creep.x, creepY, creep.z)

        val spotted = players.values.asSequence()
            .filter { !it.isDead && presence.sessionIsActive(it, now) }
            .map { it to distanceSquared(it) }
            .filter { (player, distanceSquared) ->
                val distance = sqrt(distanceSquared)
                val range = player.progress.detectionRange(
                    player.wardrobe.detectionRange + if (creep.bandit) CombatRules.BANDIT_DETECTION_BONUS else 0f,
                )
                StealthRules.notices(
                    lookX, lookZ, player.x - creep.x, player.z - creep.z, distance, range, player.crouching,
                )
            }
            .minByOrNull { (_, distanceSquared) -> distanceSquared }
        if (spotted != null) {
            val (player, distanceSquared) = spotted
            creep.alertPlayer = player.id
            creep.alertUntil = now + ALERT_MEMORY_NANOS
            return player to sqrt(distanceSquared)
        }
        if (creep.alertPlayer != 0L && now < creep.alertUntil) {
            val known = players[creep.alertPlayer]
            if (known != null && !known.isDead && presence.sessionIsActive(known, now)) {
                val distanceSquared = distanceSquared(known)
                if (distanceSquared <= LOSE_PLAYER_RANGE * LOSE_PLAYER_RANGE) {
                    return known to sqrt(distanceSquared)
                }
            }
        }
        creep.alertPlayer = 0L
        creep.alertUntil = 0L
        return null
    }

    private fun moveCreep(creep: SimCreep, x: Float, z: Float, maxStep: Float) {
        val (nextX,nextZ) = creep.navigation.step(creep.x,creep.z,x,z,maxStep)
        if (nextX != creep.x || nextZ != creep.z) creep.yaw = atan2(nextX-creep.x,creep.z-nextZ)
        creep.x = nextX
        creep.z = nextZ
    }
    fun updateCreeps(now: Long, dt: Float) {
        for (creep in creeps) {
            val before = listOf(creep.hp,creep.x,creep.z,creep.yaw)
            updateCreep(creep, now, dt)
            if (before != listOf(creep.hp,creep.x,creep.z,creep.yaw)) creepCombat.queueCreep(creep, GLOBAL_OWNER)
        }
    }

    private companion object {
        val CREEP_ATTACK_COOLDOWN_NANOS = (CombatRules.CREEP_ATTACK_COOLDOWN * 1_000_000_000L).toLong()
        const val LOSE_PLAYER_RANGE = 14f
    }
}
