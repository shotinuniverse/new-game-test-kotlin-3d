package game.server

import game.server.entities.Inventory
import game.server.entities.Player
import game.shared.GameItems
import game.shared.GameProtocol
import game.shared.Terrain
import game.shared.Weapon
import game.shared.Durability
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

class GamePersistenceExchangeTest : GameExchangeFixture() {
    @Test
    fun `a graceful stop saves the latest position without waiting for the next checkpoint`() {
        val id = snapshot(exchange("JOIN")).selfId
        clock.addAndGet(500_000_000L)
        val moved = snapshot(exchange("POSE $id 2 0 0 0.5 0")).players.single { it.id == id }
        assertNotEquals(0f, moved.x)
        assertEquals(0f, dbPlayers.getValue(id).x)

        world.startPersistenceWriter()
        world.stopPersistenceWriter()
        world.clearPlayersForTest()
        assertEquals(moved.x, snapshot(joinAs(id)).players.single { it.id == id }.x)
    }

    @Test
    fun `a position checkpoint survives a crash before leave`() {
        val id = snapshot(exchange("JOIN")).selfId
        clock.addAndGet(500_000_000L)
        val moved = snapshot(exchange("POSE $id 2 0 0 0.5 0")).players.single { it.id == id }
        assertNotEquals(0f, moved.x)
        assertEquals(0f, dbPlayers.getValue(id).x)

        clock.addAndGet(5_000_000_000L)
        world.updateWorld()
        world.flushPersistence()
        world.clearPlayersForTest()
        assertEquals(moved, snapshot(joinAs(id)).players.single { it.id == id })
    }

    @Test
    fun `a failed leave flush keeps departed progress for the next write`() {
        val id = snapshot(exchange("JOIN")).selfId
        clock.addAndGet(500_000_000L)
        val moved = snapshot(exchange("POSE $id 2 0 0 0.5 0")).players.single { it.id == id }
        assertNotEquals(0f, moved.x)
        val storedX = dbPlayers.getValue(id).x
        val storedGold = dbPlayers.getValue(id).gold
        val storedHp = dbPlayers.getValue(id).hp

        failPlayerSave = true
        world.locked { world.leave(id) }
        assertThrows(IllegalStateException::class.java) { world.flushPersistence() }
        assertEquals(storedX, dbPlayers.getValue(id).x)
        assertEquals(storedGold, dbPlayers.getValue(id).gold)
        assertEquals(storedHp, dbPlayers.getValue(id).hp)

        failPlayerSave = false
        world.flushPersistence()
        assertEquals(moved.x, dbPlayers.getValue(id).x, 0.001f)
        assertEquals(moved.gold, dbPlayers.getValue(id).gold)
        assertEquals(moved.hp, dbPlayers.getValue(id).hp)

        world.clearPlayersForTest()
        val rejoined = snapshot(joinAs(id)).players.single { it.id == id }
        assertEquals(moved.x, rejoined.x, 0.001f)
        assertEquals(moved.gold, rejoined.gold)
        assertEquals(moved.hp, rejoined.hp)
    }

    @Test
    fun `a failed commit restores the persist queue and leaves inventory ids unassigned`() {
        val commits = CommitProbe()
        val txWorld = GameWorld(
            playerRepo(), movementLogRepo(), itemRepo(), inventoryRepo(), purchaseRepo(), objects,
            TransactionTemplate(commits),
        ).also { it.setClockForTest(clock::get); it.setWoundRollsForTest(1f, 1f) }
        val id = nextPlayerId.incrementAndGet()
        val shopZ = GameItems.MERCHANT_Z - 1.1f
        dbPlayers[id] = Player(
            id = id, username = "commit-$id", passwordHash = "", displayName = "commit-$id",
            gold = 200, hp = 100, sessionToken = "secret-$id", sessionExpiresAt = java.time.Instant.now().plusSeconds(3600),
            x = GameItems.MERCHANT_X, y = Terrain.walkingHeight(GameItems.MERCHANT_X, shopZ), z = shopZ,
        )
        assertTrue(txWorld.join(id, "secret-$id") is GameWorld.JoinResult.Ok)
        txWorld.flushPersistence()

        commits.failCommit = true
        val storedGold = dbPlayers.getValue(id).gold
        val key = "commit-retry"
        val bought = txWorld.locked { txWorld.buy(id, 1, key) }
        assertTrue(bought is GameWorld.Outcome.Ok)
        assertTrue(txWorld.locked { txWorld.snapshot(id) }.inventory.single().invId < 0L)

        assertThrows(IllegalStateException::class.java) { txWorld.flushPersistence() }
        assertEquals(storedGold, dbPlayers.getValue(id).gold)
        assertTrue(bagInventoryOf(id).isEmpty())
        assertTrue(txWorld.locked { txWorld.snapshot(id) }.inventory.single().invId < 0L)

        txWorld.withPurchaseReplay(id, key) { assertTrue(it) }
        commits.failCommit = false
        txWorld.flushPersistence()
        val saved = txWorld.locked { txWorld.snapshot(id) }.inventory.single()
        assertTrue(saved.invId > 0L)
        assertEquals(saved.invId, bagInventoryOf(id).single().id)
        assertEquals(100, dbPlayers.getValue(id).gold)
    }

