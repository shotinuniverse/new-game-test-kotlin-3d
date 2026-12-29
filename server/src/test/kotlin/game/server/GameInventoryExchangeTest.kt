package game.server

import game.server.entities.Inventory
import game.server.entities.Item
import game.shared.GameItems
import game.shared.GameProtocol
import game.shared.Attribute
import game.shared.Skill
import game.shared.Terrain
import game.shared.Weapon
import game.shared.CombatKind
import game.shared.Flintlock
import game.shared.Durability
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

class GameInventoryExchangeTest : GameExchangeFixture() {
    @Test
    fun `attribute purchases are validated and persist alongside quests`() {
        val id = snapshot(exchange("JOIN")).selfId
        refuse("CAST $id 0 0")
        refuse("LEARN $id 0")
        refuse("ATTRIBUTE $id STRENGTH 3")
        val raise = GameProtocol.raiseAttributeRequest(id, Attribute.STRENGTH, 2)
        val raised = snapshot(exchange(raise)).progress!!
        assertEquals(2, raised.attribute(Attribute.STRENGTH))
        assertEquals(0, raised.attributePoints(1))
        assertEquals(raised.encode(), snapshot(exchange(raise)).progress!!.encode())
        refuse("ATTRIBUTE $id DEXTERITY 2")
        refuse("INTERACT $id ${GameItems.MERCHANT_ID}")
        approach(id, 0f, 0f, 0f)
        enterShop(id)
        val talked = snapshot(exchange("INTERACT $id ${GameItems.MERCHANT_ID}"))
        assertEquals(1, talked.adventure!!.questStep)
        exchange("LEAVE $id")
        val rejoined = snapshot(joinAs(id))
        assertEquals(1, rejoined.adventure!!.questStep)
        assertEquals(2, rejoined.progress!!.attribute(Attribute.STRENGTH))
    }

    @Test
    fun `books grant practice only once and their use persists across sessions`() {
        val id = snapshot(exchange("JOIN")).selfId
        exchange("LEAVE $id")
        dbPlayers[id] = dbPlayers.getValue(id).copy(gold = 200)
        snapshot(joinAs(id))
        enterShop(id)
        val first = snapshot(exchange("BUY $id 5")).inventory.single()
        val studied = snapshot(exchange("USE $id ${first.invId}"))
        assertTrue(studied.inventory.isEmpty())
        assertEquals(10, studied.progress!!.skillLevel(Skill.LOCKPICKING))
        exchange("LEAVE $id")
        assertEquals(10, snapshot(joinAs(id)).progress!!.skillLevel(Skill.LOCKPICKING))
        val second = snapshot(exchange("BUY $id 5")).inventory.single()
        refuse("USE $id ${second.invId}")
        assertEquals(second, snapshot(exchange("SNAPSHOT $id")).inventory.single())
    }

    @Test
    fun `flintlock has one persistent chamber and reload consumes one purchased round`() {
        val id = snapshot(exchange("JOIN")).selfId
        exchange("LEAVE $id")
        dbPlayers[id] = dbPlayers.getValue(id).copy(gold = 40)
        snapshot(joinAs(id))
        enterShop(id)
        val purchase = snapshot(exchange("BUY $id 6"))
        assertEquals(1, purchase.inventory.size)
        assertEquals(35, purchase.players.single { it.id == id }.gold)
        refuse("FIRE $id 0")
        exchange("EQUIP $id PISTOL")
        refuse("FIRE $id 0")
        clock.addAndGet(600_000_000L)
        val shot = snapshot(exchange("FIRE $id 0"))
        assertTrue(!shot.players.single { it.id == id }.pistolLoaded)
        assertEquals(1, shot.projectiles.size)
        refuse("FIRE $id 0")
        refuse("ATTACK $id")
        exchange("LEAVE $id")
        val joined = snapshot(joinAs(id))
        assertTrue(!joined.players.single { it.id == id }.pistolLoaded)
        assertEquals(1, joined.inventory.size)
        exchange("EQUIP $id PISTOL")
        clock.addAndGet(600_000_000L)
        val reloading = snapshot(exchange("RELOAD $id"))
        assertTrue(reloading.players.single { it.id == id }.reloadSeconds > 3f)
        refuse("FIRE $id 0")
        assertEquals(1, reloading.inventory.size)
        clock.addAndGet(4_000_000_000L)
        val loaded = snapshot(exchange("SNAPSHOT $id"))
        assertTrue(loaded.players.single { it.id == id }.pistolLoaded)
        assertTrue(loaded.inventory.isEmpty())
        assertTrue(snapshot(exchange("FIRE $id 0")).combat.any { it.kind == game.shared.CombatKind.SHOT })
        refuse("RELOAD $id")
    }

