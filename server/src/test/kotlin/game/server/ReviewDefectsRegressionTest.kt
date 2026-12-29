package game.server

import game.server.cache.InMemoryGameCache
import game.server.entities.Inventory
import game.server.repositories.InventoryRepository
import game.server.repositories.ItemRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.server.repositories.PurchaseRequestRepository
import game.server.repositories.WorldObjectRepository
import game.server.world.WeaponCatalog
import game.shared.GameItems
import game.shared.Wardrobe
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

/** Регрессионные проверки ровно на 7 дефектов, найденных код-ревью Астры. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.NONE,
    properties = ["spring.datasource.url=jdbc:h2:mem:weapon_review_regressions;MODE=MySQL;DB_CLOSE_DELAY=-1"],
)
class ReviewDefectsRegressionTest {
    @Autowired private lateinit var jdbc: JdbcTemplate
    @Autowired private lateinit var playerRepo: PlayerRepository
    @Autowired private lateinit var inventoryRepo: InventoryRepository
    @Autowired private lateinit var itemRepo: ItemRepository
    @Autowired private lateinit var movementRepo: MovementLogRepository
    @Autowired private lateinit var purchaseRepo: PurchaseRequestRepository
    @Autowired private lateinit var objectRepo: WorldObjectRepository
    @Autowired private lateinit var catalog: WeaponCatalog
    @Autowired private lateinit var transactionManager: PlatformTransactionManager

    private var seq = 0

    private fun newWorld(time: AtomicLong, cache: game.server.cache.GameCache? = null): GameWorld {
        val w = GameWorld(
            playerRepo, movementRepo, itemRepo, inventoryRepo, purchaseRepo, objectRepo,
            transactionManager = transactionManager, cache = cache, weaponCatalog = catalog,
        )
        w.setClockForTest({ time.get() })
        return w
    }

    private fun self(world: GameWorld, id: Long) = world.refresh(id)!!.players.single { it.id == id }
    private fun joinOk(world: GameWorld, id: Long, token: String) = assertTrue(world.join(id, token) is GameWorld.JoinResult.Ok)

    @Test
    fun `1 legacy EQUIP cannot arm sold or dropped melee even after relog`() {
        val world = newWorld(AtomicLong(1_000_000_000L))
        val s = world.accounts.register("rv${++seq}_${System.nanoTime() % 1000000}", "secret123")
        joinOk(world, s.playerId, s.token)
        val meleeInv = self(world, s.playerId).equipmentId()!!
        assertTrue(world.drop(s.playerId, meleeInv) is GameWorld.Outcome.Ok)
        assertEquals(Weapon.HOLSTERED, self(world, s.playerId).weapon)

        assertTrue(world.equip(s.playerId, Weapon.SWORD) is GameWorld.Outcome.Refused)
        assertFalse(world.attack(s.playerId, null))
        world.flushPersistence()

        val world2 = newWorld(AtomicLong(2_000_000_000L))
        joinOk(world2, s.playerId, s.token)
        assertEquals(Weapon.HOLSTERED, self(world2, s.playerId).weapon)
        assertTrue(world2.equip(s.playerId, Weapon.SWORD) is GameWorld.Outcome.Refused)
        assertFalse(world2.attack(s.playerId, null))
    }

    @Test
    fun `1b legacy EQUIP can equip owned spare melee from bag`() {
        val world = newWorld(AtomicLong(1_000_000_000L))
        val s = world.accounts.register("rv${++seq}_${System.nanoTime() % 1000000}", "secret123")
        val swordItemId = jdbc.queryForObject("SELECT id FROM items WHERE type = 'sword'", Long::class.java)!!
        val spare = inventoryRepo.save(Inventory(playerId = s.playerId, itemId = swordItemId, durability = 88))
        joinOk(world, s.playerId, s.token)
        val personalId = self(world, s.playerId).equipmentId()!!
        assertTrue(world.drop(s.playerId, personalId) is GameWorld.Outcome.Ok)
        assertTrue(world.equip(s.playerId, Weapon.SWORD) is GameWorld.Outcome.Ok)
        assertEquals(spare.id, world.refresh(s.playerId)!!.equipment?.meleeId)
        assertEquals(88, self(world, s.playerId).swordDurability)
    }

    private fun game.shared.PlayerSnapshot.equipmentId(): Long? =
        meleeTestInvId(this.id)
    private fun meleeTestInvId(playerId: Long): Long? =
        jdbc.queryForObject("SELECT melee_id FROM player_equipment WHERE player_id = ?", Long::class.java, playerId)

    @Test
    fun `2 stale cached shop list cannot drop personal pistol or lose its fired state`() {
        val staleCache = InMemoryGameCache()
        // Имитация старого содержимого кэша без предмета пистолета и новых товаров.
        staleCache.putShopCatalog(listOf(game.server.cache.CachedShopItem(2, "sword", "Меч", 150)))
        val time = AtomicLong(1_000_000_000L)
        val world = newWorld(time, cache = staleCache)
        val s = world.accounts.register("rv${++seq}_${System.nanoTime() % 1000000}", "secret123")
        joinOk(world, s.playerId, s.token)
        val pistolId = jdbc.queryForObject("SELECT pistol_id FROM player_equipment WHERE player_id = ?", Long::class.java, s.playerId)!!
        // Личный пистолет загрузился в симуляцию несмотря на отсутствие в shopItems кэша.
        assertTrue(world.equip(s.playerId, Weapon.PISTOL) is GameWorld.Outcome.Ok)
        time.addAndGet(2_000_000_000L)
        assertTrue(world.fire(s.playerId, 0f) is GameWorld.Outcome.Ok)
        world.flushPersistence()
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM inventory WHERE id = ? AND loaded = FALSE", Int::class.java, pistolId))
        assertFalse(self(world, s.playerId).pistolLoaded)
    }

    @Test
    fun `3 wear on real instance writes only inventory and old players columns are gone`() {
        val world = newWorld(AtomicLong(1_000_000_000L))
        val s = world.accounts.register("rv${++seq}_${System.nanoTime() % 1000000}", "secret123")
        joinOk(world, s.playerId, s.token)
        val meleeInv = meleeTestInvId(s.playerId)!!
        world.setGearDurabilityForTest(s.playerId, sword = 40)
        world.flushPersistence()
        assertEquals(40, jdbc.queryForObject("SELECT durability FROM inventory WHERE id = ?", Int::class.java, meleeInv))
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE LOWER(table_name) = 'players' AND LOWER(column_name) = 'sword_durability'", Int::class.java))
    }

    @Test
    fun `4 dropping pistol mid reload cancels reload and never consumes ammo`() {
        val time = AtomicLong(1_000_000_000L)
        val world = newWorld(time)
        val s = world.accounts.register("rv${++seq}_${System.nanoTime() % 1000000}", "secret123")
        val pistolId = jdbc.queryForObject("SELECT pistol_id FROM player_equipment WHERE player_id = ?", Long::class.java, s.playerId)!!
        jdbc.update("UPDATE inventory SET loaded = FALSE WHERE id = ?", pistolId)
        val ammoItemId = jdbc.queryForObject("SELECT id FROM items WHERE type = 'pistol_ammo'", Long::class.java)!!
        val ammoRow = inventoryRepo.save(Inventory(playerId = s.playerId, itemId = ammoItemId, durability = 100))
        joinOk(world, s.playerId, s.token)
        assertFalse(self(world, s.playerId).pistolLoaded)
        assertTrue(world.equip(s.playerId, Weapon.PISTOL) is GameWorld.Outcome.Ok)
        time.addAndGet(2_000_000_000L)
        assertTrue(world.reload(s.playerId) is GameWorld.Outcome.Ok)
        assertTrue(self(world, s.playerId).reloadSeconds > 0f)
        assertTrue(world.drop(s.playerId, pistolId) is GameWorld.Outcome.Ok)
        time.addAndGet(10_000_000_000L)
        world.locked { world.updateWorld() }
        world.flushPersistence()
        assertEquals(0f, self(world, s.playerId).reloadSeconds, 0.001f)
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM inventory WHERE id = ?", Int::class.java, ammoRow.id))
    }

    @Test
    fun `5 repairing missing weapon refuses without charging gold`() {
        val world = newWorld(AtomicLong(1_000_000_000L))
        val s = world.accounts.register("rv${++seq}_${System.nanoTime() % 1000000}", "secret123")
        jdbc.update("UPDATE player_wallet SET gold = 500 WHERE player_id = ?", s.playerId)
        jdbc.update("UPDATE player_position SET x = ?, z = ? WHERE player_id = ?", GameItems.MERCHANT_X, GameItems.MERCHANT_Z, s.playerId)
        joinOk(world, s.playerId, s.token)
        world.setGearDurabilityForTest(s.playerId, sword = 50)
        val meleeInv = meleeTestInvId(s.playerId)!!
        assertTrue(world.drop(s.playerId, meleeInv) is GameWorld.Outcome.Ok)
        val result = world.repair(s.playerId, meleeInv)
        assertTrue(result is GameWorld.Outcome.Refused)
        assertEquals(500, self(world, s.playerId).gold)
        world.flushPersistence()
        assertEquals(500, jdbc.queryForObject("SELECT gold FROM player_wallet WHERE player_id = ?", Int::class.java, s.playerId))
    }

    @Test
    fun `6 weapon catalog is warmed by preloadPersistent and snapshot uses cached peek`() {
        val freshCatalog = WeaponCatalog(jdbc)
        assertNull(freshCatalog.peek())
        val world = GameWorld(
            playerRepo, movementRepo, itemRepo, inventoryRepo, purchaseRepo, objectRepo,
            transactionManager = transactionManager, weaponCatalog = freshCatalog,
        )
        val s = world.accounts.register("rv${++seq}_${System.nanoTime() % 1000000}", "secret123")
        world.preloadPersistent()
        assertNotNull(freshCatalog.peek())
        joinOk(world, s.playerId, s.token)
        val insideLock = world.locked { world.refresh(s.playerId) }
        assertEquals(5, insideLock!!.weapons.size)
    }

    @Test
    fun `7 dirtyProgress flag is cleared even when state reverts to saved snapshot`() {
        val world = newWorld(AtomicLong(1_000_000_000L))
        val s = world.accounts.register("rv${++seq}_${System.nanoTime() % 1000000}", "secret123")
        joinOk(world, s.playerId, s.token)
        val baseCode = self(world, s.playerId).wardrobe.code
        world.dress(s.playerId, Wardrobe(baseCode).toggle(game.shared.WearSlot.HEAD))
        world.dress(s.playerId, Wardrobe(baseCode))
        assertTrue(world.pendingDirtyProgressCountForTest() > 0)
        world.flushPersistence()
        assertEquals(0, world.pendingDirtyProgressCountForTest())
        world.flushPersistence()
        assertEquals(0, world.pendingDirtyProgressCountForTest())
    }

    @Test
    fun `8 clothing equip validates slot and double wear and takeItem clears chest reference`() {
        val world = newWorld(AtomicLong(1_000_000_000L))
        val s = world.accounts.register("rv${++seq}_${System.nanoTime() % 1000000}", "secret123")
        val vestItemId = jdbc.queryForObject("SELECT id FROM items WHERE type = 'leather_vest'", Long::class.java)!!
        val potionItemId = jdbc.queryForObject("SELECT id FROM items WHERE type = 'potion'", Long::class.java)!!
        val vest = inventoryRepo.save(Inventory(playerId = s.playerId, itemId = vestItemId, durability = 80))
        val potion = inventoryRepo.save(Inventory(playerId = s.playerId, itemId = potionItemId, durability = 100))
        joinOk(world, s.playerId, s.token)

        assertTrue(world.equipItem(s.playerId, potion.id) is GameWorld.Outcome.Refused)
        assertTrue(world.equipItem(s.playerId, vest.id) is GameWorld.Outcome.Ok)
        assertEquals(vest.id, world.refresh(s.playerId)!!.equipment?.chestId)
        assertTrue(world.equipItem(s.playerId, vest.id) is GameWorld.Outcome.Refused)

        assertTrue(world.drop(s.playerId, vest.id) is GameWorld.Outcome.Ok)
        assertNull(world.refresh(s.playerId)!!.equipment?.chestId)
        world.flushPersistence()
        assertEquals(0, jdbc.queryForObject(
            "SELECT COUNT(*) FROM player_equipment WHERE player_id = ? AND chest_id IS NOT NULL", Int::class.java, s.playerId,
        ))
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM inventory WHERE id = ?", Int::class.java, vest.id))
    }

    @Test
    fun `9 equip item 0 cancels pistol reload without consuming ammo`() {
        val time = AtomicLong(1_000_000_000L)
        val world = newWorld(time)
        val s = world.accounts.register("rv${++seq}_${System.nanoTime() % 1000000}", "secret123")
        val pistolId = jdbc.queryForObject("SELECT pistol_id FROM player_equipment WHERE player_id = ?", Long::class.java, s.playerId)!!
        jdbc.update("UPDATE inventory SET loaded = FALSE WHERE id = ?", pistolId)
        val ammoItemId = jdbc.queryForObject("SELECT id FROM items WHERE type = 'pistol_ammo'", Long::class.java)!!
        val ammoRow = inventoryRepo.save(Inventory(playerId = s.playerId, itemId = ammoItemId, durability = 100))
        joinOk(world, s.playerId, s.token)
        assertTrue(world.equip(s.playerId, Weapon.PISTOL) is GameWorld.Outcome.Ok)
        time.addAndGet(2_000_000_000L)
        assertTrue(world.reload(s.playerId) is GameWorld.Outcome.Ok)
        assertTrue(self(world, s.playerId).reloadSeconds > 0f)

        assertTrue(world.equipItem(s.playerId, 0L) is GameWorld.Outcome.Ok)
        assertEquals(0f, self(world, s.playerId).reloadSeconds, 0.001f)
        time.addAndGet(10_000_000_000L)
        world.locked { world.updateWorld() }
        world.flushPersistence()
        assertEquals(0f, self(world, s.playerId).reloadSeconds, 0.001f)
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM inventory WHERE id = ?", Int::class.java, ammoRow.id))
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM inventory WHERE id = ? AND loaded = TRUE", Int::class.java, pistolId))
    }

    @Test
    fun `10 repairing equipped knife uses its own shop price even by inventory id`() {
        val world = newWorld(AtomicLong(1_000_000_000L))
        val s = world.accounts.register("rv${++seq}_${System.nanoTime() % 1000000}", "secret123")
        jdbc.update("UPDATE player_wallet SET gold = 500 WHERE player_id = ?", s.playerId)
        jdbc.update("UPDATE player_position SET x = ?, z = ? WHERE player_id = ?", GameItems.MERCHANT_X, GameItems.MERCHANT_Z - 1.1f, s.playerId)
        val knifeItemId = jdbc.queryForObject("SELECT id FROM items WHERE type = 'knife'", Long::class.java)!!
        val knife = inventoryRepo.save(Inventory(playerId = s.playerId, itemId = knifeItemId, durability = 0))
        joinOk(world, s.playerId, s.token)
        assertEquals(GameItems.MERCHANT_X, self(world, s.playerId).x, 0.01f)
        assertEquals(GameItems.MERCHANT_Z - 1.1f, self(world, s.playerId).z, 0.01f)

        assertTrue(world.equipItem(s.playerId, knife.id) is GameWorld.Outcome.Ok)
        assertEquals(0, self(world, s.playerId).swordDurability)
        val repairResult = world.repair(s.playerId, knife.id)
        assertTrue(repairResult is GameWorld.Outcome.Ok, repairResult.toString())
        val knifePrice = jdbc.queryForObject("SELECT price FROM items WHERE id = ?", Int::class.java, knifeItemId)!!
        val expectedCost = game.shared.Durability.repairCost(0, knifePrice)
        assertEquals(500 - expectedCost, self(world, s.playerId).gold)
        assertEquals(100, self(world, s.playerId).swordDurability)
    }
}