    @Test
    fun `wear and repair during insert persist the last weapon durability after rejoin`() {
        val id = joinWithProgress(gold = 1000)
        enterShop(id)
        val bought = assertInstanceOf(GameWorld.Outcome.Ok::class.java, world.locked { world.buy(id, 2, "in-flight-sword") })
        val temporaryId = bought.snapshot.inventory.single().invId
        world.locked { world.setItemDurabilityForTest(id, temporaryId, 60) }

        duringInventoryInsert {
            world.withPurchaseReplay(id, "in-flight-sword") { assertTrue(it) }
            world.locked {
                assertInstanceOf(GameWorld.Outcome.Ok::class.java, world.repair(id, temporaryId))
                world.setItemDurabilityForTest(id, temporaryId, 83)
                assertTrue(world.leave(id))
            }
        }
        assertEquals(83, bagInventoryOf().single().durability)
        val restored = snapshot(joinAs(id))
        assertEquals(83, restored.inventory.single().durability)
    }

    @Test
    fun `selling while insert is in flight deletes the committed inventory row`() {
        val id = joinWithProgress(gold = 1000)
        enterShop(id)
        val bought = assertInstanceOf(GameWorld.Outcome.Ok::class.java, world.locked { world.buy(id, 2) })
        val temporaryId = bought.snapshot.inventory.single().invId

        duringInventoryInsert {
            world.locked { assertInstanceOf(GameWorld.Outcome.Ok::class.java, world.sell(id, temporaryId)) }
        }
        assertTrue(bagInventoryOf().isEmpty())
        assertTrue(world.locked { world.snapshot(id).inventory }.isEmpty())
    }

    @Test
    fun `a reload before persist consumes a newly bought round without leaving a database row`() {
        val id = joinWithProgress(gold = 40)
        enterShop(id)
        world.locked { world.equip(id, Weapon.PISTOL) }
        clock.addAndGet(600_000_000L)
        world.locked { world.fire(id, 0f) }
        world.flushPersistence()

        val first = world.locked { world.buy(id, 6) }
        val second = world.locked { world.buy(id, 6) }
        assertTrue(first is GameWorld.Outcome.Ok)
        assertTrue(second is GameWorld.Outcome.Ok)
        val pending = world.locked { world.snapshot(id) }.inventory
        assertEquals(2, pending.size)
        assertTrue(pending.all { it.invId < 0L })
        assertEquals(2, pending.map { it.invId }.toSet().size)
        assertTrue(bagInventoryOf(id).isEmpty())

        world.locked { world.reload(id) }
        clock.addAndGet(4_000_000_000L)
        world.locked { world.updateWorld() }
        assertEquals(1, world.locked { world.snapshot(id) }.inventory.size)

        world.flushPersistence()
        assertEquals(1, bagInventoryOf(id).size)
        val kept = world.locked { world.snapshot(id) }.inventory.single()
        assertTrue(kept.invId > 0L)
        assertEquals(kept.invId, bagInventoryOf(id).single().id)

        world.locked { world.drop(id, kept.invId) }
        world.flushPersistence()
        assertTrue(bagInventoryOf(id).isEmpty())

        world.clearPlayersForTest()
        assertTrue(snapshot(joinAs(id)).inventory.isEmpty())
    }

