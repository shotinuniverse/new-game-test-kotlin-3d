package game.server.world

import game.server.TownResidents
import game.shared.AnimalSystem
import game.server.world.entities.FlyingShot
import game.server.world.entities.SimCreep
import game.server.world.entities.SimHorse
import game.server.world.entities.SimItem
import game.server.world.entities.SimPlayer
import game.server.world.entities.WatchGuard
import game.shared.ChestSnapshot
import game.shared.CreepCamp
import game.shared.Flintlock
import game.shared.HorseRules
import game.shared.WorldCollision

internal class WorldState {
    val players = LinkedHashMap<Long, SimPlayer>()

    val creeps = (CreepCamp.slots + Flintlock.bandit).map(::SimCreep)
    val horses: LinkedHashMap<Long, SimHorse> =
        HorseRules.spawns.associateTo(linkedMapOf()) { it.id to SimHorse(it) }

    val watch = listOf(WatchGuard(2100,-4f),WatchGuard(2101,4f))
    val townResidents = TownResidents()
    val animals = AnimalSystem()
    val bullets = mutableListOf<FlyingShot>()

    var creepsLoaded = false

    val chest = ChestState()

    // Инвентарь игрока в памяти — зеркало таблицы inventory, пока игрок в игре
    val inventories = HashMap<Long, MutableList<SimItem>>()
}

internal class ChestState {
    var open: Boolean? = null
    val location = ChestSnapshot(
        1001L, WorldCollision.CHEST.x, WorldCollision.CHEST.y, WorldCollision.CHEST.z, isOpen = false,
    )

    fun snapshot(): ChestSnapshot = location.copy(isOpen = open == true)
}
