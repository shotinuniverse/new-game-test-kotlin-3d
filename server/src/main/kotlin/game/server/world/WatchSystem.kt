package game.server.world

import game.server.GameClock
import game.server.world.entities.SimPlayer
import game.server.world.entities.WatchGuard
import game.shared.CombatEvent
import game.shared.CombatKind
import game.shared.CombatRules
import game.shared.Flintlock
import game.shared.StanceRules
import game.shared.Terrain
import game.shared.Weapon
import kotlin.math.atan2

internal class WatchSystem(
    private val progressSystem: PlayerProgressSystem,
    private val inventory: InventorySystem,
    private val events: CombatEventSystem,
    private val damageSystem: DamageSystem,
    private val presence: PlayerPresence,
    private val currentClock: () -> GameClock,
    private val players: Map<Long, SimPlayer>,
    private val watch: List<WatchGuard>,
) {
    private val clock get() = currentClock()

    fun updateWatch(now: Long, dt: Float) {
        for ((index,guard) in watch.withIndex()) {
            val patrolPose = guard.route?.sample(clock.epochMillis()/1000.0)
            val cityPatrol = patrolPose?.first
            if (!guard.initialized && cityPatrol != null) {
                guard.x = cityPatrol.x
                guard.z = cityPatrol.z
                guard.initialized = true
            }
            val lastCityUpdate = guard.lastCityUpdate
            if (cityPatrol != null && guard.target == 0L && guard.strikeAt == null &&
                players.values.none { !it.isDead && presence.sessionIsActive(it,now) &&
                    (kotlin.math.hypot(it.x-guard.x,it.z-guard.z)<game.shared.CityInterest.RELEASE ||
                     kotlin.math.hypot(it.x-cityPatrol.x,it.z-cityPatrol.z)<game.shared.CityInterest.ACTIVATE) }) {
                guard.x=cityPatrol.x
                guard.z=cityPatrol.z
                guard.yaw=patrolPose?.second ?: guard.yaw
                guard.lastCityUpdate=now
                guard.navigation.reset()
                continue
            }
            val distant = cityPatrol != null && guard.target == 0L && players.values.none {
                !it.isDead && presence.sessionIsActive(it,now) &&
                    kotlin.math.hypot(it.x-guard.x,it.z-guard.z) < 180f
            }
            if (distant && lastCityUpdate != null && now-lastCityUpdate < 500_000_000L) continue
            val movementDt = if (distant && lastCityUpdate != null)
                ((now-lastCityUpdate)/1_000_000_000f).coerceIn(0f,.5f) else dt
            if (cityPatrol != null) guard.lastCityUpdate = now
            val tracked = players[guard.target]
            if (guard.target != 0L && (tracked == null || !presence.sessionIsActive(tracked,now))) {
                if (guard.missingSince == null) guard.missingSince = now
                if (now - guard.missingSince!! < 60_000_000_000L) continue
            } else guard.missingSince = null
            var target = players[guard.target]?.takeIf {
                !it.isDead && presence.sessionIsActive(it,now) && (guard.hostile || guard.warnings >= 3 || it.weapon != Weapon.HOLSTERED) &&
                    it.distanceSquaredTo(guard.x,guard.ground(),guard.z) < 225f
            }
            if (target == null) {
                guard.target = 0
                guard.warnings = 0
                guard.hostile = false
                guard.strikeAt = null
                guard.attackEndsAt = 0L
                guard.missingSince = null
                guard.navigation.reset()
                target = players.values.filter {
                    !it.isDead && presence.sessionIsActive(it,now) && it.weapon != Weapon.HOLSTERED &&
                        it.distanceSquaredTo(guard.x,guard.ground(),guard.z) < 36f
                }.minByOrNull { it.distanceSquaredTo(guard.x,guard.ground(),guard.z) }
                if (target == null) {
                    val incident = watch.firstOrNull { it !== guard && it.target != 0L && it.warnings >= 3 }
                    target = incident?.let { players[it.target] }?.takeIf {
                        !it.isDead && presence.sessionIsActive(it, now) &&
                            it.distanceSquaredTo(guard.x,guard.ground(),guard.z) < 225f
                    }
                    if (target != null) {
                        guard.warnings = 3
                        guard.hostile = incident!!.hostile
                        guard.weaponReadyAt = now + (Flintlock.DRAW_SECONDS * 1_000_000_000L).toLong()
                    }
                }
                if (target != null) { guard.target = target.id; guard.nextWarning = now }
            }
            if (target != null) {
                val incident = watch.firstOrNull { it !== guard && it.target == target.id && it.warnings >= 3 }
                if (incident != null && guard.warnings < 3) {
                    guard.warnings = 3
                    guard.weaponReadyAt = now + (Flintlock.DRAW_SECONDS * 1_000_000_000L).toLong()
                }
                if (incident?.hostile == true) guard.hostile = true
            }
            val phase = ((clock.epochMillis()/1000.0 + index*34) % 68).toFloat()
            val patrolZ = 23f + (if (phase < 34f) phase/34f else (68f-phase)/34f)*25f
            val patrolX = cityPatrol?.x ?: guard.homeX
            val patrolTargetZ = cityPatrol?.z ?: patrolZ
            val dx = (target?.x ?: patrolX)-guard.x
            val dz = (target?.z ?: patrolTargetZ)-guard.z
            val distance = kotlin.math.hypot(dx,dz)
            if (now >= guard.attackEndsAt && distance > if (target == null) 0.1f else 1.2f) {
                val speed = if (target != null && guard.warnings >= 3) 3f else 1.4f
                val step = if (target == null) movementDt*speed else minOf(movementDt*speed, (distance - 1.2f).coerceAtLeast(0f))
                val (nx,nz) = guard.navigation.step(guard.x,guard.z,target?.x ?: patrolX,target?.z ?: patrolTargetZ,step)
                if (nx != guard.x || nz != guard.z) guard.yaw = atan2(nx-guard.x,nz-guard.z)
                guard.x = nx
                guard.z = nz
            }
            if (target != null && distance < 6f && guard.warnings < 3 && now >= guard.nextWarning) {
                guard.warnings++
                if (guard.warnings == 3) guard.weaponReadyAt = now + (Flintlock.DRAW_SECONDS * 1_000_000_000L).toLong()
                guard.nextWarning = now + 4_000_000_000L
            }
            val strikeAt = guard.strikeAt
            if (strikeAt != null && now >= strikeAt) {
                guard.strikeAt = null
                if (target == null || !guard.hostile ||
                    target.distanceSquaredTo(guard.x,guard.ground(),guard.z) >= 1.7f * 1.7f ||
                    !guard.navigation.canReach(guard.x,guard.z,target.x,target.z)) continue
                val damage = StanceRules.incomingDamage(
                    CombatRules.mitigatedDamage(15, inventory.itemBonuses(target.id).defense, target.wardrobe.protection),
                    target.stance,
                )
                val blocked = if (target.blocking(now))
                    target.guard.absorb(damage, target.yaw, guard.x-target.x, guard.z-target.z,
                        now, strikeAt - 250_000_000L, target.progress, target.stance) else 0
                if (blocked > 0) {
                    inventory.wearSword(target)
                    val parried = blocked == damage
                    events.broadcastCombat(target, CombatEvent(events.nextEventId(),
                        if (parried) CombatKind.PARRY else CombatKind.ABSORBED, blocked,
                        target.x, target.y + 1.75f, target.z, guard.x, target.y + 0.95f, guard.z,
                        target.id, guard.id))
                    if (parried) {
                        guard.nextAttack = now + (CombatRules.STAGGER_SECONDS * 1e9).toLong()
                        if (CombatRules.canCounter(target.progress)) target.counterAt = now
                    }
                }
                damageSystem.hurtPlayer(target, damage - blocked, now, mitigated = true)
                if (target.isDead) {
                    target.gold = (target.gold - 1000).coerceAtLeast(0)
                    progressSystem.saveProgress(target)
                }
            } else if (strikeAt == null && target != null && guard.hostile &&
                target.distanceSquaredTo(guard.x,guard.ground(),guard.z) < 1.5f * 1.5f &&
                guard.navigation.canReach(guard.x,guard.z,target.x,target.z) &&
                now >= guard.nextAttack && now >= guard.weaponReadyAt && now >= guard.attackEndsAt) {
                guard.yaw = atan2(target.x - guard.x, target.z - guard.z)
                guard.strikeAt = now + 250_000_000L
                guard.attackEndsAt = now + 500_000_000L
                guard.nextAttack = now + 1_200_000_000L
            }
        }
    }
}