    @Test
    fun `slow persistence does not stall the tick or another player`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        playerSaveEntered = entered
        blockPlayerSave = release
        world.startPersistenceWriter()
        try {
            val first = joinWithProgress(gold = 200)
            val second = snapshot(exchange("JOIN")).selfId
            enterShop(first)
            world.locked { world.buy(first, 1) }
            world.requestPersistence()
            assertTrue(entered.await(2, TimeUnit.SECONDS))

            val tickStarted = System.nanoTime()
            world.locked { world.updateWorld() }
            val tickMs = (System.nanoTime() - tickStarted) / 1_000_000L
            assertTrue(tickMs < 500, "tick waited ${tickMs}ms for a slow persist")

            val snapStarted = System.nanoTime()
            snapshot(exchange(GameProtocol.snapshotRequest(second)))
            val snapMs = (System.nanoTime() - snapStarted) / 1_000_000L
            assertTrue(snapMs < 500, "snapshot waited ${snapMs}ms for a slow persist")
        } finally {
            release.countDown()
            playerSaveEntered = null
            blockPlayerSave = null
            world.stopPersistenceWriter()
        }
    }

    @Test
    fun `a trade command waits only for its own player's persistence`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        playerSaveEntered = entered
        blockPlayerSave = release
        world.startPersistenceWriter()
        try {
            val first = joinWithProgress(gold = 200)
            val second = joinWithProgress(gold = 200)
            enterShop(first)
            enterShop(second)
            blockedPlayerSaveId = first
            world.locked { world.buy(first, 1) }
            world.requestPersistence()
            assertTrue(entered.await(2, TimeUnit.SECONDS))

            val started = System.nanoTime()
            val bought = snapshot(exchange(GameProtocol.buyRequest(second, 1)))
            val elapsedMs = (System.nanoTime() - started) / 1_000_000L
            assertTrue(elapsedMs < 1500, "buy waited ${elapsedMs}ms for another player's slow save")
            assertTrue(bought.inventory.single().invId > 0L)
            assertEquals(100, bought.players.first { it.id == second }.gold)
            assertEquals(100, dbPlayers.getValue(second).gold)
        } finally {
            release.countDown()
            blockedPlayerSaveId = null
            playerSaveEntered = null
            blockPlayerSave = null
            world.stopPersistenceWriter()
        }
    }

    @Test
    fun `a stalled inventory write times out on HTTP while a background writer owns it`() {
        val id = joinWithProgress(gold = 200)
        enterShop(id)
        val release = CountDownLatch(1)
        val writerName = java.util.concurrent.atomic.AtomicReference<String>()
        beforeInventoryInsert = {
            writerName.set(Thread.currentThread().name)
            check(release.await(15, TimeUnit.SECONDS))
        }
        world.startPersistenceWriter()
        try {
            perform(GameProtocol.buyRequest(id, 1)).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isServiceUnavailable,
            )
            assertTrue(writerName.get()?.startsWith("game-persist") == true)
            assertTrue(bagInventoryOf().isEmpty())
        } finally {
            release.countDown()
            world.stopPersistenceWriter()
        }
        assertTrue(bagInventoryOf(id).isNotEmpty())
    }

    @Test
    fun `inventory trade timeouts replay the persisted outcome`() {
        val status = org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
        val id = joinWithProgress(hp = 60, gold = 1000)
        enterShop(id)
        fun buyItem(itemId: Long) = snapshot(exchange(GameProtocol.buyRequest(id, itemId))).inventory
            .last { it.itemId == itemId }.invId
        val potion = buyItem(3)
        val armor = buyItem(1)
        val sword = buyItem(2)
        world.locked { world.setGearDurabilityForTest(id, sword = 60) }
        val equippedSword = world.refresh(id)!!.equipment!!.meleeId!!
        for (command in listOf(
            GameProtocol.useRequest(id, potion), GameProtocol.sellRequest(id, armor),
            GameProtocol.dropRequest(id, sword), GameProtocol.repairRequest(id, equippedSword),
        )) {
            val release = CountDownLatch(1)
            blockPlayerSave = release
            world.startPersistenceWriter()
            val key = "trade-timeout"
            fun send() = mvc.perform(gamePost(command).header(GameProtocol.SESSION_HEADER, tokens.getValue(id))
                .header(GameProtocol.TRADE_KEY_HEADER, key))
            try {
                send().andExpect(status.isServiceUnavailable)
            } finally {
                release.countDown()
                blockPlayerSave = null
                world.stopPersistenceWriter()
            }
            val stored = dbPlayers.getValue(id)
            val inventory = dbInventory.toMap()
            world.clearPlayersForTest()
            joinAs(id)
            send().andExpect(status.isOk)
            assertEquals(stored.gold, dbPlayers.getValue(id).gold)
            assertEquals(stored.hp, dbPlayers.getValue(id).hp)
            assertEquals(stored.swordDurability, dbPlayers.getValue(id).swordDurability)
            assertEquals(inventory, dbInventory.toMap())
        }
    }

    @Test
    fun `writer can restart after a failed final flush`() {
        val id = joinWithProgress(gold = 200)
        enterShop(id)
        world.buy(id, 1)
        failPlayerSave = true
        try {
            world.startPersistenceWriter()
            assertThrows(IllegalStateException::class.java) { world.stopPersistenceWriter() }
        } finally {
            failPlayerSave = false
        }
        world.startPersistenceWriter()
        try {
            world.requestPersistence()
            world.awaitPersistence(id)
            assertEquals(100, dbPlayers.getValue(id).gold)
        } finally {
            world.stopPersistenceWriter()
        }
    }

    @Test
    fun `clearing player memory resets temporary ids after persistence`() {
        val id = joinWithProgress(gold = 300)
        enterShop(id)
        val first = assertInstanceOf(GameWorld.Outcome.Ok::class.java, world.buy(id, 1))
        assertEquals(-1L, first.snapshot.inventory.single().invId)
        world.clearPlayersForTest()
        joinAs(id)
        val second = assertInstanceOf(GameWorld.Outcome.Ok::class.java, world.buy(id, 1))
        assertEquals(listOf(-1L), second.snapshot.inventory.filter { it.invId < 0 }.map { it.invId })
        assertEquals(1, second.snapshot.inventory.count { it.invId > 0 })
    }

    @Test
    fun `direct world commands use the simulation lock`() {
        val id = joinWithProgress()
        val attempting = CountDownLatch(1)
        java.util.concurrent.Executors.newSingleThreadExecutor().use { executor ->
            val move = world.locked {
                val future = executor.submit<game.shared.WorldSnapshot?> {
                    attempting.countDown()
                    world.move(id, 0, 0, 0)
                }
                assertTrue(attempting.await(5, TimeUnit.SECONDS))
                assertThrows(java.util.concurrent.TimeoutException::class.java) {
                    future.get(100, TimeUnit.MILLISECONDS)
                }
                future
            }
            assertEquals(id, move.get(5, TimeUnit.SECONDS)?.selfId)
        }
    }

    @Test
    fun `movement log is pruned of day-old rows at most once an hour`() {
        val me = snapshot(exchange("JOIN")).selfId
        // Первая уборка — при первом же обращении к миру
        assertEquals(1, logPrunes.size)
        assertEquals(1_440L, Duration.between(logPrunes.single(), ZonedDateTime.now()).toMinutes())

        // В течение часа повтора нет
        repeat(5) { exchange(GameProtocol.moveRequest(me, 0, 0, 0)) }
        clock.addAndGet(3_500_000_000_000L)
        exchange(GameProtocol.moveRequest(me, 0, 0, 0))
        assertEquals(1, logPrunes.size)

        clock.addAndGet(600_000_000_000L)
        exchange(GameProtocol.moveRequest(me, 0, 0, 0))
        assertEquals(2, logPrunes.size)
    }

    @Test
    fun `repeated leave after a successful exit is acknowledged`() {
        val id = snapshot(exchange("JOIN")).selfId
        exchange("LEAVE $id")
        perform("LEAVE $id").andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk)
    }

    @Test
    fun `loot interact replay returns the first outcome`() {
        val id = joinWithProgress()
        val creep = snapshot(exchange(GameProtocol.snapshotRequest(id))).entities.single { it.id == 1000L }
        approach(id, creep.x, creep.y, creep.z + 1.2f)
        fun strike() = snapshot(exchange(GameProtocol.attackRequest(id, creep.id))).entities.single { it.id == 1000L }
        while (!strike().isDead) clock.addAndGet(500_000_000L)
        val key = "loot-replay-key"
        fun send() = mvc.perform(
            gamePost("INTERACT $id ${creep.id}")
                .header(GameProtocol.SESSION_HEADER, tokens.getValue(id))
                .header(GameProtocol.TRADE_KEY_HEADER, key),
        )
        val first = snapshot(send().andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk)
            .andReturn().response.contentAsString)
        val replay = snapshot(send().andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk)
            .andReturn().response.contentAsString)
        assertEquals(first.inventory.size, replay.inventory.size)
        assertEquals(first.players.single { it.id == id }.gold, replay.players.single { it.id == id }.gold)
    }

    @Test
    fun `corpse loot uses the same interaction range on the server`() {
        val id = joinWithProgress()
        val creep = snapshot(exchange(GameProtocol.snapshotRequest(id))).entities.single { it.id == 1000L }
        approach(id, creep.x, creep.y, creep.z + 1.2f)
        fun strike() = snapshot(exchange(GameProtocol.attackRequest(id, creep.id))).entities.single { it.id == 1000L }
        while (!strike().isDead) clock.addAndGet(500_000_000L)
        approach(id, creep.x, creep.y, creep.z + 2.0f)
        val looted = snapshot(exchange("INTERACT $id ${creep.id}"))
        assertTrue(looted.inventory.isNotEmpty() || looted.players.single { it.id == id }.gold > 0)
    }
}
