package game.server.world

import game.server.GameClock
import game.server.GameWorld.Outcome
import game.server.world.entities.SimCreep
import game.server.world.entities.SimPlayer
import game.server.world.entities.WatchGuard
import game.shared.Attribute
import game.shared.CombatEvent
import game.shared.CombatKind
import game.shared.CombatRules
import game.shared.CombatStance
import game.shared.Durability
import game.shared.Flintlock
import game.shared.Skill
import game.shared.StaminaRules
import game.shared.StanceRules
import game.shared.StealthRules
import game.shared.Weapon
import game.shared.WorldRules
import game.shared.WorldSnapshot
import game.shared.WeaponDefinition
import game.shared.WeaponRules
import game.shared.WoundRules
import kotlin.math.atan2

internal class MeleeCombatSystem(
    private val vitals: PlayerVitalsSystem,
    private val inventory: InventorySystem,
    private val events: CombatEventSystem,
    private val creepCombat: CreepCombat,
    private val presence: PlayerPresence,
    private val rolls: CombatRolls,
    private val currentClock: () -> GameClock,
    private val players: Map<Long, SimPlayer>,
    private val creeps: List<SimCreep>,
    private val watch: List<WatchGuard>,
    private val snapshot: (Long) -> WorldSnapshot,
    private val weaponDefFor: (SimPlayer) -> WeaponDefinition = { WeaponCatalog.DEFAULT_WEAPONS.first() },
    private val hasEquippedMelee: (SimPlayer) -> Boolean = { true },
) {
    private val clock get() = currentClock()

    private fun nearestCreep(player: SimPlayer, range: Float, id: Long? = null): SimCreep? =
        creeps.asSequence()
            .filter { !it.isDead && (id == null || it.slot.id == id) }
            .map { it to player.distanceSquaredTo(it) }
            .filter { it.second <= range * range }
            .minByOrNull { it.second }?.first

    private fun isAwareOf(creep: SimCreep, player: SimPlayer, now: Long): Boolean =
        creep.alertPlayer == player.id && now < creep.alertUntil

    /**
     * Враг запомнил игрока: после удара или шума он разворачивается к обидчику
     * и некоторое время помнит о нём, даже потеряв из виду. Повторно
     * подкрасться со спины к уже встревоженному врагу нельзя.
     */
    private fun alertCreep(creep: SimCreep, player: SimPlayer, now: Long) {
        if (creep.isDead) return
        creep.alertPlayer = player.id
        creep.alertUntil = now + ALERT_MEMORY_NANOS
        creep.yaw = atan2(player.x - creep.x, creep.z - player.z)
    }

    /**
     * Скрытая атака: цель ещё не заметила атакующего, атакующий стоит у неё за
     * спиной, смотрит на неё и между ними нет стены. Расстояние до цели уже
     * проверил [nearestCreep]. Всё решает сервер и только в момент попадания.
     */
    private fun canBackstab(attacker: SimPlayer, creep: SimCreep, now: Long): Boolean {
        if (creep.isDead || isAwareOf(creep, attacker, now)) return false
        val dx = attacker.x - creep.x
        val dz = attacker.z - creep.z
        if (!StealthRules.inBackArc(creepLookX(creep), creepLookZ(creep), dx, dz)) return false
        // Атакующий должен смотреть на жертву, а не бить вслепую в другую сторону.
        if (!WorldRules.facingAttack(attacker.yaw, -dx, -dz)) return false
        // Тот же запас по высоте, что у клинка разбойника: стена или уступ его останавливают.
        return Flintlock.bladeClear(attacker.feet(), creep.feet(),creep.cityWorld)
    }

    private fun applySwordHit(attacker: SimPlayer, creep: SimCreep, now: Long, def: WeaponDefinition, weaponInvId: Long? = attacker.equipment.meleeId) {
        if (attacker.lastHitSwingSerial == attacker.swingSerial) return
        val counter = attacker.counterAt?.let { now - it in 0L..(COUNTER_NANOS + CombatRules.NETWORK_ALLOWANCE) } == true
        if (!WeaponRules.sweptHits(attacker.swingFromX, attacker.swingFromZ, attacker.swingStartYaw,
                attacker.x, attacker.z, attacker.yaw, def, creep.x, creep.z) ||
            !WoundRules.swordHits(attacker.wounds, rolls.swordHitRoll())) {
            attacker.pendingAttackAt = null
            attacker.pendingAttackTargetId = null
            attacker.pendingAttackSerial = null
            attacker.lastAttackAt = now
            attacker.lastHitSwingSerial = attacker.swingSerial
            attacker.counterAt = null
            // Неудачный замах рядом с врагом тоже выдаёт героя.
            alertCreep(creep, attacker, now)
            events.broadcastCombat(attacker, CombatEvent(
                events.nextEventId(), CombatKind.MISS, 0,
                attacker.x, attacker.y + 0.95f, attacker.z,
                attacker.x, attacker.y + 0.95f, attacker.z,
                attacker.id, creep.slot.id,
            ))
            return
        }
        // Скрытность проверяется до разворота жертвы и до начисления урона:
        // замеченный или развернувшийся враг бонуса уже не даёт.
        val backstab = canBackstab(attacker, creep, now)
        val kind = if (backstab) CombatKind.BACKSTAB else CombatRules.swordHit(attacker.progress, counter)
        val damageKind = if (backstab && attacker.progress.skillLevel(Skill.ONE_HANDED) == 100 && rolls.swordHitRoll() == 0f) {
            CombatKind.CRITICAL
        } else if (backstab) CombatKind.HIT else kind
        val base = CombatRules.meleeDamage(
            attacker.level, inventory.itemBonuses(attacker.id).damage, attacker.progress.meleeDamageBonus(), damageKind,
            weaponBaseDamage = def.damage,
        )
        val raw = if (backstab) StealthRules.backstabDamage(
            base,
            attacker.progress.attribute(Attribute.DEXTERITY),
            attacker.progress.skillLevel(Skill.STEALTH),
        ) else base
        val power = StanceRules.outgoingDamage(
            Durability.meleeDamage(raw, attacker.swordDurability),
            attacker.swingStance,
        )
        inventory.wearSword(attacker, weaponInvId)
        attacker.pendingAttackAt = null
        attacker.pendingAttackTargetId = null
        attacker.pendingAttackSerial = null
        // Жертва реагирует сразу: разворачивается к обидчику и запоминает его.
        alertCreep(creep, attacker, now)
        creepCombat.hitCreep(creep, attacker, power, Skill.ONE_HANDED, now, kind)
        attacker.lastAttackAt = now
        attacker.lastHitSwingSerial = attacker.swingSerial
        attacker.counterAt = null
    }

    /**
     * Отложенный удар взмаха исполняется ровно в момент попадания по серверным
     * часам. Если до него игрок умер, поднял блок, уклонился или сменил оружие,
     * отложенное действие уже отменено и урон не появится задним числом.
     */
    fun resolvePendingSwordHits(now: Long) {
        for (player in players.values) {
            val due = player.pendingAttackAt ?: continue
            if (now < due) continue
            val serial = player.pendingAttackSerial ?: player.swingSerial
            val targetId = player.pendingAttackTargetId
            val fixedDef = player.swingWeaponDef ?: weaponDefFor(player)
            val fixedInvId = player.swingWeaponInvId
            player.cancelSwordSwing()
            if (player.isDead || player.weapon != Weapon.SWORD || !hasEquippedMelee(player) || player.dodging(now) || player.blocking(now) ||
                player.swingSerial != serial || player.lastHitSwingSerial == serial) continue
            if (fixedInvId != null && player.equipment.meleeId != fixedInvId) continue
            if (player.lastAttackAt?.let { now - it < ATTACK_COOLDOWN_NANOS - CombatRules.NETWORK_ALLOWANCE } == true) continue
            val creep = nearestCreep(player, WeaponRules.BROAD_CANDIDATE_RANGE_M, targetId) ?: continue
            applySwordHit(player, creep, now, fixedDef, fixedInvId)
        }
    }

    fun attack(playerId: Long, targetId: Long?): Boolean {
        val attacker = presence.activePlayer(playerId) ?: return false
        val now = clock.nanoTime()
        vitals.updateStamina(attacker, now)
        if (attacker.isDead || attacker.ridingHorseId != 0L ||
            attacker.weapon != Weapon.SWORD || !hasEquippedMelee(attacker) || Durability.isBroken(attacker.swordDurability) ||
            now < attacker.weaponReadyAt ||
            attacker.blocking(now) || attacker.dodging(now)) return false
        watch.filter { it.target == playerId && it.warnings >= 3 }.forEach { it.hostile = true }

        val def = weaponDefFor(attacker)
        val creep = nearestCreep(attacker, WeaponRules.BROAD_CANDIDATE_RANGE_M, targetId)
        if (creep == null && targetId != null) return false
        val newSwing = attacker.lastSwingAt?.let { now - it < ATTACK_COOLDOWN_NANOS } != true
        // SWORD_WINDUP платит за взмах в его начале. Прямой ATTACK без замаха
        // (или повтор после окончания связки) списывает ту же цену один раз за взмах.
        if (newSwing || attacker.paidSwingSerial != attacker.swingSerial) {
            if (!vitals.spendMeleeStamina(attacker, now, def.weightG)) return false
        }
        if (newSwing) {
            attacker.cancelSwordSwing()
            attacker.swingSerial++
            attacker.lastSwingAt = now
            attacker.swingStance = attacker.stance
            attacker.swingStartsAtWindup = false
            attacker.swingStage = 1
            attacker.swingLinked = false
            attacker.swingLinking = false
        }
        attacker.paidSwingSerial = attacker.swingSerial
        attacker.swingWeaponDef = def
        attacker.swingWeaponInvId = attacker.equipment.meleeId
        attacker.swingFromX = attacker.x
        attacker.swingFromZ = attacker.z
        attacker.swingStartYaw = attacker.yaw
        if (creep == null) return true
        if (attacker.lastHitSwingSerial == attacker.swingSerial ||
            attacker.pendingAttackSerial == attacker.swingSerial) return true
        if (attacker.swingStartsAtWindup) {
            val contactAt = (attacker.lastSwingAt ?: now) +
                (WorldRules.SWORD_CONTACT_SECONDS * 1_000_000_000L).toLong()
            if (now < contactAt) {
                // Команда пришла раньше видимого попадания из-за задержки сети:
                // удар случится в единый момент контакта, а не в начале замаха.
                attacker.pendingAttackAt = contactAt
                attacker.pendingAttackTargetId = targetId
                attacker.pendingAttackSerial = attacker.swingSerial
                return true
            }
        }
        if (attacker.lastAttackAt?.let { now - it < ATTACK_COOLDOWN_NANOS - CombatRules.NETWORK_ALLOWANCE } == true) return true
        applySwordHit(attacker, creep, now, def, attacker.equipment.meleeId)
        return true
    }

    fun swordWindup(playerId: Long, respawnCount: Int, stage: Int, linked: Boolean): Boolean {
        val player = presence.activePlayer(playerId) ?: return false
        val now = clock.nanoTime()
        vitals.updateStamina(player, now)
        if (player.isDead || player.ridingHorseId != 0L ||
            player.respawnCount != respawnCount || player.weapon != Weapon.SWORD || !hasEquippedMelee(player) ||
            Durability.isBroken(player.swordDurability) ||
            now < player.weaponReadyAt || player.blocking(now) || player.dodging(now)) return false
        val age = player.lastSwingAt?.let { now - it }
        if (age != null && age < ATTACK_COOLDOWN_NANOS) {
            val nextStage = player.swingStage % 3 + 1
            if (age < ATTACK_COOLDOWN_NANOS - CombatRules.NETWORK_ALLOWANCE || stage != nextStage) return true
        }
        val def = weaponDefFor(player)
        if (!vitals.spendMeleeStamina(player, now, def.weightG)) return false
        player.cancelSwordSwing()
        player.swingWeaponDef = def
        player.swingWeaponInvId = player.equipment.meleeId
        player.swingFromX = player.x
        player.swingFromZ = player.z
        player.swingStartYaw = player.yaw
        player.swingSerial++
        player.paidSwingSerial = player.swingSerial
        player.lastSwingAt = now
        player.swingStance = player.stance
        player.swingStartsAtWindup = true
        player.swingStage = stage
        player.swingLinked = linked
        player.swingLinking = false
        return true
    }

    fun swordLink(playerId: Long, respawnCount: Int): Boolean {
        val player = presence.activePlayer(playerId) ?: return false
        val now = clock.nanoTime()
        if (player.isDead || player.ridingHorseId != 0L ||
            player.respawnCount != respawnCount || player.weapon != Weapon.SWORD ||
            player.blocking(now) || player.dodging(now)) return false
        if (player.swingStage == 2 &&
            player.lastSwingAt?.let { now - it in 0 until ATTACK_COOLDOWN_NANOS } == true) {
            player.swingLinking = true
        }
        return true
    }

    /**
     * Смена боевой стойки. Стоит выносливости и имеет короткий откат, но намеренно
     * не трогает замах, восстановление удара, перезарядку и оружие: стойка не может
     * служить способом сбросить чужое состояние или вернуть потраченные силы.
     */
    fun setStance(playerId: Long, respawnCount: Int, stance: CombatStance): Outcome {
        val player = presence.activePlayer(playerId) ?: return Outcome.Refused("Игрок не найден")
        val now = clock.nanoTime()
        vitals.updateStamina(player, now)
        if (player.isDead) return Outcome.Refused("Дождитесь возрождения")
        if (respawnCount != player.respawnCount) return Outcome.Refused("Устаревшая жизнь персонажа")
        if (stance == player.stance) return Outcome.Ok(snapshot(playerId))
        if (!StanceRules.canSwitch(player.stamina, player.exhausted, now, player.stanceReadyAt))
            return Outcome.Refused("На смену стойки пока не хватает сил")
        player.stamina = (player.stamina - StanceRules.SWITCH_COST).coerceAtLeast(0f)
        player.exhausted = StaminaRules.exhaustionState(player.stamina, player.exhausted)
        // Только продлеваем задержку восстановления, никогда не сокращаем её.
        player.recoveryReadyAt = maxOf(
            player.recoveryReadyAt, now + StaminaRules.nanos(StaminaRules.RECOVERY_DELAY_SECONDS),
        )
        player.stance = stance
        player.stanceReadyAt = StanceRules.readyAt(now)
        return Outcome.Ok(snapshot(playerId))
    }

    private companion object {
        val COUNTER_NANOS = (CombatRules.COUNTER_SECONDS * 1_000_000_000L).toLong()
    }
}
