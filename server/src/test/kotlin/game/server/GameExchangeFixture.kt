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
import game.shared.Attribute
import game.shared.Skill
import game.shared.Terrain
import game.shared.WorldCollision
import game.shared.CombatKind
import game.shared.Durability
import java.lang.reflect.Proxy
import java.time.ZonedDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.springframework.http.MediaType
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.support.SimpleTransactionStatus
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

/**
 * Обмен по `/game` без базы. Игрока сервер узнаёт по секрету сессии из заголовка
 * `X-Game-Session`: тест запоминает, какой секрет кому выдан, и подписывает им команды.
 */
abstract class GameExchangeFixture {
    protected val clock = AtomicLong(1_000_000_000L)
    protected val nextPlayerId = AtomicLong()
    private val nextUsername = AtomicLong()
    protected val dbPlayers = java.util.concurrent.ConcurrentHashMap<Long, Player>()
    protected val dbInventory = java.util.concurrent.ConcurrentHashMap<Long, Inventory>()
    private val nextInvId = AtomicLong()
    protected val logPrunes = mutableListOf<ZonedDateTime>()
    private val dbPurchases = java.util.concurrent.ConcurrentHashMap<PurchaseRequestKey, PurchaseRequest>()

    // Секрет сессии каждого игрока: он лежит в строке players и приходит в заголовке ответа
    protected val tokens = HashMap<Long, String>()

    // JOIN входит этим игроком вместо нового гостя; null — тест просит свежего гостя
    private var joining: Long? = null

