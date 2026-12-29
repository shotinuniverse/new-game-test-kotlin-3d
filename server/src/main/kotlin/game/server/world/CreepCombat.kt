package game.server.world

import game.server.GameClock
import game.server.WorldPersistence
import game.server.repositories.CreepState
import game.server.world.entities.SimCreep
import game.server.world.entities.SimPlayer
import game.shared.AdventureRules
import game.shared.CombatEvent
import game.shared.CombatKind
import game.shared.Laboratory
import game.shared.Skill
import game.shared.Terrain

internal class CreepCombat(
    private val progressSystem: PlayerProgressSystem,
    private val events: CombatEventSystem,
    private val currentClock: () -> GameClock,
    private val persistence: WorldPersistence,
) {
    private val clock get() = currentClock()

    fun hitCreep(creep: SimCreep, attacker: SimPlayer, power: Int, skill: Skill, now: Long, kind: CombatKind = CombatKind.HIT) {
        val dealt = minOf(creep.hp, power)
        if (creep.hp == dealt) {
            val kill = AdventureRules.afterCreepKill(
                attacker.adventure, attacker.progress, attacker.laboratory,
                creep.bandit, creep.slot.id == Laboratory.GUARDIAN, skill,
            )
            progressSystem.reward(attacker, 0, kill.xp, attacker.copy(laboratory = kill.laboratory, progress = kill.progress))
            creep.lootGold = kill.gold
            creep.looted = false
            attacker.laboratory = kill.laboratory
            creep.diedAt = now
        }
        creep.hp -= dealt
        if (creep.isDead) creep.respawnAt = clock.epochMillis() + CREEP_RESPAWN_NANOS/1_000_000
        queueCreep(creep, attacker.id)
        val hitY = creep.ground() + 0.85f
        events.broadcastCombat(attacker, CombatEvent(
            events.nextEventId(), kind, dealt, creep.x, hitY, creep.z,
            attacker.x, attacker.y + 0.95f, attacker.z, attacker.id, creep.slot.id,
        ))
    }

    fun queueCreep(c: SimCreep, owner: Long) {
        c.revision++
        persistence.queueCreep(owner, CreepState(if (c.cityWorld) CITY_GUARDIAN_ID else c.slot.id, c.revision, c.hp, c.x, c.z, c.yaw,
            c.respawnAt, c.lootGold, c.looted))
    }

    companion object {
        const val CITY_GUARDIAN_ID = 91004L
    }
}
