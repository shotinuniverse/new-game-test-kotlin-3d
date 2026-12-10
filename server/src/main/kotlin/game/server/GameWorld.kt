package game.server

import game.server.auth.PasswordHash
import game.server.auth.newSessionToken
import game.server.entities.Inventory
import game.server.entities.MovementLog
import game.server.entities.Player
import game.server.repositories.InventoryRepository
import game.server.repositories.ItemRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.shared.ChestSnapshot
import game.shared.EntitySnapshot
import game.shared.GameItems
import game.shared.InventoryEntry
import game.shared.Leveling
import game.shared.PlayerSnapshot
import game.shared.ShopEntry
import game.shared.WorldSnapshot
import game.shared.WorldCollision
import game.shared.WorldRules
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.ZonedDateTime
import java.util.HexFormat
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.atan2
import kotlin.math.sqrt

@Component
class GameWorld(
    private val playerRepo: PlayerRepository,
    private val movementLogRepo: MovementLogRepository,
    private val itemRepo: ItemRepository,
    private val inventoryRepo: InventoryRepository,
) {
    private val lock = Any()
    private val players = LinkedHashMap<Long, SimPlayer>()
    private val sessionByPlayer = HashMap<Long, String>()
    private val random = SecureRandom()
    private val creep = SimCreep()
    private var chest = ChestSnapshot(
        1001L, WorldCollision.CHEST.x, WorldCollision.CHEST.y, WorldCollision.CHEST.z, isOpen = false,
    )
    private var nextId = 1L
    private var clock: () -> Long = System::nanoTime
    private var lastTickAt: Long? = null
    // Время последней уборки лога движения по clock(); null — уборки ещё не было
    private var lastLogPruneAt: Long? = null
    // Каталог лавки читается из базы один раз: товары не меняются, а снимок строится часто
    private var shopCache: List<SimShopItem>? = null
    // Инвентарь игрока в памяти — зеркало таблицы inventory, пока игрок в игре
    private val inventories = HashMap<Long, MutableList<SimItem>>()

    private fun shopItems(): List<SimShopItem> =
        shopCache ?: itemRepo.findAll()
            .map { SimShopItem(it.id, it.type, it.name, it.price) }
            .also { shopCache = it }

    /** Общий замок тика и HTTP-команд: мир не пишут два потока сразу. */
    fun <T> locked(block: () -> T): T = synchronized(lock) { block() }

    fun isJoined(playerId: Long): Boolean = players[playerId]?.let { sessionIsActive(it, clock()) } ?: false

    /** Пришедшая команда — признак, что игрок ещё на связи. Иначе тик снимет его до разбора. */
    fun noteActivity(token: String?, playerId: Long?) {
        if (playerId == null || !authorize(token, playerId)) return
        players[playerId]?.lastSeenAt = clock()
    }

    /** Команда подписана секретом сессии, которая сейчас держит этого игрока в мире. */
    fun authorize(token: String?, playerId: Long): Boolean {
        val expected = sessionByPlayer[playerId] ?: return false
        if (token == null) return false
        return sameSecret(expected, token)
    }

    /**
     * Команду от имени игрока, который в мире, присылает чужая сессия. Игрока, которого
     * в мире нет, это не касается: его команда дойдёт до правила игры и получит отказ
     * «неизвестный игрок» — по нему клиент понимает, что пора войти заново.
     */
    fun heldByOther(token: String?, playerId: Long): Boolean {
        val expected = sessionByPlayer[playerId] ?: return false
        return !sameSecret(expected, token)
    }

    @Transactional
    fun login(username: String, password: String): Player? {
        val player = playerRepo.findByUsernameIgnoreCase(username) ?: return null
        if (!PasswordHash.verify(password, player.passwordHash)) return null
        // Токен живёт в строке игрока: повторный вход не разрывает сохранённую сессию
        val token = player.sessionToken ?: newSessionToken()
        return playerRepo.save(player.copy(sessionToken = token, lastLogin = ZonedDateTime.now()))
    }

    @Transactional
    fun register(username: String, password: String, displayName: String): Player? {
        if (playerRepo.existsByUsernameIgnoreCase(username)) return null
        val player = Player(
            username = username,
            passwordHash = PasswordHash.hash(password),
            displayName = displayName,
            sessionToken = newSessionToken(),
        )
        return playerRepo.save(player)
    }

    sealed interface JoinResult {
        data class Ok(val snapshot: WorldSnapshot, val token: String) : JoinResult
        data object Unknown : JoinResult
        data object Unauthorized : JoinResult
        data object Conflict : JoinResult
    }

    @Transactional
    fun join(playerId: Long, token: String?): JoinResult {
        val dbPlayer = when {
            playerId != 0L -> {
                val stored = playerRepo.findById(playerId).orElse(null) ?: return JoinResult.Unknown
                if (!sameSecret(stored.sessionToken, token)) return JoinResult.Unauthorized
                if (isJoined(playerId)) return JoinResult.Conflict
                // Сохраняем последнюю позу, если предыдущее окно закрылось без LEAVE.
                if (playerId in players) leave(playerId)
                stored
            }
            // Токен однозначно указывает на строку игрока: так в мир входит аккаунт из
            // лаунчера и гость, чей секрет клиент сохранил. Неизвестный токен — отказ,
            // иначе чужой или отозванный секрет молча открывал бы нового гостя.
            token != null -> {
                val stored = playerRepo.findBySessionToken(token) ?: return JoinResult.Unauthorized
                if (isJoined(stored.id)) return JoinResult.Conflict
                if (stored.id in players) leave(stored.id)
                stored
            }
            // Быстрый вход без аккаунта. Username уникален всегда (в т.ч. после
            // рестарта на постоянной БД), поэтому строится из времени, а nextId
            // остаётся видимым номером displayName. Секрет сессии — единственное
            // доказательство, что следующее окно — то же самое.
            else -> playerRepo.save(Player(
                username = "player_${System.nanoTime()}",
                passwordHash = "",
                displayName = "Player ${nextId++}",
                sessionToken = newSessionToken(),
            ))
        }
        val session = dbPlayer.sessionToken ?: return JoinResult.Unauthorized

        // Инвентарь игрока из базы; бонусы к характеристикам выводятся из его предметов
        val catalog = shopItems()
        val items = inventoryRepo.findByPlayerId(dbPlayer.id).mapNotNull { row ->
            catalog.find { it.id == row.itemId }?.let { SimItem(row.id, it.id, it.type) }
        }.toMutableList()
        val maxHp = maxHpFor(dbPlayer.level, items)
        val hp = dbPlayer.hp.coerceIn(0, maxHp)
        val now = clock()
        val player = SimPlayer(
            id = dbPlayer.id,
            // Вход там, где игрок вышел; первый вход начинается в начале координат.
            x = stored(dbPlayer.x),
            y = stored(dbPlayer.y),
            z = stored(dbPlayer.z),
            yaw = dbPlayer.yaw.takeIf { it.isFinite() } ?: 0f,
            updatedAt = now,
            lastSeenAt = now,
            hp = hp,
            maxHp = maxHp,
            gold = dbPlayer.gold,
            xp = dbPlayer.xp,
            level = dbPlayer.level,
            isDead = hp == 0,
            respawnTimer = if (hp == 0) Leveling.RESPAWN_SECONDS else 0f,
            diedAt = now,
        )
        players[player.id] = player
        inventories[player.id] = items
        sessionByPlayer[player.id] = session

        return JoinResult.Ok(snapshot(player.id), session)
    }

    @Transactional
    fun move(playerId: Long, forward: Int, strafe: Int, turn: Int): WorldSnapshot? {
        val player = activePlayer(playerId) ?: return null
        if (player.isDead) return snapshot(playerId)
        val now = clock()
        val dt = ((now - player.updatedAt) / 1_000_000_000.0).toFloat().coerceIn(0f, MAX_DT)
        player.updatedAt = now
        player.yaw += turn * TURN_SPEED * dt
        val yaw = player.yaw
        val nx = (player.x + (sin(yaw) * forward + cos(yaw) * strafe) * SPEED * dt).coerceIn(-LIMIT, LIMIT)
        val nz = (player.z + (-cos(yaw) * forward + sin(yaw) * strafe) * SPEED * dt).coerceIn(-LIMIT, LIMIT)
        when {
            !WorldCollision.blocked(nx, player.y, nz) -> {
                player.x = nx
                player.z = nz
            }
            !WorldCollision.blocked(nx, player.y, player.z) -> player.x = nx
            !WorldCollision.blocked(player.x, player.y, nz) -> player.z = nz
        }

        movementLogRepo.save(MovementLog(
            playerId = playerId,
            x = player.x, y = player.y, z = player.z, yaw = player.yaw
        ))

        return snapshot(playerId)
    }

    @Transactional
    fun setPose(playerId: Long, x: Float, y: Float, z: Float, yaw: Float, respawnCount: Int?): WorldSnapshot? {
        val player = activePlayer(playerId) ?: return null
        if (player.isDead || (respawnCount ?: 0) != player.respawnCount) return snapshot(playerId)
        val now = clock()
        val elapsed = ((now - player.updatedAt) / 1_000_000_000.0).toFloat()
        player.updatedAt = now
        player.yaw = yaw
        val (nx, ny, nz) = WorldCollision.resolvePose(player.x, player.y, player.z, x, y, z, elapsed)
        player.x = nx
        player.y = ny
        player.z = nz

        movementLogRepo.save(MovementLog(
            playerId = playerId,
            x = player.x, y = player.y, z = player.z, yaw = player.yaw
        ))

        return snapshot(playerId)
    }

    fun refresh(playerId: Long): WorldSnapshot? {
        activePlayer(playerId) ?: return null
        return snapshot(playerId)
    }

    fun attack(playerId: Long, targetId: Long?): Boolean {
        val attacker = activePlayer(playerId) ?: return false
        if (attacker.isDead) return false

        if (targetId != null && targetId != CREEP_ID) return false
        if (creep.isDead || distanceTo(attacker, creep.x, 0f, creep.z) > ATTACK_RANGE * ATTACK_RANGE) {
            return targetId == null
        }
        val now = clock()
        if (attacker.lastAttackAt?.let { now - it < ATTACK_COOLDOWN_NANOS } == true) return true
        val damage = Leveling.attackDamage(attacker.level) + itemBonuses(attacker.id).damage
        val hp = (creep.hp - damage).coerceAtLeast(0)
        if (hp == 0) {
            reward(attacker, CREEP_GOLD_REWARD, CREEP_XP_REWARD)
            creep.diedAt = now
        }
        attacker.lastAttackAt = now
        creep.hp = hp
        return true
    }

    fun interact(playerId: Long, targetId: Long): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        if (player.isDead) return Outcome.Refused("Player is dead")
        if (targetId != chest.id) return Outcome.Refused("Unknown chest")
        val range = WorldRules.INTERACTION_RANGE
        if (distanceTo(player, chest.x, chest.y, chest.z) > range * range) {
            return Outcome.Refused("Chest is out of reach")
        }
        if (!chest.isOpen) {
            reward(player, CHEST_GOLD_REWARD, 0)
            chest = chest.copy(isOpen = true)
        }
        return Outcome.Ok(snapshot(playerId))
    }

    private fun distanceTo(player: SimPlayer, x: Float, y: Float, z: Float) =
        WorldRules.distanceSquared(x - player.x, y - player.y, z - player.z)

    private fun itemBonuses(playerId: Long) = GameItems.bonusOf(inventories[playerId].orEmpty().map { it.type })

    private fun reward(player: SimPlayer, gold: Int, xp: Int) {
        val updated = player.copy(
            gold = (player.gold.toLong() + gold).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            xp = (player.xp + xp).coerceAtMost(Leveling.xpForLevel(Leveling.MAX_LEVEL)),
        )
        val level = Leveling.levelForXp(updated.xp)
        if (level > updated.level) {
            updated.level = level
            updateMaxHp(updated)
            updated.hp = updated.maxHp
        }
        saveProgress(updated)
        player.gold = updated.gold
        player.xp = updated.xp
        player.level = updated.level
        player.maxHp = updated.maxHp
        player.hp = updated.hp
    }

    /** Исход сделки: новый снимок либо причина отказа — её текст увидит клиент. */
    sealed interface Outcome {
        data class Ok(val snapshot: WorldSnapshot) : Outcome
        data class Refused(val reason: String) : Outcome
    }

    /** Купить товар у торговца: золото списывается, предмет кладётся в инвентарь (и в базу). */
    @Transactional
    fun buy(playerId: Long, itemId: Long): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        if (player.isDead) return Outcome.Refused("Player is dead")
        val item = shopItems().find { it.id == itemId } ?: return Outcome.Refused("Unknown item")
        if (!GameItems.isNearMerchant(player.x, player.z)) return Outcome.Refused("Merchant is out of reach")
        if (player.gold < item.price) return Outcome.Refused("Not enough gold")

        val row = inventoryRepo.save(Inventory(playerId = playerId, itemId = item.id))
        inventories.getOrPut(playerId) { mutableListOf() } += SimItem(row.id, item.id, item.type)
        player.gold -= item.price
        val previousMaxHp = player.maxHp
        updateMaxHp(player)
        player.hp += player.maxHp - previousMaxHp
        saveProgress(player)
        return Outcome.Ok(snapshot(playerId))
    }

    /** Использовать расходник (зелье) и сохранить восстановленное здоровье. */
    @Transactional
    fun use(playerId: Long, invId: Long): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        if (player.isDead) return Outcome.Refused("Player is dead")
        val item = inventories[playerId]?.find { it.id == invId } ?: return Outcome.Refused("No such item")
        if (!GameItems.isConsumable(item.type)) return Outcome.Refused("Item is not consumable")

        takeItem(playerId, invId)
        player.hp += minOf(player.maxHp - player.hp, GameItems.statsOf(item.type).heal)
        saveProgress(player)
        return Outcome.Ok(snapshot(playerId))
    }

    /** Продать предмет торговцу за половину цены. */
    @Transactional
    fun sell(playerId: Long, invId: Long): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        if (player.isDead) return Outcome.Refused("Player is dead")
        if (!GameItems.isNearMerchant(player.x, player.z)) return Outcome.Refused("Merchant is out of reach")
        val item = takeItem(playerId, invId) ?: return Outcome.Refused("No such item")

        player.gold += GameItems.sellPrice(shopItems().find { it.id == item.itemId }?.price ?: 0)
        updateMaxHp(player)
        saveProgress(player)
        return Outcome.Ok(snapshot(playerId))
    }

    /** Выбросить предмет — без возврата золота. */
    @Transactional
    fun drop(playerId: Long, invId: Long): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        takeItem(playerId, invId) ?: return Outcome.Refused("No such item")

        updateMaxHp(player)
        saveProgress(player)
        return Outcome.Ok(snapshot(playerId))
    }

    /** Убирает предмет из инвентаря игрока (из базы и из памяти); null, если такого у него нет. */
    private fun takeItem(playerId: Long, invId: Long): SimItem? {
        val items = inventories[playerId] ?: return null
        val item = items.find { it.id == invId } ?: return null
        inventoryRepo.deleteById(invId)
        items.remove(item)
        return item
    }

    /** Максимальное здоровье уровня плюс бонусы от предметов игрока. */
    private fun maxHpFor(level: Int, items: List<SimItem>): Int =
        Leveling.maxHp(level) + GameItems.bonusOf(items.map { it.type }).hp

    /** Пересчитывает предел здоровья после изменения инвентаря и ограничивает текущее здоровье. */
    private fun updateMaxHp(player: SimPlayer) {
        player.maxHp = maxHpFor(player.level, inventories[player.id] ?: emptyList())
        if (player.hp > player.maxHp) player.hp = player.maxHp
    }

    /** Записывает прогресс игрока (золото, опыт, уровень, здоровье) и его последнее положение в БД. */
    private fun saveProgress(player: SimPlayer) {
        val dbPlayer = playerRepo.findById(player.id).orElse(null) ?: return
        playerRepo.save(dbPlayer.copy(
            gold = player.gold,
            xp = player.xp,
            level = player.level,
            hp = player.hp,
            x = player.x,
            y = player.y,
            z = player.z,
            yaw = player.yaw,
        ))
    }

    /** Сохранённая координата, если она конечна и в пределах карты; иначе начало координат. */
    private fun stored(value: Float, fallback: Float = 0f) =
        value.takeIf { it.isFinite() }?.coerceIn(-LIMIT, LIMIT) ?: fallback

    // Вызывается под [locked]: и с тика, и перед командой, чтобы догнать часы тестов.
    internal fun updateWorld() {
        val now = clock()
        dropExpired(now)
        respawnPlayers(now)
        updateCreep(now)
        pruneMovementLogs(now)
    }

    /** Молчащий игрок выходит из мира. Прогресс и секрет сессии в базе остаются. */
    private fun dropExpired(now: Long) {
        val stale = players.values.filter { now - it.lastSeenAt >= SESSION_TIMEOUT_NANOS }.map { it.id }
        for (id in stale) leave(id)
    }

    private fun updateCreep(now: Long) {
        val dt = lastTickAt?.let { ((now - it) / 1_000_000_000.0).toFloat().coerceIn(0f, MAX_DT) } ?: 0f
        lastTickAt = now
        if (creep.isDead) {
            if (now - creep.diedAt >= CREEP_RESPAWN_NANOS) {
                creep.hp = CREEP_HP
                creep.x = CREEP_SPAWN_X
                creep.z = CREEP_SPAWN_Z
                creep.yaw = 0f
                creep.lastAttackAt = null
            }
            return
        }
        if (dt == 0f) return

        val target = players.values.asSequence()
            .filter { !it.isDead && sessionIsActive(it, now) }
            .map { it to distanceTo(it, creep.x, 0f, creep.z) }
            .filter { (_, distance) -> distance <= CREEP_CHASE_RANGE * CREEP_CHASE_RANGE }
            .minByOrNull { (_, distance) -> distance }
        val (player, distance) = target ?: run {
            moveCreep(CREEP_SPAWN_X, CREEP_SPAWN_Z, CREEP_SPEED * dt)
            return
        }
        if (distance <= CREEP_ATTACK_RANGE * CREEP_ATTACK_RANGE) {
            if (creep.lastAttackAt?.let { now - it < CREEP_ATTACK_COOLDOWN_NANOS } != true) {
                damagePlayer(player, now)
                creep.lastAttackAt = now
            }
        } else {
            moveCreep(player.x, player.z, CREEP_SPEED * dt)
        }
    }

    private fun moveCreep(x: Float, z: Float, maxStep: Float) {
        val dx = x - creep.x
        val dz = z - creep.z
        val distance = sqrt(dx * dx + dz * dz)
        if (distance == 0f) return
        val fraction = minOf(1f, maxStep / distance)
        creep.x += dx * fraction
        creep.z += dz * fraction
        creep.yaw = atan2(dx, -dz)
    }

    private fun damagePlayer(player: SimPlayer, now: Long) {
        val damage = maxOf(1, CREEP_ATTACK_DAMAGE - itemBonuses(player.id).defense)
        val hp = (player.hp - damage).coerceAtLeast(0)
        saveProgress(player.copy(hp = hp))
        player.hp = hp
        if (hp == 0) {
            player.isDead = true
            player.diedAt = now
            player.respawnTimer = Leveling.RESPAWN_SECONDS
        }
    }

    private fun activePlayer(playerId: Long): SimPlayer? = players[playerId]?.also { it.lastSeenAt = clock() }

    private fun sessionIsActive(player: SimPlayer, now: Long): Boolean =
        now - player.lastSeenAt < SESSION_TIMEOUT_NANOS

    /** Мёртвый игрок возрождается через [Leveling.RESPAWN_SECONDS]: таймер считает сервер,
     * поэтому остальные игроки видят отсчёт. */
    private fun respawnPlayers(now: Long) {
        for (player in players.values) {
            if (!player.isDead) continue
            val left = Leveling.RESPAWN_SECONDS - (now - player.diedAt) / 1_000_000_000.0
            if (left > 0.0) {
                player.respawnTimer = left.toFloat()
            } else {
                saveProgress(player.copy(hp = player.maxHp, x = 0f, y = 0f, z = 0f))
                player.isDead = false
                player.hp = player.maxHp
                player.respawnTimer = 0f
                player.x = 0f
                player.y = 0f
                player.z = 0f
                player.updatedAt = now
                player.lastAttackAt = null
                player.respawnCount++
            }
        }
    }

    /** Запись в лог движения идёт с каждой позой (до 20 в секунду на игрока), поэтому
     * в постоянной базе записи старше [LOG_RETENTION] удаляются — не чаще раза в час. */
    private fun pruneMovementLogs(now: Long) {
        val last = lastLogPruneAt
        if (last != null && now - last < LOG_PRUNE_INTERVAL_NANOS) return
        movementLogRepo.deleteByCreatedAtBefore(ZonedDateTime.now().minus(LOG_RETENTION))
        lastLogPruneAt = now
    }

    @Transactional
    fun leave(playerId: Long): Boolean {
        val player = players.remove(playerId) ?: return false
        saveProgress(player)
        inventories.remove(playerId)
        sessionByPlayer.remove(playerId)
        return true
    }

    private fun newToken(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return HexFormat.of().formatHex(bytes)
    }

    private fun sameSecret(stored: String?, presented: String?): Boolean {
        if (stored == null || presented == null) return false
        return MessageDigest.isEqual(
            stored.toByteArray(StandardCharsets.UTF_8),
            presented.toByteArray(StandardCharsets.UTF_8),
        )
    }

    internal fun setClockForTest(clock: () -> Long) {
        this.clock = clock
    }

    internal fun snapshot(selfId: Long) = WorldSnapshot(
        selfId = selfId,
        players = players.values.map { player ->
            PlayerSnapshot(
                id = player.id,
                x = player.x, y = player.y, z = player.z, yaw = player.yaw,
                hp = player.hp, maxHp = player.maxHp,
                gold = player.gold, xp = player.xp, level = player.level,
                isDead = player.isDead, respawnTimer = player.respawnTimer,
                respawnCount = player.respawnCount,
            )
        },
        entities = listOf(EntitySnapshot(
            id = CREEP_ID,
            x = creep.x, y = 0f, z = creep.z, yaw = creep.yaw,
            type = WorldRules.CREEP_TYPE,
            hp = creep.hp, maxHp = CREEP_HP,
            isDead = creep.isDead,
        )),
        chests = listOf(chest),
        // Каталог лавки — всем, инвентарь — только тому, кто спросил
        shop = shopItems().map { ShopEntry(it.id, it.type, it.name, it.price) },
        inventory = inventories[selfId]?.map { InventoryEntry(it.id, it.itemId) } ?: emptyList(),
    )

    private class SimItem(val id: Long, val itemId: Long, val type: String)

    private class SimShopItem(val id: Long, val type: String, val name: String, val price: Int)

    private data class SimPlayer(
        val id: Long,
        var x: Float,
        var y: Float,
        var z: Float,
        var yaw: Float,
        var updatedAt: Long,
        var lastSeenAt: Long,
        var hp: Int,
        var maxHp: Int,
        var gold: Int,
        var xp: Int,
        var level: Int,
        var isDead: Boolean,
        var respawnTimer: Float,
        var diedAt: Long,
        var lastAttackAt: Long? = null,
        var respawnCount: Int = 0,
    )

    private class SimCreep {
        var x = CREEP_SPAWN_X
        var z = CREEP_SPAWN_Z
        var yaw = 0f
        var hp = CREEP_HP
        val isDead get() = hp == 0
        var lastAttackAt: Long? = null
        var diedAt = 0L
    }

    private companion object {
        const val SPEED = 3f
        const val TURN_SPEED = 1.5f
        const val MAX_DT = 0.1f
        const val SESSION_TIMEOUT_NANOS = 30_000_000_000L
        // Карта на клиенте — пол от −30 до 30 (Chunk.createGround); дальше её края сервер не пускает
        const val LIMIT = WorldCollision.MAP_LIMIT

        // Здоровье и урон игрока растут с уровнем — см. Leveling
        const val ATTACK_RANGE = 2.0f
        val ATTACK_COOLDOWN_NANOS = (WorldRules.ATTACK_COOLDOWN * 1_000_000_000L).toLong()

        const val CREEP_ID = 1000L
        const val CREEP_SPAWN_X = 8f
        const val CREEP_SPAWN_Z = 5f
        const val CREEP_SPEED = 2.5f
        const val CREEP_CHASE_RANGE = 8f
        const val CREEP_HP = 80
        const val CREEP_ATTACK_DAMAGE = 10
        const val CREEP_ATTACK_RANGE = 1.5f
        const val CREEP_ATTACK_COOLDOWN_NANOS = 1_000_000_000L
        const val CREEP_RESPAWN_NANOS = 20_000_000_000L
        const val CREEP_GOLD_REWARD = 15
        const val CREEP_XP_REWARD = 25
        const val CHEST_GOLD_REWARD = 50

        // Лог движения хранится сутки, уборка — не чаще раза в час
        const val LOG_PRUNE_INTERVAL_NANOS = 3_600_000_000_000L
        val LOG_RETENTION: Duration = Duration.ofDays(1)
    }
}
