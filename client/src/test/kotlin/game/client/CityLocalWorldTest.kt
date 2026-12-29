package game.client

import game.shared.CitySites
import game.shared.CityTerrain
import game.shared.Laboratory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CityLocalWorldTest {
    @Test fun cityRespawnAndLocalEntitiesUseCityCoordinates() {
        val player=Player().apply {
            cityWorld=true
            isDead=true
            respawnTimer=0f
        }
        player.updateRespawn(1f)
        val spawn=CitySites.spawn()
        assertEquals(spawn.x,player.position.x)
        assertEquals(CityTerrain.walkingHeight(spawn.x,spawn.z),player.position.y)
        assertEquals(spawn.z,player.position.z)
        val simulation=OfflineSimulation(player,StableHorses(),BattleFeedback(),{ _,_ -> },{})
        simulation.spawnCreeps(true)
        val guardian=simulation.entities.single()
        val point=CitySites.guardian()
        assertTrue(guardian.guardian)
        assertEquals(point.x,guardian.position.x)
        assertEquals(point.z,guardian.position.z)
        simulation.spawnCreeps(false)
        assertTrue(simulation.entities.size>1)
        val legacyGuardian=simulation.entities.first { it.guardian }
        val legacySlot=game.shared.CreepCamp.slots.first { it.id==Laboratory.GUARDIAN }
        assertEquals(legacySlot.x,legacyGuardian.position.x)
        assertEquals(legacySlot.z,legacyGuardian.position.z)
    }
}
