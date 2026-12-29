package game.server.world

import game.server.world.entities.SimPlayer
import game.shared.CombatKind
import game.shared.CombatRules
import game.shared.CombatStance
import game.shared.Leveling
import game.shared.Skill
import game.shared.StaminaRules
import game.shared.Weapon
import game.shared.WorldCollision
import game.shared.WoundRules
import game.shared.Wounds
import game.shared.SiteProfile
import game.shared.CitySites
import game.shared.CityMovement
import game.shared.CityTerrain

internal class PlayerVitalsSystem(
    private val horseSystem: HorseSystem,
    private val progressSystem: PlayerProgressSystem,
    private val events: CombatEventSystem,
    private val players: Map<Long, SimPlayer>,
    private val sites: SiteProfile = SiteProfile.LEGACY,
) {
    /** Ранения и кровь тикают по часам сервера, пока герой в мире. Срок пишется при смене целой секунды. */
    fun updateWounds(player: SimPlayer, now: Long) {
        val from = player.woundsAt
        if (now <= from) return
        player.woundsAt = now
        if (!player.wounds.afflicted) return
        val dt = ((now - from) / 1_000_000_000.0).toFloat().coerceAtLeast(0f)
        val before = player.wounds
        player.wounds = WoundRules.tick(before, dt, player.progress)
        var hpLost = 0
        if (!player.isDead && before.bleeding) {
            val drained = WoundRules.drain(before, dt, player.bleedCarry)
            hpLost = minOf(player.hp, drained.first)
            player.bleedCarry = drained.second
            if (hpLost > 0) {
                player.hp -= hpLost
                events.record(player, CombatKind.HURT, hpLost)
            }
        }
        val expired = before.afflicted && !player.wounds.afflicted
        if (expired || hpLost > 0 ||
            before.legSeconds.toInt() != player.wounds.legSeconds.toInt() ||
            before.armSeconds.toInt() != player.wounds.armSeconds.toInt() ||
            before.legBleedSeconds.toInt() != player.wounds.legBleedSeconds.toInt() ||
            before.armBleedSeconds.toInt() != player.wounds.armBleedSeconds.toInt()
        ) progressSystem.saveProgress(player)
        if (player.hp == 0 && !player.isDead) markDead(player, now)
    }

    /** Восстановление и одышка идут по часам сервера, пока игрок в мире. */
    fun updateStamina(player: SimPlayer, now: Long) {
        player.exhausted = StaminaRules.exhaustionState(player.stamina, player.exhausted)
        val from = player.staminaAt
        if (now <= from) return
        player.staminaAt = now
        if (player.isDead) return
        var cursor = from
        while (cursor < now) {
            val dodgeEnd = player.dodgeStartedAt?.let { it + StaminaRules.nanos(StaminaRules.DODGE_SECONDS) }
            if (dodgeEnd != null && cursor < dodgeEnd) {
                // В самом уклонении силы не тратятся на бег и не восстанавливаются.
                cursor = minOf(now, dodgeEnd)
                continue
            }
            if (cursor < player.recoveryReadyAt) {
                cursor = minOf(now, player.recoveryReadyAt)
                continue
            }
            val grounded = if (sites == SiteProfile.CITY) CityMovement.grounded(player.x,player.y,player.z)
                else WorldCollision.grounded(player.x,player.y,player.z)
            if (!grounded) {
                cursor = now
                continue
            }
            val idleAt = player.lastMovedAt + IDLE_AFTER_NANOS
            val idle = cursor >= idleAt
            val next = if (idle) now else minOf(now, idleAt)
            val seconds = (next - cursor) / 1_000_000_000f
            if (seconds > 0f) {
                player.stamina = (player.stamina + StaminaRules.recoveryPerSecond(idle) * seconds)
                    .coerceAtMost(StaminaRules.MAX)
                player.exhausted = StaminaRules.exhaustionState(player.stamina, player.exhausted)
            }
            cursor = next
        }
    }

    fun drainSprint(player: SimPlayer, seconds: Float, now: Long) {
        if (player.isDead || player.dodging(now)) return
        player.stamina = (player.stamina - StaminaRules.SPRINT_DRAIN_PER_SECOND * seconds).coerceAtLeast(0f)
        player.exhausted = StaminaRules.exhaustionState(player.stamina, player.exhausted)
        player.recoveryReadyAt = maxOf(
            player.recoveryReadyAt, now + StaminaRules.nanos(StaminaRules.RECOVERY_DELAY_SECONDS),
        )
    }

    private fun meleeStaminaCost(player: SimPlayer): Float =
        CombatRules.meleeStaminaCost(player.progress.skillLevel(Skill.ONE_HANDED))

    fun spendMeleeStamina(player: SimPlayer, now: Long): Boolean {
        val cost = meleeStaminaCost(player)
        if (!StaminaRules.canPay(player.stamina, player.exhausted, cost)) return false
        player.stamina = (player.stamina - cost).coerceAtLeast(0f)
        player.exhausted = StaminaRules.exhaustionState(player.stamina, player.exhausted)
        player.recoveryReadyAt = maxOf(
            player.recoveryReadyAt, now + StaminaRules.nanos(StaminaRules.RECOVERY_DELAY_SECONDS),
        )
        return true
    }

    fun markDead(player: SimPlayer, now: Long) {
        horseSystem.releaseHorse(player)
        player.isDead = true
        player.cancelSwordSwing()
        player.counterAt = null
        player.guardAt = null
        player.reloadAt = null
        player.dodgeStartedAt = null
        player.stamina = StaminaRules.MAX
        player.exhausted = false
        player.wasSprinting = false
        player.stance = CombatStance.NEUTRAL
        player.stanceReadyAt = Long.MIN_VALUE
        player.swingStance = CombatStance.NEUTRAL
        player.crouching = false
        player.staminaAt = now
        player.recoveryReadyAt = Long.MIN_VALUE
        player.diedAt = now
        player.respawnTimer = Leveling.RESPAWN_SECONDS
        player.wounds = Wounds.NONE
        player.bleedCarry = 0f
        player.woundsAt = now
        progressSystem.saveProgress(player)
    }

    /** Мёртвый игрок возрождается через [Leveling.RESPAWN_SECONDS]: таймер считает сервер,
     * поэтому остальные игроки видят отсчёт. */
    fun respawnPlayers(now: Long) {
        for (player in players.values) {
            if (!player.isDead) continue
            val left = Leveling.RESPAWN_SECONDS - (now - player.diedAt) / 1_000_000_000.0
            if (left > 0.0) {
                player.respawnTimer = left.toFloat()
            } else {
                player.wounds = Wounds.NONE
                player.bleedCarry = 0f
                player.woundsAt = now
                val spawn = if (sites == SiteProfile.CITY) CitySites.spawn() else null
                val x = spawn?.x ?: 0f
                val z = spawn?.z ?: 0f
                val y = if (spawn != null) CityTerrain.walkingHeight(x,z) else 0f
                progressSystem.saveProgress(player.copy(hp = player.maxHp, x = x, y = y, z = z))
                player.isDead = false
                player.hp = player.maxHp
                player.respawnTimer = 0f
                player.x = x
                player.y = y
                player.z = z
                player.updatedAt = now
                player.poseBudget = WorldCollision.PoseBudget()
                player.lastAttackAt = null
                player.lastHitSwingSerial = -1L
                player.respawnCount++
                player.counterAt = null
                player.weapon = Weapon.SWORD
                player.weaponReadyAt = Long.MIN_VALUE
                player.stamina = StaminaRules.MAX
                player.exhausted = false
                player.wasSprinting = false
                player.stance = CombatStance.NEUTRAL
                player.stanceReadyAt = Long.MIN_VALUE
                player.swingStance = CombatStance.NEUTRAL
                player.crouching = false
                player.ridingHorseId = 0L
                player.galloping = false
                player.staminaAt = now
                player.recoveryReadyAt = Long.MIN_VALUE
                player.lastMovedAt = now - IDLE_AFTER_NANOS
                player.dodgeStartedAt = null
                player.dodgeReadyAt = Long.MIN_VALUE
                player.dodgeDirX = 0f
                player.dodgeDirZ = 0f
                player.cancelSwordSwing()
                player.lastSwingAt = null
                player.swingSerial = 0
                player.paidSwingSerial = -1L
                player.swingStartsAtWindup = false
                player.swingStage = 1
                player.swingLinked = false
            }
        }
    }
}