    @Test
    fun `a shared chest pays only once and only within reach`() {
        val first = snapshot(exchange("JOIN")).selfId
        val second = snapshot(exchange("JOIN")).selfId
        val chest = snapshot(exchange("JOIN")).chests.single()
        refuse(GameProtocol.interactRequest(first, chest.id))
        approach(first, chest.x, chest.y + 4f, chest.z + 1f)
        refuse(GameProtocol.interactRequest(first, chest.id))
        approach(first, chest.x, chest.y, chest.z + 1f)
        approach(second, chest.x, chest.y, chest.z + 1f)
        refuse(GameProtocol.interactRequest(first, chest.id + 1))
        val opened = snapshot(exchange(GameProtocol.interactRequest(first, chest.id)))
        assertTrue(opened.chests.single().isOpen)
        assertEquals(50, opened.players.first { it.id == first }.gold)

        val repeated = snapshot(exchange(GameProtocol.interactRequest(second, chest.id)))
        assertEquals(opened.chests, repeated.chests)
        assertEquals(0, repeated.players.first { it.id == second }.gold)
        assertEquals(50, exchange(GameProtocol.interactRequest(first, chest.id)).self().gold)

        world.locked { world.leave(first) }
        world.clearPlayersForTest()
        val restored = snapshot(joinAs(first))
        assertTrue(restored.chests.single().isOpen)
        assertEquals(50, exchange(GameProtocol.interactRequest(first, chest.id)).self().gold)
        exchange(GameProtocol.leaveRequest(first))
        assertEquals(50, joinAs(first).self().gold)
    }

    @Test
    fun `clothing changes are visible to others and survive login`() {
        val me = joinWithProgress()
        val other = snapshot(exchange("JOIN")).selfId
        val look = game.shared.Wardrobe().select(game.shared.Outfit.STEALTH).toggle(game.shared.WearSlot.HANDS)
        assertEquals(look, exchange("DRESS $me ${look.code}").self().wardrobe)
        val seen = snapshot(exchange(GameProtocol.snapshotRequest(other)))
        assertEquals(look, seen.players.single { it.id == me }.wardrobe)
        assertEquals(0, seen.players.single { it.id == other }.wardrobe.code)
        assertEquals(look.code, dbPlayers.getValue(me).wardrobe)
        exchange(GameProtocol.leaveRequest(me))
        assertEquals(look, joinAs(me).self().wardrobe)
        assertEquals(null,GameProtocol.parseRequest("DRESS $me -1"))
        assertEquals(null,GameProtocol.parseRequest("DRESS $me 3"))
    }

    @Test
    fun `sell refunds half the price but only near the merchant`() {
        val me = joinWithProgress(gold = 200)
        enterShop(me)
        val bought = snapshot(exchange(GameProtocol.buyRequest(me, 2)))
        assertEquals(50, bought.players.first { it.id == me }.gold)
        val invId = bought.inventory.single().invId

        // Далеко от торговца продать нельзя
        approach(me, GameItems.MERCHANT_X, 0f, 36f)
        refuse(GameProtocol.sellRequest(me, invId))

        // У прилавка — половина цены
        enterShop(me)
        val sold = snapshot(exchange(GameProtocol.sellRequest(me, invId)))
        assertEquals(50 + 75, sold.players.first { it.id == me }.gold)
        assertTrue(sold.inventory.isEmpty())
    }

