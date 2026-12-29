package game.client

import game.shared.Flintlock
import game.shared.PlayerSnapshot
import game.shared.WorldRules
import game.shared.WorldSnapshot

internal class WorldView(private val player: Player, private val residents: Residents, private val horses: StableHorses, private val cats: Cats) {
    var frame: WorldSnapshot? = null
        private set
    val self get() = frame?.let { snapshot -> snapshot.players.firstOrNull { it.id == snapshot.selfId } }
    val remotePlayers = mutableMapOf<Long, Player>()
    val creeps = mutableMapOf<Long, CombatEntity>()
    val chests = mutableMapOf<Long, ChestView>()

    fun applyLocal(saved: PlayerSnapshot) {
        if (frame == null) player.initializeLocal(saved) else player.applyServerState(saved)
    }

    fun applyActors(frame: WorldSnapshot) {
        frame.players.firstOrNull { it.id == frame.selfId }?.let { saved ->
            syncMeleeStats(player, saved.meleeModelKey, frame)
        }
        for (saved in frame.players) {
            if (saved.id != frame.selfId) {
                val target = remotePlayers.getOrPut(saved.id, ::Player)
                target.adopt(saved)
                syncMeleeStats(target, saved.meleeModelKey, frame)
            }
        }
        remotePlayers.keys.retainAll(frame.players.map { it.id }.toSet())
        residents.applyGuards(frame.entities.filter { it.type == WorldRules.CITY_GUARD_TYPE })
        residents.applyCivilians(frame.entities.filter { it.type == WorldRules.TOWN_RESIDENT_TYPE })
        cats.applySnapshot(frame.entities)

        val savedCreeps = frame.entities.filter { it.type == WorldRules.CREEP_TYPE || it.type == Flintlock.BANDIT_TYPE }
        for (saved in savedCreeps) creeps.getOrPut(saved.id, ::CombatEntity).applyServerState(saved)
        creeps.keys.retainAll(savedCreeps.map { it.id }.toSet())
    }

    private fun syncMeleeStats(target: Player, modelKey: String, frame: WorldSnapshot) {
        val def = frame.weapons.firstOrNull { it.modelKey == modelKey }
        target.meleeModelKey = modelKey
        target.meleeWeaponBaseDamage = def?.damage ?: 25
        target.meleeWeaponWeightG = def?.weightG ?: 1200
        target.meleeWeaponCanBlock = def?.canBlock ?: true
    }

    fun finishFrame(frame: WorldSnapshot) {
        for (saved in frame.chests) {
            val chest = chests.getOrPut(saved.id) { ChestView(saved) }
            if (saved.isOpen && !chest.interacted) chest.interact()
        }
        chests.keys.retainAll(frame.chests.map { it.id }.toSet())
        frame.worldTimeMillis?.let { worldTime = it; worldTimeReceived = System.nanoTime() }
        horses.applySnapshot(frame.horses, frame.selfId)
        this.frame = frame
    }

    private var worldTime = System.currentTimeMillis()
    private var worldTimeReceived = System.nanoTime()
    fun worldMillis(): Long = AtmosphereDebug.time(
        worldTime + (System.nanoTime() - worldTimeReceived) / 1_000_000)
}
