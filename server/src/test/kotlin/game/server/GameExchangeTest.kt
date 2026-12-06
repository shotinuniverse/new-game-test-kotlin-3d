package game.server

import game.server.entities.Inventory
import game.server.entities.Item
import game.server.entities.Player
import game.server.repositories.InventoryRepository
import game.server.repositories.ItemRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.shared.GameProtocol
import game.shared.Leveling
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
    private val dbPlayers = LinkedHashMap<Long, game.server.entities.Player>()
    private val dbInventory = LinkedHashMap<Long, Inventory>()
    private val nextInvId = AtomicLong()
    private val logPrunes = mutableListOf<ZonedDateTime>()
    private val world = GameWorld(playerRepo(), movementLogRepo(), itemRepo(), inventoryRepo())
        .also { it.setClockForTest(clock::get) }
    private val mvc = MockMvcBuilders.standaloneSetup(GameController(world)).build()

    @Test
    fun `two clients share the server player list after a move`() {
        val first = snapshot(exchange("JOIN"))
        val second = snapshot(exchange("JOIN"))
        assertNotEquals(first.selfId, second.selfId)
        assertEquals(listOf(first.selfId, second.selfId), second.players.map { it.id })
        assertEquals(0f, second.players.first { it.id == first.selfId }.x)
        // Новый игрок входит в начале координат
        assertEquals(0f, second.players.first { it.id == second.selfId }.x)

        clock.addAndGet(100_000_000L)
        val movedBody = exchange(GameProtocol.moveRequest(first.selfId, 1, 0, 0))
        val moved = snapshot(movedBody)
        val mover = moved.players.first { it.id == first.selfId }
        assertTrue(mover.z < -0.2f) { "Expected forward motion, z=${mover.z}" }
        // Чужой шаг не двигает второго игрока с места
        assertEquals(0f, moved.players.first { it.id == second.selfId }.x, 0.001f)

        val seenByOther = exchange(GameProtocol.moveRequest(second.selfId, 0, 0, 0))
        assertEquals(playerLines(movedBody), playerLines(seenByOther))
    }

    @Test
    fun `pose is stored and seen by other players`() {
        val joined = snapshot(exchange("JOIN"))
        val other = snapshot(exchange("JOIN")).selfId

        val posed = snapshot(exchange(GameProtocol.poseRequest(joined.selfId, 1.5f, 0.75f, -2.25f, 1.25f)))
        val me = posed.players.first { it.id == joined.selfId }
        assertEquals(1.5f, me.x, 0.001f)
        assertEquals(0.75f, me.y, 0.001f)
        assertEquals(-2.25f, me.z, 0.001f)
        assertEquals(1.25f, me.yaw, 0.001f)

        clock.addAndGet(100_000_000L)
        val seenByOther = snapshot(exchange(GameProtocol.moveRequest(other, 0, 0, 0)))
        assertEquals(me, seenByOther.players.first { it.id == joined.selfId })

        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("POSE 99 1 0 0 0"))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("POSE 1 a 0 0 0"))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("POSE 1 NaN 0 0 0"))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `unknown player and malformed command are rejected`() {
        exchange("JOIN")
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("MOVE 99 1 0 0"))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("HELLO"))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("MOVE 1 2 0 0"))
            .andExpect(status().isBadRequest)
        // STATE: неполные, с отрицательными значениями и от неизвестного игрока
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("STATE 1"))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("STATE 1 100 0"))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("STATE 1 -5 0 0"))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("STATE 1 100 -1 0"))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("STATE 99 50 0 0"))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `leave removes the player from later snapshots`() {
        val joined = snapshot(exchange("JOIN"))
        val body = exchange(GameProtocol.leaveRequest(joined.selfId))
        assertEquals("OK", body)
        mvc.perform(
            post("/game").contentType(MediaType.TEXT_PLAIN).content(GameProtocol.moveRequest(joined.selfId, 0, 0, 0)),
        ).andExpect(status().isBadRequest)
        val other = snapshot(exchange("JOIN"))
        assertTrue(other.players.none { it.id == joined.selfId })
    }

    @Test
    fun `state report raises the level, servers own kills grant nothing`() {
        val me = snapshot(exchange("JOIN")).selfId

        // Серверные крипы умирают от ATTACK, но награды за них клиенту не начисляются:
        // итог боя (включая награды) клиент считает сам и сообщает командой STATE
        exchange(GameProtocol.poseRequest(me, 5f, 0f, 5f, 0f))
        repeat(4) { exchange(GameProtocol.attackRequest(me)) }
        val afterKill = exchange(GameProtocol.poseRequest(me, 0f, 0f, 0f, 0f)).self()
        assertEquals(0, afterKill.gold)
        assertEquals(0, afterKill.xp)
        assertEquals(1, afterKill.level)

        // Клиент сообщает итог боя: уровень выводится из опыта
        val reported = exchange(GameProtocol.stateRequest(me, 120, 60, 100)).self()
        assertEquals(60, reported.gold)
        assertEquals(100, reported.xp)
        assertEquals(2, reported.level)
        assertEquals(120, reported.maxHp)
        assertEquals(120, reported.hp)
    }

    @Test
    fun `dead creep respawns with full hp after twenty seconds`() {
        val me = snapshot(exchange("JOIN")).selfId

        // Подходим к крипу и добиваем четырьмя ударами
        exchange(GameProtocol.poseRequest(me, 5f, 0f, 5f, 0f))
        repeat(4) { exchange(GameProtocol.attackRequest(me)) }
        val dead = snapshot(exchange(GameProtocol.poseRequest(me, 5f, 0f, 5f, 0f)))
            .entities.first { it.isDead }
        assertTrue(dead.isDead)

        // Раньше срока крип ещё мёртв
        clock.addAndGet(15_000_000_000L)
        val stillDead = snapshot(exchange(GameProtocol.poseRequest(me, 5f, 0f, 5f, 0f)))
            .entities.first { it.id == dead.id }
        assertTrue(stillDead.isDead)

        // Через 20 секунд крип возрождается с полным здоровьем
        clock.addAndGet(5_000_000_000L)
        val revived = snapshot(exchange(GameProtocol.poseRequest(me, 5f, 0f, 5f, 0f)))
            .entities.first { it.id == dead.id }
        assertTrue(!revived.isDead)
        assertEquals(dead.maxHp, revived.hp)
    }

    @Test
    fun `reported state survives leave and rejoin`() {
        val me = snapshot(exchange("JOIN")).selfId

        exchange(GameProtocol.stateRequest(me, 40, 15, 25))
        exchange(GameProtocol.leaveRequest(me))

        // Повторный вход тем же игроком — итог боя загружается из БД
        val rejoined = snapshot(exchange(GameProtocol.joinRequest(me)))
            .players.first { it.id == me }
        assertEquals(me, rejoined.id)
        assertEquals(15, rejoined.gold)
        assertEquals(25, rejoined.xp)
        assertEquals(1, rejoined.level)
        assertEquals(100, rejoined.maxHp)
        assertEquals(40, rejoined.hp)
    }

    @Test
    fun `join with unknown id is rejected`() {
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content(GameProtocol.joinRequest(99L)))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `snapshot refresh sees other players without updating pose`() {
        val me = snapshot(exchange("JOIN")).selfId
        val other = snapshot(exchange("JOIN")).selfId
        exchange(GameProtocol.poseRequest(other, 5f, 0f, -2f, 0f))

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
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content(GameProtocol.joinRequest(me)))
            .andExpect(status().isConflict)
        assertEquals(5f, exchange(GameProtocol.snapshotRequest(me)).self().x)

        clock.addAndGet(30_000_000_000L)
        assertEquals(5f, exchange(GameProtocol.joinRequest(me)).self().x)
    }

    @Test
    fun `buy takes gold and the item stays in the inventory across rejoin`() {
        val me = snapshot(exchange("JOIN")).selfId
        // Торговец стоит в (0, 10), подходим к нему
        exchange(GameProtocol.poseRequest(me, 0f, 0f, 10f, 0f))
        exchange(GameProtocol.stateRequest(me, 100, 200, 0))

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
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content(GameProtocol.buyRequest(me, 1)))
            .andExpect(status().isBadRequest)

        // Инвентарь — в базе: после перезахода предметы на месте
        exchange(GameProtocol.leaveRequest(me))
        val rejoined = snapshot(exchange(GameProtocol.joinRequest(me)))
        assertEquals(2, rejoined.inventory.size)
        assertTrue(rejoined.inventory.all { it.itemId == 1L })
    }

    @Test
    fun `sell refunds half the price but only near the merchant`() {
        val me = snapshot(exchange("JOIN")).selfId
        exchange(GameProtocol.poseRequest(me, 0f, 0f, 10f, 0f))
        exchange(GameProtocol.stateRequest(me, 100, 200, 0))
        val bought = snapshot(exchange(GameProtocol.buyRequest(me, 2)))
        assertEquals(50, bought.players.first { it.id == me }.gold)
        val invId = bought.inventory.single().invId

        // Далеко от торговца продать нельзя
        exchange(GameProtocol.poseRequest(me, 20f, 0f, 20f, 0f))
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content(GameProtocol.sellRequest(me, invId)))
            .andExpect(status().isBadRequest)

        // У прилавка — половина цены
        exchange(GameProtocol.poseRequest(me, 0f, 0f, 10f, 0f))
        val sold = snapshot(exchange(GameProtocol.sellRequest(me, invId)))
        assertEquals(50 + 75, sold.players.first { it.id == me }.gold)
        assertTrue(sold.inventory.isEmpty())
    }

    @Test
    fun `using a potion consumes it and leaves healing to the client`() {
        val me = snapshot(exchange("JOIN")).selfId
        exchange(GameProtocol.poseRequest(me, 0f, 0f, 10f, 0f))
        exchange(GameProtocol.stateRequest(me, 40, 100, 0))
        val bought = snapshot(exchange(GameProtocol.buyRequest(me, 3)))
        assertEquals(50, bought.players.first { it.id == me }.gold)
        val invId = bought.inventory.single().invId

        exchange(GameProtocol.stateRequest(me, 0, 50, 0))
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content(GameProtocol.useRequest(me, invId)))
            .andExpect(status().isBadRequest)
        assertEquals(invId, snapshot(exchange(GameProtocol.snapshotRequest(me))).inventory.single().invId)
        exchange(GameProtocol.stateRequest(me, 40, 50, 0))

        // Сервер только расходует предмет: лечение считает клиент
        val used = snapshot(exchange(GameProtocol.useRequest(me, invId)))
        assertTrue(used.inventory.isEmpty())
        assertEquals(40, used.players.first { it.id == me }.hp)
        // Повторно использовать нечего
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content(GameProtocol.useRequest(me, invId)))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `drop removes the item without any refund`() {
        val me = snapshot(exchange("JOIN")).selfId
        exchange(GameProtocol.poseRequest(me, 0f, 0f, 10f, 0f))
        exchange(GameProtocol.stateRequest(me, 100, 200, 0))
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
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content(GameProtocol.buyRequest(99L, 1L)))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content(GameProtocol.buyRequest(me, 99L)))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content(GameProtocol.useRequest(me, 42L)))
            .andExpect(status().isBadRequest)
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("BUY $me x"))
            .andExpect(status().isBadRequest)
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
    fun `reported state is stored and restored on rejoin`() {
        val me = snapshot(exchange("JOIN")).selfId

        assertEquals(40, exchange(GameProtocol.stateRequest(me, 40, 0, 0)).self().hp)
        // Больше максимума не бывает
        assertEquals(100, exchange(GameProtocol.stateRequest(me, 999, 0, 0)).self().hp)

        exchange(GameProtocol.stateRequest(me, 40, 0, 0))
        exchange(GameProtocol.leaveRequest(me))
        assertEquals(40, exchange(GameProtocol.joinRequest(me)).self().hp)
    }

    @Test
    fun `dead player waits the shared respawn time and comes back with full hp`() {
        val me = snapshot(exchange("JOIN")).selfId

        val dead = exchange(GameProtocol.stateRequest(me, 0, 0, 0)).self()
        assertTrue(dead.isDead)
        assertEquals(Leveling.RESPAWN_SECONDS, dead.respawnTimer, 0.001f)
        // Мёртвый не атакует
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content(GameProtocol.attackRequest(me)))
            .andExpect(status().isBadRequest)

        clock.addAndGet(9_000_000_000L)
        val waiting = exchange(GameProtocol.poseRequest(me, 0f, 0f, 0f, 0f)).self()
        assertTrue(waiting.isDead)
        assertEquals(1f, waiting.respawnTimer, 0.001f)

        clock.addAndGet(1_000_000_000L)
        val revived = exchange(GameProtocol.poseRequest(me, 0f, 0f, 0f, 0f)).self()
        assertTrue(!revived.isDead)
        assertEquals(100, revived.hp)
        assertEquals(0f, revived.respawnTimer, 0.001f)
    }

    @Test
    fun `pose far from the centre is kept and restored on rejoin`() {
        val me = snapshot(exchange("JOIN")).selfId

        // Дальше прежнего предела ±7.5: карта на клиенте — ±30
        val posed = exchange(GameProtocol.poseRequest(me, 12.5f, 0.75f, -22.25f, 1.25f)).self()
        assertEquals(12.5f, posed.x, 0.001f)
        assertEquals(0.75f, posed.y, 0.001f)
        assertEquals(-22.25f, posed.z, 0.001f)

        // А за краем карты — обрезается до края
        val edge = exchange(GameProtocol.poseRequest(me, 99f, -99f, 40f, 0f)).self()
        assertEquals(30f, edge.x, 0.001f)
        assertEquals(-30f, edge.y, 0.001f)
        assertEquals(30f, edge.z, 0.001f)

        exchange(GameProtocol.poseRequest(me, 12.5f, 0.75f, -22.25f, 1.25f))
        exchange(GameProtocol.leaveRequest(me))
        val rejoined = exchange(GameProtocol.joinRequest(me)).self()
        assertEquals(12.5f, rejoined.x, 0.001f)
        assertEquals(0.75f, rejoined.y, 0.001f)
        assertEquals(-22.25f, rejoined.z, 0.001f)
        assertEquals(1.25f, rejoined.yaw, 0.001f)
    }

    // Строка снимка о том игроке, от чьего имени пришёл запрос
    private fun String.self() = snapshot(this).let { s -> s.players.first { it.id == s.selfId } }

    private fun exchange(message: String): String =
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content(message))
            .andExpect(status().isOk)
            .andReturn()
            .response
            .contentAsString

    private fun snapshot(body: String) = GameProtocol.parseSnapshot(body)

    private fun playerLines(body: String) = body.trim().lines().drop(1)

    // Мир без базы: репозиторий хранит игроков в карте, записи о движении никуда не уходят
    private fun playerRepo(): PlayerRepository = stub(PlayerRepository::class.java) { method, args ->
        when (method) {
            "save" -> {
                val player = args!![0] as game.server.entities.Player
                val saved = if (player.id == 0L) {
                    player.copy(id = nextPlayerId.incrementAndGet())
                } else {
                    player
                }
                dbPlayers[saved.id] = saved
                saved
            }
            "findById" -> java.util.Optional.ofNullable(dbPlayers[args!![0] as Long])
            "existsByUsername" -> false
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
