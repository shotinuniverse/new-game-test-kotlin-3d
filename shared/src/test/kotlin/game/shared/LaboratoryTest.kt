package game.shared

import kotlin.test.*
import game.shared.Laboratory.Station

class LaboratoryTest {
    @Test fun experimentRequiresTheGuardianAndChoicesAreFinal() {
        with(Laboratory) {
            assertEquals(BRIEFED,next(UNSTARTED,Station.KEEPER,false))
            assertEquals(BRIEFED,next(BRIEFED,Station.SAMPLE,false))
            assertEquals(SAMPLED,next(BRIEFED,Station.SAMPLE,true))
            assertEquals(CONNECTED,next(SAMPLED,Station.RETORT,false))
            assertEquals(SOLD,next(SAMPLED,Station.BUYER,false))
            assertEquals(CONNECTED,next(CONNECTED,Station.BUYER,true))
            assertEquals(SOLD,next(SOLD,Station.RETORT,true))
        }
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
