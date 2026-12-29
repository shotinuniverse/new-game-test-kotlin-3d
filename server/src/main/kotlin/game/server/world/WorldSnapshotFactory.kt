package game.server.world

import game.server.world.entities.FlyingShot
import game.server.world.entities.SimCreep
import game.server.world.entities.SimHorse
import game.server.world.entities.SimItem
import game.server.world.entities.SimPlayer
import game.server.world.entities.WatchGuard
import game.shared.ChestSnapshot
import game.shared.CombatRules
import game.shared.Durability
import game.shared.EntitySnapshot
import game.shared.Flintlock
import game.shared.HorseSnapshot
import game.shared.InventoryEntry
import game.shared.PlayerSnapshot
import game.shared.Skill
import game.shared.StaminaRules
import game.shared.Terrain
import game.shared.Weapon
import game.shared.WorldRules
import game.shared.WorldSnapshot
import game.shared.WeaponDefinition
import game.shared.WeaponRules

internal object WorldSnapshotFactory {
    fun create(
        selfId: Long,
        now: Long,
        epochMillis: Long,
        players: Map<Long, SimPlayer>,
        creeps: List<SimCreep>,
        watch: List<WatchGuard>,
        residents: List<EntitySnapshot>,
        chest: ChestSnapshot,
        inventories: Map<Long, List<SimItem>>,
        combatStream: String,
        bullets: List<FlyingShot>,
        horses: Collection<SimHorse>,
        weapons: List<WeaponDefinition> = emptyList(),
        weaponsVersion: Int = 1,
    ): WorldSnapshot = WorldSnapshot(
        selfId = selfId,
        players = players.values.map { player ->
            PlayerSnapshot(
                id = player.id,
                x = player.x, y = player.y, z = player.z, yaw = player.yaw,
                hp = player.hp, maxHp = player.maxHp,
                gold = player.gold, xp = player.xp, level = player.level,
                isDead = player.isDead, respawnTimer = player.respawnTimer,
                respawnCount = player.respawnCount,
                wardrobe = player.wardrobe,
                blocking = player.blocking(now),
                bellQuest = player.bellQuest, laboratory = player.laboratory,
                weapon = player.weapon, meleeModelKey = weapons.firstOrNull { it.kind == player.meleeType }?.modelKey ?: WeaponRules.DEFAULT_MODEL_KEY, pistolLoaded = player.pistolLoaded,
                reloadSeconds = player.reloadAt?.let { ((it - now) / 1_000_000_000f).coerceAtLeast(0f) } ?: 0f,
                swordSkill = player.progress.skillLevel(Skill.ONE_HANDED),
                swordSwing = player.swingSerial,
                swordSwingAge = player.lastSwingAt?.let { ((now - it) / 1_000_000_000f).coerceIn(0f, 1f) } ?: 0f,
                swordSwingStartsAtWindup = player.swingStartsAtWindup,
                swordSwingStage = player.swingStage, swordSwingLinked = player.swingLinked,
                swordSwingLinking = player.swingLinking,
                stamina = player.stamina,
                exhausted = player.exhausted,
                dodgeSerial = player.dodgeSerial,
                dodgeAge = player.dodgeStartedAt?.let { ((now - it) / 1_000_000_000f) }
                    ?.takeIf { it >= 0f && it < StaminaRules.DODGE_SECONDS } ?: -1f,
                dodgeDirX = player.dodgeDirX,
                dodgeDirZ = player.dodgeDirZ,
                stance = player.stance,
                legWound = player.wounds.legSeconds,
                armWound = player.wounds.armSeconds,
                legBleed = player.wounds.legBleedSeconds,
                armBleed = player.wounds.armBleedSeconds,
                legBleedRate = player.wounds.legBleedRate,
                armBleedRate = player.wounds.armBleedRate,
                swordDurability = Durability.clamp(player.swordDurability),
                pistolDurability = Durability.clamp(player.pistolDurability),
                crouching = player.crouching,
                ridingHorseId = player.ridingHorseId,
                galloping = player.galloping,
            )
        },
        entities = creeps.map { creep ->
            EntitySnapshot(
                id = creep.slot.id,
                x = creep.x, y = Terrain.walkingHeight(creep.x, creep.z), z = creep.z, yaw = creep.yaw,
                type = if (creep.bandit) Flintlock.BANDIT_TYPE else WorldRules.CREEP_TYPE,
                hp = creep.hp, maxHp = creep.maxHp,
                isDead = creep.isDead,
                windup = creep.strikeAt != null && !creep.isDead,
                weapon = if (creep.bandit) creep.arms.weapon else Weapon.SWORD,
                attackProgress = if (creep.bandit && creep.strikeAt != null && !creep.isDead)
                    (1f - (creep.strikeAt!! - now) / CombatRules.WINDUP_NANOS.toFloat()).coerceIn(0f, 1f) else -1f,
            )
        } + watch.map { guard ->
            EntitySnapshot(guard.id,guard.x,Terrain.walkingHeight(guard.x,guard.z),guard.z,
                guard.yaw,WorldRules.CITY_GUARD_TYPE,guard.warnings,3,
                windup = guard.target == selfId,
                weapon = if (guard.warnings >= 3) Weapon.SWORD else Weapon.HOLSTERED,
                attackProgress = if (now < guard.attackEndsAt)
                    ((now - (guard.attackEndsAt - 500_000_000L)) / 500_000_000f).coerceIn(0f, 1f) else -1f)
        } + residents,
        chests = listOf(chest),
        // Каталог лавки — всем, инвентарь — только тому, кто спросил
        inventory = inventories[selfId]?.filter { item ->
            val eq = players[selfId]?.equipment
            item.id != eq?.meleeId && item.id != eq?.pistolId
        }?.map { InventoryEntry(it.id, it.itemId, it.durability) } ?: emptyList(),
        equippedInventory = run {
            val eq = players[selfId]?.equipment
            val ids = setOfNotNull(eq?.meleeId, eq?.pistolId)
            inventories[selfId].orEmpty().filter { it.id in ids }
                .map { InventoryEntry(it.id, it.itemId, it.durability) }
        },
        adventure = players[selfId]?.let { it.adventure.snapshot() },
        weapons = weapons,
        weaponsVersion = weaponsVersion,
        equipment = players[selfId]?.equipment,
        combat = players[selfId]?.combat?.toList().orEmpty(),
        combatStream = combatStream,
        progress = players[selfId]?.progress,
        projectiles = bullets.map { it.projectile.view() },
        worldTimeMillis = epochMillis,
        horses = horses.map { horse ->
            HorseSnapshot(
                id = horse.id,
                x = horse.x,
                y = Terrain.walkingHeight(horse.x, horse.z),
                z = horse.z,
                yaw = horse.yaw,
                riderId = horse.riderId,
                galloping = horse.galloping,
            )
        },
    )
}
