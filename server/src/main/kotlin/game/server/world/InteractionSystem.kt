package game.server.world

import game.server.GameClock
import game.server.GameWorld.Outcome
import game.server.WorldPersistence
import game.server.entities.Player
import game.server.world.entities.SimCreep
import game.server.world.entities.SimItem
import game.server.world.entities.WatchGuard
import game.shared.AdventureRules
import game.shared.BellQuest
import game.shared.CombatRules
import game.shared.Flintlock
import game.shared.GameItems
import game.shared.Laboratory
import game.shared.QuestInteraction
import game.shared.QuestTarget
import game.shared.QuestType
import game.shared.Terrain
import game.shared.Weapon
import game.shared.WorldRules
import game.shared.WorldSnapshot
import game.shared.SiteProfile

internal class InteractionSystem(
    private val progressSystem: PlayerProgressSystem,
    private val creepCombat: CreepCombat,
    private val presence: PlayerPresence,
    private val catalog: ShopCatalog,
    private val currentClock: () -> GameClock,
    private val inventories: MutableMap<Long, MutableList<SimItem>>,
    private val creeps: List<SimCreep>,
    private val watch: List<WatchGuard>,
    private val chest: ChestState,
    private val snapshot: (Long) -> WorldSnapshot,
    private val persistence: WorldPersistence,
    private val sites: SiteProfile = SiteProfile.LEGACY,
) {
    private val clock get() = currentClock()

    fun interact(playerId: Long, targetId: Long): Outcome {
        val player = presence.activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        if (player.isDead) return Outcome.Refused("Player is dead")
        watch.firstOrNull { it.id == targetId }?.let { guard ->
            if (guard.target != playerId || guard.warnings < 3 || guard.hostile ||
                player.distanceSquaredTo(guard.x,guard.ground(),guard.z) > 9f)
                return Outcome.Refused("Задержание недоступно")
            player.resetSwordSwing()
            player.weapon = Weapon.HOLSTERED
            player.weaponReadyAt = clock.nanoTime() + (Flintlock.DRAW_SECONDS*1_000_000_000L).toLong()
            player.gold = (player.gold-300).coerceAtLeast(0)
            progressSystem.saveProgress(player)
            watch.filter { it.target == playerId }.forEach {
                it.target = 0
                it.warnings = 0
                it.hostile = false
                it.strikeAt = null
                it.attackEndsAt = 0L
            }
            return Outcome.Ok(snapshot(playerId))
        }
        creeps.firstOrNull { it.slot.id == targetId }?.let { corpse ->
            if (!corpse.isDead) return Outcome.Refused("Противник ещё жив")
            if (player.distanceSquaredTo(corpse.x, corpse.ground(),corpse.z) > WorldRules.INTERACTION_RANGE * WorldRules.INTERACTION_RANGE)
                return Outcome.Refused("Тело слишком далеко")
            if (corpse.looted) return Outcome.Refused("Тело уже обыскано")
            val type = if (corpse.bandit) GameItems.PISTOL_AMMO else GameItems.POTION
            catalog.shopItems().firstOrNull { it.type == type }?.let { item ->
                val row = persistence.queueItem(playerId, item.id, item.type)
                inventories.getOrPut(playerId) { mutableListOf() } += row
            }
            player.gold += corpse.lootGold
            corpse.looted = true
            creepCombat.queueCreep(corpse, playerId)
            progressSystem.saveProgress(player)
            return Outcome.Ok(snapshot(playerId))
        }
        if (targetId == GameItems.MERCHANT_ID) {
            if (!sites.merchant(player.x, player.y, player.z)) {
                return Outcome.Refused("Торговец слишком далеко")
            }
            val talk = AdventureRules.talkToMerchant(player.adventure, player.progress)
            if (talk.completed) {
                progressSystem.reward(player, talk.gold, talk.xp, player.copy(progress = talk.progress))
            } else progressSystem.saveProgress(player)
            return Outcome.Ok(snapshot(playerId))
        }
        QuestInteraction.find(targetId)?.let { target ->
            if (sites == SiteProfile.CITY && target !is Laboratory.Station) return Outcome.Refused("Объект недоступен")
            val near = if (target is Laboratory.Station) sites.station(target,player.x,player.y,player.z)
                else target.near(player.x, player.y, player.z)
            if (!near) return Outcome.Refused("Слишком далеко")
            val stage = when (target) {
                is BellQuest.Target -> player.bellQuest
                is Laboratory.Station -> player.laboratory
            }
            val guardianDefeated = target == Laboratory.Station.SAMPLE &&
                creeps.any { it.slot.id == Laboratory.GUARDIAN && it.isDead }
            target.advance(stage, guardianDefeated)?.let { change ->
                val updated = when (target) {
                    is BellQuest.Target -> player.copy(bellQuest = change.stage)
                    is Laboratory.Station -> player.copy(laboratory = change.stage,
                        progress = target.practice(player.progress, change.stage))
                }
                val gold = if (target is Laboratory.Station) target.payout(change, player.progress) else change.gold
                if (gold == 0 && change.xp == 0) progressSystem.saveProgress(updated)
                else progressSystem.reward(player, gold, change.xp, updated)
                player.bellQuest = updated.bellQuest
                player.laboratory = updated.laboratory
                player.progress = updated.progress
            }
            return Outcome.Ok(snapshot(playerId))
        }
        if (targetId != chest.location.id) return Outcome.Refused("Unknown chest")
        if (sites == SiteProfile.CITY) return Outcome.Refused("Объект недоступен")
        val range = WorldRules.INTERACTION_RANGE
        if (player.distanceSquaredTo(chest.location.x, chest.location.y, chest.location.z) > range * range) {
            return Outcome.Refused("Chest is out of reach")
        }
        if (chest.open == true) return Outcome.Ok(snapshot(playerId))
        persistence.queueChest(playerId)
        player.adventure.progress(QuestType.COLLECT, QuestTarget.CHEST)
        progressSystem.reward(player, CombatRules.CHEST_GOLD_REWARD, 0)
        chest.open = true
        return Outcome.Ok(snapshot(playerId))
    }
}