    protected var failPlayerSave = false
    protected var playerSaveEntered: CountDownLatch? = null
    protected var blockPlayerSave: CountDownLatch? = null
    protected var blockedPlayerSaveId: Long? = null
    @Volatile protected var beforeInventoryInsert: (Inventory) -> Unit = {}
    protected var purchaseLookups = 0
    private var storedChestOpen = false
    protected val storedCreeps = mutableMapOf<Long,game.server.repositories.CreepState>()
    protected val objects = Mockito.mock(WorldObjectRepository::class.java).also {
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
    protected val world = GameWorld(playerRepo(), movementLogRepo(), itemRepo(), inventoryRepo(), purchaseRepo(), objects)
        .also {
            it.setClockForTest(clock::get)
            // Обычные сценарии проверяют успешный выстрел; осечку включает отдельный тест.
            it.setFireRollForTest { 0.99f }
            it.setWoundRollsForTest(1f, 1f)
        }
    protected val mvc = MockMvcBuilders.standaloneSetup(GameController(GameService(world))).build()

    protected fun duringInventoryInsert(action: () -> Unit) {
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

    /** Создаёт игрока в тестовой базе, входит им и возвращает его id. */
    protected fun joinWithProgress(hp: Int = 100, gold: Int = 0, xp: Int = 0): Long {
        val account = createAccount(gold = gold, hp = hp, xp = xp)
        joinAs(account.id)
        return account.id
    }

    /** Вход существующим игроком: сервер узнаёт его по секрету сессии. */
    protected fun joinAs(playerId: Long): String {
        joining = playerId
        try {
            return exchange(GameProtocol.joinRequest())
        } finally {
            joining = null
        }
    }

    protected fun createAccount(
        username: String = "player-${nextUsername.incrementAndGet()}",
        gold: Int = 0,
        hp: Int = 100,
        xp: Int = 0,
    ): Player {
        val id = nextPlayerId.incrementAndGet()
        val stored = Player(
            id = id, username = username, passwordHash = "", displayName = username,
            gold = gold, hp = hp, xp = xp, sessionToken = "secret-$id", sessionExpiresAt = java.time.Instant.now().plusSeconds(3600),
        )
        dbPlayers[id] = stored
        tokens[id] = stored.sessionToken!!
        return stored
    }

    /** Отказ игры: команда подписана секретом того игрока, чей id в ней стоит. */
    protected fun refuse(message: String) {
        val request = gamePost(message)
        // Неизвестному id заводится аккаунт: проверяется правило игры, а не отсутствие входа
        commandPlayerId(message)?.let { request.header(GameProtocol.SESSION_HEADER, tokens.getOrPut(it) { createAccount(it).sessionToken!! }) }
        mvc.perform(request).andExpect(status().isBadRequest)
    }

    /** Аккаунт с заданным id: нужен там, где проверяется отказ для ещё не вошедшего игрока. */
    protected fun createAccount(id: Long): Player {
        val stored = Player(
            id = id, username = "player-$id", passwordHash = "", displayName = "Player $id",
            sessionToken = "secret-$id", sessionExpiresAt = java.time.Instant.now().plusSeconds(3600),
        )
        dbPlayers[id] = stored
        nextPlayerId.updateAndGet { it.coerceAtLeast(id) }
        return stored
    }

    // Строка снимка о том игроке, от чьего имени пришёл запрос
    protected fun String.self() = snapshot(this).let { s -> s.players.first { it.id == s.selfId } }
    protected fun game.shared.WorldSnapshot.self() = players.first { it.id == selfId }

    /** Отправляет команду от имени игрока, чей id в ней стоит; выданный в ответе секрет запоминает. */
    protected fun exchange(message: String): String {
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
    protected fun perform(message: String): ResultActions {
        val builder = gamePost(message)
        commandPlayerId(message)?.let { tokens[it] }?.let { builder.header(GameProtocol.SESSION_HEADER, it) }
        return mvc.perform(builder)
    }

    private fun commandPlayerId(message: String): Long? =
        (GameProtocol.parseRequest(message) as? game.shared.ClientCommand.OfPlayer)?.playerId

    protected fun snapshot(body: String) = GameProtocol.parseSnapshot(body)

    protected fun gamePost(message: String) =
        post("/game").contentType(MediaType.TEXT_PLAIN).content(message)
            .header(GameProtocol.VERSION_HEADER, GameProtocol.VERSION.toString())

    // Мир без базы: репозиторий хранит игроков в карте, записи о движении никуда не уходят
    private val provisionedPersonalGear = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    /** Зеркалит контракт реальной БД: у каждого игрока есть личные строки в inventory и ссылки в player_equipment. */
    private fun withPersonalGear(row: Player): Player {
        if (row.id == 0L) return row
        if (!provisionedPersonalGear.add(row.id)) return dbPlayers[row.id] ?: row
        val swordInvId = nextInvId.incrementAndGet()
        val pistolInvId = nextInvId.incrementAndGet()
        dbInventory[swordInvId] = Inventory(id = swordInvId, playerId = row.id, itemId = 2, durability = Durability.clamp(row.swordDurability))
        dbInventory[pistolInvId] = Inventory(id = pistolInvId, playerId = row.id, itemId = 8, durability = Durability.clamp(row.pistolDurability), loaded = row.pistolLoaded)
        val updated = row.copy(equipment = game.shared.PlayerEquipment(meleeId = swordInvId, pistolId = pistolInvId))
        dbPlayers[row.id] = updated
        return updated
    }

    /** Видимый рюкзак: строки inventory, не занимающие слоты player_equipment. */
    protected fun bagInventoryOf(playerId: Long? = null): List<Inventory> {
        val equippedIds = dbPlayers.values.flatMap { listOfNotNull(it.equipment.meleeId, it.equipment.pistolId) }.toSet()
        return dbInventory.values.filter { it.id !in equippedIds && (playerId == null || it.playerId == playerId) }
    }

    protected fun playerRepo(): PlayerRepository {
        val writeHook: (Long) -> Unit = { id ->
            if (failPlayerSave) error("db down")
            if (blockedPlayerSaveId == null || id == blockedPlayerSaveId) {
                playerSaveEntered?.countDown()
                blockPlayerSave?.await(15, TimeUnit.SECONDS)
            }
        }
        return stub(PlayerRepository::class.java) { method, args ->
        when (method) {
            "save" -> {
                if (failPlayerSave) error("db down")
                val player = args!![0] as Player
                if (blockedPlayerSaveId == null || player.id == blockedPlayerSaveId) {
                    playerSaveEntered?.countDown()
                    blockPlayerSave?.await(15, TimeUnit.SECONDS)
                }
                val saved = if (player.id == 0L) player.copy(id = nextPlayerId.incrementAndGet()) else player
                dbPlayers[saved.id] = saved
                withPersonalGear(saved)
            }
            "savePosition" -> {
                val id = args!![0] as Long
                writeHook(id)
                dbPlayers.getValue(id).let { row ->
                    dbPlayers[id] = row.copy(
                        x = args[1] as Float, y = args[2] as Float, z = args[3] as Float, yaw = args[4] as Float,
                    )
                }
                1
            }
            "updateWallet" -> {
                val id = args!![0] as Long
                writeHook(id)
                dbPlayers.getValue(id).let { dbPlayers[id] = it.copy(gold = args[1] as Int); 1 }
            }
            "updateVitals" -> {
                val id = args!![0] as Long
                writeHook(id)
                dbPlayers.getValue(id).let { dbPlayers[id] = it.copy(hp = args[1] as Int); 1 }
            }
            "updateWounds" -> {
                val id = args!![0] as Long
                writeHook(id)
                dbPlayers.getValue(id).let { row ->
                    dbPlayers[id] = row.copy(
                        legWound = args[1] as Float, armWound = args[2] as Float,
                        legBleed = args[3] as Float, armBleed = args[4] as Float,
                        legBleedRate = args[5] as Float, armBleedRate = args[6] as Float,
                    ); 1
                }
            }
            "updateProgressValues" -> {
                val id = args!![0] as Long
                writeHook(id)
                dbPlayers.getValue(id).let { dbPlayers[id] = it.copy(xp = args[1] as Int, level = args[2] as Int); 1 }
            }
            "updateQuestState" -> {
                val id = args!![0] as Long
                writeHook(id)
                dbPlayers.getValue(id).let { row ->
                    dbPlayers[id] = row.copy(
                        questStep = args[1] as Int, questCount = args[2] as Int,
                        bellQuest = args[3] as Int, laboratory = args[4] as Int,
                    ); 1
                }
            }
            "saveOutfitPresets" -> {
                val id = args!![0] as Long
                writeHook(id)
                dbPlayers.getValue(id).let { dbPlayers[id] = it.copy(wardrobe = (args[1] as Int)); 1 }
            }
            "updateAttributes" -> {
                val id = args!![0] as Long
                writeHook(id)
                dbPlayers.getValue(id).let { dbPlayers[id] = it.copy(attributes = args[1] as game.server.entities.PlayerAttributes); 1 }
            }
            "saveEquipment" -> {
                val id = args!![0] as Long
                val eq = args[1] as game.shared.PlayerEquipment
                dbPlayers.getValue(id).let { dbPlayers[id] = it.copy(equipment = eq); 1 }
            }
            "saveCityPosition" -> {
                val id = args!![0] as Long
                dbPlayers.getValue(id).let { dbPlayers[id] = it.copy(
                    cityX = args[1] as Float, cityY = args[2] as Float,
                    cityZ = args[3] as Float, cityYaw = args[4] as Float,
                ); 1 }
            }
            "updateSkills" -> {
                val id = args!![0] as Long
                writeHook(id)
                dbPlayers.getValue(id).let { dbPlayers[id] = it.copy(skills = args[1] as game.server.entities.PlayerSkills); 1 }
            }
            "findById" -> java.util.Optional.ofNullable(dbPlayers[args!![0] as Long]?.let(::withPersonalGear))
            "findSessionState" -> dbPlayers[args!![0] as Long]?.let(::playerSessionState)
            "findSessionByToken" -> dbPlayers.values.firstOrNull { it.sessionToken == args!![0] }?.let(::playerSessionState)
            "saveSession" -> {
                val id = args!![0] as Long
                dbPlayers[id] = dbPlayers.getValue(id).copy(
                    sessionToken = args[1] as String,
                    sessionExpiresAt = args[2] as java.time.Instant,
                    lastLogin = args[3] as java.time.ZonedDateTime,
                )
                1
            }
            "findBySessionToken" -> dbPlayers.values.find { it.sessionToken == args!![0] }?.let(::withPersonalGear)
            "findByUsernameIgnoreCase" -> dbPlayers.values.find {
                it.username.equals(args!![0] as String, ignoreCase = true)
            }?.let(::withPersonalGear)
            "existsByUsernameIgnoreCase" -> dbPlayers.values.any {
                it.username.equals(args!![0] as String, ignoreCase = true)
            }
            else -> error("$method is not stubbed")
        }
        }
    }

    protected fun movementLogRepo(): MovementLogRepository = stub(MovementLogRepository::class.java) { method, args ->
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
    protected fun itemRepo(): ItemRepository = stub(ItemRepository::class.java) { method, args ->
        when (method) {
            "findAll" -> listOf(
                Item(id = 1, name = "Кожаный жилет", type = "leather_vest", price = 100),
                Item(id = 2, name = "Меч", type = "sword", price = 150),
                Item(id = 3, name = "Зелье здоровья", type = "potion", price = 50),
                Item(id = 4, name = "Кольцо", type = "ring", price = 200),
                Item(id = 5, name = "Наставление о строении замков", type = "book_locks", price = 60),
                Item(id = 6, name = "Пуля для пистолета", type = GameItems.PISTOL_AMMO, price = 5),
                Item(id = 7, name = "Бинт", type = GameItems.BANDAGE, price = 20),
                Item(id = 8, name = "Кремнёвый пистолет", type = GameItems.PISTOL, price = 250),
                Item(id = 10, name = "Кухонный нож Н2", type = GameItems.KNIFE, price = 40),
                Item(id = 11, name = "Одноручный топор Т1", type = GameItems.AXE, price = 90),
                Item(id = 12, name = "Кинжал К3", type = GameItems.DAGGER, price = 120),
            )
            else -> error("$method is not stubbed: ${args?.contentToString()}")
        }
    }

    // Инвентарь в карте: save выдаёт id, deleteById удаляет, findByPlayerId фильтрует
    protected fun inventoryRepo(): InventoryRepository = stub(InventoryRepository::class.java) { method, args ->
        when (method) {
            "save" -> {
                val row = args!![0] as Inventory
                if (row.id == 0L) beforeInventoryInsert(row)
                val saved = if (row.id == 0L) row.copy(id = nextInvId.incrementAndGet()) else row
                dbInventory[saved.id] = saved
                saved
            }
            "deleteById" -> {
                val id = args!![0] as Long
                val row = dbInventory.values.firstOrNull { it.id == id }
                if (row != null && (blockedPlayerSaveId == null || row.playerId == blockedPlayerSaveId)) {
                    playerSaveEntered?.countDown()
                    blockPlayerSave?.await(15, TimeUnit.SECONDS)
                }
                dbInventory.remove(id)
                Unit
            }
            "updateWeaponState" -> {
                val id = args!![0] as Long
                val durability = args[1] as Int
                val loaded = args[2] as Boolean?
                val row = dbInventory[id] ?: return@stub 0
                dbInventory[id] = row.copy(durability = durability, loaded = loaded)
                1
            }
            "findByPlayerId" -> dbInventory.values.filter { it.playerId == args!![0] as Long }
            else -> error("$method is not stubbed: ${args?.contentToString()}")
        }
    }

    // Покупки с ключом повтора: сервер обязан помнить их даже после аварийной остановки
    protected fun purchaseRepo(): PurchaseRequestRepository = stub(PurchaseRequestRepository::class.java) { method, args ->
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
    protected inner class CommitProbe : PlatformTransactionManager {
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
    protected fun enterShop(id: Long) {
        approach(id, 0f, 0f, 36f)
        approach(id, GameItems.MERCHANT_X, 0f, 36f)
        approach(id, GameItems.MERCHANT_X, 0f, GameItems.MERCHANT_Z - 1.1f)
    }

    protected fun swordsman(level: Int): Long {
        var progress = game.shared.CharacterProgress.START
        for (strength in 2..9) progress = progress.raise(Attribute.STRENGTH, 10, strength)!!
        val account = createAccount()
        dbPlayers[account.id] = account.withProgress(progress.practice(Skill.ONE_HANDED, level * 4))
        joinAs(account.id)
        return account.id
    }

    protected fun beginWindup(me: Long) {
        walkIntoAttackRange(me)
        clock.addAndGet(100_000_000L)
        val frame = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        assertTrue(frame.entities.single { it.id == 1000L }.windup)
        assertTrue(frame.combat.none { it.kind == game.shared.CombatKind.HURT })
        clock.addAndGet(300_000_000L)
    }

    protected fun joinCampObserver(): Long {
        val account = createAccount()
        dbPlayers[account.id] = account.copy(x = -20f, z = -10f)
        joinAs(account.id)
        return account.id
    }

    protected fun walkIntoAttackRange(id: Long) {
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
            val faceYaw = kotlin.math.atan2(creep.x - x, -(creep.z - z)).toFloat()
            exchange(GameProtocol.poseRequest(id, x, Terrain.walkingHeight(x,z), z, faceYaw))
        }
        assertTrue(false) { "player did not enter creep attack range" }
    }

    /** То же, что [approach], но каждый POSE идёт с флагом приседа: так герой
     *  подкрадывается к врагу, не попадая в его поле зрения. */
    protected fun approachCrouching(id: Long, x: Float, z: Float, yaw: Float = 0f) {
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
    protected fun approach(id: Long, x: Float, y: Float, z: Float, yaw: Float = 0f, companionId: Long? = null) {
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

internal fun playerSessionState(p: Player) = game.server.repositories.SessionState(
    playerId = p.id, sessionToken = p.sessionToken, sessionExpiresAt = p.sessionExpiresAt,
    lastLogin = p.lastLogin, displayName = p.displayName, passwordHash = p.passwordHash,
)
