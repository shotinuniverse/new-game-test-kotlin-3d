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
import game.shared.SiteProfile
import game.shared.CitySites
import game.shared.Laboratory
import game.shared.CityRoutes

internal class WorldState(private val sites: SiteProfile = SiteProfile.LEGACY) {
    val players = LinkedHashMap<Long, SimPlayer>()

    val creeps = if (sites == SiteProfile.CITY) {
        val point = CitySites.guardian()
        listOf(SimCreep(CreepCamp.Spawn(Laboratory.GUARDIAN,point.x,point.z), cityWorld = true))
    } else (CreepCamp.slots + Flintlock.bandit).map { SimCreep(it) }
    val horses: LinkedHashMap<Long, SimHorse> =
        if (sites == SiteProfile.CITY) linkedMapOf()
        else HorseRules.spawns.associateTo(linkedMapOf()) { it.id to SimHorse(it) }

    val watch = if (sites == SiteProfile.CITY) CityRoutes.guards.mapIndexed { i, route ->
        WatchGuard(2300L+i,route.points.first().x,route)
    } else listOf(WatchGuard(2100,-4f),WatchGuard(2101,4f))
    val townResidents = TownResidents(sites == SiteProfile.CITY)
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
