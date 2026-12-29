package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CityMapProtocolTest {
    @Test fun compactMapMarkersRoundTripAndRejectInvalidCoordinates() {
        val snapshot=WorldSnapshot(1L,listOf(PlayerSnapshot(1L,0f,0f,0f,0f)),
            cityOverview=listOf(CityMapActor(10000L,-65f,12f,WorldRules.TOWN_RESIDENT_TYPE)))
        val encoded=GameProtocol.encodeSnapshot(snapshot)
        assertEquals(snapshot.cityOverview,GameProtocol.parseSnapshot(encoded).cityOverview)
        assertFailsWith<IllegalArgumentException> {
            GameProtocol.parseSnapshot(encoded.replace("\"x\":-65.0","\"x\":1e100"))
        }
    }
}
