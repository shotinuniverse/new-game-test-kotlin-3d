package game.server

import game.server.repositories.InventoryRepository
import game.server.repositories.ItemRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.server.repositories.PurchaseRequestRepository
import game.server.repositories.WorldObjectRepository
import game.shared.Wardrobe
import game.shared.WearSlot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.NONE,
    properties = ["spring.datasource.url=jdbc:h2:mem:component_write_separation;MODE=MySQL;DB_CLOSE_DELAY=-1"],
)
class ComponentWriteSeparationTest {
    @Autowired private lateinit var players: PlayerRepository
    @Autowired private lateinit var jdbc: JdbcTemplate

    @Test
    fun `dress flush skips position while departure saves final position`() {
        val session = players.save(
            game.server.entities.Player(
                username = "sep_test", passwordHash = "x", displayName = "Sep",
                sessionToken = "sep-token", sessionExpiresAt = Instant.now().plusSeconds(3600),
            ),
        )
        jdbc.update("UPDATE player_position SET x = 3, z = 4 WHERE player_id = ?", session.id)
        val objects = Mockito.mock(WorldObjectRepository::class.java).also {
            Mockito.`when`(it.isOpen(1001L)).thenReturn(true)
        }
        val items = Mockito.mock(ItemRepository::class.java).also {
            Mockito.`when`(it.findAll()).thenReturn(emptyList())
        }
        val world = GameWorld(
            players, Mockito.mock(MovementLogRepository::class.java), items,
            Mockito.mock(InventoryRepository::class.java),
            Mockito.mock(PurchaseRequestRepository::class.java), objects,
        )
        assert(world.join(session.id, "sep-token") is GameWorld.JoinResult.Ok)
        world.setPose(session.id, 3.4f, 0f, 4.3f, 0f, null)
        world.dress(session.id, Wardrobe().toggle(WearSlot.HEAD))
        world.flushPersistence()
        val row = jdbc.queryForMap("SELECT pos.x, pos.z, pe.wardrobe FROM player_position pos JOIN player_equipment pe ON pe.player_id = pos.player_id WHERE pos.player_id = ?", session.id)
        assertEquals(3f, (row["X"] as Number).toFloat(), 0.001f)
        assertEquals(4f, (row["Z"] as Number).toFloat(), 0.001f)
        assertEquals(Wardrobe().toggle(WearSlot.HEAD).code, (row["WARDROBE"] as Number).toInt())
        val memoryX = world.refresh(session.id)!!.players.single { it.id == session.id }.x
        world.locked { world.leave(session.id) }
        world.flushPersistence()
        val afterLeave = jdbc.queryForMap("SELECT x FROM player_position WHERE player_id = ?", session.id)
        assertEquals(memoryX.toDouble(), (afterLeave["X"] as Number).toDouble(), 0.001)
    }
}