    @Test
    fun `using a potion consumes it and saves healing on the server`() {
        val me = joinWithProgress(hp = 40, gold = 100)
        enterShop(me)
        val bought = snapshot(exchange(GameProtocol.buyRequest(me, 3)))
        assertEquals(50, bought.players.first { it.id == me }.gold)
        val invId = bought.inventory.single().invId

        val used = snapshot(exchange(GameProtocol.useRequest(me, invId)))
        assertTrue(used.inventory.isEmpty())
        assertEquals(90, used.players.first { it.id == me }.hp)
        refuse(GameProtocol.useRequest(me, invId))
        exchange(GameProtocol.leaveRequest(me))
        assertEquals(90, joinAs(me).self().hp)
    }

    @Test
    fun `drop removes the item without any refund`() {
        val me = joinWithProgress(gold = 200)
        enterShop(me)
        val bought = snapshot(exchange(GameProtocol.buyRequest(me, 4)))
        assertEquals(0, bought.players.first { it.id == me }.gold)
        assertEquals(120, bought.players.first { it.id == me }.maxHp)
        val invId = bought.inventory.single().invId

        val dropped = snapshot(exchange(GameProtocol.dropRequest(me, invId)))
        assertTrue(dropped.inventory.isEmpty())
        assertEquals(0, dropped.players.first { it.id == me }.gold)
    }

    @Test
    fun `weapon wear lowers damage and item and gear durability survive restart`() {
        val me = joinWithProgress(hp = 100, gold = 400)
        enterShop(me)
        val bought = snapshot(exchange(GameProtocol.buyRequest(me, 2)))
        val invId = bought.inventory.single().invId
        assertEquals(Durability.MAX, bought.inventory.single().durability)

        // Возвращаемся на стартовую площадку, откуда есть прямой путь к лагерю.
        exchange(GameProtocol.leaveRequest(me))
        dbPlayers[me] = dbPlayers.getValue(me).copy(x = 0f, y = 0f, z = 0f)
        snapshot(joinAs(me))
        walkIntoAttackRange(me)
        val creep = snapshot(exchange(GameProtocol.snapshotRequest(me))).entities.single { it.id == 1000L }
        world.locked {
            world.setGearDurabilityForTest(me, sword = 50, pistol = 50)
            world.setItemDurabilityForTest(me, invId, 50)
        }
        val hit = snapshot(exchange(GameProtocol.attackRequest(me, creep.id)))
        // Запасной меч из рюкзака не даёт бонуса к урону и не изнашивается: база 25 при прочности 50 -> 25*0.85 = 21.
        assertEquals(59, hit.entities.single { it.id == 1000L }.hp)
        val worn = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        assertEquals(49, worn.players.single { it.id == me }.swordDurability)
        assertEquals(50, worn.inventory.single().durability)

        exchange(GameProtocol.leaveRequest(me))
        world.awaitPersistence()
        val joined = snapshot(joinAs(me))
        assertEquals(49, joined.players.single { it.id == me }.swordDurability)
        assertEquals(50, joined.inventory.single().durability)
        world.clearPlayersForTest()
        val crashed = snapshot(joinAs(me))
        assertEquals(49, crashed.players.single { it.id == me }.swordDurability)
        assertEquals(50, crashed.inventory.single().durability)
    }

