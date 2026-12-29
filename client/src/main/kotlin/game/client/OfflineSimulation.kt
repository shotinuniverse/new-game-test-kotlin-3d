package game.client

import game.shared.AdventureRules
import game.shared.AdventureState
import game.shared.Attribute
import game.shared.BanditArms
import game.shared.BellQuest
import game.shared.CharacterProgress
import game.shared.CombatEvent
import game.shared.CombatKind
import game.shared.CombatRules
import game.shared.CreepCamp
import game.shared.Durability
import game.shared.FirstQuest
import game.shared.Flintlock
import game.shared.Laboratory
import game.shared.QuestInteraction
import game.shared.ShotPoint
import game.shared.ShotTarget
import game.shared.Skill
import game.shared.StanceRules
import game.shared.StealthRules
import game.shared.SwordGuard
import game.shared.Terrain
import game.shared.Weapon
import game.shared.WorldCollision
import game.shared.WorldRules
import game.shared.WoundRules
import game.shared.Wounds
import kotlin.math.cos
import kotlin.math.sin

internal const val MISFIRE_NOTICE = "Осечка! Пистолет разряжен — нажми R, чтобы перезарядить."

internal class OfflineSimulation(
    private val player: Player,
    private val horses: StableHorses,
    private val battleFeedback: BattleFeedback,
    private val notice: (String, Float) -> Unit,
    private val onShot: (ShotPoint) -> Unit,
    private val roll: () -> Float = kotlin.random.Random::nextFloat,
) {
    val entities = mutableListOf<CombatEntity>()
    val goldDrops = mutableListOf<GoldDrop>()
    val offlineAdventure = AdventureState()
    var offlineProgress = CharacterProgress.START
        private set
    var localBell = 0
        private set
    var localLaboratory = Laboratory.UNSTARTED
        private set
    private var offlineWounds = Wounds.NONE
    private var offlineBleedCarry = 0f
    private var latestCombat = 0L
    private var offlineRespawn = 0
    private val offlineGuard = SwordGuard()
    private var combatNanos = 0L
    private var counterTime = 0f
    private data class LocalShot(
        val projectile: Flintlock.Projectile, val hostile: Boolean, val damageFactor: Float = 1f,
    )
    private val localShots = mutableListOf<LocalShot>()
    var localLoaded = true
        private set
    var localAmmo = 0
        private set
    var localReload = 0f
        private set
    var offlineSwordDurability = Durability.MAX
        private set
    var offlinePistolDurability = Durability.MAX
        private set

    fun projectiles() = localShots.map { it.projectile.view() }

    fun raiseAttribute(attribute: Attribute, target: Int) {
        offlineProgress.raise(attribute, player.level, target)?.let { offlineProgress = it }
    }

    fun applyQuest(target: QuestInteraction, change: game.shared.QuestChange) {
        player.gold += if (target is Laboratory.Station) target.payout(change, offlineProgress) else change.gold
        when (target) {
            is BellQuest.Target -> localBell = change.stage
            is Laboratory.Station -> {
                localLaboratory = change.stage
                offlineProgress = target.practice(offlineProgress, change.stage)
            }
        }
        if (change.xp > 0) player.gainXp(change.xp)
    }

    fun talkToMerchant() {
        val talk = AdventureRules.talkToMerchant(offlineAdventure, offlineProgress)
        offlineProgress = talk.progress
        if (talk.completed) {
            player.gold += talk.gold
            player.gainXp(talk.xp)
            showNotice("Задание выполнено: ${FirstQuest.title}")
            GameAudio.play(SynthSfx.QUEST_COMPLETED, 0.7f)
        } else if (talk.accepted) {
            showNotice("Получено задание: ${FirstQuest.title}")
            GameAudio.play(SynthSfx.QUEST_ACCEPTED, 0.65f)
        }
    }

    fun lootNearbyCorpse(): Boolean {
        val range = WorldRules.INTERACTION_RANGE
        val corpse = entities.filter { it.isDead && !it.looted }
            .minByOrNull { player.position.distanceSquared(it.position) } ?: return false
        if (player.position.distanceSquared(corpse.position) > range*range) return false
        player.gold += corpse.lootGold
        if (corpse.bandit) localAmmo++
        corpse.looted = true
        showNotice("Найдено золото — ${corpse.lootGold}" + if (corpse.bandit) " · пуля" else "")
        return true
    }

    fun buyAmmo(price: Int) {
        player.gold -= price
        localAmmo++
    }

    fun repairGear(weapon: Weapon, cost: Int) {
        player.gold -= cost
        if (weapon == Weapon.SWORD) offlineSwordDurability = Durability.MAX
        else offlinePistolDurability = Durability.MAX
    }

    fun equip(weapon: Weapon) {
        if (player.weapon == weapon) return
        GameAudio.weaponChange(player.weapon, weapon)
        player.equip(weapon)
        localReload = 0f
        player.pistolReloading = false
        counterTime = 0f
    }

    fun reloadPistol() {
        localReload = Flintlock.reloadSeconds(offlineProgress.skillLevel(Skill.PISTOLS))
        player.pistolReloading = true
    }

    fun firePistol(pitch: Float) {
        localLoaded = false
        val factor = Durability.factor(offlinePistolDurability)
        val spreadFactor = Durability.spreadMultiplier(offlinePistolDurability)
        offlinePistolDurability = Durability.wear(offlinePistolDurability, Durability.PISTOL_SHOT_WEAR)
        val skill = offlineProgress.skillLevel(Skill.PISTOLS)
        if (Flintlock.misfires(skill, roll())) {
            val origin = Flintlock.muzzle(player.feet())
            recordLocal(CombatKind.MISFIRE, 0, origin.x, origin.y, origin.z)
            player.misfireAnimation()
            showNotice(MISFIRE_NOTICE, 3.5f)
        } else {
            val spread = WoundRules.pistolSpread(
                Flintlock.spread(offlineProgress.attribute(Attribute.DEXTERITY), skill),
                player.wounds,
            ) * spreadFactor
            makeLocalShot(player.feet(), player.yaw, pitch, spread, hostile = false, damageFactor = factor)
            player.shotAnimation()
        }
    }

    fun step(dt: Float) {
        if (offlineRespawn != player.respawnCount) {
            counterTime = 0f
            localReload = 0f
            player.pistolReloading = false
            player.equip(Weapon.SWORD)
            player.resetStance()
            offlineRespawn = player.respawnCount
        }
        player.wounds = offlineWounds
        updateOfflineCombat(dt)
        if (player.isDead && player.ridingHorseId != 0L)
            horses.dismountLocal(player, placeAtSide = false)
        val bleedingBefore = offlineWounds
        offlineWounds = WoundRules.tick(offlineWounds, dt, offlineProgress)
        player.wounds = offlineWounds
        if (!player.isDead) {
            WoundRules.notice(bleedingBefore, offlineWounds)?.let { showNotice(it, 4f) }
        }
        if (!player.isDead && bleedingBefore.bleeding) {
            val drained = WoundRules.drain(bleedingBefore, dt, offlineBleedCarry)
            offlineBleedCarry = drained.second
            if (drained.first > 0) {
                player.hp = maxOf(0, player.hp - drained.first)
                hurtOfflinePlayer(0)
            }
        }
    }

    private fun showNotice(text: String, duration: Float = 3f) = notice(text, duration)

    fun spawnCreeps(cityWorld: Boolean = false) {
        entities.clear()
        val slots = if (cityWorld) {
            val guardian = game.shared.CitySites.guardian()
            listOf(CreepCamp.Spawn(Laboratory.GUARDIAN,guardian.x,guardian.z))
        } else CreepCamp.slots + Flintlock.bandit
        for (slot in slots) entities.add(CombatEntity().apply { spawn(slot,cityWorld) })
    }

    private fun onOfflineKill(entity: CombatEntity, skill: Skill = Skill.ONE_HANDED) {
        val kill = AdventureRules.afterCreepKill(
            offlineAdventure, offlineProgress, localLaboratory, entity.bandit, entity.guardian, skill,
        )
        offlineProgress = kill.progress
        localLaboratory = kill.laboratory
        if (kill.unlockedCabinet) showNotice(Laboratory.journal(localLaboratory))
        entity.lootGold = kill.gold
        entity.looted = false
    }

    private fun recordLocal(
        kind: CombatKind, amount: Int, x: Float = player.position.x, y: Float = player.position.y + 1.5f,
        z: Float = player.position.z,
    ) {
        battleFeedback.record(CombatEvent(++latestCombat, kind, amount, x, y, z,
            player.position.x, player.position.y + 0.95f, player.position.z), player.position)
    }

    private fun offlineBackstabMultiplier(entity: CombatEntity): Float? {
        if (entity.isDead || !entity.isUnaware()) return null
        val dx = player.position.x - entity.position.x
        val dz = player.position.z - entity.position.z
        // Логическое направление взгляда крипа в одиночной игре — (sin yaw, cos yaw).
        if (!StealthRules.inBackArc(sin(entity.yaw), cos(entity.yaw), dx, dz)) return null
        if (!WorldRules.facingAttack(player.yaw, -dx, -dz)) return null
        if (!Flintlock.bladeClear(player.feet(), entity.feet())) return null
        return StealthRules.backstabMultiplier(
            offlineProgress.attribute(Attribute.DEXTERITY), offlineProgress.skillLevel(Skill.STEALTH),
        )
    }

    fun attack() {
        if (Durability.isBroken(offlineSwordDurability)) {
            showNotice("Клинок сломан — нужен ремонт у мастера")
            return
        }
        if (!WoundRules.swordHits(player.wounds, roll())) {
            // Замах рядом с врагом выдаёт героя, даже если раненый клинок сорвался.
            for (entity in entities) {
                if (entity.isDead) continue
                val dx = entity.position.x - player.position.x
                val dz = entity.position.z - player.position.z
                if (dx * dx + dz * dz <= Player.ATTACK_RANGE * Player.ATTACK_RANGE) entity.alert(player.position)
            }
            player.pulseWoundedArm()
            showNotice("Удар сорвался: раненая рука не слушается")
            return
        }
        val kind = CombatRules.swordHit(offlineProgress, counterTime > 0f)
        val surprised = entities.filter { !it.isDead && offlineBackstabMultiplier(it) != null }.toSet()
        val hits = player.attack(
            entities, kind, offlineProgress.meleeDamageBonus(),
            backstab = ::offlineBackstabMultiplier,
            weaponFactor = Durability.factor(offlineSwordDurability),
        )
        if (hits.isNotEmpty()) {
            counterTime = 0f
            offlineSwordDurability = Durability.wear(offlineSwordDurability, Durability.SWORD_HIT_WEAR)
        }
        for ((entity, damage) in hits) {
            val hitKind = if (entity in surprised) CombatKind.BACKSTAB else kind
            val target = entity.position
            recordLocal(hitKind, damage, target.x, target.y + 0.85f, target.z)
            // Жертва реагирует сразу: разворачивается к обидчику и запоминает его.
            entity.alert(player.position)
            if (entity.isDead) onOfflineKill(entity)
        }
    }

    private fun makeLocalShot(
        feet: ShotPoint, yaw: Float, pitch: Float, spread: Float, hostile: Boolean, damageFactor: Float = 1f,
    ) {
        val origin = Flintlock.muzzle(feet)
        localShots += LocalShot(Flintlock.fire(origin, yaw, pitch, spread), hostile, damageFactor)
        recordLocal(CombatKind.SHOT, 0, origin.x, origin.y, origin.z)
        onShot(origin)
    }

    private fun advanceLocalShots(dt: Float) {
        if (localShots.isEmpty()) return
        val targets = entities.mapIndexedNotNull { index, entity ->
            if (entity.isDead) null else ShotTarget(index.toLong(), entity.feet(),
                if (entity.bandit) 0.31f else 0.35f, if (entity.bandit) 1.55f else 1.4f)
        }
        val playerTarget = if (player.isDead) emptyList() else listOf(ShotTarget(0, player.feet(), 0.31f, 1.5f))
        val shots = localShots.iterator()
        while (shots.hasNext()) {
            val shot = shots.next()
            val impact = shot.projectile.advance(dt, if (shot.hostile) playerTarget else targets) ?: continue
            shots.remove()
            val id = impact.targetId ?: continue
            val damage = maxOf(1, (Flintlock.damage(impact.elapsed, shot.hostile) * shot.damageFactor).toInt())
            if (shot.hostile) {
                if (!player.isDead) hurtOfflinePlayer(player.takeDamage(damage))
            } else {
                val target = entities[id.toInt()]
                if (target.isDead) continue
                val dealt = minOf(StanceRules.outgoingDamage(damage, player.stance), target.hp)
                target.hp -= dealt
                recordLocal(CombatKind.SHOT_HIT, dealt, impact.point.x, impact.point.y, impact.point.z)
                if (target.hp == 0) {
                    target.isDead = true
                    target.deathTime = 0f
                    player.gainXp(CombatRules.CREEP_XP_REWARD)
                    onOfflineKill(target, Skill.PISTOLS)
                }
            }
        }
    }

    fun hurtOfflinePlayer(taken: Int) {
        if (taken > 0) recordLocal(CombatKind.HURT, taken)
        if (taken > 0) {
            val before = offlineWounds
            offlineWounds = WoundRules.consider(
                taken, offlineWounds, offlineProgress,
                roll(), roll(),
                roll(), roll(),
                roll(),
            )
            player.wounds = offlineWounds
            WoundRules.notice(before, offlineWounds)?.let { showNotice(it, 4f) }
        }
        if (player.hp != 0) return
        player.isDead = true
        offlineWounds = Wounds.NONE
        offlineBleedCarry = 0f
        player.wounds = Wounds.NONE
        counterTime = 0f
        player.respawnTimer = Player.RESPAWN_TIME
        localReload = 0f
        player.pistolReloading = false
    }

    private fun updateOfflineCombat(dt: Float) {
        combatNanos += (dt * 1e9).toLong()
        val now = combatNanos
        offlineGuard.update(player.blocking, now)
        advanceLocalShots(dt)
        if (localReload > 0f) {
            localReload = (localReload - dt).coerceAtLeast(0f)
            if (localReload == 0f) {
                localAmmo--
                localLoaded = true
                player.pistolReloading = false
            }
        }
        counterTime = (counterTime - dt).coerceAtLeast(0f)
        for (entity in entities) {
            entity.update(dt, player.position,
                offlineProgress.detectionRange(player.wardrobe.detectionRange), player.isCrouching)
            val limit = if (player.cityWorld) game.shared.CityMovement.LIMIT else WorldCollision.MAP_LIMIT
            entity.position.x = entity.position.x.coerceIn(-limit, limit)
            entity.position.z = entity.position.z.coerceIn(-limit, limit)
            entity.position.y = if (player.cityWorld)
                game.shared.CityTerrain.walkingHeight(entity.position.x,entity.position.z)
            else Terrain.height(entity.position.x, entity.position.z)
            if (entity.isDead) continue
            val damage = if (entity.bandit) {
                val action = entity.actArmed(
                    dt, player, offlineProgress.detectionRange(player.wardrobe.detectionRange + CombatRules.BANDIT_DETECTION_BONUS), now,
                    player.isCrouching,
                )
                if (action == BanditArms.Action.FIRE) {
                    val origin = Flintlock.muzzle(entity.feet())
                    val target = player.feet().let { it.copy(y = it.y + 1.05f) }
                    makeLocalShot(
                        entity.feet(), entity.yaw, Flintlock.pitch(origin, target), CombatRules.BANDIT_SHOT_SPREAD, hostile = true,
                    )
                }
                if (action == BanditArms.Action.SWING) entity.tryAttack(player, now) else 0
            } else if (!player.isDead) entity.tryAttack(player, now) else 0
            if (damage > 0) {
                val taken = player.takeDamage(damage) { reduced ->
                    val blocked = if (player.blocking && !entity.guardian) offlineGuard.absorb(reduced, player.yaw,
                        entity.position.x-player.position.x, entity.position.z-player.position.z, now, entity.windupAt,
                        offlineProgress, player.stance, weaponCanBlock = player.meleeWeaponCanBlock) else 0
                    if (blocked > 0) {
                        offlineSwordDurability = Durability.wear(offlineSwordDurability, Durability.PARRY_WEAR)
                        if (blocked == reduced) {
                            if (CombatRules.canCounter(offlineProgress)) counterTime = CombatRules.COUNTER_SECONDS
                            player.parryAnimation()
                            entity.stagger()
                            recordLocal(CombatKind.PARRY, reduced, y = player.position.y + 1.75f)
                            return@takeDamage reduced
                        }
                        recordLocal(CombatKind.ABSORBED, blocked, y = player.position.y + 1.75f)
                    }
                    blocked
                }
                hurtOfflinePlayer(taken)
            }
        }
        player.pickUpGold(goldDrops)
    }

}
