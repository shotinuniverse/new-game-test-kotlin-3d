package game.server.world

import game.server.world.entities.SimPlayer
import game.shared.CombatEvent
import game.shared.CombatKind
import game.shared.ShotPoint
import java.util.UUID

internal class CombatEventSystem(
    private val players: Map<Long, SimPlayer>,
) {
    val combatStream = UUID.randomUUID().toString()
    private var nextCombatEvent = 0L

    /** Осечку видят и слышат все ближние игроки; пули и порохового облака нет. */
    fun emitMisfire(shooter: SimPlayer, muzzle: ShotPoint) {
        val event = CombatEvent(
            ++nextCombatEvent, CombatKind.MISFIRE, 0,
            muzzle.x, muzzle.y, muzzle.z,
            shooter.x, shooter.y + 0.95f, shooter.z,
            attackerId = shooter.id,
        )
        for (observer in players.values) {
            if (observer.feet().distanceSquared(muzzle) < 28f * 28f) observer.receive(event)
        }
    }

    fun broadcastCombat(source: SimPlayer, event: CombatEvent) {
        for (observer in players.values) {
            if (observer.feet().distanceSquared(source.feet()) < 28f * 28f) observer.receive(event)
        }
    }

    fun record(
        player: SimPlayer, kind: CombatKind, amount: Int,
        x: Float = player.x, y: Float = player.y + 1.5f, z: Float = player.z,
    ) {
        player.receive(CombatEvent(
            ++nextCombatEvent, kind, amount, x, y, z, player.x, player.y + 0.95f, player.z,
        ))
    }

    fun nextEventId(): Long = ++nextCombatEvent
}
