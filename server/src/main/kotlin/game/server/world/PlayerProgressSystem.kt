package game.server.world

import game.server.GameWorld.Outcome
import game.server.WorldPersistence
import game.server.world.entities.SimItem
import game.server.world.entities.SimPlayer
import game.shared.Attribute
import game.shared.GameItems
import game.shared.Leveling
import game.shared.Wardrobe
import game.shared.WorldSnapshot

internal class PlayerProgressSystem(
    private val presence: PlayerPresence,
    private val inventories: Map<Long, List<SimItem>>,
    private val snapshot: (Long) -> WorldSnapshot,
    private val persistence: WorldPersistence,
) {
    fun markPositionDirty(player: SimPlayer) {
        persistence.markPosition(player.id)
    }

    fun updatePosition(player: SimPlayer, x: Float, y: Float, z: Float, yaw: Float) {
        if (player.x == x && player.y == y && player.z == z && player.yaw == yaw) return
        player.x = x
        player.y = y
        player.z = z
        player.yaw = yaw
        persistence.markPosition(player.id)
    }

    fun dress(playerId: Long, wardrobe: Wardrobe): Outcome {
        val player = presence.activePlayer(playerId) ?: return Outcome.Refused("Игрок не найден")
        if (player.isDead) return Outcome.Refused("Дождитесь возрождения")
        if (player.wardrobe != wardrobe) {
            saveProgress(player.copy(wardrobe = wardrobe))
            player.wardrobe = wardrobe
        }
        return Outcome.Ok(snapshot(playerId))
    }

    fun raiseAttribute(playerId: Long, attribute: Attribute, target: Int): Outcome {
        val player = presence.activePlayer(playerId) ?: return Outcome.Refused("Игрок не найден")
        if (player.isDead) return Outcome.Refused("Дождитесь возрождения")
        val raised = player.progress.raise(attribute, player.level, target)
            ?: return Outcome.Refused("Повышение атрибута недоступно")
        if (raised !== player.progress) {
            saveProgress(player.copy(progress = raised))
            player.progress = raised
        }
        return Outcome.Ok(snapshot(playerId))
    }

    fun reward(player: SimPlayer, gold: Int, xp: Int, progress: SimPlayer = player) {
        val updated = progress.copy(
            gold = (player.gold.toLong() + gold).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            xp = (player.xp + xp).coerceAtMost(Leveling.xpForLevel(Leveling.MAX_LEVEL)),
        )
        val level = Leveling.levelForXp(updated.xp)
        if (level > updated.level) {
            updated.level = level
            updateMaxHp(updated)
            if (!updated.isDead) updated.hp = updated.maxHp
        }
        saveProgress(updated)
        player.progress = updated.progress
        player.gold = updated.gold
        player.xp = updated.xp
        player.level = updated.level
        player.maxHp = updated.maxHp
        player.hp = updated.hp
    }

    /** Максимальное здоровье уровня плюс бонусы от предметов игрока. */
    fun maxHpFor(level: Int, items: List<SimItem>): Int =
        Leveling.maxHp(level) + GameItems.bonusOf(items.filter { it.type == GameItems.RING }.map { it.type }).hp

    /** Пересчитывает предел здоровья после изменения инвентаря и ограничивает текущее здоровье. */
    fun updateMaxHp(player: SimPlayer) {
        player.maxHp = maxHpFor(player.level, inventories[player.id] ?: emptyList())
        if (player.hp > player.maxHp) player.hp = player.maxHp
    }

    /** Помечает прогресс игрока к записи после замка: золото, опыт, уровень, здоровье и поза. */
    fun saveProgress(player: SimPlayer) {
        persistence.markProgress(player.id)
    }
}
