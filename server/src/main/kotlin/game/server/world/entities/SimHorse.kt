package game.server.world.entities

import game.shared.HorseSpawn

internal class SimHorse(spawn: HorseSpawn) {
    val id = spawn.id
    var x = spawn.x
    var z = spawn.z
    var yaw = spawn.yaw
    var riderId = 0L
    var galloping = false
}
