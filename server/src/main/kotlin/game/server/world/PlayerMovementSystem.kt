package game.server.world

import game.server.GameClock
import game.server.world.entities.SimPlayer
import game.shared.CombatRules
import game.shared.CityMovement
import game.shared.CityTerrain
import game.shared.SiteProfile
import game.shared.Durability
import game.shared.HorseRules
import game.shared.StaminaRules
import game.shared.Terrain
import game.shared.Weapon
import game.shared.WorldCollision
import game.shared.WorldSnapshot
import game.shared.WoundRules
import kotlin.math.cos
import kotlin.math.sin

internal class PlayerMovementSystem(
    private val horseSystem: HorseSystem,
    private val vitals: PlayerVitalsSystem,
    private val progressSystem: PlayerProgressSystem,
    private val presence: PlayerPresence,
    private val currentClock: () -> GameClock,
    private val snapshot: (Long) -> WorldSnapshot,
    private val canBlockWeapon: (SimPlayer) -> Boolean = { true },
    private val sites: SiteProfile = SiteProfile.LEGACY,
) {
    private val clock get() = currentClock()
    private fun ground(x: Float, z: Float) =
        if (sites == SiteProfile.CITY) CityTerrain.walkingHeight(x,z) else Terrain.walkingHeight(x,z)

    private fun resolve(
        x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, dt: Float,
        budget: WorldCollision.PoseBudget? = null,
        speed: Float = WorldCollision.MAX_HORIZONTAL_SPEED,
    ) = if (sites == SiteProfile.CITY)
        CityMovement.resolvePose(x,y,z,nx,ny,nz,dt,budget,speed)
    else WorldCollision.resolvePose(x,y,z,nx,ny,nz,dt,budget,speed)

    fun move(playerId: Long, forward: Int, strafe: Int, turn: Int): WorldSnapshot? {
        val player = presence.activePlayer(playerId) ?: return null
        val now = clock.nanoTime()
        player.wasSprinting = false
        vitals.updateStamina(player, now)
        if (player.isDead) return snapshot(playerId)
        val dt = player.consumeMovementTime(now)
        val yaw = player.yaw + turn * TURN_SPEED * dt
        val length = kotlin.math.hypot(forward.toFloat(), strafe.toFloat()).coerceAtLeast(1f)
        val step = WorldCollision.WALK_SPEED * WoundRules.speedFactor(player.wounds) * dt / length
        val nx = player.x + (sin(yaw) * forward + cos(yaw) * strafe) * step
        val nz = player.z + (-cos(yaw) * forward + sin(yaw) * strafe) * step
        val grounded = player.y <= ground(player.x, player.z) + 0.02f
        fun walk(x: Float, z: Float): Triple<Float, Float, Float> {
            val limit = if (sites == SiteProfile.CITY) CityMovement.LIMIT else LIMIT
            val ground = ground(x.coerceIn(-limit, limit), z.coerceIn(-limit, limit))
            val y = if (grounded) ground else maxOf(player.y, ground)
            return resolve(player.x, player.y, player.z, x, y, z, dt)
        }
        var next = walk(nx, nz)
        // Slide along a wall only when the diagonal step cannot advance.
        if (next.first == player.x && next.third == player.z && nx != player.x && nz != player.z) {
            next = walk(nx, player.z)
            if (next.first == player.x) next = walk(player.x, nz)
        }
        val moved = next.first != player.x || next.third != player.z
        progressSystem.updatePosition(player, next.first, next.second, next.third, yaw)
        if (moved) player.lastMovedAt = now

        return snapshot(playerId)
    }

    fun setPose(
        playerId: Long, x: Float, y: Float, z: Float, yaw: Float, respawnCount: Int?,
        blocking: Boolean = false, sprinting: Boolean = false, crouching: Boolean = false,
        galloping: Boolean = false,
    ): WorldSnapshot? {
        val player = presence.activePlayer(playerId) ?: return null
        val now = clock.nanoTime()
        vitals.updateStamina(player, now)
        if (player.isDead || (respawnCount ?: 0) != player.respawnCount) return snapshot(playerId)
        val mounted = horseSystem.isMounted(player)
        if (!mounted) {
            player.ridingHorseId = 0L
            player.galloping = false
        }
        // Присед — намерение игрока, как блок и бег: сервер лишь хранит его для
        // обнаружения врагами и раздаёт остальным в снимке. В седле не приседают.
        player.crouching = crouching && !mounted
        if (!player.blocking(now)) player.guard.update(false, now)
        // Во время уклонения нельзя поднять блок: сначала нужно закончить манёвр.
        val canUseBlock = canBlockWeapon(player)
        val wantsBlock = blocking && !player.dodging(now) && !mounted
        // Поднятый блок отменяет ещё не разрешённый удар текущего взмаха.
        if (wantsBlock) player.cancelSwordSwing()
        player.guardAt = if (wantsBlock && canUseBlock && CombatRules.canBlock(player.progress) && player.weapon == Weapon.SWORD &&
            !Durability.isBroken(player.swordDurability) && now >= player.weaponReadyAt) now else null
        player.guard.update(player.guardAt != null, now)
        val elapsed = player.consumeMovementTime(now)
        val fromX = player.x
        val fromZ = player.z
        player.galloping = galloping && mounted
        val (nx, ny, nz) = resolve(
            player.x, player.y, player.z, x, y, z, elapsed, player.poseBudget,
            if (mounted) HorseRules.maxHorizontalSpeed(player.galloping)
            else WoundRules.maxHorizontalSpeed(player.wounds),
        )
        progressSystem.updatePosition(player, nx, ny, nz, yaw)
        val moved = kotlin.math.hypot(nx - fromX, nz - fromZ)
        if (moved > 0.0005f) player.lastMovedAt = now
        if (mounted) {
            horseSystem.syncMountedHorse(player)
            player.wasSprinting = false
            return snapshot(playerId)
        }
        // Бег клиент объявляет флагом SPRINT в POSE. Если он уже остановился из-за нуля,
        // запоздавший POSE без флага всё равно должен списать последний быстрый отрезок:
        // иначе сервер оставит 1–2 силы и не включит одышку.
        val fastStep = elapsed > 0f && moved > 0f && !player.dodging(now) &&
            moved / elapsed > (WorldCollision.WALK_SPEED + StaminaRules.SPRINT_SPEED_THRESHOLD) *
                WoundRules.speedFactor(player.wounds)
        val missedSprint = StaminaRules.SPRINT_DRAIN_PER_SECOND * elapsed
        if (!player.exhausted && fastStep &&
            (sprinting || player.wasSprinting && player.stamina <= missedSprint)
        ) {
            vitals.drainSprint(player, elapsed, now)
        }
        player.wasSprinting = sprinting && !player.exhausted

        return snapshot(playerId)
    }

    /**
     * Уклонение исполняет сервер: он проверяет опору, блок, перезарядку, замах,
     * готовность оружия, свой откат и остаток выносливости. Направление берётся
     * из осей, которые клиент держал в момент нажатия, и его последнего yaw.
     * Отказ не тратит силы и не увеличивает серию — клиент сверит снимок и откатит прогноз.
     */
    fun dodge(playerId: Long, respawnCount: Int, forward: Int, strafe: Int): WorldSnapshot? {
        val player = presence.activePlayer(playerId) ?: return null
        val now = clock.nanoTime()
        player.wasSprinting = false
        vitals.updateStamina(player, now)
        if (player.isDead || respawnCount != player.respawnCount) return snapshot(playerId)
        if (player.ridingHorseId != 0L) return snapshot(playerId)
        if (player.blocking(now) || player.reloadAt != null || player.dodging(now)) return snapshot(playerId)
        if (now < player.weaponReadyAt) return snapshot(playerId)
        val swingAge = player.lastSwingAt?.let { now - it }
        if (swingAge != null && swingAge < ATTACK_COOLDOWN_NANOS - DODGE_NETWORK_ALLOWANCE_NANOS) return snapshot(playerId)
        if (now + DODGE_NETWORK_ALLOWANCE_NANOS < player.dodgeReadyAt) return snapshot(playerId)
        val grounded = if (sites == SiteProfile.CITY)
            CityMovement.grounded(player.x,player.y,player.z,DODGE_GROUND_TOLERANCE)
        else WorldCollision.grounded(player.x, player.y, player.z, DODGE_GROUND_TOLERANCE)
        if (!grounded) return snapshot(playerId)
        if (!StaminaRules.canDodge(player.stamina, player.exhausted)) return snapshot(playerId)

        val back = if (forward == 0 && strafe == 0) -1 else forward
        val length = kotlin.math.hypot(back.toFloat(), strafe.toFloat()).coerceAtLeast(1f)
        player.dodgeDirX = (sin(player.yaw) * back - cos(player.yaw) * strafe) / length
        player.dodgeDirZ = (-cos(player.yaw) * back - sin(player.yaw) * strafe) / length
        player.dodgeSerial++
        player.dodgeStartedAt = now
        player.dodgeReadyAt = now + StaminaRules.nanos(StaminaRules.DODGE_COOLDOWN_SECONDS)
        player.stamina = (player.stamina - StaminaRules.DODGE_COST).coerceAtLeast(0f)
        player.exhausted = StaminaRules.exhaustionState(player.stamina, player.exhausted)
        player.recoveryReadyAt = maxOf(
            player.recoveryReadyAt, now + StaminaRules.nanos(StaminaRules.RECOVERY_DELAY_SECONDS),
        )
        // Уклонение отменяет стойку и незавершённую связку, как и на клиенте.
        player.guardAt = null
        player.guard.update(false, now)
        player.cancelSwordSwing()
        return snapshot(playerId)
    }

    private fun SimPlayer.consumeMovementTime(now: Long): Float {
        val elapsed = now - updatedAt
        if (elapsed <= 0) return 0f
        updatedAt = now
        return (elapsed / 1_000_000_000.0).toFloat().coerceAtMost(WorldCollision.POSE_BUDGET_SECONDS)
    }

    private companion object {
        const val TURN_SPEED = 1.5f
        const val DODGE_NETWORK_ALLOWANCE_NANOS = 100_000_000L
        const val DODGE_GROUND_TOLERANCE = 0.2f
    }
}
