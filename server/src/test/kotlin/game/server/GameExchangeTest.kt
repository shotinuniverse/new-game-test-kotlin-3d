package game.server

import game.server.entities.Inventory
import game.server.entities.Item
import game.server.entities.Player
import game.server.entities.withProgress
import game.server.entities.PurchaseRequest
import game.server.entities.PurchaseRequestKey
import game.server.repositories.InventoryRepository
import game.server.repositories.ItemRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.server.repositories.PurchaseRequestRepository
import game.server.repositories.WorldObjectRepository
import org.mockito.Mockito
import game.shared.GameItems
import game.shared.GameProtocol
import game.shared.HorseRules
import game.shared.Attribute
import game.shared.Skill
import game.shared.Leveling
import game.shared.Terrain
import game.shared.Weapon
import game.shared.WorldCollision
import game.shared.StaminaRules
import game.shared.CombatStance
import game.shared.StanceRules
import game.shared.CombatKind
import game.shared.CombatRules
import game.shared.Flintlock
import game.shared.StealthRules
import game.shared.WoundKind
import game.shared.WoundRules
import game.shared.Durability
import java.lang.reflect.Proxy
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.support.SimpleTransactionStatus
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

/**
 * Обмен по `/game` без базы. Игрока сервер узнаёт по секрету сессии из заголовка
 * `X-Game-Session`: тест запоминает, какой секрет кому выдан, и подписывает им команды.
 */
class GameExchangeTest {
    @Test
    fun `observers receive the same fleeing resident positions`() {
        val first = joinWithProgress()
        val initial = snapshot(exchange(GameProtocol.snapshotRequest(first))).entities.first { it.type == "town_resident" }
        val account = createAccount()
        val (x,z) = listOf(initial.x-2f to initial.z, initial.x+2f to initial.z,
            initial.x to initial.z-2f, initial.x to initial.z+2f).first { (x,z) ->
            !WorldCollision.blocked(x,Terrain.walkingHeight(x,z),z)
        }
        dbPlayers[account.id] = account.copy(x = x, y = Terrain.walkingHeight(x,z), z = z)
        val second = account.id
        snapshot(joinAs(second))
        clock.addAndGet(100_000_000L)
        world.locked { world.updateWorld() }
        fun civilians(id: Long) = snapshot(exchange(GameProtocol.snapshotRequest(id))).entities.filter { it.type == "town_resident" }
        val seenFirst = civilians(first)
        val seenSecond = civilians(second)
        assertTrue(seenFirst.any { it.windup })
        assertEquals(seenFirst, seenSecond)
    }
    @Test
    fun `watch retains warnings when player reconnects`() {
        val account = createAccount()
        dbPlayers[account.id] = account.copy(x=-4f,y=Terrain.walkingHeight(-4f,30f),z=30f)
        val id = account.id
        snapshot(joinAs(id))
        world.locked { world.updateWorld() }
        val guard = snapshot(exchange(GameProtocol.snapshotRequest(id))).entities.first {
            it.type == game.shared.WorldRules.CITY_GUARD_TYPE && it.windup
        }
        assertEquals(1,guard.hp)
        exchange(GameProtocol.leaveRequest(id))
        clock.addAndGet(2_000_000_000L)
        world.locked { world.updateWorld() }
        val rejoined = snapshot(joinAs(id))
        assertEquals(1,rejoined.entities.single { it.id == guard.id }.hp)
        assertTrue(rejoined.entities.single { it.id == guard.id }.windup)
    }
    @Test
    fun `resisting after warnings triggers server damage`() {
        val account = createAccount(hp = 100)
        dbPlayers[account.id] = account.copy(x=-4f,y=Terrain.walkingHeight(-4f,30f),z=30f)
        val id = account.id
        snapshot(joinAs(id))
        fun tick(seconds: Long) {
            clock.addAndGet(seconds*1_000_000_000L)
            world.locked { world.updateWorld() }
            exchange(GameProtocol.snapshotRequest(id))
        }
        tick(1)
        val guard = snapshot(exchange(GameProtocol.snapshotRequest(id))).entities.first { it.type == game.shared.WorldRules.CITY_GUARD_TYPE && it.windup }
        tick(4)
        tick(4)
        assertEquals(3,snapshot(exchange(GameProtocol.snapshotRequest(id))).entities.single { it.id == guard.id }.hp)
        exchange(GameProtocol.attackRequest(id))
        tick(1)
        assertTrue(snapshot(exchange(GameProtocol.snapshotRequest(id))).entities.single { it.id == guard.id }.attackProgress >= 0f)
        tick(1)
        val after = snapshot(exchange(GameProtocol.snapshotRequest(id)))
        assertTrue(after.players.single { it.id == id }.hp < 100)
        refuse("INTERACT $id ${guard.id}")
    }
    @Test
    fun `death from city watch charges the fine once`() {
        val account = createAccount(hp = 1, gold = 1500)
        dbPlayers[account.id] = account.copy(x = -4f, y = Terrain.walkingHeight(-4f, 30f), z = 30f)
        val id = account.id
        snapshot(joinAs(id))
        fun tick(seconds: Long) {
            clock.addAndGet(seconds * 1_000_000_000L)
            world.locked { world.updateWorld() }
            exchange(GameProtocol.snapshotRequest(id))
        }
        tick(1); tick(4); tick(4)
        exchange(GameProtocol.attackRequest(id))
        tick(1); tick(1)
        val dead = snapshot(exchange(GameProtocol.snapshotRequest(id))).players.single { it.id == id }
        assertTrue(dead.isDead)
        assertEquals(500, dead.gold)
        tick(1)
        assertEquals(500, snapshot(exchange(GameProtocol.snapshotRequest(id))).players.single { it.id == id }.gold)
    }
    @Test
    fun `city watch attack respects a raised front block`() {
        val account = createAccount(hp = 100)
        var progress = game.shared.CharacterProgress.START
        for (strength in 2..9) progress = progress.raise(Attribute.STRENGTH, 10, strength)!!
        dbPlayers[account.id] = account.copy(x = -4f, y = Terrain.walkingHeight(-4f, 29f), z = 29f)
            .withProgress(progress.practice(Skill.ONE_HANDED, 100))
        val id = account.id
        snapshot(joinAs(id))
        fun tick(nanos: Long) {
            clock.addAndGet(nanos)
            world.locked { world.updateWorld() }
            exchange(GameProtocol.snapshotRequest(id))
        }
        tick(1_000_000_000L); tick(4_000_000_000L); tick(4_000_000_000L)
        exchange(GameProtocol.attackRequest(id))
        tick(1_000_000_000L)
        val frame = snapshot(exchange(GameProtocol.snapshotRequest(id)))
        val hero = frame.players.single { it.id == id }
        val guard = frame.entities.single { it.id == 2100L }
        val yaw = kotlin.math.atan2(guard.x - hero.x, hero.z - guard.z)
        exchange(GameProtocol.poseRequest(id, hero.x, hero.y, hero.z, yaw, 0, true))
        tick(500_000_000L)
        val result = snapshot(exchange(GameProtocol.snapshotRequest(id)))
        assertTrue(result.combat.any { it.kind == game.shared.CombatKind.ABSORBED && it.amount > 0 })
    }
    @Test
    fun `watch warns follows and accepts surrender only once`() {
        val account = createAccount(gold = 400)
        dbPlayers[account.id] = account.copy(x=-4f,y=Terrain.walkingHeight(-4f,30f),z=30f,gold=400)
        val first = account.id
        snapshot(joinAs(first))
        val second = joinWithProgress()
        fun tick(seconds: Long) {
            clock.addAndGet(seconds*1_000_000_000L)
            world.locked { world.updateWorld() }
        }
        tick(1)
        var frame = snapshot(exchange(GameProtocol.snapshotRequest(first)))
        val guard = frame.entities.first { it.type == game.shared.WorldRules.CITY_GUARD_TYPE && it.windup }
        assertEquals(1,guard.hp)
        refuse("INTERACT $first ${guard.id}")
        tick(4)
        exchange(GameProtocol.snapshotRequest(first))
        tick(4)
        frame = snapshot(exchange(GameProtocol.snapshotRequest(first)))
        assertEquals(3,frame.entities.single { it.id == guard.id }.hp)
        assertTrue(frame.entities.count { it.type == game.shared.WorldRules.CITY_GUARD_TYPE && it.windup } == 2)
        assertEquals(3,snapshot(exchange(GameProtocol.snapshotRequest(second))).entities.single { it.id == guard.id }.hp)
        refuse("INTERACT $second ${guard.id}")
        val surrendered = snapshot(exchange("INTERACT $first ${guard.id}"))
        assertEquals(Weapon.HOLSTERED,surrendered.players.single { it.id == first }.weapon)
        assertEquals(100,surrendered.players.single { it.id == first }.gold)
        refuse("INTERACT $first ${guard.id}")
    }
    @Test
    fun `holstered weapon is visible to others and cannot attack or fire`() {
        val first = joinWithProgress()
        val second = joinWithProgress()
        exchange("EQUIP $first HOLSTERED")
        val observed = snapshot(exchange(GameProtocol.snapshotRequest(second)))
        assertEquals(Weapon.HOLSTERED, observed.players.single { it.id == first }.weapon)
        refuse("ATTACK $first")
        refuse("FIRE $first 0")
        refuse("RELOAD $first")
        exchange("EQUIP $first PISTOL")
        refuse("FIRE $first 0")
        clock.addAndGet(600_000_000L)
        assertEquals(Weapon.PISTOL,snapshot(exchange(GameProtocol.snapshotRequest(first))).players.single { it.id == first }.weapon)
    }
    private val clock = AtomicLong(1_000_000_000L)
    private val nextPlayerId = AtomicLong()
    private val nextUsername = AtomicLong()
    private val dbPlayers = LinkedHashMap<Long, Player>()
    private val dbInventory = LinkedHashMap<Long, Inventory>()
    private val nextInvId = AtomicLong()
    private val logPrunes = mutableListOf<ZonedDateTime>()
    private val dbPurchases = LinkedHashMap<PurchaseRequestKey, PurchaseRequest>()

    // Секрет сессии каждого игрока: он лежит в строке players и приходит в заголовке ответа
    private val tokens = HashMap<Long, String>()

    // JOIN входит этим игроком вместо нового гостя; null — тест просит свежего гостя
    private var joining: Long? = null

    private var failPlayerSave = false
    private var playerSaveEntered: CountDownLatch? = null
    private var blockPlayerSave: CountDownLatch? = null
    private var blockedPlayerSaveId: Long? = null
    private var beforeInventoryInsert: (Inventory) -> Unit = {}
    private var purchaseLookups = 0
    private var storedChestOpen = false
    private val storedCreeps = mutableMapOf<Long,game.server.repositories.CreepState>()
    private val objects = Mockito.mock(WorldObjectRepository::class.java).also {
        Mockito.doAnswer { storedCreeps.values.toList() }.`when`(it).creeps()
        Mockito.doAnswer { invocation ->
            val state = invocation.getArgument<game.server.repositories.CreepState>(0)
            if ((storedCreeps[state.id]?.revision ?: -1) < state.revision) storedCreeps[state.id] = state
            null
        }.`when`(it).saveCreep(Mockito.any(game.server.repositories.CreepState::class.java)
            ?: game.server.repositories.CreepState(0,0,0,0f,0f,0f,0,0,false))
        Mockito.doAnswer { storedChestOpen }.`when`(it).isOpen(1001L)
        Mockito.doAnswer {
            val wasOpen = storedChestOpen
            storedChestOpen = true
            !wasOpen
        }.`when`(it).open(1001L)
    }
    private val world = GameWorld(playerRepo(), movementLogRepo(), itemRepo(), inventoryRepo(), purchaseRepo(), objects)
        .also {
            it.setClockForTest(clock::get)
            // Обычные сценарии проверяют успешный выстрел; осечку включает отдельный тест.
            it.setFireRollForTest { 0.99f }
            it.setWoundRollsForTest(1f, 1f)
        }
    private val mvc = MockMvcBuilders.standaloneSetup(GameController(world)).build()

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
    fun `two players see one shot event at the same muzzle position and a refused shot emits none`() {
        val shooter = joinWithProgress()
        val witness = joinWithProgress()
        exchange("EQUIP $shooter PISTOL")
        fun latestEvent(id: Long) = snapshot(exchange(GameProtocol.snapshotRequest(id))).combat.maxOfOrNull { it.id } ?: 0L
        val witnessBefore = latestEvent(witness)
        val shooterBefore = latestEvent(shooter)

        refuse("FIRE $shooter 0")
        assertTrue(snapshot(exchange(GameProtocol.snapshotRequest(witness))).combat.none {
            it.id > witnessBefore && it.kind == game.shared.CombatKind.SHOT
        }, "A refused shot must not create smoke")

        clock.addAndGet(600_000_000L)
        val fired = snapshot(exchange("FIRE $shooter 0"))
        val observer = snapshot(exchange(GameProtocol.snapshotRequest(witness)))
        val shotForShooter = fired.combat.single { it.id > shooterBefore && it.kind == game.shared.CombatKind.SHOT }
        val shotForWitness = observer.combat.single { it.id > witnessBefore && it.kind == game.shared.CombatKind.SHOT }
        assertEquals(shotForShooter.x, shotForWitness.x)
        assertEquals(shotForShooter.y, shotForWitness.y)
        assertEquals(shotForShooter.z, shotForWitness.z)

        val player = fired.players.single { it.id == shooter }
        val muzzle = game.shared.Flintlock.muzzle(game.shared.ShotPoint(player.x, player.y, player.z))
        assertEquals(muzzle.x, shotForShooter.x, 0.001f)
        assertEquals(muzzle.y, shotForShooter.y, 0.001f)
        assertEquals(muzzle.z, shotForShooter.z, 0.001f)
        assertEquals(1, observer.combat.count { it.id == shotForWitness.id }, "The event must be delivered once")
    }

