package game.server.world

import game.server.GameClock
import game.server.GameWorld.Outcome
import game.server.WorldPersistence
import game.server.world.entities.SimItem
import game.server.world.entities.SimPlayer
import game.shared.Flintlock
import game.shared.GameItems
import game.shared.Weapon
import game.shared.WorldSnapshot

/** Надевание и снятие экземпляров оружия и проверка владения на сервере. */
internal class EquipmentSystem(
    private val presence: PlayerPresence,
    private val inventories: MutableMap<Long, MutableList<SimItem>>,
    private val persistence: WorldPersistence,
    private val snapshot: (Long) -> WorldSnapshot,
    private val currentClock: () -> GameClock,
) {
    private val clock get() = currentClock()

    fun equipItem(playerId: Long, invId: Long): Outcome {
        val player = presence.activePlayer(playerId) ?: return Outcome.Refused("Игрок не найден")
        if (player.isDead) return Outcome.Refused("Дождитесь возрождения")
        if (invId == 0L) {
            if (player.equipment.meleeId != null) {
                player.equipment = player.equipment.copy(meleeId = null)
                persistence.markEquipment(playerId)
            }
            player.resetSwordSwing()
            player.weapon = Weapon.HOLSTERED
            player.guardAt = null
            player.guard.update(false, clock.nanoTime())
            return Outcome.Ok(snapshot(playerId))
        }
        val item = inventories[playerId]?.firstOrNull { it.id == invId }
            ?: return Outcome.Refused("Нет такого предмета")
        if (item.id <= 0L) return Outcome.Refused("Предмет ещё не сохранён")
        when {
            GameItems.isMeleeWeapon(item.type) -> {
                player.equipment = player.equipment.copy(meleeId = item.id)
                player.meleeType = item.type
                player.swordDurability = item.durability
                switchHand(player, Weapon.SWORD)
            }
            item.type == GameItems.PISTOL -> {
                player.equipment = player.equipment.copy(pistolId = item.id)
                player.pistolDurability = item.durability
                player.pistolLoaded = item.loaded
                switchHand(player, Weapon.PISTOL)
            }
            else -> return Outcome.Refused("Этот предмет нельзя взять в руку")
        }
        persistence.markEquipment(playerId)
        return Outcome.Ok(snapshot(playerId))
    }

    private fun switchHand(player: SimPlayer, hand: Weapon) {
        val changed = player.weapon != hand
        player.resetSwordSwing()
        player.weapon = hand
        if (changed) player.weaponReadyAt = clock.nanoTime() + (Flintlock.DRAW_SECONDS * 1_000_000_000L).toLong()
        player.reloadAt = null
        player.guardAt = null
        player.guard.update(false, clock.nanoTime())
        player.counterAt = null
    }
}
