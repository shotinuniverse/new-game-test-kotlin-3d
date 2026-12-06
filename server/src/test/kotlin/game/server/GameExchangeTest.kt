package game.server

import game.server.auth.Sessions
import game.server.entities.Inventory
import game.server.entities.Item
import game.server.entities.LoginSession
import game.server.entities.Player
import game.server.entities.PurchaseRequest
import game.server.entities.PurchaseRequestKey
import game.server.repositories.InventoryRepository
import game.server.repositories.ItemRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
<<<<<<< HEAD
import game.server.repositories.SessionRepository
import game.shared.GameApi
=======
import game.server.repositories.PurchaseRequestRepository
>>>>>>> upstream/main
import game.shared.GameProtocol
import game.shared.Leveling
import game.shared.WorldCollision
import java.lang.reflect.Proxy
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.atomic.AtomicLong
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

class GameExchangeTest {
    private val clock = AtomicLong(1_000_000_000L)
    private val nextPlayerId = AtomicLong()
    private val nextUsername = AtomicLong()
    private val dbPlayers = LinkedHashMap<Long, Player>()
    private val dbInventory = LinkedHashMap<Long, Inventory>()
<<<<<<< HEAD
    private val dbSessions = LinkedHashMap<String, LoginSession>()
    private val nextInvId = AtomicLong()
    private val logPrunes = mutableListOf<ZonedDateTime>()
    private val sessions = Sessions(sessionRepo())
    private val tokens = HashMap<Long, String>()

    // JOIN подставляет этого игрока вместо создания нового; null — тест просит свежего
    private var pendingJoin: Long? = null

