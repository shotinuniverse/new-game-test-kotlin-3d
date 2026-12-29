package game.server

import game.server.auth.Accounts
import game.server.entities.Player
import game.server.repositories.InventoryRepository
import game.server.repositories.ItemRepository
import game.server.repositories.JdbcInventoryRepository
import game.server.repositories.JdbcItemRepository
import game.server.repositories.JdbcMovementLogRepository
import game.server.repositories.JdbcPlayerRepository
import game.server.repositories.JdbcPurchaseRequestRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.server.repositories.PurchaseRequestRepository
import game.server.repositories.WorldObjectRepository
import game.server.world.WeaponCatalog
import game.shared.Outfit
import game.shared.Wardrobe
import game.shared.WearSlot
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.sql.DriverManager

/** Сквозной тест H2: чистая схема V21 -> полный старый игрок -> миграции до V26 -> реальный вход, загрузка, сохранение и повторный вход. */
class LegacyV21UpgradeEndToEndTest {
    @Test
    fun `legacy v21 player migrates to v26 and works through real jdbc repositories`() {
        val url = "jdbc:h2:mem:legacy_v21_e2e_${System.nanoTime()};MODE=MySQL;DB_CLOSE_DELAY=-1"
        Flyway.configure().dataSource(url, "sa", "").locations("classpath:db/migration").target("21").load().migrate()
        val playerId = DriverManager.getConnection(url, "sa", "").use(::insertFullV21Player)
        val (armorInvId, spareSwordInvId, _) = DriverManager.getConnection(url, "sa", "").use { conn ->
            fun itemId(type: String): Long = conn.prepareStatement("SELECT id FROM items WHERE type = ?").use { ps ->
                ps.setString(1, type)
                ps.executeQuery().use { rs -> rs.next(); rs.getLong(1) }
            }
            fun addInv(itemType: String, slot: Int, durability: Int): Long =
                conn.prepareStatement(
                    "INSERT INTO inventory (player_id, item_id, quantity, slot, durability) VALUES (?, ?, 1, ?, ?)",
                    java.sql.Statement.RETURN_GENERATED_KEYS,
                ).use { ps ->
                    ps.setLong(1, playerId); ps.setLong(2, itemId(itemType))
                    ps.setInt(3, slot); ps.setInt(4, durability)
                    ps.executeUpdate()
                    ps.generatedKeys.use { rs -> rs.next(); rs.getLong(1) }
                }
            Triple(addInv("armor", 6, 37), addInv("sword", 4, 55), addInv("potion", 8, 100))
        }
        Flyway.configure().dataSource(url, "sa", "").locations("classpath:db/migration").load().migrate()

        val ds = DriverManagerDataSource(url, "sa", "")
        val jt = JdbcTemplate(ds)
        assertEquals("legacy-active-session-token",
            jt.queryForObject("SELECT session_token FROM player_session WHERE player_id = ?", String::class.java, playerId))
        assertNotNull(jt.queryForObject("SELECT session_expires_at FROM player_session WHERE player_id = ?", java.sql.Timestamp::class.java, playerId))
        assertEquals(5, jt.queryForObject("SELECT COUNT(*) FROM inventory WHERE player_id = ?", Int::class.java, playerId))
        assertEquals(55, jt.queryForObject("SELECT durability FROM inventory WHERE id = ?", Int::class.java, spareSwordInvId))
        assertEquals(37, jt.queryForObject("SELECT durability FROM inventory WHERE id = ?", Int::class.java, armorInvId))
        assertEquals("leather_vest", jt.queryForObject(
            "SELECT i.type FROM inventory v JOIN items i ON i.id = v.item_id WHERE v.id = ?", String::class.java, armorInvId,
        ))
        assertEquals(2, jt.queryForObject(
            "SELECT COUNT(*) FROM inventory v JOIN items i ON i.id = v.item_id WHERE v.player_id = ? AND i.type = 'sword'",
            Int::class.java, playerId,
        ))
        val presetColumns = listOf(
            "head_worn", "shoulders_worn", "padding_worn", "chest_worn", "wrists_worn",
            "hands_worn", "legs_worn", "shins_worn", "feet_worn",
        )
        val expectedPreset = Wardrobe(LEGACY_ARMOR_SELECTOR_MASK and 3.inv())
        for ((outfitName, outfit) in listOf("DAILY" to Outfit.DAILY, "STEALTH" to Outfit.STEALTH)) {
            presetColumns.forEachIndexed { idx, col ->
                assertEquals(expectedPreset.select(outfit).wearing(WearSlot.entries[idx]),
                    jt.queryForObject("SELECT $col FROM player_outfit_preset WHERE player_id = ? AND outfit = '$outfitName'", Boolean::class.java, playerId),
                    "$outfitName $col")
            }
        }
        assertEquals(10, jt.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE LOWER(table_name) = 'players'", Int::class.java))
        assertEquals(11, jt.queryForObject(
            "SELECT COUNT(*) FROM information_schema.columns WHERE LOWER(table_name) = 'player_equipment' AND LOWER(column_name) <> 'player_id'", Int::class.java,
        ))
        assertEquals(0, jt.queryForObject(
            "SELECT COUNT(*) FROM information_schema.columns WHERE LOWER(table_name) = 'player_equipment' AND LOWER(column_name) = 'wardrobe'", Int::class.java,
        ))

        val accounts = Accounts(JdbcPlayerRepository(jt))
        val login = accounts.login(LEGACY_TEST_USERNAME, LEGACY_TEST_PASSWORD)
        assertEquals(playerId, login.playerId)

        val invRepo = JdbcInventoryRepository(jt)
        val knifeItemId = jt.queryForObject("SELECT id FROM items WHERE type = 'knife'", Long::class.java)!!
        val knifeRow = invRepo.save(game.server.entities.Inventory(playerId = playerId, itemId = knifeItemId, durability = 95))

        fun newWorld(repo: PlayerRepository = JdbcPlayerRepository(jt), catalog: WeaponCatalog = WeaponCatalog(jt)): GameWorld = GameWorld(
            repo, JdbcMovementLogRepository(jt), JdbcItemRepository(jt), invRepo, JdbcPurchaseRequestRepository(jt),
            WorldObjectRepository(jt), transactionManager = DataSourceTransactionManager(ds),
            accounts = Accounts(repo), weaponCatalog = catalog,
        )

        val world = newWorld()
        assertTrue(world.join(playerId, login.token) is GameWorld.JoinResult.Ok)
        val self0 = world.refresh(playerId)!!.players.single { it.id == playerId }
        assertEquals(180, self0.gold)
        assertEquals(77, self0.hp)
        assertEquals(3.25f, self0.x, 0.001f)
        assertEquals(73, self0.swordDurability)
        assertEquals(61, self0.pistolDurability)
        assertFalse(self0.pistolLoaded)
        assertEquals(Outfit.DAILY, self0.wardrobe.outfit)
        assertFalse(self0.wardrobe.wearing(WearSlot.HEAD))
        assertFalse(self0.wardrobe.select(Outfit.STEALTH).wearing(WearSlot.HANDS))
        assertEquals(5, jt.queryForObject("SELECT strength FROM player_attributes WHERE id = ?", Int::class.java, playerId))
        val storedP = JdbcPlayerRepository(jt).findById(playerId).orElseThrow()
        assertEquals(40, storedP.skills.oneHanded)

        val targetWardrobe = self0.wardrobe.select(Outfit.STEALTH).toggle(WearSlot.LEGS)
        assertTrue(world.dress(playerId, targetWardrobe) is GameWorld.Outcome.Ok)
        assertTrue(world.equipItem(playerId, knifeRow.id) is GameWorld.Outcome.Ok)
        world.locked { world.leave(playerId) }
        world.flushPersistence()

        // Независимые экземпляры репозиториев — как перезапуск сервера.
        val repo2 = JdbcPlayerRepository(jt)
        val world2 = newWorld(repo2)
        assertTrue(world2.join(playerId, login.token) is GameWorld.JoinResult.Ok)
        val self1 = world2.refresh(playerId)!!.players.single { it.id == playerId }
        assertEquals(Outfit.STEALTH, self1.wardrobe.outfit)
        assertFalse(self1.wardrobe.wearing(WearSlot.LEGS))
        assertFalse(self1.wardrobe.wearing(WearSlot.HANDS))
        assertFalse(self1.wardrobe.select(Outfit.DAILY).wearing(WearSlot.HEAD))
        assertEquals("H2", self1.meleeModelKey)
        assertEquals(knifeRow.id, world2.refresh(playerId)!!.equipment?.meleeId)

        val dailyHead = jt.queryForObject("SELECT head_worn FROM player_outfit_preset WHERE player_id = ? AND outfit = 'DAILY'", Boolean::class.java, playerId)
        val stealthLegs = jt.queryForObject("SELECT legs_worn FROM player_outfit_preset WHERE player_id = ? AND outfit = 'STEALTH'", Boolean::class.java, playerId)
        assertEquals(false, dailyHead)
        assertEquals(false, stealthLegs)
    }
}
