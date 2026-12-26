package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GameProtocolHorseTest {
    @Test
    fun `gallop and other pose flags roundtrip`() {
        val request = GameProtocol.poseRequest(
            7L, 12.5f, 0f, 17f, 0.75f, 2, blocking = false, sprinting = false,
            crouching = false, galloping = true,
        )
        assertTrue(" GALLOP" in request)
        val pose = assertIs<ClientCommand.Pose>(GameProtocol.parseRequest(request))
        assertEquals(7L, pose.playerId)
        assertTrue(pose.galloping)
        assertFalse(pose.sprinting)
        assertEquals(2, pose.respawnCount)

        val mixed = GameProtocol.parseRequest("POSE 7 12.5 0 17 0.75 2 BLOCK+CROUCH+GALLOP")
        assertTrue(assertIs<ClientCommand.Pose>(mixed).blocking)
        assertTrue(assertIs<ClientCommand.Pose>(mixed).crouching)
        assertTrue(assertIs<ClientCommand.Pose>(mixed).galloping)
        assertNull(GameProtocol.parseRequest("POSE 7 0 0 0 0 0 FLY"))
    }

    @Test
    fun `ride command parses mount and dismount`() {
        val mount = assertIs<ClientCommand.Ride>(GameProtocol.parseRequest(GameProtocol.rideRequest(5L, 2L)))
        assertEquals(5L, mount.playerId)
        assertEquals(2L, mount.horseId)
        val dismount = assertIs<ClientCommand.Ride>(GameProtocol.parseRequest("RIDE 5 0"))
        assertEquals(0L, dismount.horseId)
        assertNull(GameProtocol.parseRequest("RIDE 5 -1"))
        assertNull(GameProtocol.parseRequest("RIDE 0 1"))
    }

    @Test
    fun `horse lines and rider state survive snapshot roundtrip`() {
        val hero = PlayerSnapshot(
            1L, 11.5f, 0f, 18f, 1.25f, ridingHorseId = 2L, galloping = true,
        )
        val idle = PlayerSnapshot(2L, 0f, 0f, 0f, 0f)
        val savior = HorseSnapshot(1L, 8.1f, 0f, 18.3f, 0.35f)
        val ridden = HorseSnapshot(2L, 11.5f, 0f, 18f, 1.25f, riderId = 1L, galloping = true)
        val encoded = GameProtocol.encodeSnapshot(
            WorldSnapshot(1L, listOf(hero, idle), horses = listOf(savior, ridden)),
        )
        assertTrue(encoded.contains("\nH 1 8.1000 0.0000 18.3000 0.3500 0 0"))
        assertTrue(encoded.contains("\nH 2 11.5000 0.0000 18.0000 1.2500 1 1"))
        assertTrue(encoded.contains("\nR 1 2 1"))
        assertTrue(encoded.contains("\nR 2 0 0"))
        val parsed = GameProtocol.parseSnapshot(encoded)
        val back = parsed.players.first { it.id == 1L }
        assertEquals(2L, back.ridingHorseId)
        assertTrue(back.galloping)
        assertEquals(0L, parsed.players.first { it.id == 2L }.ridingHorseId)
        assertEquals(listOf(savior, ridden), parsed.horses)
        assertEquals(GameProtocol.VERSION, 10)
    }

    @Test
    fun `malformed horse lines are rejected instead of invented`() {
        for (line in listOf(
            "H 1 0 0 0 0 0", "H 1 0 0 0 0 0 2", "R 1 2", "R 1 -2 0", "R 1 2 maybe",
        )) {
            kotlin.runCatching {
                GameProtocol.parseSnapshot("V ${GameProtocol.VERSION}\n1\n1 0 0 0 0\n$line")
            }.onSuccess { error("Accepted malformed line: $line") }
        }
    }
}