    @Test
    fun `misfire spends the chamber without a projectile and reload restores readiness`() {
        val shooter = joinWithProgress(gold = 40)
        val witness = joinWithProgress()
        enterShop(shooter)
        exchange("BUY $shooter 6")
        var rolls = 0
        world.setFireRollForTest {
            rolls++
            0f
        }
        exchange("EQUIP $shooter PISTOL")
        // Доставание оружия ещё не закончено: отказ не должен тратить случайный бросок.
        refuse("FIRE $shooter 0")
        assertEquals(0, rolls)
        clock.addAndGet(600_000_000L)

        // Наблюдатель должен стоять в 28 метрах от дула, иначе событие ему не шлётся.
        enterShop(witness)
        val before = snapshot(exchange(GameProtocol.snapshotRequest(shooter)))
        val beforeWitness = snapshot(exchange(GameProtocol.snapshotRequest(witness)))
        val beforeId = before.combat.maxOfOrNull { it.id } ?: 0L
        val beforeWitnessId = beforeWitness.combat.maxOfOrNull { it.id } ?: 0L

        val misfire = snapshot(exchange(GameProtocol.fireRequest(shooter, 0f)))
        val observed = snapshot(exchange(GameProtocol.snapshotRequest(witness)))
        val hero = misfire.self()
        val event = misfire.combat.single { it.id > beforeId }
        assertTrue(!hero.pistolLoaded)
        assertTrue(misfire.projectiles.isEmpty(), "A misfire must not create a bullet")
        assertEquals(CombatKind.MISFIRE, event.kind)
        assertEquals(0, event.amount)
        assertEquals(shooter, event.attackerId)
        assertEquals(event, observed.combat.single { it.id > beforeWitnessId })
        assertTrue(misfire.combat.none { it.kind == CombatKind.SHOT })
        assertTrue(observed.combat.none { it.id > beforeWitnessId && it.kind == CombatKind.SHOT })
        assertEquals(1, rolls)

        // Повтор того же FIRE по пустому стволу отклоняется без второго броска и без траты пули.
        refuse(GameProtocol.fireRequest(shooter, 0f))
        assertEquals(1, rolls)
        val afterRetry = snapshot(exchange(GameProtocol.snapshotRequest(shooter)))
        assertTrue(afterRetry.projectiles.isEmpty())
        assertTrue(afterRetry.combat.none { it.id > event.id })
        assertEquals(1, afterRetry.inventory.count { it.itemId == 6L })

        // Разряженный после осечки пистолет переживает переподключение.
        world.flushPersistence()
        world.discardMemoryForTest()
        assertTrue(!snapshot(joinAs(shooter)).self().pistolLoaded)
        assertEquals(1, snapshot(exchange(GameProtocol.snapshotRequest(shooter))).inventory.size)

        exchange(GameProtocol.equipRequest(shooter, Weapon.PISTOL))
        clock.addAndGet(600_000_000L)
        val reloading = snapshot(exchange(GameProtocol.reloadRequest(shooter))).self()
        assertEquals(game.shared.Flintlock.reloadSeconds(0), reloading.reloadSeconds, 0.01f)
        clock.addAndGet(1_500_000_000L)
        val midway = snapshot(exchange(GameProtocol.snapshotRequest(shooter))).self()
        assertTrue(midway.reloadSeconds > 0f && midway.reloadSeconds < reloading.reloadSeconds)
        clock.addAndGet(3_000_000_000L)
        val ready = snapshot(exchange(GameProtocol.snapshotRequest(shooter)))
        assertTrue(ready.self().pistolLoaded)
        assertTrue(ready.inventory.isEmpty(), "Reload after a misfire must consume exactly one spare round")

        world.setFireRollForTest { 0.99f }
        val recovered = snapshot(exchange(GameProtocol.fireRequest(shooter, 0f)))
        assertTrue(recovered.projectiles.isNotEmpty(), "The reloaded pistol must fire normally")
        assertTrue(recovered.combat.any { it.kind == CombatKind.SHOT })
        assertTrue(!recovered.self().pistolLoaded)
        refuse(GameProtocol.reloadRequest(shooter))
    }

    @Test
    fun `the bandit fires at range and changes to steel when approached`() {
        val spawn = game.shared.Flintlock.bandit
        val muzzle = game.shared.Flintlock.muzzle(game.shared.ShotPoint(
            spawn.x, Terrain.walkingHeight(spawn.x, spawn.z), spawn.z))
        fun playerAt(distance: Float): Long {
            val candidate = listOf(spawn.x + distance to spawn.z, spawn.x - distance to spawn.z,
                spawn.x to spawn.z + distance, spawn.x to spawn.z - distance).first { (x, z) ->
                val y = Terrain.walkingHeight(x, z)
                game.shared.Flintlock.clearLine(muzzle, game.shared.ShotPoint(x, y + 1.05f, z))
            }
            val (x, z) = candidate
            val account = createAccount()
            dbPlayers[account.id] = account.copy(x = x, y = Terrain.walkingHeight(x, z), z = z)
            snapshot(joinAs(account.id))
            return account.id
        }
        fun frame(id: Long): game.shared.WorldSnapshot {
            clock.addAndGet(100_000_000L)
            return snapshot(exchange("SNAPSHOT $id"))
        }
        val ranged = playerAt(5f)
        val afterDraw = frame(ranged)
        assertEquals(game.shared.Weapon.PISTOL, afterDraw.entities.single { it.id == spawn.id }.weapon)
        val frames = List(9) { frame(ranged) }
        assertTrue(frames.any { it.projectiles.isNotEmpty() })
        assertTrue(frames.any { it.combat.any { event -> event.kind == game.shared.CombatKind.SHOT } })
        val close = playerAt(1.25f)
        assertEquals(game.shared.Weapon.SWORD, frame(close).entities.single { it.id == spawn.id }.weapon)
        val melee = List(15) { frame(close) }
        val windup = melee.indexOfFirst { it.entities.single { e -> e.id == spawn.id }.windup }
        val hit = melee.indexOfFirst { it.players.single { p -> p.id == close }.hp < 100 }
        assertTrue(windup >= 0)
        assertEquals(windup + 6, hit, "The blade must be visible for six 100 ms ticks before contact")
    }

    @Test
    fun `level 60 can parry the bandit sword after the visible windup`() {
        val spawn = game.shared.Flintlock.bandit
        val origin = game.shared.Flintlock.muzzle(game.shared.ShotPoint(spawn.x, Terrain.walkingHeight(spawn.x, spawn.z), spawn.z))
        val (x, z) = listOf(spawn.x + 1.25f to spawn.z, spawn.x - 1.25f to spawn.z,
            spawn.x to spawn.z + 1.25f, spawn.x to spawn.z - 1.25f).first { (x, z) ->
            game.shared.Flintlock.clearLine(origin, game.shared.ShotPoint(x, Terrain.walkingHeight(x, z) + 1.05f, z))
        }
        var progress = game.shared.CharacterProgress.START
        for (strength in 2..9) progress = progress.raise(Attribute.STRENGTH, 10, strength)!!
        val account = createAccount(hp = 100)
        dbPlayers[account.id] = account.copy(x = x, y = Terrain.walkingHeight(x, z), z = z)
            .withProgress(progress.practice(Skill.ONE_HANDED, 60 * 4))
        val id = account.id
        snapshot(joinAs(id))
        var frame = snapshot(exchange(GameProtocol.snapshotRequest(id)))
        repeat(30) {
            if (!frame.entities.single { it.id == spawn.id }.windup) {
                clock.addAndGet(100_000_000L)
                frame = snapshot(exchange(GameProtocol.snapshotRequest(id)))
            }
        }
        val bandit = frame.entities.single { it.id == spawn.id }
        assertTrue(bandit.windup)
        val hero = frame.players.single { it.id == id }
        clock.addAndGet(200_000_000L)
        val visible = snapshot(exchange(GameProtocol.snapshotRequest(id))).entities.single { it.id == spawn.id }
        assertTrue(visible.attackProgress in 0.3f..0.4f)
        val yaw = kotlin.math.atan2(bandit.x - hero.x, hero.z - bandit.z)
        assertTrue(snapshot(exchange(GameProtocol.poseRequest(id, hero.x, hero.y, hero.z, yaw, 0, true))).players.single { it.id == id }.blocking)
        clock.addAndGet(400_000_000L)
        frame = snapshot(exchange(GameProtocol.snapshotRequest(id)))
        assertEquals(hero.hp, frame.players.single { it.id == id }.hp)
        assertTrue(frame.combat.any { it.kind == game.shared.CombatKind.PARRY && it.attackerId == spawn.id })
    }

    @Test
    fun `movement budget is independent of packet rate`() {
        val distances = listOf(10, 30, 120).map { rate ->
            val runner = snapshot(exchange("JOIN")).selfId
            val walker = snapshot(exchange("JOIN")).selfId
            val start = clock.get()
            for (i in 1..rate) {
                clock.set(start + i * 1_000_000_000L / rate)
                world.setPose(runner, 30f, 0f, 0f, 0f, 0)
                world.move(walker, 1, -1, 0)
            }
            val run = exchange(GameProtocol.snapshotRequest(runner)).self()
            val walk = exchange(GameProtocol.snapshotRequest(walker)).self()
            run.x to kotlin.math.hypot(walk.x, walk.z)
        }
        for ((run, walk) in distances) {
            assertEquals(WorldCollision.MAX_HORIZONTAL_SPEED + WorldCollision.POSE_SLACK, run, 0.001f, distances.toString())
            assertEquals(WorldCollision.WALK_SPEED, walk, 0.001f, distances.toString())
        }
    }

    @Test
    fun `move and pose cannot spend the same elapsed time twice`() {
        val id = snapshot(exchange("JOIN")).selfId
        clock.addAndGet(1_000_000_000L)
        world.move(id, 0, 1, 0)
        repeat(10) { world.setPose(id, 20f, 0f, 0f, 0f, 0) }
        val x = exchange(GameProtocol.snapshotRequest(id)).self().x
        assertEquals(WorldCollision.WALK_SPEED * WorldCollision.POSE_BUDGET_SECONDS + WorldCollision.POSE_SLACK, x, 0.001f)
        clock.addAndGet(100_000_000L)
        world.setPose(id, 20f, 0f, 0f, 0f, 0)
        world.move(id, 0, 1, 0)
        val after = exchange(GameProtocol.snapshotRequest(id)).self()
        assertEquals(x + WorldCollision.MAX_HORIZONTAL_SPEED * 0.1f, after.x, 0.001f)
    }

    @Test
    fun `two clients share the server player list after a move`() {
        val first = snapshot(exchange("JOIN")).selfId
        val secondJoin = exchange("JOIN")
        val second = snapshot(secondJoin).selfId
        assertNotEquals(first, second)
        assertEquals(listOf(first, second), snapshot(secondJoin).players.map { it.id })

        clock.addAndGet(100_000_000L)
        val movedBody = exchange(GameProtocol.moveRequest(first, 1, 0, 0))
        val moved = snapshot(movedBody)
        val mover = moved.players.first { it.id == first }
        assertTrue(mover.z < -0.2f) { "Expected forward motion, z=${mover.z}" }
        // Чужой шаг не двигает второго игрока с места
        assertEquals(0f, moved.players.first { it.id == second }.x, 0.001f)

        val seenByOther = exchange(GameProtocol.moveRequest(second, 0, 0, 0))
        assertEquals(playerLines(movedBody), playerLines(seenByOther))
    }

    @Test
    fun `pose is stored and seen by other players`() {
        val joined = snapshot(exchange("JOIN")).selfId
        val other = snapshot(exchange("JOIN")).selfId

        // Сервер переносит только шаг, на который хватает времени с последней команды
        approach(joined, 1.5f, 0.75f, -2.25f, 1.25f)
        val posed = snapshot(exchange(GameProtocol.poseRequest(joined, 1.5f, 0.75f, -2.25f, 1.25f)))
        val me = posed.players.first { it.id == joined }
        assertEquals(1.5f, me.x, 0.001f)
        assertEquals(0.75f, me.y, 0.001f)
        assertEquals(-2.25f, me.z, 0.001f)
        assertEquals(1.25f, me.yaw, 0.001f)

        clock.addAndGet(100_000_000L)
        val seenByOther = snapshot(exchange(GameProtocol.moveRequest(other, 0, 0, 0)))
        assertEquals(me, seenByOther.players.first { it.id == joined })

        refuse("POSE 99 1 0 0 0")
        refuse("POSE 1 a 0 0 0")
        refuse("POSE 1 NaN 0 0 0")
    }

