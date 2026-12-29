package game.server.world.entities

import game.shared.AdventureState
import game.shared.PlayerEquipment
import game.shared.CombatEvent
import game.shared.CharacterProgress
import game.shared.SwordGuard
import game.shared.WorldCollision
import game.shared.Wardrobe
import game.shared.CombatRules
import game.shared.StaminaRules
import game.shared.CombatStance
import game.shared.Weapon
import game.shared.Wounds
import game.shared.Durability
import game.shared.ShotPoint

internal data class SimPlayer(
    val id: Long,
    var x: Float,
    var y: Float,
    var z: Float,
    var yaw: Float,
    var updatedAt: Long,
    var poseBudget: WorldCollision.PoseBudget = WorldCollision.PoseBudget(),
    var lastSeenAt: Long,
    var hp: Int,
    var maxHp: Int,
    var gold: Int,
    var xp: Int,
    var level: Int,
    var isDead: Boolean,
    var respawnTimer: Float,
    var diedAt: Long,
    var lastAttackAt: Long? = null,
    var lastHitSwingSerial: Long = -1L,
    var pendingAttackAt: Long? = null,
    var pendingAttackTargetId: Long? = null,
    var pendingAttackSerial: Long? = null,
    var swingSerial: Long = 0,
    var lastSwingAt: Long? = null,
    var swingStartsAtWindup: Boolean = false,
    var swingStage: Int = 1,
    var swingLinked: Boolean = false,
    var swingLinking: Boolean = false,
    var swingWeaponDef: game.shared.WeaponDefinition? = null,
    var swingWeaponInvId: Long? = null,
    var swingFromX: Float = 0f,
    var swingFromZ: Float = 0f,
    var swingStartYaw: Float = 0f,
    var paidSwingSerial: Long = -1L,
    var stamina: Float = StaminaRules.MAX,
    var exhausted: Boolean = false,
    var wasSprinting: Boolean = false,
    var staminaAt: Long,
    var recoveryReadyAt: Long = Long.MIN_VALUE,
    var lastMovedAt: Long,
    var dodgeStartedAt: Long? = null,
    var dodgeReadyAt: Long = Long.MIN_VALUE,
    var dodgeSerial: Long = 0,
    var dodgeDirX: Float = 0f,
    var dodgeDirZ: Float = 0f,
    var respawnCount: Int = 0,
    var adventure: AdventureState = AdventureState(),
    var progress: CharacterProgress = CharacterProgress.START,
    var wardrobe: Wardrobe = Wardrobe(),
    var equipment: PlayerEquipment = PlayerEquipment(),
    var meleeType: String = game.shared.GameItems.SWORD,
    val combat: ArrayDeque<CombatEvent> = ArrayDeque(),
    var counterAt: Long? = null,
    var guardAt: Long? = null,
    val guard: SwordGuard = SwordGuard(CombatRules.NETWORK_ALLOWANCE),
    var stance: CombatStance = CombatStance.NEUTRAL,
    var stanceReadyAt: Long = Long.MIN_VALUE,
    /** Стойка, в которой начат текущий взмах: удар не меняет множитель на лету. */
    var swingStance: CombatStance = CombatStance.NEUTRAL,
    var laboratory: Int = 0,
    var bellQuest: Int = 0,
    var weapon: Weapon = Weapon.SWORD,
    var pistolLoaded: Boolean = true,
    var reloadAt: Long? = null,
    var reloadPistolInvId: Long? = null,
    var weaponReadyAt: Long = Long.MIN_VALUE,
    var wounds: Wounds = Wounds.NONE,
    var woundsAt: Long = 0L,
    var bleedCarry: Float = 0f,
    var swordDurability: Int = Durability.MAX,
    var pistolDurability: Int = Durability.MAX,
    var crouching: Boolean = false,
    var ridingHorseId: Long = 0L,
    var galloping: Boolean = false,
) : Positioned {
    override fun feet() = ShotPoint(x, y, z)
    fun receive(event: CombatEvent) {
        if (combat.size == 16) combat.removeFirst()
        combat.addLast(event)
    }

    fun blocking(now: Long) = !isDead && guardAt?.let { now - it in 0L..650_000_000L } == true
    fun dodging(now: Long): Boolean {
        val started = dodgeStartedAt ?: return false
        return now >= started && now - started < StaminaRules.nanos(StaminaRules.DODGE_SECONDS)
    }
}
