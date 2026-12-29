package game.server.world

import game.server.GameClock
import game.server.GameWorld.Outcome
import game.server.TownResidents
import game.server.WorldPersistence
import game.server.world.entities.FlyingShot
import game.server.world.entities.SimCreep
import game.server.world.entities.SimItem
import game.server.world.entities.SimPlayer
import game.server.world.entities.WatchGuard
import game.shared.Attribute
import game.shared.CombatKind
import game.shared.CombatStance
import game.shared.Durability
import game.shared.Flintlock
import game.shared.ShotPoint
import game.shared.ShotTarget
import game.shared.Skill
import game.shared.StanceRules
import game.shared.Weapon
import game.shared.WorldSnapshot
import game.shared.WoundRules

internal class RangedCombatSystem(
    private val progressSystem: PlayerProgressSystem,
    private val inventory: InventorySystem,
    private val events: CombatEventSystem,
    private val damageSystem: DamageSystem,
    private val creepCombat: CreepCombat,
    private val presence: PlayerPresence,
    private val rolls: CombatRolls,
    private val currentClock: () -> GameClock,
    private val players: Map<Long, SimPlayer>,
    private val inventories: MutableMap<Long, MutableList<SimItem>>,
    private val creeps: List<SimCreep>,
    private val watch: List<WatchGuard>,
    private val townResidents: TownResidents,
    private val bullets: MutableList<FlyingShot>,
    private val snapshot: (Long) -> WorldSnapshot,
    private val persistence: WorldPersistence,
) {
    private val clock get() = currentClock()

    fun equip(id: Long, weapon: Weapon): Outcome {
        val player = presence.activePlayer(id) ?: return Outcome.Refused("Игрок не найден")
        if (player.isDead) return Outcome.Refused("Дождитесь возрождения")
        if (player.weapon != weapon) {
            player.resetSwordSwing()
            player.weapon = weapon
            player.weaponReadyAt = clock.nanoTime() + (Flintlock.DRAW_SECONDS * 1_000_000_000L).toLong()
            player.reloadAt = null
            player.guardAt = null
            player.counterAt = null
        }
        return Outcome.Ok(snapshot(id))
    }

    fun reload(id: Long): Outcome {
        val player = presence.activePlayer(id) ?: return Outcome.Refused("Игрок не найден")
        val now = clock.nanoTime()
        if (player.isDead || player.ridingHorseId != 0L || player.weapon != Weapon.PISTOL || now < player.weaponReadyAt)
            return Outcome.Refused("Пистолет ещё не готов")
        if (player.pistolLoaded || player.reloadAt != null) return Outcome.Ok(snapshot(id))
        if (inventory.ammo(id) == null) return Outcome.Refused("Нет пуль")
        player.reloadAt = now + (Flintlock.reloadSeconds(player.progress.skillLevel(Skill.PISTOLS)) * 1_000_000_000L).toLong()
        return Outcome.Ok(snapshot(id))
    }

    fun fire(id: Long, pitch: Float): Outcome {
        val player = presence.activePlayer(id) ?: return Outcome.Refused("Игрок не найден")
        val now = clock.nanoTime()
        if (player.isDead || player.ridingHorseId != 0L || player.weapon != Weapon.PISTOL || now < player.weaponReadyAt)
            return Outcome.Refused("Пистолет ещё не готов")
        if (!player.pistolLoaded) return Outcome.Refused("Пистолет не заряжен")
        if (Durability.isBroken(player.pistolDurability)) return Outcome.Refused("Пистолет сломан")
        watch.filter { it.target == id && it.warnings >= 3 }.forEach { it.hostile = true }
        val damageFactor = Durability.factor(player.pistolDurability)
        val spreadFactor = Durability.spreadMultiplier(player.pistolDurability)
        player.pistolLoaded = false
        player.pistolDurability = Durability.wear(player.pistolDurability, Durability.PISTOL_SHOT_WEAR)
        persistPistolState(player)
        // Заряд расходуется в любом случае. Осечка не создаёт пулю, дым и выстрел;
        // повторный FIRE до перезарядки отклоняется до броска, поэтому не переигрывает исход.
        if (Flintlock.misfires(player.progress.skillLevel(Skill.PISTOLS), rolls.fireRoll())) {
            events.emitMisfire(player, Flintlock.muzzle(player.feet()))
            return Outcome.Ok(snapshot(id))
        }
        startShot(player.feet(), player.yaw, pitch,
            WoundRules.pistolSpread(
                Flintlock.spread(player.progress.attribute(Attribute.DEXTERITY), player.progress.skillLevel(Skill.PISTOLS)),
                player.wounds,
            ) * spreadFactor,
            player, player.stance, damageFactor)
        return Outcome.Ok(snapshot(id))
    }

    fun finishReloads(now: Long) {
        for (player in players.values) {
            val deadline = player.reloadAt ?: continue
            if (now < deadline) continue
            val round = inventory.ammo(player.id)
            if (!player.isDead && round != null) {
                persistence.queueInventoryDelete(player.id, round)
                inventories[player.id]?.remove(round)
                player.pistolLoaded = true
                persistPistolState(player)
            }
            player.reloadAt = null
        }
    }

    private fun persistPistolState(player: SimPlayer) {
        val item = player.equipment.pistolId?.let { pid -> inventories[player.id]?.firstOrNull { it.id == pid } }
        if (item != null) {
            item.durability = player.pistolDurability
            item.loaded = player.pistolLoaded
            persistence.markInventoryUpdate(player.id, item)
        } else {
            progressSystem.saveProgress(player)
        }
    }

    fun startShot(
        feet: ShotPoint, yaw: Float, pitch: Float, spread: Float, shooter: SimPlayer?,
        stance: CombatStance = CombatStance.NEUTRAL,
        damageFactor: Float = 1f,
    ) {
        val muzzle = Flintlock.muzzle(feet)
        townResidents.shot(muzzle, clock.nanoTime())
        bullets += FlyingShot(Flintlock.fire(muzzle, yaw, pitch, spread), shooter, stance, damageFactor)
        for (observer in players.values) {
            if (observer.feet().distanceSquared(muzzle) < 28f * 28f)
                events.record(observer, CombatKind.SHOT, 0, muzzle.x, muzzle.y, muzzle.z)
        }
    }

    fun advanceShots(now: Long, dt: Float) {
        if (bullets.isEmpty()) return
        val hostileTargets = creeps.filterNot { it.isDead }.map {
            ShotTarget(it.slot.id, it.feet(), if (it.bandit) 0.31f else 0.35f, if (it.bandit) 1.55f else 1.4f)
        }
        val playerTargets = players.values.filterNot { it.isDead }.map { ShotTarget(it.id, it.feet(), 0.31f, 1.5f) }
        val iterator = bullets.iterator()
        while (iterator.hasNext()) {
            val shot = iterator.next()
            val owner = shot.owner
            if (owner != null && players[owner.id] !== owner) {
                iterator.remove()
                continue
            }
            val result = shot.projectile.advance(dt, if (owner == null) playerTargets else hostileTargets) ?: continue
            iterator.remove()
            val id = result.targetId ?: continue
            val damage = maxOf(1, (Flintlock.damage(result.elapsed, owner == null) * shot.damageFactor).toInt())
            if (owner == null) {
                players[id]?.takeUnless { it.isDead }?.let { damageSystem.hurtPlayer(it, damage, now) }
            } else {
                creeps.firstOrNull { it.slot.id == id && !it.isDead }?.let {
                    creepCombat.hitCreep(it, owner, StanceRules.outgoingDamage(damage, shot.stance), Skill.PISTOLS, now,
                        CombatKind.SHOT_HIT)
                }
            }
        }
    }
}
