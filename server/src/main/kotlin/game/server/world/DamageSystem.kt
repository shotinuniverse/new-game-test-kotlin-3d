package game.server.world

import game.server.world.entities.SimCreep
import game.server.world.entities.SimPlayer
import game.shared.CombatEvent
import game.shared.CombatKind
import game.shared.CombatRules
import game.shared.StanceRules
import game.shared.WoundRules

internal class DamageSystem(
    private val vitals: PlayerVitalsSystem,
    private val progressSystem: PlayerProgressSystem,
    private val inventory: InventorySystem,
    private val events: CombatEventSystem,
    private val rolls: CombatRolls,
) {
    fun damagePlayer(player: SimPlayer, creep: SimCreep, now: Long, heavy: Boolean, windupAt: Long) {
        val damage = StanceRules.incomingDamage(
            CombatRules.mitigatedDamage(
                CombatRules.creepHitDamage(heavy), inventory.itemBonuses(player.id).defense, player.wardrobe.protection,
            ),
            player.stance,
        )
        val blocked = if (!heavy && player.blocking(now))
            player.guard.absorb(damage, player.yaw, creep.x-player.x, creep.z-player.z, now, windupAt,
                player.progress, player.stance) else 0
        if (blocked > 0) {
            inventory.wearSword(player)
            val parried = blocked == damage
            val event = CombatEvent(
                events.nextEventId(), if (parried) CombatKind.PARRY else CombatKind.ABSORBED,
                blocked, player.x, player.y + 1.75f, player.z,
                creep.x, player.y + 0.95f, creep.z, player.id, creep.slot.id,
            )
            events.broadcastCombat(player, event)
            if (parried) {
                creep.staggerUntil = now + (CombatRules.STAGGER_SECONDS * 1e9).toLong()
                if (CombatRules.canCounter(player.progress)) player.counterAt = now
                return
            }
        }
        hurtPlayer(player, damage - blocked, now, mitigated = true)
    }

    fun hurtPlayer(player: SimPlayer, power: Int, now: Long, mitigated: Boolean = false) {
        val damage = if (mitigated) power else StanceRules.incomingDamage(
            CombatRules.mitigatedDamage(power, inventory.itemBonuses(player.id).defense, player.wardrobe.protection),
            player.stance,
        )
        val dealt = minOf(player.hp, damage)
        if (dealt == 0) return
        events.record(player, CombatKind.HURT, dealt)
        val hp = player.hp - dealt
        progressSystem.saveProgress(player.copy(hp = hp))
        player.hp = hp
        val wounded = WoundRules.consider(
            dealt, player.wounds, player.progress,
            rolls.woundChanceRoll(), rolls.woundKindRoll(), rolls.bleedChanceRoll(), rolls.bleedKindRoll(), rolls.worsenRoll(),
        )
        if (wounded != player.wounds) {
            player.wounds = wounded
            player.woundsAt = now
            progressSystem.saveProgress(player)
        }
        if (hp == 0) vitals.markDead(player, now)
    }
}