    @Test
    fun `repair and sale respect per instance durability and master proximity`() {
        val me = joinWithProgress(gold = 500)
        enterShop(me)
        val first = snapshot(exchange(GameProtocol.buyRequest(me, 2))).inventory.single().invId
        val second = snapshot(exchange(GameProtocol.buyRequest(me, 2))).inventory.single { it.invId != first }.invId
        assertEquals(200, snapshot(exchange(GameProtocol.snapshotRequest(me))).self().gold)
        world.locked { world.setItemDurabilityForTest(me, first, 30) }

        // Вдали от мастера и продажа, и ремонт отклоняются.
        approach(me, GameItems.MERCHANT_X, 0f, 36f)
        refuse(GameProtocol.repairRequest(me, first))
        refuse(GameProtocol.sellRequest(me, first))

        enterShop(me)
        // 75 * 30 / 100 = 23 золота за повреждённый экземпляр.
        val sold = snapshot(exchange(GameProtocol.sellRequest(me, first)))
        assertEquals(223, sold.players.single { it.id == me }.gold)
        assertEquals(listOf(second), sold.inventory.map { it.invId })
        assertEquals(Durability.MAX, sold.inventory.single().durability)

        world.locked { world.setItemDurabilityForTest(me, second, 60) }
        val repaired = snapshot(exchange(GameProtocol.repairRequest(me, second)))
        // ceil(40 * 150 / 200) = 30 золота за ремонт.
        assertEquals(193, repaired.players.single { it.id == me }.gold)
        assertEquals(Durability.MAX, repaired.inventory.single().durability)
        refuse(GameProtocol.repairRequest(me, second))

        exchange(GameProtocol.leaveRequest(me))
        world.awaitPersistence()
        val joined = snapshot(joinAs(me))
        assertEquals(Durability.MAX, joined.inventory.single().durability)
        assertEquals(193, joined.players.single { it.id == me }.gold)
        world.clearPlayersForTest()
        assertEquals(Durability.MAX, snapshot(joinAs(me)).inventory.single().durability)
        val dropped = snapshot(exchange(GameProtocol.dropRequest(me, second)))
        assertTrue(dropped.inventory.isEmpty())
        assertEquals(193, dropped.players.single { it.id == me }.gold)
    }

    @Test
    fun `gear wear repair and broken weapons persist on the server`() {
        val account = createAccount(gold = 300, hp = 100)
        dbPlayers[account.id] = account.copy(swordDurability = 50, pistolDurability = 4)
        val me = account.id
        val joined = snapshot(joinAs(me))
        assertEquals(50, joined.players.single { it.id == me }.swordDurability)
        assertEquals(4, joined.players.single { it.id == me }.pistolDurability)

        enterShop(me)
        val meleeInvId = joined.equipment!!.meleeId!!
        val sword = snapshot(exchange(GameProtocol.repairRequest(me, meleeInvId)))
        assertEquals(Durability.MAX, sword.players.single { it.id == me }.swordDurability)
        assertEquals(262, sword.players.single { it.id == me }.gold)

        exchange("EQUIP $me PISTOL")
        clock.addAndGet(600_000_000L)
        val shot = snapshot(exchange("FIRE $me 0"))
        assertEquals(2, shot.players.single { it.id == me }.pistolDurability)
        assertTrue(shot.projectiles.isNotEmpty())
        val pistolInvId = shot.equipment!!.pistolId!!
        val pistol = snapshot(exchange(GameProtocol.repairRequest(me, pistolInvId)))
        assertEquals(Durability.MAX, pistol.players.single { it.id == me }.pistolDurability)
        assertEquals(139, pistol.players.single { it.id == me }.gold)

        world.locked { world.setGearDurabilityForTest(me, sword = 0, pistol = 0) }
        refuse("ATTACK $me")

        val fresh = joinWithProgress(hp = 100)
        world.locked { world.setGearDurabilityForTest(fresh, sword = 0, pistol = 0) }
        exchange("EQUIP $fresh PISTOL")
        clock.addAndGet(600_000_000L)
        refuse("FIRE $fresh 0")

        exchange(GameProtocol.leaveRequest(me))
        world.awaitPersistence()
        val rejoined = snapshot(joinAs(me)).players.single { it.id == me }
        assertEquals(0, rejoined.swordDurability)
        assertEquals(0, rejoined.pistolDurability)
        world.clearPlayersForTest()
        val crashed = snapshot(joinAs(me)).players.single { it.id == me }
        assertEquals(0, crashed.swordDurability)
        assertEquals(0, crashed.pistolDurability)
    }

