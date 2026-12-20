package game.shared

import kotlin.test.*
import game.shared.Laboratory.Station

class LaboratoryTest {
    @Test fun experimentRequiresTheGuardianAndChoicesAreFinal() {
        with(Laboratory) {
            assertEquals(BRIEFED,next(UNSTARTED,Station.KEEPER,false))
            assertEquals(BRIEFED,next(BRIEFED,Station.SAMPLE,false))
            assertEquals(SAMPLED,next(CABINET_UNLOCKED,Station.SAMPLE,false))
            assertEquals(SAMPLED,next(BRIEFED,Station.SAMPLE,true))
            assertEquals(CONNECTED,next(SAMPLED,Station.RETORT,false))
            assertEquals(SOLD,next(SAMPLED,Station.BUYER,false))
            assertEquals(CONNECTED,next(CONNECTED,Station.BUYER,true))
            assertEquals(SOLD,next(SOLD,Station.RETORT,true))
        }
    }

    @Test fun tentsStayOutsideLaboratoryAndStationsAreReachable() {
        for (tent in WorldCollision.tents) {
            assertTrue(WorldCollision.buildingWalls.none {
                it.minX < tent.maxX && it.maxX > tent.minX && it.minZ < tent.maxZ && it.maxZ > tent.minZ
            })
        }
        for (station in Station.entries) {
            assertFalse(WorldCollision.blocked(station.x,Terrain.height(station.x,station.z),station.z),station.name)
        }
    }

    @Test fun bothEntrancesAreWalkableFromTheSquare() {
        for (building in WorldCollision.Building.entries) {
            for (step in 0..80) {
                val z = 36f + step*0.1f
                assertFalse(WorldCollision.blocked(building.x,0f,z),"${building.title} at $z")
            }
            assertTrue(WorldCollision.blocked(building.x+2f,0f,40f))
        }
        assertFalse(GameItems.isNearMerchant(-9f,48.3f))
        assertFalse(Station.SAMPLE.near(11.2f,0f,48.3f))
    }

    @Test fun observersReceiveEachPlayersOwnOutcome() {
        val players = listOf(
            PlayerSnapshot(1,0f,0f,0f,0f,laboratory = Laboratory.SOLD),
            PlayerSnapshot(2,0f,0f,0f,0f,laboratory = Laboratory.CONNECTED,blocking = true),
        )
        val observer = WorldSnapshot(2,players,emptyList())
        assertEquals(players,GameProtocol.parseSnapshot(GameProtocol.encodeSnapshot(observer)).players)
    }
}