    private val world = GameWorld(playerRepo(), movementLogRepo(), itemRepo(), inventoryRepo())
=======
    private val dbPurchases = LinkedHashMap<PurchaseRequestKey, PurchaseRequest>()
    private val nextInvId = AtomicLong()
    private val logPrunes = mutableListOf<ZonedDateTime>()
    private val sessions = HashMap<Long, String>()
    private val world = GameWorld(playerRepo(), movementLogRepo(), itemRepo(), inventoryRepo(), purchaseRepo())
>>>>>>> upstream/main
        .also { it.setClockForTest(clock::get) }
    private val mvc = MockMvcBuilders.standaloneSetup(GameController(world, sessions)).build()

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
    fun `commands without a session are rejected`() {
        exchange("JOIN")
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("JOIN"))
            .andExpect(status().isUnauthorized)
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("MOVE 1 1 0 0"))
            .andExpect(status().isUnauthorized)
        // Разобранная команда всё равно отклоняется — без токена и с ним
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("HELLO"))
            .andExpect(status().isBadRequest)
        refuse("MOVE 99 1 0 0")
        refuse("MOVE 1 2 0 0")
        refuse("STATE 1 90 500 999")
        refuse("ATTACK 1 invalid")
    }

    @Test
    @Test
    fun `token of another player cannot command in his name`() {
        val me = snapshot(exchange("JOIN")).selfId
        val stranger = snapshot(exchange("JOIN")).selfId
        val foreign = GameApi.authorization(tokenFor(stranger))
        mvc.perform(
            post("/game").contentType(MediaType.TEXT_PLAIN)
                .content(GameProtocol.poseRequest(me, 1f, 0f, 0f, 0f))
                .header("Authorization", foreign),
        ).andExpect(status().isForbidden)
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
    fun `two players share damage death and respawn with one reward for the final hit`() {
        val first = joinWithProgress(xp = 75)
        val second = joinWithProgress()
        val creep = snapshot(exchange(GameProtocol.snapshotRequest(first))).entities.single()
        refuse(GameProtocol.attackRequest(first, creep.id))
        approach(first, creep.x, creep.y, creep.z)
        approach(second, creep.x, creep.y, creep.z)

        fun attack(id: Long) = snapshot(exchange(GameProtocol.attackRequest(id, creep.id))).entities.single()
        assertEquals(55, attack(first).hp)
        assertEquals(55, attack(first).hp)
        assertEquals(55, snapshot(exchange(GameProtocol.snapshotRequest(second))).entities.single().hp)
        assertEquals(30, attack(second).hp)
        clock.addAndGet(500_000_000L)
        assertEquals(5, attack(second).hp)
        val dead = attack(first)
        assertTrue(dead.isDead)
        assertEquals(0, dead.hp)
        refuse(GameProtocol.attackRequest(second, creep.id))

        val seen = snapshot(exchange(GameProtocol.snapshotRequest(second)))
        assertEquals(dead, seen.entities.single())
        val winner = seen.players.first { it.id == first }
        assertEquals(15, winner.gold)
        assertEquals(100, winner.xp)
        assertEquals(2, winner.level)
        assertEquals(120, winner.hp)
        assertEquals(0, seen.players.first { it.id == second }.gold)
        assertEquals(15, dbPlayers.getValue(first).gold)
        assertEquals(100, dbPlayers.getValue(first).xp)

        clock.addAndGet(19_000_000_000L)
        assertTrue(snapshot(exchange(GameProtocol.snapshotRequest(second))).entities.single().isDead)
        clock.addAndGet(1_000_000_000L)
        assertEquals(creep, snapshot(exchange(GameProtocol.snapshotRequest(second))).entities.single())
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
        exchange(GameProtocol.leaveRequest(first))
        assertEquals(50, joinExisting(first).self().gold)
    }

    @Test
    @Test
    fun `join with a session of an unknown account is rejected`() {
        // Сессия открыта, а игрока с таким id в базе нет
        val ghost = sessions.open(999L)
        mvc.perform(
            post("/game").contentType(MediaType.TEXT_PLAIN).content(GameProtocol.joinRequest())
                .header("Authorization", GameApi.authorization(ghost)),
        ).andExpect(status().isBadRequest)
    }
    }

    @Test
    fun `snapshot refresh sees other players without updating pose`() {
        val me = snapshot(exchange("JOIN")).selfId
        val other = snapshot(exchange("JOIN")).selfId
        approach(other, 5f, 0f, -2f)

        val refreshed = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        assertEquals(0f, refreshed.players.first { it.id == me }.x)
        assertEquals(5f, refreshed.players.first { it.id == other }.x)
        exchange(GameProtocol.leaveRequest(other))
        assertEquals(listOf(me), snapshot(exchange(GameProtocol.snapshotRequest(me))).players.map { it.id })
    }

    @Test
    fun `already connected player cannot join again`() {
        val me = snapshot(exchange("JOIN")).selfId
        exchange(GameProtocol.poseRequest(me, 5f, 0f, 2f, 0f))
        mvc.perform(
            post("/game").contentType(MediaType.TEXT_PLAIN).content(GameProtocol.joinRequest())
                .header("Authorization", GameApi.authorization(tokenFor(me))),
        ).andExpect(status().isConflict)
        assertEquals(5f, exchange(GameProtocol.snapshotRequest(me)).self().x)

        clock.addAndGet(30_000_000_000L)
        assertEquals(5f, joinExisting(me).self().x)
    }

    @Test
    fun `buy takes gold and the item stays in the inventory across rejoin`() {
        val me = joinWithProgress(gold = 200)
        // Торговец стоит в (0, 10), подходим к нему
        approach(me, 0f, 0f, 8.9f)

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
        val rejoined = snapshot(joinExisting(me))
        assertEquals(2, rejoined.inventory.size)
        assertTrue(rejoined.inventory.all { it.itemId == 1L })
    }

    @Test
    fun `sell refunds half the price but only near the merchant`() {
        val me = joinWithProgress(gold = 200)
        approach(me, 0f, 0f, 8.9f)
        val bought = snapshot(exchange(GameProtocol.buyRequest(me, 2)))
        assertEquals(50, bought.players.first { it.id == me }.gold)
        val invId = bought.inventory.single().invId

        // Далеко от торговца продать нельзя
        exchange(GameProtocol.poseRequest(me, 20f, 0f, 20f, 0f))
        refuse(GameProtocol.sellRequest(me, invId))

        // У прилавка — половина цены
        approach(me, 0f, 0f, 8.9f)
        val sold = snapshot(exchange(GameProtocol.sellRequest(me, invId)))
        assertEquals(50 + 75, sold.players.first { it.id == me }.gold)
        assertTrue(sold.inventory.isEmpty())
    }

    @Test
    fun `using a potion consumes it and saves healing on the server`() {
        val me = joinWithProgress(hp = 40, gold = 100)
        approach(me, 0f, 0f, 8.9f)
        val bought = snapshot(exchange(GameProtocol.buyRequest(me, 3)))
        assertEquals(50, bought.players.first { it.id == me }.gold)
        val invId = bought.inventory.single().invId

        val used = snapshot(exchange(GameProtocol.useRequest(me, invId)))
        assertTrue(used.inventory.isEmpty())
        assertEquals(90, used.players.first { it.id == me }.hp)
        refuse(GameProtocol.useRequest(me, invId))
        exchange(GameProtocol.leaveRequest(me))
        assertEquals(90, joinExisting(me).self().hp)
    }

    @Test
    fun `drop removes the item without any refund`() {
        val me = joinWithProgress(gold = 200)
        approach(me, 0f, 0f, 8.9f)
        val bought = snapshot(exchange(GameProtocol.buyRequest(me, 4)))
        assertEquals(0, bought.players.first { it.id == me }.gold)
        assertEquals(120, bought.players.first { it.id == me }.maxHp)
        val invId = bought.inventory.single().invId

        val dropped = snapshot(exchange(GameProtocol.dropRequest(me, invId)))
        assertTrue(dropped.inventory.isEmpty())
        assertEquals(0, dropped.players.first { it.id == me }.gold)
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
    fun `creep kills a player and respawn discards movement from the previous life`() {
        val me = joinWithProgress(hp = 10)
        val observer = snapshot(exchange("JOIN")).selfId
        val creep = snapshot(exchange(GameProtocol.snapshotRequest(me))).entities.single()
        walkIntoAttackRange(me)
        clock.addAndGet(100_000_000L)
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
    fun `pose is restored after a crash without leave`() {
        val me = snapshot(exchange("JOIN")).selfId
        approach(me, 12.5f, 0.75f, -22.25f, 1.25f)
        world.discardMemoryForTest()

        val rejoined = exchange(GameProtocol.joinRequest(me)).self()
        assertEquals(12.5f, rejoined.x, 0.05f)
        assertEquals(0.75f, rejoined.y, 0.05f)
        assertEquals(-22.25f, rejoined.z, 0.05f)
        assertEquals(1.25f, rejoined.yaw, 0.001f)
    }

    @Test
    fun `the same purchase key charges once and survives a crash`() {
        val me = joinWithProgress(gold = 200)
        approach(me, 0f, 0f, 8.9f)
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
    fun `pose far from the centre is kept and restored on rejoin`() {
        val me = snapshot(exchange("JOIN")).selfId

        approach(me, 12.5f, 0.75f, -22.25f, 1.25f)
        exchange(GameProtocol.leaveRequest(me))
        val rejoined = joinExisting(me).self()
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

        approach(me, 40f, -40f, 40f)
        val edge = exchange(GameProtocol.snapshotRequest(me)).self()
        assertEquals(30f, edge.x, 0.05f)
        assertEquals(-30f, edge.y, 0.05f)
        assertEquals(30f, edge.z, 0.05f)
    }

    @Test
    fun `a player stepping off the platform is visible to the other`() {
        val me = snapshot(exchange("JOIN")).selfId
        val other = snapshot(exchange("JOIN")).selfId
        approach(me, 3f, 1.6f, 3f)
        clock.addAndGet(50_000_000L)
        val posed = exchange(GameProtocol.poseRequest(me, 0f, 0f, 8f, 0f)).self()
        val moved = sq(posed.x - 3f) + sq(posed.z - 3f)
        assertTrue(moved > 0.25f) { "stuck on the platform at ${posed.x},${posed.y},${posed.z}" }
        val seen = snapshot(exchange(GameProtocol.snapshotRequest(other))).players.first { it.id == me }
        assertEquals(posed.x, seen.x, 0.001f)
        assertEquals(posed.y, seen.y, 0.001f)
        assertEquals(posed.z, seen.z, 0.001f)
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
    fun `login checks the password and a saved id without that session is rejected`() {
        val registered = exchange(GameProtocol.registerRequest("hero", "secret", "Hero"))
        assertTrue(registered.startsWith("REGISTERED "))
        val id = registered.substringAfter(' ').trim().toLong()
        perform(GameProtocol.loginRequest("hero", "nope")).andExpect(status().isBadRequest)
        assertEquals("LOGGED $id", exchange(GameProtocol.loginRequest("hero", "secret")))

        val joined = exchange(GameProtocol.joinRequest(id)).self()
        assertEquals(id, joined.id)
        mvc.perform(
            post("/game").contentType(MediaType.TEXT_PLAIN).content(GameProtocol.moveRequest(id, 1, 0, 0)),
        ).andExpect(status().isUnauthorized)

        val token = sessions[id]
        sessions.remove(id)
        perform(GameProtocol.joinRequest(id)).andExpect(status().isUnauthorized)
        sessions[id] = token!!
    }

    /** Создаёт игрока в тестовой базе, открывает ему сессию и возвращает его id. */
    private fun joinWithProgress(hp: Int = 100, gold: Int = 0, xp: Int = 0): Long {
    /** Создаёт игрока в тестовой базе, открывает ему сессию и возвращает его id. */
    private fun joinWithProgress(hp: Int = 100, gold: Int = 0, xp: Int = 0): Long {
        val account = createAccount(gold = gold, hp = hp, xp = xp)
        joinExisting(account.id)
        return account.id
    }
    }

    /** Вход существующим игроком: сервер узнаёт его по заранее открытой сессии. */
    private fun joinExisting(playerId: Long): String {
        tokenFor(playerId)
        pendingJoin = playerId
        try {
            return exchange(GameProtocol.joinRequest())
        } finally {
            pendingJoin = null
        }
    }

    private fun createAccount(
        username: String = "player-${nextUsername.incrementAndGet()}",
        gold: Int = 0,
        hp: Int = 100,
        xp: Int = 0,
    ): Player {
        val stored = playerRepo().save(
            Player(username = username, passwordHash = "", displayName = username, gold = gold, hp = hp, xp = xp)
        )
        tokenFor(stored.id)
        return stored
    }

    private fun tokenFor(playerId: Long): String = tokens.getOrPut(playerId) { sessions.open(playerId) }

    private fun refuse(message: String) {
        val request = post("/game").contentType(MediaType.TEXT_PLAIN).content(message)
        // Токен ставится по id из команды: тест проверяет правило игры, а не вход
        message.trim().split(' ').getOrNull(1)?.toLongOrNull()?.let {
            request.header("Authorization", GameApi.authorization(tokenFor(it)))
        }
        mvc.perform(request).andExpect(status().isBadRequest)
    }

    /** Подходит к крипу так, чтобы следующий тик уже бил, а этот шаг игрока ещё не убил.
     *  Удар считается в начале команды, поза применяется после, поэтому войти в радиус можно живым. */
    private fun walkIntoAttackRange(id: Long) {
        val attackRange = 1.45f
        repeat(40) {
            val snap = snapshot(exchange(GameProtocol.snapshotRequest(id)))
            val here = snap.players.first { it.id == id }
            val creep = snap.entities.single()
            val dx = creep.x - here.x
            val dz = creep.z - here.z
            if (dx * dx + dz * dz <= attackRange * attackRange) {
                assertTrue(!here.isDead)
                return
            }
            clock.addAndGet(250_000_000L)
            val distance = kotlin.math.sqrt(dx * dx + dz * dz).coerceAtLeast(0.001f)
            val scale = minOf(1f, 2.2f / distance)
            exchange(GameProtocol.poseRequest(id, here.x + dx * scale, here.y, here.z + dz * scale, 0f))
        }
        assertTrue(false) { "player did not enter creep attack range" }
    }

    /** Доводит игрока до точки короткими шагами: один POSE дальше бега сервер не переносит.
     *  Прямой отрезок упирается в стену — тогда шаг идёт вдоль другой оси. Мёртвого не тащит:
     *  иначе таймер возрождения сгорит, пока цикл всё ещё целится в точку. */
    private fun approach(id: Long, x: Float, y: Float, z: Float, yaw: Float = 0f) {
        val tx = x.coerceIn(-WorldCollision.MAP_LIMIT, WorldCollision.MAP_LIMIT)
        val ty = y.coerceIn(-WorldCollision.MAP_LIMIT, WorldCollision.MAP_LIMIT)
        val tz = z.coerceIn(-WorldCollision.MAP_LIMIT, WorldCollision.MAP_LIMIT)
        repeat(80) {
            val here = exchange(GameProtocol.snapshotRequest(id)).self()
            if (here.isDead) return
            val dx = tx - here.x
            val dy = ty - here.y
            val dz = tz - here.z
            if (dx * dx + dy * dy + dz * dz < 0.0016f) return
            clock.addAndGet(250_000_000L)
            val (gx, gy, gz) = nextGoal(here.x, here.y, here.z, tx, ty, tz)
            exchange(GameProtocol.poseRequest(id, gx, gy, gz, yaw))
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

    private fun commandPlayerId(message: String): Long? {
        val parts = message.trim().split(' ')
        if (parts.size < 2) return null
        return when (parts[0]) {
            "JOIN", "MOVE", "POSE", "SNAPSHOT", "LEAVE", "ATTACK", "BUY", "USE", "SELL", "DROP", "INTERACT" ->
                parts[1].toLongOrNull()
            else -> null
        }
    }

    private fun perform(message: String) = run {
        val builder = post("/game").contentType(MediaType.TEXT_PLAIN).content(message)
        commandPlayerId(message)?.let { id -> sessions.playerId(GameApi.bearerToken("Bearer tok-$id"))?.let { builder.header(GameProtocol.SESSION_HEADER, "tok-$id") } }
        mvc.perform(builder)
    }
    }

    // Строка снимка о том игроке, от чьего имени пришёл запрос
    private fun String.self() = snapshot(this).let { s -> s.players.first { it.id == s.selfId } }

    private fun exchange(message: String): String {
    private fun exchange(message: String): String {
        val parts = message.trim().split(' ')
        val playerId = when (parts.firstOrNull()) {
            "JOIN" -> pendingJoin ?: createAccount().id
            else -> parts.getOrNull(1)?.toLongOrNull() ?: error("The message has no player id: $message")
        }
        return mvc.perform(
            post("/game")
                .contentType(MediaType.TEXT_PLAIN)
                .content(message)
                .header("Authorization", GameApi.authorization(tokenFor(playerId))),
        )
            .andExpect(status().isOk)
            .andReturn()
            .response
            .contentAsString
    }
    }

    private fun snapshot(body: String) = GameProtocol.parseSnapshot(body)

    private fun playerLines(body: String) = body.trim().lines().drop(1)

    // Мир без базы: репозиторий хранит игроков в карте, записи о движении никуда не уходят
    private fun playerRepo(): PlayerRepository = stub(PlayerRepository::class.java) { method, args ->
        when (method) {
            "save" -> {
                val player = args!![0] as Player
                val saved = if (player.id == 0L) {
                    player.copy(id = nextPlayerId.incrementAndGet())
                } else {
                    player
                }
                dbPlayers[saved.id] = saved
                saved
            }
            "findById" -> java.util.Optional.ofNullable(dbPlayers[args!![0] as Long])
            else -> error("$method is not stubbed")
        }
    }

    private fun sessionRepo(): SessionRepository = stub(SessionRepository::class.java) { method, args ->
        when (method) {
            "save" -> {
                val saved = args!![0] as LoginSession
                dbSessions[saved.tokenHash] = saved
                saved
            }
            "findById" -> java.util.Optional.ofNullable(dbSessions[args!![0] as String])
            "deleteById" -> {
                dbSessions.remove(args!![0] as String)
                Unit
            }
            "deleteByExpiresAtBefore" -> 0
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

    // Каталог из миграции V5: те же четыре предмета с теми же ценами
    private fun itemRepo(): ItemRepository = stub(ItemRepository::class.java) { method, args ->
        when (method) {
            "findAll" -> listOf(
                Item(id = 1, name = "Броня", type = "armor", price = 100),
                Item(id = 2, name = "Меч", type = "sword", price = 150),
                Item(id = 3, name = "Зелье здоровья", type = "potion", price = 50),
                Item(id = 4, name = "Кольцо", type = "ring", price = 200),
            )
            else -> error("$method is not stubbed: ${args?.contentToString()}")
        }
    }

    private fun purchaseRepo(): PurchaseRequestRepository = stub(PurchaseRequestRepository::class.java) { method, args ->
        when (method) {
            "existsById" -> dbPurchases.containsKey(args!![0] as PurchaseRequestKey)
            "save" -> {
                val row = args!![0] as PurchaseRequest
                dbPurchases[row.id] = row
                row
            }
            else -> error("$method is not stubbed: ${args?.contentToString()}")
        }
    }

    // Инвентарь в карте: save выдаёт id, deleteById удаляет, findByPlayerId фильтрует
    private fun inventoryRepo(): InventoryRepository = stub(InventoryRepository::class.java) { method, args ->
        when (method) {
            "save" -> {
                val row = args!![0] as Inventory
                val saved = if (row.id == 0L) row.copy(id = nextInvId.incrementAndGet()) else row
                dbInventory[saved.id] = saved
                saved
            }
            "deleteById" -> {
                dbInventory.remove(args!![0] as Long)
                Unit
            }
            "findByPlayerId" -> dbInventory.values.filter { it.playerId == args!![0] as Long }
            else -> error("$method is not stubbed: ${args?.contentToString()}")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> stub(type: Class<T>, answer: (String, Array<Any?>?) -> Any?): T =
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args -> answer(method.name, args) } as T
}