    @Test
    fun `commands without the matching protocol version are rejected`() {
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("JOIN"))
            .andExpect(status().isUpgradeRequired)
        mvc.perform(
            post("/game").contentType(MediaType.TEXT_PLAIN).content("JOIN")
                .header(GameProtocol.VERSION_HEADER, "0"),
        ).andExpect(status().isUpgradeRequired)
        mvc.perform(get(GameProtocol.PROTOCOL_PATH))
            .andExpect(status().isOk)
            .andExpect { result ->
                assertEquals(GameProtocol.protocolBody(), result.response.contentAsString)
                assertEquals(GameProtocol.VERSION.toString(), result.response.getHeader(GameProtocol.VERSION_HEADER))
            }
    }

    @Test
    fun `commands without a session are rejected`() {
        val me = snapshot(exchange("JOIN")).selfId
        // Свой id без подписи ничего не даёт: так было до сессий, когда хватало одного числа
        mvc.perform(gamePost(GameProtocol.moveRequest(me, 1, 0, 0)))
            .andExpect(status().isUnauthorized)
        mvc.perform(gamePost(GameProtocol.leaveRequest(me)))
            .andExpect(status().isUnauthorized)
        // Разобранная команда отклоняется и без сессии
        mvc.perform(gamePost("HELLO"))
            .andExpect(status().isBadRequest)
        refuse("MOVE 1 2 0 0")
        refuse("STATE 1 90 500 999")
        refuse("ATTACK 1 invalid")
    }

    @Test
    fun `a command in another player's name is rejected`() {
        val me = snapshot(exchange("JOIN")).selfId
        val stranger = snapshot(exchange("JOIN")).selfId

        val response = mvc.perform(
            gamePost(GameProtocol.poseRequest(me, 1f, 0f, 0f, 0f))
                .header(GameProtocol.SESSION_HEADER, tokens.getValue(stranger)),
        ).andExpect(status().isUnauthorized).andReturn().response
        // Свой секрет в ответе не приходит: узнать его через чужой id нельзя
        assertEquals(null, response.getHeader(GameProtocol.SESSION_HEADER))
        // Позиция игрока не изменилась
        assertEquals(0f, exchange(GameProtocol.snapshotRequest(me)).self().x)
    }

    @Test
    fun `leave removes the player from later snapshots`() {
        val joined = snapshot(exchange("JOIN")).selfId
        val body = exchange(GameProtocol.leaveRequest(joined))
        assertEquals("OK", body)
        refuse(GameProtocol.moveRequest(joined, 0, 0, 0))
        val other = snapshot(exchange("JOIN"))
        assertTrue(other.players.none { it.id == joined })
    }

    @Test
    fun `camp keeps three stable slots and respawns only the fallen creep`() {
        val player = joinWithProgress()
        fun camp() = snapshot(exchange(GameProtocol.snapshotRequest(player))).entities
            .filter { it.type == game.shared.WorldRules.CREEP_TYPE }
        val initial = camp()
        assertEquals(setOf(1000L, 1003L, 1004L), initial.map { it.id }.toSet())
        val target = initial.single { it.id == 1003L }
        approach(player, target.x, target.y, target.z)
        repeat(4) {
            clock.addAndGet(500_000_000L)
            exchange(GameProtocol.attackRequest(player))
        }
        val after = camp()
        assertEquals(target.id, after.single { it.isDead }.id)
        assertEquals(2, after.count { !it.isDead && it.hp == it.maxHp })
        clock.addAndGet(19_999_000_000L)
        assertEquals(2, camp().count { !it.isDead })
        clock.addAndGet(1_000_000L)
        val revived = camp()
        assertEquals(target, revived.single { it.id == target.id })
        assertEquals(3, revived.size)
        assertEquals(3, revived.count { !it.isDead })
    }

    @Test
    fun `two players share damage death and respawn with one reward for the final hit`() {
        val first = joinWithProgress(xp = 75)
        val second = joinWithProgress()
        val creep = snapshot(exchange(GameProtocol.snapshotRequest(first))).entities.single { it.id == 1000L }
        refuse(GameProtocol.attackRequest(first, creep.id))
        refuse(GameProtocol.interactRequest(first, creep.id))
        // Подходим вместе, чтобы первый игрок не ждал второго под ударами.
        approach(first, creep.x, creep.y, creep.z, companionId = second)

        fun attack(id: Long) = snapshot(exchange(GameProtocol.attackRequest(id, creep.id))).entities.single { it.id == 1000L }
        assertEquals(55, attack(first).hp)
        assertEquals(55, attack(first).hp)
        assertEquals(55, snapshot(exchange(GameProtocol.snapshotRequest(second))).entities.single { it.id == 1000L }.hp)
        assertEquals(30, attack(second).hp)
        clock.addAndGet(500_000_000L)
        assertEquals(5, attack(second).hp)
        val dead = attack(first)
        assertTrue(dead.isDead)
        assertEquals(0, dead.hp)
        refuse(GameProtocol.attackRequest(second, creep.id))
        assertEquals(0, snapshot(exchange(GameProtocol.snapshotRequest(first))).players.first { it.id == first }.gold)
        val beforeLoot = snapshot(exchange(GameProtocol.snapshotRequest(first))).inventory.size
        val looted = snapshot(exchange("INTERACT $first ${creep.id}"))
        assertEquals(beforeLoot + 1, looted.inventory.size)
        refuse("INTERACT $second ${creep.id}")
        assertEquals(beforeLoot + 1, snapshot(exchange(GameProtocol.snapshotRequest(first))).inventory.size)
        world.awaitPersistence()
        val reopened = GameWorld(playerRepo(), movementLogRepo(), itemRepo(), inventoryRepo(), purchaseRepo(), objects)
        reopened.preloadPersistent()
        assertTrue(reopened.snapshot(first).entities.single { it.id == creep.id }.isDead)
        assertTrue(storedCreeps.getValue(creep.id).looted)

        val seen = snapshot(exchange(GameProtocol.snapshotRequest(second)))
        assertEquals(dead, seen.entities.single { it.id == 1000L })
        val winner = seen.players.first { it.id == first }
        assertEquals(15, winner.gold)
        assertEquals(100, winner.xp)
        assertEquals(2, winner.level)
        assertEquals(120, winner.hp)
        assertEquals(0, seen.players.first { it.id == second }.gold)
        assertEquals(15, dbPlayers.getValue(first).gold)
        assertEquals(100, dbPlayers.getValue(first).xp)

        clock.addAndGet(19_000_000_000L)
        assertTrue(snapshot(exchange(GameProtocol.snapshotRequest(second))).entities.single { it.id == 1000L }.isDead)
        clock.addAndGet(1_000_000_000L)
        assertEquals(creep, snapshot(exchange(GameProtocol.snapshotRequest(second))).entities.single { it.id == 1000L })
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

        world.discardMemoryForTest()
        val restored = snapshot(joinAs(first))
        assertTrue(restored.chests.single().isOpen)
        assertEquals(50, exchange(GameProtocol.interactRequest(first, chest.id)).self().gold)
        exchange(GameProtocol.leaveRequest(first))
        assertEquals(50, joinAs(first).self().gold)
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
        world.discardMemoryForTest()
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

        world.discardMemoryForTest()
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
            gold = 200, hp = 100, sessionToken = "secret-$id",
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
        assertTrue(dbInventory.values.none { it.playerId == id })
        assertTrue(txWorld.locked { txWorld.snapshot(id) }.inventory.single().invId < 0L)

        txWorld.withPurchaseReplay(id, key) { assertTrue(it) }
        commits.failCommit = false
        txWorld.flushPersistence()
        val saved = txWorld.locked { txWorld.snapshot(id) }.inventory.single()
        assertTrue(saved.invId > 0L)
        assertEquals(saved.invId, dbInventory.keys.single { dbInventory.getValue(it).playerId == id })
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
        assertEquals(83, dbInventory.values.single().durability)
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
        assertTrue(dbInventory.isEmpty())
        assertTrue(world.locked { world.snapshot(id).inventory }.isEmpty())
    }

    private fun duringInventoryInsert(action: () -> Unit) {
        val inserted = CountDownLatch(1)
        val release = CountDownLatch(1)
        beforeInventoryInsert = {
            inserted.countDown()
            check(release.await(5, TimeUnit.SECONDS))
        }
        java.util.concurrent.Executors.newSingleThreadExecutor().use { executor ->
            val write = executor.submit { world.flushPersistence() }
            try {
                assertTrue(inserted.await(5, TimeUnit.SECONDS))
                action()
            } finally {
                release.countDown()
            }
            write.get(5, TimeUnit.SECONDS)
        }
        beforeInventoryInsert = {}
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
        assertTrue(dbInventory.values.none { it.playerId == id })

        world.locked { world.reload(id) }
        clock.addAndGet(4_000_000_000L)
        world.locked { world.updateWorld() }
        assertEquals(1, world.locked { world.snapshot(id) }.inventory.size)

        world.flushPersistence()
        assertEquals(1, dbInventory.values.count { it.playerId == id })
        val kept = world.locked { world.snapshot(id) }.inventory.single()
        assertTrue(kept.invId > 0L)
        assertEquals(kept.invId, dbInventory.keys.single { dbInventory.getValue(it).playerId == id })

        world.locked { world.drop(id, kept.invId) }
        world.flushPersistence()
        assertTrue(dbInventory.values.none { it.playerId == id })

        world.discardMemoryForTest()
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
    fun `join with an unknown session is rejected instead of opening a new guest`() {
        // Отозванный или устаревший секрет не должен молча превращаться в нового игрока
        val response = mvc.perform(
            gamePost(GameProtocol.joinRequest())
                .header(GameProtocol.SESSION_HEADER, "no-such-session"),
        ).andExpect(status().isUnauthorized).andReturn().response
        assertEquals(null, response.getHeader(GameProtocol.SESSION_HEADER))
    }

    @Test
    fun `snapshot refresh sees other players without updating pose`() {
        val me = snapshot(exchange("JOIN")).selfId
        val other = snapshot(exchange("JOIN")).selfId
        approach(other, 5f, 0f, -2f)

        val refreshed = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        assertEquals(0f, refreshed.players.first { it.id == me }.x)
        assertEquals(5f, refreshed.players.first { it.id == other }.x, 0.05f)
        exchange(GameProtocol.leaveRequest(other))
        assertEquals(listOf(me), snapshot(exchange(GameProtocol.snapshotRequest(me))).players.map { it.id })
    }

    @Test
    fun `a failed persist during join does not keep the account in the world`() {
        val id = snapshot(exchange("JOIN")).selfId
        approach(id, 2f, 0f, 3f)
        clock.addAndGet(31_000_000_000L)

        failPlayerSave = true
        assertThrows(Exception::class.java) {
            mvc.perform(
                gamePost(GameProtocol.joinRequest(id))
                    .header(GameProtocol.SESSION_HEADER, tokens.getValue(id)),
            ).andReturn()
        }
        assertTrue(!world.isJoined(id))

        failPlayerSave = false
        val rejoined = mvc.perform(
            gamePost(GameProtocol.joinRequest(id))
                .header(GameProtocol.SESSION_HEADER, tokens.getValue(id)),
        ).andExpect(status().isOk).andReturn().response
        assertEquals(id, snapshot(rejoined.contentAsString).selfId)
        assertEquals(2f, rejoined.contentAsString.self().x, 0.05f)
    }

    @Test
    fun `already connected player cannot join again`() {
        val me = snapshot(exchange("JOIN")).selfId
        approach(me, 5f, 0f, 2f)
        mvc.perform(
            gamePost(GameProtocol.joinRequest())
                .header(GameProtocol.SESSION_HEADER, tokens.getValue(me)),
        ).andExpect(status().isConflict)
        assertEquals(5f, exchange(GameProtocol.snapshotRequest(me)).self().x)

        clock.addAndGet(30_000_000_000L)
        assertEquals(5f, joinAs(me).self().x)
    }

    @Test
    fun `a client that lost the server re-joins by id with its session`() {
        val me = snapshot(exchange("JOIN")).selfId
        approach(me, 2f, 0f, 3f)
        // Игрок долго молчал: сервер снял его из мира, прогресс остался в базе
        clock.addAndGet(31_000_000_000L)

        // Секрет сессии и id возвращают того же игрока с тем же прогрессом
        val rejoined = mvc.perform(
            gamePost(GameProtocol.joinRequest(me))
                .header(GameProtocol.SESSION_HEADER, tokens.getValue(me)),
        ).andExpect(status().isOk).andReturn().response
        assertEquals(me, snapshot(rejoined.contentAsString).selfId)

        // Чужой секрет под тем же id не подходит, а несуществующего игрока сервер не знает
        mvc.perform(
            gamePost(GameProtocol.joinRequest(me))
                .header(GameProtocol.SESSION_HEADER, "someone-elses-secret"),
        ).andExpect(status().isUnauthorized)
        mvc.perform(
            gamePost(GameProtocol.joinRequest(999L))
                .header(GameProtocol.SESSION_HEADER, tokens.getValue(me)),
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `clothing changes are visible to others and survive login`() {
        val me = joinWithProgress()
        val other = snapshot(exchange("JOIN")).selfId
        val look = game.shared.Wardrobe().select(game.shared.Outfit.ARMOR).toggle(game.shared.WearSlot.HANDS)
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
    fun `buy takes gold and the item stays in the inventory across rejoin`() {
        val me = joinWithProgress(gold = 200)

        enterShop(me)

        // Первая покупка: списано 100, в инвентаре броня
        val bought = snapshot(exchange(GameProtocol.buyRequest(me, 1)))
        assertEquals(100, bought.players.first { it.id == me }.gold)
        assertEquals(listOf(1L), bought.inventory.map { it.itemId })
        assertEquals(1, bought.inventory.size)

        // Вторая: ещё 100 — инвентарь хранит отдельную строку на каждый предмет
        val second = snapshot(exchange(GameProtocol.buyRequest(me, 1)))
        assertEquals(0, second.players.first { it.id == me }.gold)
        assertEquals(2, second.inventory.size)

        // Денег больше нет — торговец отказывает
        refuse(GameProtocol.buyRequest(me, 1))

        // Инвентарь — в базе: после перезахода предметы на месте
        exchange(GameProtocol.leaveRequest(me))
        val rejoined = snapshot(joinAs(me))
        assertEquals(2, rejoined.inventory.size)
        assertTrue(rejoined.inventory.all { it.itemId == 1L })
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
    fun `a leg wound slows the step without stopping it and a bandage clears the wound`() {
        val healthy = snapshot(exchange("JOIN")).selfId
        clock.addAndGet(250_000_000L)
        world.move(healthy, 1, 0, 0)
        val healthyStep = kotlin.math.hypot(
            exchange(GameProtocol.snapshotRequest(healthy)).self().x,
            exchange(GameProtocol.snapshotRequest(healthy)).self().z,
        )

        val me = joinWithProgress(hp = 40, gold = 90)
        world.locked { world.inflictWoundForTest(me, WoundKind.LEG) }
        val wounded = snapshot(exchange(GameProtocol.snapshotRequest(me))).players.single { it.id == me }
        assertTrue(wounded.legWound > 0f)
        clock.addAndGet(250_000_000L)
        world.move(me, 1, 0, 0)
        val woundedPose = exchange(GameProtocol.snapshotRequest(me)).self()
        val woundedStep = kotlin.math.hypot(woundedPose.x, woundedPose.z)
        assertTrue(woundedStep > 0.05f)
        assertEquals(healthyStep * WoundRules.LEG_SPEED, woundedStep, 0.02f)

        world.locked { world.inflictWoundForTest(me, WoundKind.LEG) }
        clock.addAndGet(250_000_000L)
        val beforeRepeat = exchange(GameProtocol.snapshotRequest(me)).self()
        world.move(me, 1, 0, 0)
        val afterRepeat = exchange(GameProtocol.snapshotRequest(me)).self()
        val repeatStep = kotlin.math.hypot(afterRepeat.x - beforeRepeat.x, afterRepeat.z - beforeRepeat.z)
        assertEquals(woundedStep, repeatStep, 0.02f)

        enterShop(me)
        val potion = snapshot(exchange(GameProtocol.buyRequest(me, 3))).inventory.single().invId
        val afterPotion = snapshot(exchange(GameProtocol.useRequest(me, potion)))
        assertEquals(90, afterPotion.players.single { it.id == me }.hp)
        assertTrue(afterPotion.players.single { it.id == me }.legWound > 0f)
        val bought = snapshot(exchange(GameProtocol.buyRequest(me, 7)))
        val invId = bought.inventory.single().invId
        val treated = snapshot(exchange(GameProtocol.useRequest(me, invId)))
        assertTrue(treated.inventory.isEmpty())
        assertEquals(0f, treated.players.single { it.id == me }.legWound)
        val spare = snapshot(exchange(GameProtocol.buyRequest(me, 7))).inventory.single().invId
        refuse(GameProtocol.useRequest(me, spare))
        assertEquals(1, snapshot(exchange(GameProtocol.snapshotRequest(me))).inventory.size)
    }

    @Test
    fun `a wound survives leave and crash rejoin, and death clears it`() {
        val me = joinWithProgress(hp = 10)
        world.locked {
            world.inflictWoundForTest(me, WoundKind.LEG)
            world.inflictWoundForTest(me, WoundKind.ARM)
        }
        val beforeLeave = snapshot(exchange(GameProtocol.snapshotRequest(me))).players.single { it.id == me }
        exchange(GameProtocol.leaveRequest(me))
        world.awaitPersistence()
        assertTrue(dbPlayers.getValue(me).legWound > 0f)
        assertTrue(dbPlayers.getValue(me).armWound > 0f)
        val rejoined = snapshot(joinAs(me)).players.single { it.id == me }
        assertEquals(beforeLeave.legWound, rejoined.legWound, 0.05f)
        assertEquals(beforeLeave.armWound, rejoined.armWound, 0.05f)

        world.discardMemoryForTest()
        val afterCrash = snapshot(joinAs(me)).players.single { it.id == me }
        assertTrue(afterCrash.legWound > 0f)
        assertTrue(afterCrash.armWound > 0f)

        beginWindup(me)
        world.locked { world.inflictBleedForTest(me, WoundKind.ARM) }
        clock.addAndGet(300_000_000L)
        val dead = snapshot(exchange(GameProtocol.snapshotRequest(me))).players.single { it.id == me }
        assertTrue(dead.isDead)
        assertEquals(0f, dead.legWound)
        assertEquals(0f, dead.armWound)
        assertEquals(0f, dead.legBleed)
        assertEquals(0f, dead.armBleed)
        clock.addAndGet(10_000_000_000L)
        val revived = exchange(GameProtocol.snapshotRequest(me)).self()
        assertFalse(revived.isDead)
        assertEquals(0f, revived.legWound)
        assertEquals(0f, revived.armWound)
        assertEquals(0f, revived.legBleed)
        assertEquals(0f, revived.armBleed)
        assertEquals(0f, revived.x)
    }

    @Test
    fun `a heavy hit can wound and an arm wound can spoil a sword strike`() {
        world.setWoundRollsForTest(0f, 0.1f)
        try {
            val me = joinWithProgress(hp = 40)
            beginWindup(me)
            clock.addAndGet(300_000_000L)
            val hurt = snapshot(exchange(GameProtocol.snapshotRequest(me))).players.single { it.id == me }
            assertTrue(hurt.hp < 40)
            assertTrue(hurt.legWound > 0f)
        } finally {
            world.setWoundRollsForTest(1f, 1f)
        }

        val swordsman = snapshot(exchange("JOIN")).selfId
        walkIntoAttackRange(swordsman)
        world.locked { world.inflictWoundForTest(swordsman, WoundKind.ARM) }
        world.setSwordHitRollForTest(0.1f)
        try {
            val creep = snapshot(exchange(GameProtocol.snapshotRequest(swordsman))).entities.single { it.id == 1000L }
            clock.addAndGet(500_000_000L)
            val missed = snapshot(exchange(GameProtocol.attackRequest(swordsman, creep.id)))
            assertEquals(creep.hp, missed.entities.single { it.id == 1000L }.hp)
            val miss = missed.combat.single { it.kind == game.shared.CombatKind.MISS }
            assertEquals(0, miss.amount)
            assertEquals(swordsman, miss.defenderId)
            assertEquals(1000L, miss.attackerId)
            world.setSwordHitRollForTest(0.5f)
            clock.addAndGet(500_000_000L)
            val hit = snapshot(exchange(GameProtocol.attackRequest(swordsman, creep.id)))
            assertTrue(hit.entities.single { it.id == 1000L }.hp < creep.hp)
        } finally {
            world.setSwordHitRollForTest(kotlin.random.Random.nextFloat())
        }
    }

    @Test
    fun `a failed wound can bleed, drain health, and a bandage stops the blood`() {
        world.setWoundRollsForTest(1f, 0.1f, 0f, 0.1f)
        try {
            val me = joinWithProgress(hp = 40, gold = 90)
            beginWindup(me)
            clock.addAndGet(300_000_000L)
            val hurt = snapshot(exchange(GameProtocol.snapshotRequest(me))).players.single { it.id == me }
            assertTrue(hurt.hp < 40)
            assertEquals(0f, hurt.legWound)
            assertTrue(hurt.legBleed > 0f)
            assertEquals(0f, hurt.armBleed)
            val hpAfterHit = hurt.hp
            clock.addAndGet(2_000_000_000L)
            val later = exchange(GameProtocol.snapshotRequest(me)).self()
            assertTrue(later.hp < hpAfterHit)
            assertTrue(later.legBleed > 0f)
            enterShop(me)
            val potion = snapshot(exchange(GameProtocol.buyRequest(me, 3))).inventory.single().invId
            val afterPotion = snapshot(exchange(GameProtocol.useRequest(me, potion))).players.single { it.id == me }
            assertTrue(afterPotion.legBleed > 0f)
            val invId = snapshot(exchange(GameProtocol.buyRequest(me, 7))).inventory.single().invId
            val treated = snapshot(exchange(GameProtocol.useRequest(me, invId))).players.single { it.id == me }
            assertEquals(0f, treated.legBleed)
            assertEquals(0f, treated.legBleedRate)
            assertTrue(treated.legWound > 0f)
        } finally {
            world.setWoundRollsForTest(1f, 1f)
        }
    }

    @Test
    fun `a successful wound does not also open a bleed`() {
        world.setWoundRollsForTest(0f, 0.1f, 0f, 0.1f)
        try {
            val me = joinWithProgress(hp = 40)
            beginWindup(me)
            clock.addAndGet(300_000_000L)
            val hurt = snapshot(exchange(GameProtocol.snapshotRequest(me))).players.single { it.id == me }
            assertTrue(hurt.legWound > 0f)
            assertEquals(0f, hurt.legBleed)
            assertFalse(hurt.wounds.bleeding)
        } finally {
            world.setWoundRollsForTest(1f, 1f)
        }
    }

    @Test
    fun `bleeding survives leave and crash rejoin`() {
        val me = joinWithProgress(hp = 40)
        world.locked { world.inflictBleedForTest(me, WoundKind.LEG) }
        val beforeLeave = snapshot(exchange(GameProtocol.snapshotRequest(me))).players.single { it.id == me }
        assertTrue(beforeLeave.legBleed > 0f)
        exchange(GameProtocol.leaveRequest(me))
        world.awaitPersistence()
        assertTrue(dbPlayers.getValue(me).legBleed > 0f)
        val rejoined = snapshot(joinAs(me)).players.single { it.id == me }
        assertEquals(beforeLeave.legBleed, rejoined.legBleed, 0.05f)
        world.discardMemoryForTest()
        val afterCrash = snapshot(joinAs(me)).players.single { it.id == me }
        assertTrue(afterCrash.legBleed > 0f)
        assertEquals(beforeLeave.legBleedRate, afterCrash.legBleedRate, 0.0001f)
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
        // 25 базового урона + 8 за поношенный меч = 33; свой клинок на 50 ед. даёт 33 * 0.85 = 28.
        assertEquals(52, hit.entities.single { it.id == 1000L }.hp)
        val worn = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        assertEquals(49, worn.players.single { it.id == me }.swordDurability)
        assertEquals(49, worn.inventory.single().durability)

        exchange(GameProtocol.leaveRequest(me))
        world.awaitPersistence()
        val joined = snapshot(joinAs(me))
        assertEquals(49, joined.players.single { it.id == me }.swordDurability)
        assertEquals(49, joined.inventory.single().durability)
        world.discardMemoryForTest()
        val crashed = snapshot(joinAs(me))
        assertEquals(49, crashed.players.single { it.id == me }.swordDurability)
        assertEquals(49, crashed.inventory.single().durability)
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
        world.discardMemoryForTest()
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
        val sword = snapshot(exchange(GameProtocol.repairGearRequest(me, Weapon.SWORD)))
        assertEquals(Durability.MAX, sword.players.single { it.id == me }.swordDurability)
        assertEquals(262, sword.players.single { it.id == me }.gold)

        exchange("EQUIP $me PISTOL")
        clock.addAndGet(600_000_000L)
        val shot = snapshot(exchange("FIRE $me 0"))
        assertEquals(2, shot.players.single { it.id == me }.pistolDurability)
        assertTrue(shot.projectiles.isNotEmpty())
        val pistol = snapshot(exchange(GameProtocol.repairGearRequest(me, Weapon.PISTOL)))
        assertEquals(Durability.MAX, pistol.players.single { it.id == me }.pistolDurability)
        assertEquals(203, pistol.players.single { it.id == me }.gold)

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
        world.discardMemoryForTest()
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

        world.discardMemoryForTest()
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

    @Test
    fun `server refuses guard below level 25`() {
        val me = swordsman(24)
        val hero = exchange(GameProtocol.snapshotRequest(me)).self()
        assertTrue(!exchange(GameProtocol.poseRequest(me, hero.x, hero.y, hero.z, hero.yaw, 0, true)).self().blocking)
    }

    @Test
    fun `observer receives sword skill and one swing for duplicate attacks`() {
        val me = swordsman(75)
        beginWindup(me)
        val observer = joinCampObserver()
        val command = GameProtocol.attackRequest(me)
        exchange(command)
        val first = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.single { it.id == me }
        assertEquals(75, first.swordSkill)
        assertEquals(1L, first.swordSwing)
        exchange(command)
        clock.addAndGet(100_000_000L)
        val repeated = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.single { it.id == me }
        assertEquals(first.swordSwing, repeated.swordSwing)
        assertEquals(0.1f, repeated.swordSwingAge, 0.001f)
    }

    @Test
    fun `observer sees windup before impact and stale life cannot trigger it`() {
        val me = swordsman(50)
        beginWindup(me)
        val observer = joinCampObserver()
        refuse(GameProtocol.swordWindupRequest(me, 1))
        val windup = GameProtocol.swordWindupRequest(me, 0)
        exchange(windup)
        exchange(windup)
        val first = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.single { it.id == me }
        assertTrue(first.swordSwingStartsAtWindup)
        assertEquals(1L, first.swordSwing)
        clock.addAndGet(250_000_000L)
        exchange(GameProtocol.attackRequest(me))
        val impact = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.single { it.id == me }
        assertEquals(1L, impact.swordSwing)
        assertEquals(0.25f, impact.swordSwingAge, 0.001f)
    }

    @Test
    fun `observer receives combo stages and linked third cut`() {
        val me = swordsman(75)
        beginWindup(me)
        val observer = joinCampObserver()
        for (stage in 1..3) {
            exchange(GameProtocol.swordWindupRequest(me, 0, stage, stage == 3))
            val actor = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.single { it.id == me }
            assertEquals(stage, actor.swordSwingStage)
            assertEquals(stage == 3, actor.swordSwingLinked)
            if (stage == 2) {
                clock.addAndGet(340_000_000L)
                exchange(GameProtocol.swordLinkRequest(me, 0))
                val linked = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.single { it.id == me }
                assertTrue(linked.swordSwingLinking)
                clock.addAndGet(160_000_000L)
            } else clock.addAndGet(500_000_000L)
        }
    }

    @Test
    fun `front parry is shared once and guard expires without input`() {
        val me = swordsman(50)
        beginWindup(me)
        val observer = joinCampObserver()
        val frame = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        val hero = frame.players.first { it.id == me }
        val creep = frame.entities.single { it.id == 1000L }
        val yaw = kotlin.math.atan2(creep.x - hero.x, hero.z - creep.z)
        fun guard(held: Boolean) = exchange(GameProtocol.poseRequest(me,hero.x,hero.y,hero.z,yaw,0,held)).self()
        assertTrue(guard(true).blocking)
        refuse(GameProtocol.attackRequest(me))
        clock.addAndGet(300_000_000L)
        val hit = exchange(GameProtocol.snapshotRequest(me)).self()
        assertEquals(hero.hp, hit.hp)
        val parry = snapshot(exchange(GameProtocol.snapshotRequest(me))).combat.single { it.kind == game.shared.CombatKind.PARRY }
        assertEquals(me, parry.defenderId)
        assertEquals(creep.id, parry.attackerId)
        val seen = snapshot(exchange(GameProtocol.snapshotRequest(observer)))
        assertEquals(parry, seen.combat.single { it.id == parry.id })
        assertEquals(hit.hp, seen.players.single { it.id == me }.hp)
        assertTrue(!guard(false).blocking)
        assertTrue(guard(true).blocking)
        clock.addAndGet(700_000_000L)
        assertTrue(!exchange(GameProtocol.snapshotRequest(me)).self().blocking)
    }

    @Test
    fun `trained counter applies once even on duplicate attack and reaches observer`() {
        val me = swordsman(75)
        beginWindup(me)
        val observer = joinCampObserver()
        val frame = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        val hero = frame.players.single { it.id == me }
        val creep = frame.entities.single { it.id == 1000L }
        val yaw = kotlin.math.atan2(creep.x - hero.x, hero.z - creep.z)
        fun guard(held: Boolean) = exchange(GameProtocol.poseRequest(me, hero.x, hero.y, hero.z, yaw, 0, held))
        guard(true)
        clock.addAndGet(300_000_000L)
        guard(false)
        val attack = GameProtocol.attackRequest(me)
        exchange(attack)
        val result = snapshot(exchange(attack))
        val counter = result.combat.single { it.kind == game.shared.CombatKind.COUNTER }
        assertEquals(creep.hp - counter.amount, result.entities.single { it.id == creep.id }.hp)
        assertTrue(counter in snapshot(exchange(GameProtocol.snapshotRequest(observer))).combat)
        clock.addAndGet(800_000_000L)
        assertEquals(game.shared.CombatKind.HIT, snapshot(exchange(attack)).combat.last().kind)
    }

    @Test
    fun `late guard cannot change an already resolved hit`() {
        val me = swordsman(50)
        beginWindup(me)
        val frame = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        val hero = frame.players.single { it.id == me }
        val creep = frame.entities.single { it.id == 1000L }
        val yaw = kotlin.math.atan2(creep.x - hero.x, hero.z - creep.z)
        clock.addAndGet(310_000_000L)
        val result = snapshot(exchange(GameProtocol.poseRequest(me, hero.x, hero.y, hero.z, yaw, 0, true)))
        assertEquals(hero.hp - 10, result.players.single { it.id == me }.hp)
        assertTrue(result.combat.none { it.kind == game.shared.CombatKind.PARRY })
    }

    @Test
    fun `holding through repeated poses only blocks the next strike`() {
        val me = swordsman(50)
        beginWindup(me)
        val frame = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        val hero = frame.players.single { it.id == me }
        val creep = frame.entities.single { it.id == 1000L }
        val yaw = kotlin.math.atan2(creep.x - hero.x, hero.z - creep.z)
        val guard = GameProtocol.poseRequest(me, hero.x, hero.y, hero.z, yaw, 0, true)
        exchange(guard)
        repeat(10) {
            clock.addAndGet(200_000_000L)
            exchange(guard)
        }
        val result = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        assertEquals(hero.hp - 3, result.players.single { it.id == me }.hp)
        assertEquals(1, result.combat.count { it.kind == game.shared.CombatKind.PARRY })
        assertEquals(1, result.combat.count { it.kind == game.shared.CombatKind.ABSORBED })
    }

    @Test
    fun `creep kills a player and respawn discards movement from the previous life`() {
        val me = joinWithProgress(hp = 10)
        val observer = snapshot(exchange("JOIN")).selfId
        val creep = snapshot(exchange(GameProtocol.snapshotRequest(me))).entities.single { it.id == 1000L }
        beginWindup(me)
        clock.addAndGet(300_000_000L)
        val dead = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.first { it.id == me }
        assertTrue(dead.isDead)
        assertEquals(0, dead.hp)
        assertEquals(Leveling.RESPAWN_SECONDS, dead.respawnTimer, 0.001f)
        refuse(GameProtocol.attackRequest(me))
        val posed = exchange(GameProtocol.poseRequest(me, 0f, 0f, 0f, 0f, respawnCount = 0)).self()
        assertEquals(dead.x, posed.x, 0.001f)
        assertEquals(dead.z, posed.z, 0.001f)

        clock.addAndGet(9_000_000_000L)
        val waiting = exchange(GameProtocol.snapshotRequest(me)).self()
        assertTrue(waiting.isDead)
        assertEquals(1f, waiting.respawnTimer, 0.001f)

        clock.addAndGet(1_000_000_000L)
        val revived = exchange(GameProtocol.poseRequest(me, creep.x, creep.y, creep.z, 0f, respawnCount = 0)).self()
        assertTrue(!revived.isDead)
        assertEquals(100, revived.hp)
        assertEquals(0f, revived.respawnTimer, 0.001f)
        assertEquals(1, revived.respawnCount)
        assertEquals(0f, revived.x)
        assertEquals(0f, revived.z)
        clock.addAndGet(250_000_000L)
        assertEquals(1f, exchange(GameProtocol.poseRequest(me, 1f, 0f, 0f, 0f, respawnCount = 1)).self().x)
    }

    @Test
    fun `pose far from the centre is kept and restored on rejoin`() {
        val me = snapshot(exchange("JOIN")).selfId

        approach(me, 12.5f, 0.75f, -22.25f, 1.25f)
        exchange(GameProtocol.leaveRequest(me))
        val rejoined = joinAs(me).self()
        assertEquals(12.5f, rejoined.x, 0.001f)
        assertEquals(0.75f, rejoined.y, 0.001f)
        assertEquals(-22.25f, rejoined.z, 0.001f)
        assertEquals(1.25f, rejoined.yaw, 0.001f)

        clock.addAndGet(50_000_000L)
        val nudged = exchange(GameProtocol.poseRequest(me, 99f, -99f, 40f, 0f)).self()
        val step = kotlin.math.sqrt(
            (nudged.x - rejoined.x) * (nudged.x - rejoined.x) + (nudged.z - rejoined.z) * (nudged.z - rejoined.z),
        )
        val budget = WorldCollision.MAX_HORIZONTAL_SPEED * 0.05f + WorldCollision.POSE_SLACK + 0.05f
        assertTrue(step <= budget) { "Teleport step $step, budget $budget" }

        approach(me, 90f, -40f, 90f)
        val edge = exchange(GameProtocol.snapshotRequest(me)).self()
        assertEquals(WorldCollision.MAP_LIMIT, edge.x, 0.05f)
        assertEquals(Terrain.height(edge.x, edge.z), edge.y, 0.05f)
        assertEquals(WorldCollision.MAP_LIMIT, edge.z, 0.05f)
    }

    @Test
    fun `a pose into a cube stops outside it`() {
        val me = snapshot(exchange("JOIN")).selfId
        approach(me, 3f, 0f, -1.2f)
        clock.addAndGet(250_000_000L)
        val stopped = exchange(GameProtocol.poseRequest(me, 3f, 0f, -3f, 0f)).self()
        assertTrue(stopped.z > -2.15f && stopped.z < -1.2f) { "z=${stopped.z}" }
        assertTrue(!WorldCollision.blocked(stopped.x, stopped.y, stopped.z))
    }

    @Test
    fun `dodge cost cooldown and direction are decided by the server`() {
        val join = exchange("JOIN")
        val me = snapshot(join).selfId
        val observer = snapshot(exchange("JOIN")).selfId
        val start = snapshot(join).players.single { it.id == me }
        assertEquals(StaminaRules.MAX, start.stamina, 0.001f)
        assertEquals(-1f, start.dodgeAge, 0.001f)

        val first = snapshot(exchange(GameProtocol.dodgeRequest(me, 0)))
        val dodger = first.players.single { it.id == me }
        assertEquals(1, dodger.dodgeSerial)
        assertEquals(StaminaRules.MAX - StaminaRules.DODGE_COST, dodger.stamina, 0.001f)
        assertTrue(dodger.dodgeAge in 0f..StaminaRules.DODGE_SECONDS)
        assertEquals(0f, dodger.dodgeDirX, 0.001f)
        assertEquals(1f, dodger.dodgeDirZ, 0.001f)
        // Другой игрок видит ту же серию, запас и направление.
        val seen = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.single { it.id == me }
        assertEquals(dodger, seen)

        // Сколько ни повторяй команду в том же окне, серия и запас не меняются.
        repeat(8) {
            val again = snapshot(exchange(GameProtocol.dodgeRequest(me, 0))).self()
            assertEquals(1, again.dodgeSerial)
            assertEquals(dodger.stamina, again.stamina, 0.001f)
        }

        clock.addAndGet(300_000_000L)
        assertEquals(-1f, snapshot(exchange(GameProtocol.snapshotRequest(me))).self().dodgeAge, 0.001f)
        clock.addAndGet(620_000_000L)
        val second = snapshot(exchange(GameProtocol.dodgeRequest(me, 0, 1, 0))).self()
        assertEquals(2, second.dodgeSerial)
        assertEquals(StaminaRules.MAX - 2 * StaminaRules.DODGE_COST, second.stamina, 0.001f)
        assertEquals(0f, second.dodgeDirX, 0.001f)
        assertEquals(-1f, second.dodgeDirZ, 0.001f)
    }

    @Test
    fun `repeated dodges exhaust stamina and exhaustion blocks the next one`() {
        val me = snapshot(exchange("JOIN")).selfId
        fun dodge() = snapshot(exchange(GameProtocol.dodgeRequest(me, 0))).self()
        var last = dodge()
        assertEquals(1, last.dodgeSerial)
        repeat(3) {
            clock.addAndGet(900_000_000L)
            last = dodge()
        }
        assertEquals(4, last.dodgeSerial)
        assertEquals(0f, last.stamina, 0.001f)
        assertTrue(last.exhausted)

        clock.addAndGet(900_000_000L)
        val refused = dodge()
        assertEquals(4, refused.dodgeSerial)
        assertEquals(0f, refused.stamina, 0.001f)
        assertTrue(refused.exhausted)

        // After the recovery delay and idle rest, 30 stamina clears exhaustion.
        clock.addAndGet(2_100_000_000L)
        val rested = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        assertTrue(!rested.exhausted) { "stamina=${rested.stamina}" }
        assertTrue(rested.stamina in StaminaRules.EXHAUSTION_CLEAR..StaminaRules.EXHAUSTION_CLEAR + 6f) {
            "stamina=${rested.stamina}"
        }
        val paid = dodge()
        assertEquals(5, paid.dodgeSerial)
        assertEquals(rested.stamina - StaminaRules.DODGE_COST, paid.stamina, 0.001f)
    }

    @Test
    fun `blocked stance refuses dodge on the server and releasing it reopens the maneuver`() {
        val account = createAccount()
        val progress = game.shared.CharacterProgress.START.practice(Skill.ONE_HANDED, 25 * 4)
        dbPlayers[account.id] = account.withProgress(progress)
        val me = account.id
        val joined = snapshot(joinAs(me)).players.single { it.id == me }
        val blocking = snapshot(
            exchange(GameProtocol.poseRequest(me, joined.x, joined.y, joined.z, 0f, 0, true)),
        ).self()
        assertTrue(blocking.blocking)
        val refused = snapshot(exchange(GameProtocol.dodgeRequest(me, 0, 1, 0))).self()
        assertEquals(0, refused.dodgeSerial)
        assertEquals(StaminaRules.MAX, refused.stamina, 0.001f)

        val lowered = snapshot(
            exchange(GameProtocol.poseRequest(me, joined.x, joined.y, joined.z, 0f, 0, false)),
        ).self()
        assertTrue(!lowered.blocking)
        val allowed = snapshot(exchange(GameProtocol.dodgeRequest(me, 0, 1, 0))).self()
        assertEquals(1, allowed.dodgeSerial)
        assertEquals(StaminaRules.MAX - StaminaRules.DODGE_COST, allowed.stamina, 0.001f)

        // A stale respawn counter cannot trigger the maneuver either.
        val stale = snapshot(exchange(GameProtocol.dodgeRequest(me, 7, 0, 0))).self()
        assertEquals(1, stale.dodgeSerial)
    }

    @Test
    fun `weapon draw and reload keep dodge closed on the server`() {
        fun pistolOwner(): Long {
            val account = createAccount(gold = 40)
            joinAs(account.id)
            enterShop(account.id)
            assertEquals(1, snapshot(exchange("BUY ${account.id} 6")).inventory.size)
            return account.id
        }

        val drawing = pistolOwner()
        exchange(GameProtocol.equipRequest(drawing, Weapon.PISTOL))
        val duringDraw = snapshot(exchange(GameProtocol.dodgeRequest(drawing, 0))).self()
        assertEquals(0, duringDraw.dodgeSerial)
        assertEquals(StaminaRules.MAX, duringDraw.stamina, 0.001f)
        clock.addAndGet(600_000_000L)
        val afterDraw = snapshot(exchange(GameProtocol.dodgeRequest(drawing, 0))).self()
        assertEquals(1, afterDraw.dodgeSerial)
        assertEquals(StaminaRules.MAX - StaminaRules.DODGE_COST, afterDraw.stamina, 0.001f)

        val reloading = pistolOwner()
        exchange(GameProtocol.equipRequest(reloading, Weapon.PISTOL))
        clock.addAndGet(600_000_000L)
        val shot = snapshot(exchange(GameProtocol.fireRequest(reloading, 0f))).self()
        assertTrue(!shot.pistolLoaded)
        val reload = snapshot(exchange(GameProtocol.reloadRequest(reloading))).self()
        assertTrue(reload.reloadSeconds > 0f)
        val duringReload = snapshot(exchange(GameProtocol.dodgeRequest(reloading, 0))).self()
        assertEquals(0, duringReload.dodgeSerial)
        assertEquals(StaminaRules.MAX, duringReload.stamina, 0.001f)
        clock.addAndGet(4_000_000_000L)
        val loaded = snapshot(exchange(GameProtocol.snapshotRequest(reloading))).self()
        assertTrue(loaded.pistolLoaded)
        val afterReload = snapshot(exchange(GameProtocol.dodgeRequest(reloading, 0))).self()
        assertEquals(1, afterReload.dodgeSerial)
    }

    @Test
    fun `airborne and sword recovery close dodge until the state changes`() {
        val jumping = snapshot(exchange("JOIN")).selfId
        clock.addAndGet(250_000_000L)
        val air = snapshot(exchange(GameProtocol.poseRequest(jumping, 0f, 1.5f, 0f, 0f))).self()
        assertTrue(air.y > 1f)
        assertEquals(0, snapshot(exchange(GameProtocol.dodgeRequest(jumping, 0))).self().dodgeSerial)
        clock.addAndGet(250_000_000L)
        val grounded = snapshot(exchange(GameProtocol.poseRequest(jumping, 0f, 0f, 0f, 0f))).self()
        assertEquals(0f, grounded.y, 0.001f)
        val landedDodge = snapshot(exchange(GameProtocol.dodgeRequest(jumping, 0))).self()
        assertEquals(1, landedDodge.dodgeSerial)
        assertEquals(StaminaRules.MAX - StaminaRules.DODGE_COST, landedDodge.stamina, 0.001f)

        val fighter = snapshot(exchange("JOIN")).selfId
        exchange(GameProtocol.swordWindupRequest(fighter, 0, 1, false))
        val afterWindup = snapshot(exchange(GameProtocol.snapshotRequest(fighter))).self()
        assertEquals(StaminaRules.MAX - 20f, afterWindup.stamina, 0.001f)
        val duringSwing = snapshot(exchange(GameProtocol.dodgeRequest(fighter, 0))).self()
        assertEquals(0, duringSwing.dodgeSerial)
        assertEquals(afterWindup.stamina, duringSwing.stamina, 0.001f)
        clock.addAndGet(500_000_000L)
        val afterSwing = snapshot(exchange(GameProtocol.dodgeRequest(fighter, 0))).self()
        assertEquals(1, afterSwing.dodgeSerial)
        assertEquals(afterWindup.stamina - StaminaRules.DODGE_COST, afterSwing.stamina, 0.001f)
        // Neither a raised guard nor a new windup starts during the dodge.
        val blockedDuringDodge = snapshot(
            exchange(GameProtocol.poseRequest(fighter, 0f, 0f, 0f, 0f, 0, true)),
        ).self()
        assertTrue(!blockedDuringDodge.blocking)
        refuse(GameProtocol.swordWindupRequest(fighter, 0, 1, false))
        assertEquals(afterSwing.stamina, snapshot(exchange(GameProtocol.snapshotRequest(fighter))).self().stamina, 0.001f)
    }

    @Test
    fun `sword windups pay once while a direct attack without windup still pays`() {
        val me = snapshot(exchange("JOIN")).selfId
        exchange(GameProtocol.swordWindupRequest(me, 0, 1, false))
        val afterWindup = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        assertEquals(StaminaRules.MAX - 20f, afterWindup.stamina, 0.001f)
        exchange(GameProtocol.swordWindupRequest(me, 0, 1, false))
        assertEquals(afterWindup.stamina, snapshot(exchange(GameProtocol.snapshotRequest(me))).self().stamina, 0.001f)
        exchange(GameProtocol.attackRequest(me))
        assertEquals(afterWindup.stamina, snapshot(exchange(GameProtocol.snapshotRequest(me))).self().stamina, 0.001f)

        clock.addAndGet(500_000_000L)
        exchange(GameProtocol.swordWindupRequest(me, 0, 2, false))
        assertEquals(afterWindup.stamina - 20f, snapshot(exchange(GameProtocol.snapshotRequest(me))).self().stamina, 0.001f)
        clock.addAndGet(500_000_000L)
        exchange(GameProtocol.attackRequest(me))
        assertEquals(afterWindup.stamina - 40f, snapshot(exchange(GameProtocol.snapshotRequest(me))).self().stamina, 0.001f)
    }

    @Test
    fun `sprint intent charges stamina on the server and rest restores it`() {
        val me = snapshot(exchange("JOIN")).selfId
        clock.addAndGet(250_000_000L)
        val ran = snapshot(
            exchange(GameProtocol.poseRequest(me, 1.35f, 0f, 0f, 0f, 0, false, true)),
        ).self()
        assertEquals(1.35f, ran.x, 0.01f)
        assertEquals(
            StaminaRules.MAX - StaminaRules.SPRINT_DRAIN_PER_SECOND * 0.25f, ran.stamina, 0.01f,
        )
        clock.addAndGet(250_000_000L)
        val walked = snapshot(exchange(GameProtocol.poseRequest(me, 1.9f, 0f, 0f, 0f))).self()
        assertEquals(ran.stamina, walked.stamina, 0.01f)
        clock.addAndGet(2_000_000_000L)
        val rested = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        assertEquals(StaminaRules.MAX, rested.stamina, 0.01f)
        assertTrue(!rested.exhausted)
    }

    @Test
    fun `final fast pose without sprint flag still exhausts stamina at zero`() {
        val me = snapshot(exchange("JOIN")).selfId
        var hero = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        var x = 0f
        repeat(79) {
            clock.addAndGet(100_000_000L)
            x = if (x == 0f) 0.4f else 0f
            hero = snapshot(exchange(GameProtocol.poseRequest(me, x, hero.y, hero.z, 0f, 0, false, true))).self()
        }
        assertEquals(1.25f, hero.stamina, 0.01f)
        assertTrue(!hero.exhausted)

        // Клиент уже остановился из-за нуля и снял SPRINT, но этот шаг всё ещё быстрый.
        clock.addAndGet(100_000_000L)
        x = if (x == 0f) 0.4f else 0f
        val exhausted = snapshot(exchange(GameProtocol.poseRequest(me, x, hero.y, hero.z, 0f))).self()
        assertEquals(0f, exhausted.stamina, 0.001f)
        assertTrue(exhausted.exhausted)
    }

    @Test
    fun `leg wounded sprint still costs server stamina`() {
        val me = snapshot(exchange("JOIN")).selfId
        world.locked { world.inflictWoundForTest(me, WoundKind.LEG) }
        clock.addAndGet(250_000_000L)
        val step = 1.35f * WoundRules.LEG_SPEED
        val ran = snapshot(exchange(GameProtocol.poseRequest(me, step, 0f, 0f, 0f, 0, false, true))).self()
        assertEquals(step, ran.x, 0.01f)
        assertEquals(StaminaRules.MAX - StaminaRules.SPRINT_DRAIN_PER_SECOND * 0.25f, ran.stamina, 0.01f)
    }

    @Test
    fun `continuous sprint drains stamina across regular network snapshots`() {
        val me = snapshot(exchange("JOIN")).selfId
        var hero = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        var destination = 2f
        repeat(100) {
            clock.addAndGet(50_000_000L)
            hero = snapshot(exchange(GameProtocol.poseRequest(me, destination, hero.y, hero.z,
                hero.yaw, hero.respawnCount, false, true))).self()
            if (kotlin.math.abs(hero.x - destination) < 0.3f) destination = -destination
            // Other clients may request snapshots between movement packets.
            hero = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        }
        assertTrue(hero.stamina < 45f, "server stamina=${hero.stamina}, x=${hero.x}, z=${hero.z}")
    }

    @Test
    fun `consecutive sword stages charge each swing despite packet timing`() {
        val me = snapshot(exchange("JOIN")).selfId
        exchange(GameProtocol.swordWindupRequest(me, 0, 1, false))
        clock.addAndGet(450_000_000L)
        exchange(GameProtocol.swordWindupRequest(me, 0, 2, false))
        val player = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        assertEquals(60f, player.stamina, 0.01f)
        assertEquals(2, player.swordSwingStage)
        for (stage in listOf(3, 1, 2)) {
            clock.addAndGet(450_000_000L)
            exchange(GameProtocol.swordWindupRequest(me, 0, stage, false))
        }
        val exhausted = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        assertEquals(0f, exhausted.stamina, 0.01f)
        assertTrue(exhausted.exhausted)
        clock.addAndGet(450_000_000L)
        refuse(GameProtocol.swordWindupRequest(me, 0, 3, false))
    }

    @Test
    fun `early next combo stage hits once without losing the followup`() {
        val me = joinWithProgress()
        walkIntoAttackRange(me)
        fun hp() = snapshot(exchange(GameProtocol.snapshotRequest(me))).entities.single { it.id == 1000L }.hp
        val initial = hp()
        exchange(GameProtocol.swordWindupRequest(me, 0, 1, false))
        clock.addAndGet(250_000_000L)
        exchange(GameProtocol.attackRequest(me))
        val first = hp()
        assertTrue(first < initial)
        exchange(GameProtocol.attackRequest(me))
        assertEquals(first, hp())
        clock.addAndGet(200_000_000L)
        exchange(GameProtocol.swordWindupRequest(me, 0, 2, false))
        clock.addAndGet(250_000_000L)
        exchange(GameProtocol.attackRequest(me))
        val second = hp()
        assertTrue(second < first)
        exchange(GameProtocol.attackRequest(me))
        assertEquals(second, hp())
    }

    @Test
    fun `early attack command waits for contact and hits once for all observers`() {
        val me = joinWithProgress()
        walkIntoAttackRange(me)
        val observer = joinCampObserver()
        fun creepHp(id: Long) = snapshot(exchange(GameProtocol.snapshotRequest(id)))
            .entities.single { it.id == 1000L }.hp
        val initial = creepHp(me)
        exchange(GameProtocol.swordWindupRequest(me, 0, 1, false))
        clock.addAndGet(50_000_000L)
        exchange(GameProtocol.attackRequest(me))
        assertEquals(initial, creepHp(me))
        assertEquals(initial, creepHp(observer))
        clock.addAndGet(200_000_000L)
        val afterContact = creepHp(me)
        assertTrue(afterContact < initial)
        assertEquals(afterContact, creepHp(observer))
        exchange(GameProtocol.attackRequest(me))
        assertEquals(afterContact, creepHp(me))
        val seen = snapshot(exchange(GameProtocol.snapshotRequest(observer)))
        assertTrue(seen.combat.any { it.kind == game.shared.CombatKind.HIT && it.amount == initial - afterContact })
    }

    @Test
    fun `block and weapon change cancel a pending sword hit`() {
        val blocked = joinWithProgress()
        walkIntoAttackRange(blocked)
        fun creepHp(id: Long) = snapshot(exchange(GameProtocol.snapshotRequest(id)))
            .entities.single { it.id == 1000L }.hp
        val blockedStart = creepHp(blocked)
        exchange(GameProtocol.swordWindupRequest(blocked, 0, 1, false))
        clock.addAndGet(50_000_000L)
        exchange(GameProtocol.attackRequest(blocked))
        val pose = snapshot(exchange(GameProtocol.snapshotRequest(blocked))).self()
        exchange(GameProtocol.poseRequest(blocked, pose.x, pose.y, pose.z, pose.yaw, 0, true))
        clock.addAndGet(250_000_000L)
        assertEquals(blockedStart, creepHp(blocked))

        val switched = joinWithProgress()
        walkIntoAttackRange(switched)
        val switchedStart = creepHp(switched)
        exchange(GameProtocol.swordWindupRequest(switched, 0, 1, false))
        clock.addAndGet(50_000_000L)
        exchange(GameProtocol.attackRequest(switched))
        exchange(GameProtocol.equipRequest(switched, Weapon.HOLSTERED))
        clock.addAndGet(250_000_000L)
        assertEquals(switchedStart, creepHp(switched))
        refuse(GameProtocol.attackRequest(switched))
    }

    @Test
    fun `dodge adds no range at any pose packet rate and no distance without time`() {
        val distances = listOf(10, 30, 120).map { rate ->
            val me = snapshot(exchange("JOIN")).selfId
            val start = clock.get()
            assertTrue(world.dodge(me, 0, 0, 0) != null)
            for (i in 1..rate) {
                clock.set(start + i * 500_000_000L / rate)
                world.setPose(me, 30f, 0f, 0f, 0f, 0)
            }
            val x = world.snapshot(me).players.single { it.id == me }.x
            clock.set(start)
            x
        }
        val limit = WorldCollision.MAX_HORIZONTAL_SPEED * 0.5f + WorldCollision.POSE_SLACK + 0.001f
        for (distance in distances) {
            assertTrue(distance <= limit) { "Dodge carried $distance, budget $limit" }
            assertEquals(distances.first(), distance, 0.02f, distances.toString())
        }

        val me = snapshot(exchange("JOIN")).selfId
        val start = clock.get()
        world.dodge(me, 0, 0, 0)
        clock.set(start + 500_000_000L)
        world.setPose(me, 30f, 0f, 0f, 0f, 0)
        val moved = world.snapshot(me).players.single { it.id == me }.x
        world.setPose(me, 30f, 0f, 0f, 0f, 0)
        assertEquals(moved, world.snapshot(me).players.single { it.id == me }.x, 0.0001f)
    }

    @Test
    fun `dodge stops at a wall and works from a raised platform edge`() {
        val walled = createAccount()
        dbPlayers[walled.id] = walled.copy(x = 3f, y = 0f, z = -1.2f)
        val me = walled.id
        val joined = snapshot(joinAs(me)).self()
        assertEquals(0f, joined.y, 0.01f)
        assertEquals(1, snapshot(exchange(GameProtocol.dodgeRequest(me, 0, 1, 0))).self().dodgeSerial)
        repeat(20) {
            clock.addAndGet(17_000_000L)
            val here = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
            exchange(GameProtocol.poseRequest(me, here.x, here.y, here.z - 0.09f, 0f))
        }
        val stopped = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        assertTrue(stopped.z >= -2.1f - 0.001f, "Tunnelled into the cube: z=${stopped.z}")
        assertTrue(stopped.z < -1.5f, "Should advance to the cube face, z=${stopped.z}")
        assertTrue(!WorldCollision.blocked(stopped.x, stopped.y, stopped.z))

        val raised = createAccount()
        dbPlayers[raised.id] = raised.copy(x = 3f, y = 1.6f, z = 3f)
        val top = raised.id
        val platform = snapshot(joinAs(top)).self()
        assertEquals(1.6f, platform.y, 0.001f)
        val onPlatform = snapshot(exchange(GameProtocol.dodgeRequest(top, 0))).self()
        assertEquals(1, onPlatform.dodgeSerial)
        assertEquals(StaminaRules.MAX - StaminaRules.DODGE_COST, onPlatform.stamina, 0.001f)
        clock.addAndGet(300_000_000L)
        val edge = snapshot(exchange(GameProtocol.poseRequest(top, 3f, 1.6f, 4.4f, 0f))).self()
        assertEquals(4.4f, edge.z, 0.05f)
        clock.addAndGet(200_000_000L)
        val landed = snapshot(exchange(GameProtocol.poseRequest(top, 3f, 0f, 4.4f, 0f))).self()
        assertTrue(landed.y < 0.1f, "Should land below the platform, y=${landed.y}")
        assertTrue(!WorldCollision.blocked(landed.x, landed.y, landed.z))
    }

    @Test
    fun `combat stance is shared and charged without resetting sword recovery`() {
        val me = snapshot(exchange("JOIN")).selfId
        val observer = joinCampObserver()
        exchange(GameProtocol.swordWindupRequest(me, 0, 1, false))
        val windup = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        assertEquals(StaminaRules.MAX - 20f, windup.stamina, 0.001f)
        assertEquals(CombatStance.NEUTRAL, windup.stance)

        clock.addAndGet(100_000_000L)
        val aggressive = snapshot(exchange(GameProtocol.stanceRequest(me, 0, CombatStance.AGGRESSIVE))).self()
        assertEquals(CombatStance.AGGRESSIVE, aggressive.stance)
        assertEquals(StaminaRules.MAX - 20f - StanceRules.SWITCH_COST, aggressive.stamina, 0.001f)
        // Стойка не сбрасывает начатый взмах и его восстановление.
        assertEquals(windup.swordSwing, aggressive.swordSwing)
        assertTrue(aggressive.swordSwingAge >= 0.1f, "swing age=${aggressive.swordSwingAge}")
        val seen = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.single { it.id == me }
        assertEquals(CombatStance.AGGRESSIVE, seen.stance)

        // До отката смена отклоняется, стойка и запас сил не меняются.
        refuse(GameProtocol.stanceRequest(me, 0, CombatStance.DEFENSIVE))
        val refused = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        assertEquals(CombatStance.AGGRESSIVE, refused.stance)
        assertEquals(aggressive.stamina, refused.stamina, 0.001f)

        clock.addAndGet(StanceRules.nanos(StanceRules.SWITCH_COOLDOWN_SECONDS))
        val defensive = snapshot(exchange(GameProtocol.stanceRequest(me, 0, CombatStance.DEFENSIVE))).self()
        assertEquals(CombatStance.DEFENSIVE, defensive.stance)
        assertEquals(aggressive.stamina - StanceRules.SWITCH_COST, defensive.stamina, 0.001f)
        assertEquals(windup.swordSwing, defensive.swordSwing)
        assertTrue(defensive.swordSwingAge > aggressive.swordSwingAge)
        // Повтор той же стойки бесплатен и ничего не сбрасывает.
        assertEquals(defensive.stamina, snapshot(exchange(GameProtocol.stanceRequest(me, 0, CombatStance.DEFENSIVE))).self().stamina, 0.001f)
        // Чужой счётчик возрождений и нехватка сил не пропускают смену.
        refuse(GameProtocol.stanceRequest(me, 1, CombatStance.NEUTRAL))
        val exhausted = createAccount()
        dbPlayers[exhausted.id] = exhausted.copy(x = 0f, z = 0f)
        val tired = exhausted.id
        snapshot(joinAs(tired))
        repeat(5) {
            exchange(GameProtocol.swordWindupRequest(tired, 0, 1, false))
            clock.addAndGet(500_000_000L)
        }
        val empty = snapshot(exchange(GameProtocol.snapshotRequest(tired))).self()
        assertTrue(empty.exhausted)
        refuse(GameProtocol.stanceRequest(tired, 0, CombatStance.AGGRESSIVE))
        assertEquals(CombatStance.NEUTRAL, snapshot(exchange(GameProtocol.snapshotRequest(tired))).self().stance)
    }

    @Test
    fun `stance change does not reset pistol reload`() {
        val account = createAccount(gold = 40)
        joinAs(account.id)
        enterShop(account.id)
        assertEquals(1, snapshot(exchange("BUY ${account.id} 6")).inventory.size)
        exchange(GameProtocol.equipRequest(account.id, Weapon.PISTOL))
        clock.addAndGet(600_000_000L)
        exchange(GameProtocol.fireRequest(account.id, 0f))
        val reloading = snapshot(exchange(GameProtocol.reloadRequest(account.id))).self()
        assertTrue(reloading.reloadSeconds > 0f)

        clock.addAndGet(1_000_000_000L)
        val midway = snapshot(exchange(GameProtocol.snapshotRequest(account.id))).self()
        assertTrue(midway.reloadSeconds < reloading.reloadSeconds)
        val switched = snapshot(exchange(GameProtocol.stanceRequest(account.id, 0, CombatStance.DEFENSIVE))).self()
        assertEquals(CombatStance.DEFENSIVE, switched.stance)
        assertEquals(Weapon.PISTOL, switched.weapon)
        assertEquals(midway.reloadSeconds, switched.reloadSeconds, 0.001f)
        assertTrue(switched.reloadSeconds > 0f)
    }

    @Test
    fun `login command checks the password and a saved id needs that session`() {
        val registered = exchange(GameProtocol.registerRequest("hero", "secret", "Hero"))
        assertTrue(registered.startsWith("REGISTERED "))
        val id = registered.substringAfter(' ').trim().toLong()
        perform(GameProtocol.loginRequest("hero", "nope")).andExpect(status().isBadRequest)
        assertEquals("LOGGED $id", exchange(GameProtocol.loginRequest("hero", "secret")))

        // Секрет из ответа на вход открывает сохранённого игрока, команда без него — нет
        val joined = exchange(GameProtocol.joinRequest(id)).self()
        assertEquals(id, joined.id)
        mvc.perform(
            gamePost(GameProtocol.moveRequest(id, 1, 0, 0)),
        ).andExpect(status().isUnauthorized)

        // Отозванный секрет больше не открывает игрока
        val secret = tokens.getValue(id)
        dbPlayers[id] = dbPlayers.getValue(id).copy(sessionToken = "replaced-secret")
        mvc.perform(
            gamePost(GameProtocol.joinRequest(id))
                .header(GameProtocol.SESSION_HEADER, secret),
        ).andExpect(status().isUnauthorized)
    }

    @Test
    fun `the same password cannot be read back from the stored account`() {
        exchange(GameProtocol.registerRequest("dave", "secret", "Dave"))
        val stored = dbPlayers.values.single { it.username == "dave" }
        assertTrue(stored.passwordHash != "hashed_secret" && !stored.passwordHash.contains("secret"))
    }

    @Test
    fun `crouched hero behind the bandit stays unnoticed and lands one backstab`() {
        val me = swordsman(25)
        val bandit = Flintlock.bandit
        val z = bandit.z + 1.2f
        approachCrouching(me, bandit.x, z, yaw = 0f)
        clock.addAndGet(100_000_000L)
        val waiting = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        val unaware = waiting.entities.single { it.id == bandit.id }
        assertEquals(0f, unaware.yaw, 0.001f, "bandit must keep looking away from a crouched hero behind")
        assertEquals(bandit.x, unaware.x, 0.01f)
        assertEquals(bandit.z, unaware.z, 0.01f)

        val attack = GameProtocol.attackRequest(me)
        val hit = snapshot(exchange(attack))
        val event = hit.combat.last { it.attackerId == bandit.id && it.defenderId == me }
        assertEquals(CombatKind.BACKSTAB, event.kind)
        val base = CombatRules.meleeDamage(1, 0, hit.progress!!.meleeDamageBonus(), CombatKind.HIT)
        val expected = StealthRules.backstabDamage(base, 1, 0)
        assertTrue(expected > base)
        assertEquals(expected, event.amount)
        assertEquals(unaware.hp - expected, hit.entities.single { it.id == bandit.id }.hp)
        // Жертва сразу развернулась к обидчику.
        assertTrue(kotlin.math.abs(hit.entities.single { it.id == bandit.id }.yaw) > 2f)

        // Повтор той же команды не даёт второго скрытого удара.
        val repeated = snapshot(exchange(attack))
        assertEquals(1, repeated.combat.count { it.kind == CombatKind.BACKSTAB })
        assertEquals(unaware.hp - expected, repeated.entities.single { it.id == bandit.id }.hp)

        // После разворота враг уже видит героя и следующий удар — обычный.
        clock.addAndGet(600_000_000L)
        val exposed = snapshot(exchange(attack))
        val next = exposed.combat.last {
            it.attackerId == bandit.id && it.defenderId == me && it.kind != CombatKind.BACKSTAB
        }
        assertEquals(CombatKind.HIT, next.kind)
        assertEquals(1, exposed.combat.count { it.kind == CombatKind.BACKSTAB })
    }

    @Test
    fun `standing up behind the bandit gets him noticed before the swing lands`() {
        val me = swordsman(25)
        val bandit = Flintlock.bandit
        val z = bandit.z + 1.2f
        approachCrouching(me, bandit.x, z, yaw = 0f)
        clock.addAndGet(100_000_000L)
        assertEquals(0f, snapshot(exchange(GameProtocol.snapshotRequest(me)))
            .entities.single { it.id == bandit.id }.yaw, 0.001f)

        val py = Terrain.walkingHeight(bandit.x, z)
        exchange(GameProtocol.swordWindupRequest(me, 0)) // замах из приседа
        clock.addAndGet(100_000_000L)
        exchange(GameProtocol.poseRequest(me, bandit.x, py, z, 0f, 0, crouching = false)) // встать до контакта
        clock.addAndGet(100_000_000L)
        val noticed = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        assertTrue(kotlin.math.abs(noticed.entities.single { it.id == bandit.id }.yaw) > 2f,
            "bandit must notice a standing hero behind him")
        exchange(GameProtocol.attackRequest(me)) // контакт ещё впереди: удар ждёт своего момента
        clock.addAndGet(100_000_000L)
        val frame = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        val event = frame.combat.last { it.attackerId == bandit.id && it.defenderId == me }
        assertEquals(CombatKind.HIT, event.kind)
        val base = CombatRules.meleeDamage(1, 0, frame.progress!!.meleeDamageBonus(), CombatKind.HIT)
        assertEquals(base, event.amount)
    }

    @Test
    fun `crouching right behind the bandit still gets noticed at arm's length`() {
        val me = swordsman(25)
        val bandit = Flintlock.bandit
        val z = bandit.z + 0.6f
        approachCrouching(me, bandit.x, z, yaw = 0f)
        clock.addAndGet(100_000_000L)
        val frame = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        assertTrue(kotlin.math.abs(frame.entities.single { it.id == bandit.id }.yaw) > 2f)
        val hit = snapshot(exchange(GameProtocol.attackRequest(me)))
        val event = hit.combat.last { it.attackerId == bandit.id && it.defenderId == me }
        assertEquals(CombatKind.HIT, event.kind)
        assertTrue(hit.combat.none { it.kind == CombatKind.BACKSTAB })
    }

    @Test
    fun `wall between the crouched attacker and the bandit blocks the backstab bonus`() {
        val creepX = -29f
        val creepZ = 2.5f
        val px = -30.1f
        val pz = 2.5f
        val py = Terrain.walkingHeight(px, pz)
        val account = createAccount()
        dbPlayers[account.id] = account.copy(x = px, y = py, z = pz)
        val me = account.id
        joinAs(me)
        clock.addAndGet(100_000_000L)
        // Сначала присед (стоя у стены, но далеко от разбойника), потом крип за стеной.
        exchange(GameProtocol.poseRequest(me, px, py, pz, (kotlin.math.PI / 2).toFloat(), 0, crouching = true))
        clock.addAndGet(10_000_000L)
        // Крип стоит по другую сторону стены и смотрит в сторону своего дома,
        // то есть герой у него за спиной; до цели меньше дальности клинка.
        world.placeCreepForTest(
            Flintlock.bandit.id, creepX, creepZ,
            kotlin.math.atan2(Flintlock.bandit.x - creepX, -(Flintlock.bandit.z - creepZ)),
        )
        clock.addAndGet(10_000_000L)
        val before = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        val hero = before.self()
        val bandit = before.entities.single { it.id == Flintlock.bandit.id }
        assertFalse(Flintlock.bladeClear(
            game.shared.ShotPoint(hero.x, hero.y, hero.z),
            game.shared.ShotPoint(bandit.x, bandit.y, bandit.z),
        ), "test spot must have a wall between the fighters")
        assertTrue(kotlin.math.hypot(hero.x - bandit.x, hero.z - bandit.z) < CombatRules.PLAYER_ATTACK_RANGE)
        assertEquals(py, hero.y, 0.05f)
        assertTrue(kotlin.math.abs(bandit.yaw) < 1f, "bandit is still unaware and not turned")

        val frame = snapshot(exchange(GameProtocol.attackRequest(me)))
        val event = frame.combat.last { it.attackerId == Flintlock.bandit.id && it.defenderId == me }
        assertEquals(CombatKind.HIT, event.kind)
        assertTrue(frame.combat.none { it.kind == CombatKind.BACKSTAB })
    }

    @Test
    fun `two stable horses can be mounted galloped and left in the world`() {
        val spawn = HorseRules.spawn(1L)!!
        val account = createAccount()
        dbPlayers[account.id] = account.copy(
            x = spawn.x - 0.6f, y = Terrain.walkingHeight(spawn.x, spawn.z), z = spawn.z,
            yaw = -Math.PI.toFloat() / 2f,
        )
        val id = account.id
        val joined = snapshot(joinAs(id))
        assertEquals(setOf(1L, 2L), joined.horses.map { it.id }.toSet())
        assertEquals(listOf(0L, 0L), joined.horses.map { it.riderId })

        val mounted = snapshot(exchange(GameProtocol.rideRequest(id, spawn.id)))
        assertEquals(spawn.id, mounted.self().ridingHorseId)
        assertEquals(id, mounted.horses.first { it.id == spawn.id }.riderId)
        val startX = mounted.self().x
        val startZ = mounted.self().z

        // Второй игрок не может занять ту же лошадь, пока первый в седле.
        val other = createAccount()
        dbPlayers[other.id] = other.copy(x = spawn.x - 0.5f, y = 0f, z = spawn.z)
        snapshot(joinAs(other.id))
        refuse(GameProtocol.rideRequest(other.id, spawn.id))
        refuse(GameProtocol.attackRequest(id))

        // 0.2 секунды галопа: сервер принимает шаг быстрее любого пешего бега.
        clock.addAndGet(200_000_000L)
        val gallop = snapshot(exchange(GameProtocol.poseRequest(
            id, startX - 1.55f, 0f, startZ, -Math.PI.toFloat() / 2f, 0,
            blocking = false, sprinting = false, crouching = false, galloping = true,
        )))
        val rider = gallop.self()
        assertTrue(startX - rider.x > WorldCollision.MAX_HORIZONTAL_SPEED * 0.2f,
            "Mounted hero did not outpace a human sprint: ${startX - rider.x}")
        assertEquals(spawn.id, rider.ridingHorseId)
        assertTrue(rider.galloping)
        val horse = gallop.horses.first { it.id == spawn.id }
        assertEquals(id, horse.riderId)
        assertEquals(rider.x, horse.x, 0.001f)
        assertEquals(rider.z, horse.z, 0.001f)
        assertEquals(StaminaRules.MAX, rider.stamina, 0.01f, "Horse gallop must not burn hero stamina")

        val parked = snapshot(exchange(GameProtocol.rideRequest(id, 0L)))
        val left = parked.self()
        assertEquals(0L, left.ridingHorseId)
        assertFalse(left.galloping)
        assertFalse(WorldCollision.blocked(left.x, left.y, left.z))
        val freeHorse = parked.horses.first { it.id == spawn.id }
        assertEquals(0L, freeHorse.riderId)
        assertFalse(freeHorse.galloping)
        // Лошадь осталась там, где её оставили, а не вернулась на конюшню.
        assertTrue(freeHorse.x < startX - 1f)
        assertEquals(startZ, freeHorse.z, 0.01f)

        // После спешивания второй игрок, стоящий рядом, может занять освободившуюся лошадь.
        val second = snapshot(exchange(GameProtocol.rideRequest(other.id, spawn.id)))
        assertEquals(spawn.id, second.players.first { it.id == other.id }.ridingHorseId)
        assertEquals(other.id, second.horses.first { it.id == spawn.id }.riderId)
    }

    @Test
    fun `a galloping pose cannot cross the world faster than the horse`() {
        val spawn = HorseRules.spawn(2L)!!
        val account = createAccount()
        dbPlayers[account.id] = account.copy(
            x = spawn.x, y = Terrain.walkingHeight(spawn.x, spawn.z), z = spawn.z, yaw = 0f,
        )
        val id = account.id
        snapshot(joinAs(id))
        snapshot(exchange(GameProtocol.rideRequest(id, spawn.id)))
        clock.addAndGet(200_000_000L)
        val result = snapshot(exchange(GameProtocol.poseRequest(
            id, spawn.x + 25f, 0f, spawn.z, 0f, 0, galloping = true,
        ))).self()
        val travelled = kotlin.math.hypot(result.x - spawn.x, result.z - spawn.z)
        val max = HorseRules.GALLOP_SPEED * 0.2f + WorldCollision.POSE_SLACK
        assertTrue(travelled <= max + 0.001f, "Server let horse teleport $travelled m, cap $max")
        assertTrue(travelled > 1f, "Server should still accept an honest gallop step")
    }

    @Test
    fun `dismount releases the horse back into the yard`() {
        val spawn = HorseRules.spawn(1L)!!
        val account = createAccount(hp = 1)
        dbPlayers[account.id] = account.copy(
            x = spawn.x, y = Terrain.walkingHeight(spawn.x, spawn.z + 1f), z = spawn.z + 1f,
        )
        val id = account.id
        snapshot(joinAs(id))
        snapshot(exchange(GameProtocol.rideRequest(id, spawn.id)))
        // Урон от городской стражи не нужен: проверяем серверное правило смерти напрямую.
        val hero = world.snapshot(id).players.first { it.id == id }
        assertTrue(world.ride(id, 0L).let { it is GameWorld.Outcome.Ok })
        assertFalse(world.snapshot(id).players.first { it.id == id }.ridingHorseId != 0L)
        assertFalse(WorldCollision.blocked(hero.x, hero.y, hero.z))
        assertEquals(0L, world.snapshot(id).horses.first { it.id == spawn.id }.riderId)
    }

    /** Создаёт игрока в тестовой базе, входит им и возвращает его id. */
    private fun joinWithProgress(hp: Int = 100, gold: Int = 0, xp: Int = 0): Long {
        val account = createAccount(gold = gold, hp = hp, xp = xp)
        joinAs(account.id)
        return account.id
    }

    /** Вход существующим игроком: сервер узнаёт его по секрету сессии. */
    private fun joinAs(playerId: Long): String {
        joining = playerId
        try {
            return exchange(GameProtocol.joinRequest())
        } finally {
            joining = null
        }
    }

    private fun createAccount(
        username: String = "player-${nextUsername.incrementAndGet()}",
        gold: Int = 0,
        hp: Int = 100,
        xp: Int = 0,
    ): Player {
        val id = nextPlayerId.incrementAndGet()
        val stored = Player(
            id = id, username = username, passwordHash = "", displayName = username,
            gold = gold, hp = hp, xp = xp, sessionToken = "secret-$id",
        )
        dbPlayers[id] = stored
        tokens[id] = stored.sessionToken!!
        return stored
    }

    /** Отказ игры: команда подписана секретом того игрока, чей id в ней стоит. */
    private fun refuse(message: String) {
        val request = gamePost(message)
        // Неизвестному id заводится аккаунт: проверяется правило игры, а не отсутствие входа
        commandPlayerId(message)?.let { request.header(GameProtocol.SESSION_HEADER, tokens.getOrPut(it) { createAccount(it).sessionToken!! }) }
        mvc.perform(request).andExpect(status().isBadRequest)
    }

    /** Аккаунт с заданным id: нужен там, где проверяется отказ для ещё не вошедшего игрока. */
    private fun createAccount(id: Long): Player {
        val stored = Player(
            id = id, username = "player-$id", passwordHash = "", displayName = "Player $id",
            sessionToken = "secret-$id",
        )
        dbPlayers[id] = stored
        nextPlayerId.updateAndGet { it.coerceAtLeast(id) }
        return stored
    }

    // Строка снимка о том игроке, от чьего имени пришёл запрос
    private fun String.self() = snapshot(this).let { s -> s.players.first { it.id == s.selfId } }
    private fun game.shared.WorldSnapshot.self() = players.first { it.id == selfId }

    /** Отправляет команду от имени игрока, чей id в ней стоит; выданный в ответе секрет запоминает. */
    private fun exchange(message: String): String {
        val request = GameProtocol.parseRequest(message)
        val secret = when (request) {
            is game.shared.ClientCommand.OfPlayer -> tokens[request.playerId]
                ?: error("Player ${request.playerId} has no session yet: $message")
            is game.shared.ClientCommand.Join -> {
                val id = if (request.playerId != 0L) request.playerId else joining
                id?.let(tokens::get)
            }
            else -> null
        }
        val response = mvc.perform(
            gamePost(message)
                .also { if (secret != null) it.header(GameProtocol.SESSION_HEADER, secret) },
        )
            .andExpect(status().isOk)
            .andReturn()
            .response

        // Кому выдан секрет сессии: гостю — из снимка, аккаунту — из ответа на вход
        val owner = when (request) {
            is game.shared.ClientCommand.Join -> snapshot(response.contentAsString).selfId
            is game.shared.ClientCommand.Register, is game.shared.ClientCommand.Login ->
                response.contentAsString.substringAfter(' ').trim().toLong()
            else -> null
        }
        val issued = response.getHeader(GameProtocol.SESSION_HEADER)
        if (owner != null && issued != null) tokens[owner] = issued
        return response.contentAsString
    }

    /** Команда как есть: с секретом игрока из её id, если тот уже известен. */
    private fun perform(message: String): ResultActions {
        val builder = gamePost(message)
        commandPlayerId(message)?.let { tokens[it] }?.let { builder.header(GameProtocol.SESSION_HEADER, it) }
        return mvc.perform(builder)
    }

    private fun commandPlayerId(message: String): Long? =
        (GameProtocol.parseRequest(message) as? game.shared.ClientCommand.OfPlayer)?.playerId

    private fun snapshot(body: String) = GameProtocol.parseSnapshot(body)

    private fun gamePost(message: String) =
        post("/game").contentType(MediaType.TEXT_PLAIN).content(message)
            .header(GameProtocol.VERSION_HEADER, GameProtocol.VERSION.toString())

    private fun playerLines(body: String) = body.trim().lines().drop(2)
        .filterNot { it.startsWith("D ") || it.contains(" city_guard ") || it.contains(" town_resident ") }

    // Мир без базы: репозиторий хранит игроков в карте, записи о движении никуда не уходят
    private fun playerRepo(): PlayerRepository = stub(PlayerRepository::class.java) { method, args ->
        when (method) {
            "save" -> {
                if (failPlayerSave) error("db down")
                val player = args!![0] as Player
                if (blockedPlayerSaveId == null || player.id == blockedPlayerSaveId) {
                    playerSaveEntered?.countDown()
                    blockPlayerSave?.await(5, TimeUnit.SECONDS)
                }
                val saved = if (player.id == 0L) player.copy(id = nextPlayerId.incrementAndGet()) else player
                dbPlayers[saved.id] = saved
                saved
            }
            "savePosition" -> {
                val id = args!![0] as Long
                dbPlayers[id] = dbPlayers.getValue(id).copy(
                    x = args[1] as Float, y = args[2] as Float, z = args[3] as Float, yaw = args[4] as Float,
                )
                1
            }
            "findById" -> java.util.Optional.ofNullable(dbPlayers[args!![0] as Long])
            "findBySessionToken" -> dbPlayers.values.find { it.sessionToken == args!![0] }
            "findByUsernameIgnoreCase" -> dbPlayers.values.find {
                it.username.equals(args!![0] as String, ignoreCase = true)
            }
            "existsByUsernameIgnoreCase" -> dbPlayers.values.any {
                it.username.equals(args!![0] as String, ignoreCase = true)
            }
            else -> error("$method is not stubbed")
        }
    }

    private fun movementLogRepo(): MovementLogRepository = stub(MovementLogRepository::class.java) { method, args ->
        when (method) {
            "save" -> args!![0]
            "deleteByCreatedAtBefore" -> {
                logPrunes += args!![0] as ZonedDateTime
                0
            }
            else -> error("$method is not stubbed")
        }
    }

    // Четыре исходных товара и образец учебной книги.
    private fun itemRepo(): ItemRepository = stub(ItemRepository::class.java) { method, args ->
        when (method) {
            "findAll" -> listOf(
                Item(id = 1, name = "Броня", type = "armor", price = 100),
                Item(id = 2, name = "Меч", type = "sword", price = 150),
                Item(id = 3, name = "Зелье здоровья", type = "potion", price = 50),
                Item(id = 4, name = "Кольцо", type = "ring", price = 200),
                Item(id = 5, name = "Наставление о строении замков", type = "book_locks", price = 60),
                Item(id = 6, name = "Пуля для пистолета", type = GameItems.PISTOL_AMMO, price = 5),
                Item(id = 7, name = "Бинт", type = GameItems.BANDAGE, price = 20),
            )
            else -> error("$method is not stubbed: ${args?.contentToString()}")
        }
    }

    // Инвентарь в карте: save выдаёт id, deleteById удаляет, findByPlayerId фильтрует
    private fun inventoryRepo(): InventoryRepository = stub(InventoryRepository::class.java) { method, args ->
        when (method) {
            "save" -> {
                val row = args!![0] as Inventory
                if (row.id == 0L) beforeInventoryInsert(row)
                val saved = if (row.id == 0L) row.copy(id = nextInvId.incrementAndGet()) else row
                dbInventory[saved.id] = saved
                saved
            }
            "deleteById" -> {
                dbInventory.remove(args!![0] as Long)
                Unit
            }
            "updateDurability" -> {
                val id = args!![0] as Long
                val durability = args[1] as Int
                val row = dbInventory[id] ?: return@stub 0
                dbInventory[id] = row.copy(durability = durability)
                1
            }
            "findByPlayerId" -> dbInventory.values.filter { it.playerId == args!![0] as Long }
            else -> error("$method is not stubbed: ${args?.contentToString()}")
        }
    }

    // Покупки с ключом повтора: сервер обязан помнить их даже после аварийной остановки
    private fun purchaseRepo(): PurchaseRequestRepository = stub(PurchaseRequestRepository::class.java) { method, args ->
        when (method) {
            "existsById" -> {
                purchaseLookups++
                dbPurchases.containsKey(args!![0] as PurchaseRequestKey)
            }
            "save" -> {
                val row = args!![0] as PurchaseRequest
                dbPurchases[row.id] = row
                row
            }
            else -> error("$method is not stubbed: ${args?.contentToString()}")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> stub(type: Class<T>, answer: (String, Array<Any?>?) -> Any?): T =
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args -> answer(method.name, args) } as T

    /** Коммит падает после записи в карты теста: откат возвращает снимок, как настоящая транзакция. */
    private inner class CommitProbe : PlatformTransactionManager {
        var failCommit = false
        private var playersSnap: LinkedHashMap<Long, Player>? = null
        private var inventorySnap: LinkedHashMap<Long, Inventory>? = null
        private var purchasesSnap: LinkedHashMap<PurchaseRequestKey, PurchaseRequest>? = null
        private var chestSnap: Boolean? = null
        private var pruneSnap: List<ZonedDateTime>? = null

        override fun getTransaction(definition: TransactionDefinition?): TransactionStatus {
            playersSnap = LinkedHashMap(dbPlayers)
            inventorySnap = LinkedHashMap(dbInventory)
            purchasesSnap = LinkedHashMap(dbPurchases)
            chestSnap = storedChestOpen
            pruneSnap = logPrunes.toList()
            return SimpleTransactionStatus()
        }

        override fun commit(status: TransactionStatus) {
            if (failCommit) {
                restore()
                throw IllegalStateException("commit failed")
            }
            clear()
        }

        override fun rollback(status: TransactionStatus) {
            restore()
        }

        private fun restore() {
            playersSnap?.let {
                dbPlayers.clear()
                dbPlayers.putAll(it)
            }
            inventorySnap?.let {
                dbInventory.clear()
                dbInventory.putAll(it)
            }
            purchasesSnap?.let {
                dbPurchases.clear()
                dbPurchases.putAll(it)
            }
            chestSnap?.let { storedChestOpen = it }
            pruneSnap?.let {
                logPrunes.clear()
                logPrunes.addAll(it)
            }
            clear()
        }

        private fun clear() {
            playersSnap = null
            inventorySnap = null
            purchasesSnap = null
            chestSnap = null
            pruneSnap = null
        }
    }

    /** Подходит к крипу так, чтобы следующий тик уже бил, а этот шаг игрока ещё не убил.
     *  Удар считается в начале команды, поза применяется после, поэтому войти в радиус можно живым. */
    private fun enterShop(id: Long) {
        approach(id, 0f, 0f, 36f)
        approach(id, GameItems.MERCHANT_X, 0f, 36f)
        approach(id, GameItems.MERCHANT_X, 0f, GameItems.MERCHANT_Z - 1.1f)
    }

    private fun swordsman(level: Int): Long {
        var progress = game.shared.CharacterProgress.START
        for (strength in 2..9) progress = progress.raise(Attribute.STRENGTH, 10, strength)!!
        val account = createAccount()
        dbPlayers[account.id] = account.withProgress(progress.practice(Skill.ONE_HANDED, level * 4))
        joinAs(account.id)
        return account.id
    }

    private fun beginWindup(me: Long) {
        walkIntoAttackRange(me)
        clock.addAndGet(100_000_000L)
        val frame = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        assertTrue(frame.entities.single { it.id == 1000L }.windup)
        assertTrue(frame.combat.none { it.kind == game.shared.CombatKind.HURT })
        clock.addAndGet(300_000_000L)
    }

    private fun joinCampObserver(): Long {
        val account = createAccount()
        dbPlayers[account.id] = account.copy(x = -20f, z = -10f)
        joinAs(account.id)
        return account.id
    }

    private fun walkIntoAttackRange(id: Long) {
        val attackRange = 1.45f
        repeat(40) {
            val snap = snapshot(exchange(GameProtocol.snapshotRequest(id)))
            val here = snap.players.first { it.id == id }
            val creep = snap.entities.single { it.id == 1000L }
            val dx = creep.x - here.x
            val dz = creep.z - here.z
            val dy = creep.y - here.y
            if (dx * dx + dz * dz + dy * dy <= attackRange * attackRange) {
                assertTrue(!here.isDead)
                return
            }
            clock.addAndGet(250_000_000L)
            val distance = kotlin.math.sqrt(dx * dx + dz * dz).coerceAtLeast(0.001f)
            val scale = minOf(1f, 2.2f / distance)
            val x = here.x + dx * scale
            val z = here.z + dz * scale
            exchange(GameProtocol.poseRequest(id, x, Terrain.walkingHeight(x,z), z, 0f))
        }
        assertTrue(false) { "player did not enter creep attack range" }
    }

    /** То же, что [approach], но каждый POSE идёт с флагом приседа: так герой
     *  подкрадывается к врагу, не попадая в его поле зрения. */
    private fun approachCrouching(id: Long, x: Float, z: Float, yaw: Float = 0f) {
        val ty = Terrain.walkingHeight(x, z)
        repeat(80) {
            val here = exchange(GameProtocol.snapshotRequest(id)).self()
            if (here.isDead) return
            val dx = x - here.x
            val dy = ty - here.y
            val dz = z - here.z
            if (dx * dx + dy * dy + dz * dz < 0.000001f) return
            clock.addAndGet(250_000_000L)
            val (gx, gy, gz) = nextGoal(here.x, here.y, here.z, x, ty, z)
            exchange(GameProtocol.poseRequest(id, gx, gy, gz, yaw, 0, crouching = true))
        }
        val here = exchange(GameProtocol.snapshotRequest(id)).self()
        assertEquals(x, here.x, 0.05f)
        assertEquals(ty, here.y, 0.05f)
        assertEquals(z, here.z, 0.05f)
    }

    /** Доводит игрока до точки короткими шагами: один POSE дальше бега сервер не переносит.
     *  Прямой отрезок упирается в стену — тогда шаг идёт вдоль другой оси. Мёртвого не тащит:
     *  иначе таймер возрождения сгорит, пока цикл всё ещё целится в точку. */
    private fun approach(id: Long, x: Float, y: Float, z: Float, yaw: Float = 0f, companionId: Long? = null) {
        val tx = x.coerceIn(-WorldCollision.MAP_LIMIT, WorldCollision.MAP_LIMIT)
        val tz = z.coerceIn(-WorldCollision.MAP_LIMIT, WorldCollision.MAP_LIMIT)
        val ty = maxOf(y.coerceIn(-WorldCollision.MAP_LIMIT, WorldCollision.MAP_LIMIT), Terrain.height(tx, tz))
        repeat(80) {
            val here = exchange(GameProtocol.snapshotRequest(id)).self()
            if (here.isDead) return
            val dx = tx - here.x
            val dy = ty - here.y
            val dz = tz - here.z
            if (dx * dx + dy * dy + dz * dz < 0.000001f) return
            clock.addAndGet(250_000_000L)
            val (gx, gy, gz) = nextGoal(here.x, here.y, here.z, tx, ty, tz)
            exchange(GameProtocol.poseRequest(id, gx, gy, gz, yaw))
            if (companionId != null) exchange(GameProtocol.poseRequest(companionId, gx, gy, gz, yaw))
        }
        val here = exchange(GameProtocol.snapshotRequest(id)).self()
        if (here.isDead) return
        assertEquals(tx, here.x, 0.05f)
        assertEquals(ty, here.y, 0.05f)
        assertEquals(tz, here.z, 0.05f)
    }

    /** Куда слать следующий POSE, чтобы он и приблизил к цели, и не упёрся в ту же стену. */
    private fun nextGoal(
        x: Float,
        y: Float,
        z: Float,
        tx: Float,
        ty: Float,
        tz: Float,
    ): Triple<Float, Float, Float> {
        val elapsed = 0.25f
        fun progress(goalX: Float, goalY: Float, goalZ: Float): Float {
            val (nx, ny, nz) = WorldCollision.resolvePose(x, y, z, goalX, goalY, goalZ, elapsed)
            val before = sq(tx - x) + sq(ty - y) + sq(tz - z)
            val after = sq(tx - nx) + sq(ty - ny) + sq(tz - nz)
            return before - after
        }
        if (progress(tx, ty, tz) > 0.02f) return Triple(tx, ty, tz)
        val dx = tx - x
        val dz = tz - z
        val len = kotlin.math.sqrt(dx * dx + dz * dz).coerceAtLeast(0.001f)
        val px = dz / len * 2f
        val pz = -dx / len * 2f
        return listOf(
            Triple(tx, ty, z),
            Triple(x, ty, tz),
            Triple(x + px, ty, z + pz),
            Triple(x - px, ty, z - pz),
        ).maxByOrNull { (gx, gy, gz) -> progress(gx, gy, gz) } ?: Triple(tx, ty, tz)
    }

    private fun sq(value: Float) = value * value
}