    @Test
    fun `the same purchase key charges once and survives a crash`() {
        val me = joinWithProgress(gold = 200)
        enterShop(me)
        val key = "retrykey01"

        val first = snapshot(exchange(GameProtocol.buyRequest(me, 1, key)))
        assertEquals(100, first.players.first { it.id == me }.gold)
        assertEquals(1, first.inventory.size)

        val repeated = snapshot(exchange(GameProtocol.buyRequest(me, 1, key)))
        assertEquals(100, repeated.players.first { it.id == me }.gold)
        assertEquals(1, repeated.inventory.size)

        world.clearPlayersForTest()
        exchange(GameProtocol.joinRequest(me))
        val afterCrash = snapshot(exchange(GameProtocol.buyRequest(me, 1, key)))
        assertEquals(100, afterCrash.players.first { it.id == me }.gold)
        assertEquals(1, afterCrash.inventory.size)

        val another = snapshot(exchange(GameProtocol.buyRequest(me, 1, "retrykey02")))
        assertEquals(0, another.players.first { it.id == me }.gold)
        assertEquals(2, another.inventory.size)
    }

    @Test
    fun `purchase replay consults the database after the committed cache evicts its key`() {
        val me = joinWithProgress(gold = 10_000)
        enterShop(me)
        val firstKey = "purchase-0"
        repeat(1025) { index ->
            assertInstanceOf(GameWorld.Outcome.Ok::class.java, world.locked { world.buy(me, 6, "purchase-$index") })
        }
        world.flushPersistence()

        val replay = snapshot(exchange(GameProtocol.buyRequest(me, 6, firstKey)))
        assertEquals(1025, replay.inventory.size)
        assertEquals(10_000 - 1025 * 5, replay.players.single { it.id == me }.gold)
        assertEquals(1, purchaseLookups)
    }

    @Test
    fun `trade commands with unknown players or items are rejected`() {
        val me = snapshot(exchange("JOIN")).selfId
        refuse(GameProtocol.buyRequest(99L, 1L))
        refuse(GameProtocol.buyRequest(me, 99L))
        refuse(GameProtocol.useRequest(me, 42L))
        refuse("BUY $me x")
    }

    @Test
    fun `bell quest checks distance and persists a single reward`() {
        val account = createAccount()
        val id = account.id
        val priest = GameProtocol.interactRequest(id,game.shared.BellQuest.Target.PRIEST.id)
        val item = GameProtocol.interactRequest(id,game.shared.BellQuest.Target.CLAPPER.id)
        fun visit(z: Float, x: Float = 0f) {
            dbPlayers[id] = dbPlayers.getValue(id).copy(x=x,z=z,y=Terrain.walkingHeight(x,z))
            joinAs(id)
        }
        visit(51f)
        refuse(item)
        assertEquals(1,exchange(priest).self().bellQuest)
        exchange(GameProtocol.leaveRequest(id))
        visit(-17f,-3f)
        refuse(priest)
        assertEquals(2,exchange(item).self().bellQuest)
        exchange(GameProtocol.leaveRequest(id))
        visit(51f)
        assertEquals(3,exchange(priest).self().bellQuest)
        assertEquals(50,exchange(priest).self().xp)
        exchange(GameProtocol.leaveRequest(id))
        assertEquals(3,joinAs(id).self().bellQuest)
    }

    @Test
    fun `two observers see a final laboratory choice that survives reconnect`() {
        val lab = game.shared.Laboratory
        val station = game.shared.Laboratory.Station.RETORT
        val account = createAccount()
        dbPlayers[account.id] = account.copy(
            laboratory = lab.SAMPLED,
            x = station.x,
            y = game.shared.Terrain.height(station.x,station.z),
            z = station.z,
        )
        val me = account.id
        joinAs(me)
        val observer = snapshot(exchange("JOIN")).selfId
        clock.addAndGet(150_000_000L)
        val action = GameProtocol.interactRequest(me,station.id)
        assertEquals(lab.CONNECTED,exchange(action).self().laboratory)
        val xp = exchange(action).self().xp
        assertEquals(35,xp)
        clock.addAndGet(200_000_000L)
        val view = snapshot(exchange(GameProtocol.snapshotRequest(observer)))
        assertEquals(lab.CONNECTED,view.players.first { it.id == me }.laboratory)
        assertEquals(lab.UNSTARTED,view.players.first { it.id == observer }.laboratory)
        exchange(GameProtocol.leaveRequest(me))
        val rejoined = joinAs(me).self()
        assertEquals(lab.CONNECTED,rejoined.laboratory)
        assertEquals(xp,rejoined.xp)
    }
}
