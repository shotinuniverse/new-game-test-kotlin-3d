package game.server.world

import game.server.world.entities.SimCreep
import game.server.world.entities.SimPlayer
import game.shared.CreepCamp
import game.shared.StealthRules
import game.shared.WorldCollision
import game.shared.WorldRules
import kotlin.math.cos
import kotlin.math.sin

internal const val SESSION_TIMEOUT_NANOS = 30_000_000_000L
internal const val IDLE_AFTER_NANOS = 100_000_000L
internal const val LIMIT = WorldCollision.MAP_LIMIT
internal val ATTACK_COOLDOWN_NANOS = (WorldRules.ATTACK_COOLDOWN * 1_000_000_000L).toLong()
internal const val CREEP_RESPAWN_NANOS = CreepCamp.RESPAWN_SECONDS * 1_000_000_000L
internal val ALERT_MEMORY_NANOS = (StealthRules.ALERT_MEMORY_SECONDS * 1_000_000_000L).toLong()

internal fun SimPlayer.cancelSwordSwing() {
    pendingAttackAt = null
    pendingAttackTargetId = null
    pendingAttackSerial = null
    swingLinking = false
}

internal fun SimPlayer.resetSwordSwing() {
    cancelSwordSwing()
    lastSwingAt = null
    lastAttackAt = null
    lastHitSwingSerial = -1L
    swingStartsAtWindup = false
    swingStage = 1
    swingLinked = false
    paidSwingSerial = -1L
}

/** Направление взгляда крипа на сервере: та же формула, что и у игрока. */
internal fun creepLookX(creep: SimCreep) = sin(creep.yaw)
internal fun creepLookZ(creep: SimCreep) = -cos(creep.yaw)
