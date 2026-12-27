package game.server.world

import game.server.GameClock
import game.server.GameWorld.Outcome
import game.server.world.entities.SimHorse
import game.server.world.entities.SimPlayer
import game.shared.HorseRules
import game.shared.Terrain
import game.shared.WorldSnapshot

internal class HorseSystem(
    private val progressSystem: PlayerProgressSystem,
    private val presence: PlayerPresence,
    private val currentClock: () -> GameClock,
    private val horses: Map<Long, SimHorse>,
    private val snapshot: (Long) -> WorldSnapshot,
) {
    private val clock get() = currentClock()

    /**
     * Посадка в седло и спешивание. Лошадь свободна, пока на ней никто не едет;
     * сервер проверяет расстояние и занятость, а при спешивании сам выбирает
     * свободное место сбоку, чтобы всадник не оказался внутри ограды или стены.
     */
    fun ride(playerId: Long, horseId: Long): Outcome {
        val player = presence.activePlayer(playerId) ?: return Outcome.Refused("Игрок не найден")
        val now = clock.nanoTime()
        if (player.isDead) return Outcome.Refused("Дождитесь возрождения")
        if (horseId == 0L) {
            if (player.ridingHorseId == 0L) return Outcome.Ok(snapshot(playerId))
            val horse = horses[player.ridingHorseId] ?: return Outcome.Ok(snapshot(playerId))
            val (x, y, z) = HorseRules.dismountPoint(horse.x, horse.z, horse.yaw)
            releaseHorse(player)
            progressSystem.updatePosition(player, x, y, z, horse.yaw)
            return Outcome.Ok(snapshot(playerId))
        }
        val horse = horses[horseId] ?: return Outcome.Refused("Лошадь не найдена")
        if (player.ridingHorseId == horseId) return Outcome.Ok(snapshot(playerId))
        if (player.ridingHorseId != 0L) return Outcome.Refused("Сначала спешьтесь")
        if (horse.riderId != 0L) return Outcome.Refused("Лошадь уже занята")
        val dy = Terrain.walkingHeight(horse.x, horse.z) - player.y
        if (!HorseRules.inMountReach(horse.x - player.x, dy, horse.z - player.z)) {
            return Outcome.Refused("Подойдите ближе к лошади")
        }
        player.cancelSwordSwing()
        player.guardAt = null
        player.guard.update(false, now)
        player.crouching = false
        player.galloping = false
        player.ridingHorseId = horseId
        horse.riderId = playerId
        horse.galloping = false
        // Всадник садится там, где стоит лошадь: она не проскакивает сквозь ограду к нему.
        progressSystem.updatePosition(player, horse.x, Terrain.walkingHeight(horse.x, horse.z), horse.z, player.yaw)
        horse.yaw = player.yaw
        return Outcome.Ok(snapshot(playerId))
    }

    fun syncMountedHorse(player: SimPlayer) {
        val horse = horses[player.ridingHorseId] ?: return
        if (horse.riderId != player.id) return
        horse.x = player.x
        horse.z = player.z
        horse.yaw = player.yaw
        horse.galloping = player.galloping && !player.isDead
    }

    fun releaseHorse(player: SimPlayer) {
        horses[player.ridingHorseId]?.let { if (it.riderId == player.id) {
            it.riderId = 0L
            it.galloping = false
        } }
        player.ridingHorseId = 0L
        player.galloping = false
    }

    fun isMounted(player: SimPlayer): Boolean =
        player.ridingHorseId != 0L && horses[player.ridingHorseId]?.riderId == player.id
}
