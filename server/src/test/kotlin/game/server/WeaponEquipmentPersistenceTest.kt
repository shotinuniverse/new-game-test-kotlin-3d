package game.server

import game.server.entities.Inventory
import game.server.repositories.InventoryRepository
import game.server.repositories.ItemRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.server.repositories.PurchaseRequestRepository
import game.server.repositories.WorldObjectRepository
import game.server.world.WeaponCatalog
import game.shared.GameItems
import game.shared.Weapon
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.PlatformTransactionManager
import java.util.concurrent.atomic.AtomicLong

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.NONE,
    properties = ["spring.datasource.url=jdbc:h2:mem:weapon_equip_integration;MODE=MySQL;DB_CLOSE_DELAY=-1"],
)
class WeaponEquipmentPersistenceTest {
    @Autowired private lateinit var jdbc: JdbcTemplate
    @Autowired private lateinit var playerRepo: PlayerRepository
    @Autowired private lateinit var inventoryRepo: InventoryRepository
    @Autowired private lateinit var itemRepo: ItemRepository
    @Autowired private lateinit var movementRepo: MovementLogRepository
    @Autowired private lateinit var purchaseRepo: PurchaseRequestRepository
    @Autowired private lateinit var objectRepo: WorldObjectRepository
    @Autowired private lateinit var catalog: WeaponCatalog
    @Autowired private lateinit var transactionManager: PlatformTransactionManager

    private fun newWorld(time: AtomicLong) = GameWorld(
        playerRepo, movementRepo, itemRepo, inventoryRepo, purchaseRepo, objectRepo,
        transactionManager = transactionManager, weaponCatalog = catalog,
    ).also { w -> w.setClockForTest({ time.get() }) }

    private fun selfOf(world: GameWorld, id: Long) = world.refresh(id)!!.players.single { it.id == id }

    @Test
    fun `knife equip changes model stamina and block and knife equip survives rejoin`() {
        val time = AtomicLong(1_000_000_000L)
        val world = newWorld(time)
        val session = world.accounts.register("knife_user", "secret123")
        val knifeItemId = jdbc.queryForObject("SELECT id FROM items WHERE type = ?", Long::class.java, GameItems.KNIFE)!!
        val knifeRow = inventoryRepo.save(Inventory(playerId = session.playerId, itemId = knifeItemId, durability = 100))
        assertInstanceOfOk(world.join(session.playerId, session.token))
        world.flushPersistence()

        val before = selfOf(world, session.playerId)
        assertEquals("builtin:sword", before.meleeModelKey)
        assertTrue(world.refresh(session.playerId)!!.equipment?.meleeId != null && world.refresh(session.playerId)!!.equipment?.pistolId != null)
        assertEquals(5, catalog.all().size)

        assertTrue(world.equipItem(session.playerId, knifeRow.id) is GameWorld.Outcome.Ok)
        val equipped = selfOf(world, session.playerId)
        assertEquals(knifeRow.id, world.refresh(session.playerId)!!.equipment?.meleeId)
        assertEquals("H2", equipped.meleeModelKey)
        assertFalse(world.locked { world.setPose(session.playerId, 0f, 0f, 0f, 0f, null, blocking = true) }!!.players.single { it.id == session.playerId }.blocking)

        assertTrue(world.swordWindup(session.playerId, 0, 1, false))
        val afterSwing = selfOf(world, session.playerId)
        assertEquals(20f * (200.0 / 1200.0), (before.stamina - afterSwing.stamina).toDouble(), 0.01)
        // До записи позиции обычный взмах пишет только инвентарь/сохранение, старые колонки players не используются.
        world.locked { world.leave(session.playerId) }
        world.flushPersistence()

        val eqWardrobeRow = jdbc.queryForMap("SELECT melee_id FROM player_equipment WHERE player_id = ?", session.playerId)
        assertEquals(knifeRow.id, (eqWardrobeRow["MELEE_ID"] as Number).toLong())

        val world2 = newWorld(time)
        assertInstanceOfOk(world2.join(session.playerId, session.token))
        assertEquals(knifeRow.id, world2.refresh(session.playerId)!!.equipment?.meleeId)
        assertEquals("H2", selfOf(world2, session.playerId).meleeModelKey)

        // Сброс в ножны убирает melee_id и убирает оружие из руки; чужой экземпляр экипировать нельзя.
        assertTrue(world2.equipItem(session.playerId, 999999L) is GameWorld.Outcome.Refused)
        assertTrue(world2.equipItem(session.playerId, 0L) is GameWorld.Outcome.Ok)
        world2.flushPersistence()
        assertNull(jdbc.queryForObject("SELECT melee_id FROM player_equipment WHERE player_id = ?", Long::class.java, session.playerId))
    }

    @Test
    fun `pistol charge and durability persist on instance row and dropping equipped weapon clears slot atomically`() {
        val time = AtomicLong(1_000_000_000L)
        val world = newWorld(time)
        val session = world.accounts.register("pistol_user", "secret123")
        val knifeItemId = jdbc.queryForObject("SELECT id FROM items WHERE type = ?", Long::class.java, GameItems.KNIFE)!!
        val knifeRow = inventoryRepo.save(Inventory(playerId = session.playerId, itemId = knifeItemId, durability = 100))
        assertInstanceOfOk(world.join(session.playerId, session.token))
        val pistolInvId = world.refresh(session.playerId)!!.let {
            jdbc.queryForObject("SELECT pistol_id FROM player_equipment WHERE player_id = ?", Long::class.java, session.playerId)!!
        }

        assertTrue(world.equip(session.playerId, Weapon.PISTOL) is GameWorld.Outcome.Ok)
        time.addAndGet(2_000_000_000L)
        assertTrue(world.fire(session.playerId, 0f) is GameWorld.Outcome.Ok)
        world.flushPersistence()
        assertFalse(selfOf(world, session.playerId).pistolLoaded)
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM inventory WHERE id = ? AND loaded = FALSE", Int::class.java, pistolInvId))

        assertTrue(world.equipItem(session.playerId, knifeRow.id) is GameWorld.Outcome.Ok)
        assertTrue(world.drop(session.playerId, knifeRow.id) is GameWorld.Outcome.Ok)
        world.flushPersistence()
        assertNull(jdbc.queryForObject("SELECT melee_id FROM player_equipment WHERE player_id = ?", Long::class.java, session.playerId))
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM inventory WHERE id = ?", Int::class.java, knifeRow.id).toInt())

        world.locked { world.leave(session.playerId) }
        world.flushPersistence()
        val world2 = newWorld(time)
        assertInstanceOfOk(world2.join(session.playerId, session.token))
        assertFalse(selfOf(world2, session.playerId).pistolLoaded)
        assertNull(world2.refresh(session.playerId)!!.equipment?.meleeId)
    }

    @Test
    fun `vest replaced legacy armor item and watch guard catalog has no armor type`() {
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM items WHERE type = 'armor'", Int::class.java))
        val vestName = jdbc.queryForObject("SELECT name FROM items WHERE type = 'leather_vest'", String::class.java)
        assertEquals("Кожаный жилет", vestName)
        assertNotNull(jdbc.queryForObject("SELECT id FROM items WHERE type = 'pistol'", Long::class.java))
    }

    private fun assertInstanceOfOk(result: GameWorld.JoinResult) {
        assertTrue(result is GameWorld.JoinResult.Ok) { "Expected join Ok, got $result" }
    }
}
