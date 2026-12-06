package game.server

import game.server.entities.Inventory
import game.server.entities.MovementLog
import game.server.repositories.InventoryRepository
import game.server.repositories.ItemRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.server.entities.Player
import game.shared.EntitySnapshot
import game.shared.GameItems
import game.shared.InventoryEntry
import game.shared.Leveling
import game.shared.PlayerSnapshot
import game.shared.ShopEntry
import game.shared.WorldSnapshot
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.ZonedDateTime
import kotlin.math.cos
import kotlin.math.sin

@Component
class GameWorld(
    private val playerRepo: PlayerRepository,
    private val movementLogRepo: MovementLogRepository,
    private val itemRepo: ItemRepository,
    private val inventoryRepo: InventoryRepository,
) {
    private val players = LinkedHashMap<Long, SimPlayer>()
    private val entities = LinkedHashMap<Long, SimEntity>()
    private var nextId = 1L
    private var nextEntityId = 1000L
    private var clock: () -> Long = System::nanoTime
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

    fun isJoined(playerId: Long): Boolean = players[playerId]?.let { sessionIsActive(it, clock()) } ?: false

    @Transactional
    fun login(username: String): Player? {
        val player = playerRepo.findByUsername(username) ?: return null
        player.lastLogin = java.time.ZonedDateTime.now()
        return playerRepo.save(player)
    }

    @Transactional
    fun register(username: String, passwordHash: String, displayName: String): Player? {
        if (playerRepo.existsByUsername(username)) return null
        val player = Player(
            username = username,
            passwordHash = passwordHash,
            displayName = displayName,
        )
        return playerRepo.save(player)
    }

    @Transactional
    fun join(playerId: Long): WorldSnapshot? {
        updateWorld()
        val dbPlayer = if (playerId == 0L) {
            // Быстрый вход без аккаунта. Username уникален всегда (в т.ч. после
            // рестарта на постоянной БД), поэтому строится из времени, а nextId
            // остаётся видимым номером displayName
            playerRepo.save(Player(
                username = "player_${System.nanoTime()}",
                passwordHash = "",
                displayName = "Player ${nextId++}",
            ))
        } else {
            // Сохраняем последнюю позу, если предыдущее окно закрылось без LEAVE.
            if (playerId in players) leave(playerId)
            playerRepo.findById(playerId).orElse(null) ?: return null
        }

        // Инвентарь игрока из базы; бонусы к характеристикам выводятся из его предметов
        val catalog = shopItems()
        val items = inventoryRepo.findByPlayerId(dbPlayer.id).mapNotNull { row ->
            catalog.find { it.id == row.itemId }?.let { SimItem(row.id, it.id, it.type) }
        }.toMutableList()
        // Прогресс (золото, опыт, уровень) загружается из БД; hp вне диапазона
        // (например, 0 — игрок вышел мёртвым) значит «лечимся полностью»
        val maxHp = maxHpFor(dbPlayer.level, items)
        val hp = dbPlayer.hp.takeIf { it in 1..maxHp } ?: maxHp
        val now = clock()
        val player = SimPlayer(
            id = dbPlayer.id,
            // Вход там, где игрок вышел; кто играет впервые — в начале координат,
            // там же клиент возрождает игрока после смерти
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
            isDead = false,
            respawnTimer = 0f,
            diedAt = 0L,
        )
        players[player.id] = player
        inventories[player.id] = items

        // Спавн крипов если их ещё нет
        if (entities.isEmpty()) {
            spawnCreeps()
        }

        return snapshot(player.id)
    }

    @Transactional
    fun move(playerId: Long, forward: Int, strafe: Int, turn: Int): WorldSnapshot? {
        updateWorld()
        val player = activePlayer(playerId) ?: return null
        val now = clock()
        val dt = ((now - player.updatedAt) / 1_000_000_000.0).toFloat().coerceIn(0f, MAX_DT)
        player.updatedAt = now
        player.yaw += turn * TURN_SPEED * dt
        val yaw = player.yaw
        player.x = (player.x + (sin(yaw) * forward + cos(yaw) * strafe) * SPEED * dt).coerceIn(-LIMIT, LIMIT)
        player.z = (player.z + (-cos(yaw) * forward + sin(yaw) * strafe) * SPEED * dt).coerceIn(-LIMIT, LIMIT)

        movementLogRepo.save(MovementLog(
            playerId = playerId,
            x = player.x, y = player.y, z = player.z, yaw = player.yaw
        ))

        return snapshot(playerId)
    }

    @Transactional
    fun setPose(playerId: Long, x: Float, y: Float, z: Float, yaw: Float): WorldSnapshot? {
        updateWorld()
        val player = activePlayer(playerId) ?: return null
        player.updatedAt = clock()
        player.x = x.coerceIn(-LIMIT, LIMIT)
        player.y = y.coerceIn(-LIMIT, LIMIT)
        player.z = z.coerceIn(-LIMIT, LIMIT)
        player.yaw = yaw

        movementLogRepo.save(MovementLog(
            playerId = playerId,
            x = player.x, y = player.y, z = player.z, yaw = player.yaw
        ))

        return snapshot(playerId)
    }

    @Transactional
    fun refresh(playerId: Long): WorldSnapshot? {
        updateWorld()
        activePlayer(playerId) ?: return null
        return snapshot(playerId)
    }

    @Transactional
    fun attack(playerId: Long, targetId: Long?): Boolean {
        updateWorld()
        val attacker = activePlayer(playerId) ?: return false
        if (attacker.isDead) return false

        if (targetId != null) {
            // Атака по сущности (крип)
            val target = entities[targetId] ?: return false
            if (target.isDead) return false

            // Проверка дистанции
            val dx = target.x - attacker.x
            val dy = target.y - attacker.y
            val dz = target.z - attacker.z
            val dist = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
            if (dist > ATTACK_RANGE) return false

            // Наносим урон
            hit(attacker, target)
        } else {
            // Атака по ближайшему крипу
            var closestId: Long? = null
            var closestDist = ATTACK_RANGE
            for (entity in entities.values) {
                if (entity.isDead) continue
                val dx = entity.x - attacker.x
                val dy = entity.y - attacker.y
                val dz = entity.z - attacker.z
                val dist = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
                if (dist < closestDist) {
                    closestDist = dist
                    closestId = entity.id
                }
            }
            if (closestId != null) {
                hit(attacker, entities[closestId]!!)
            }
        }
        return true
    }

    /** Исход сделки: новый снимок либо причина отказа — её текст увидит клиент. */
    sealed interface Outcome {
        data class Ok(val snapshot: WorldSnapshot) : Outcome
        data class Refused(val reason: String) : Outcome
    }

    /** Купить товар у торговца: золото списывается, предмет кладётся в инвентарь (и в базу). */
    @Transactional
    fun buy(playerId: Long, itemId: Long): Outcome {
        updateWorld()
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        val item = shopItems().find { it.id == itemId } ?: return Outcome.Refused("Unknown item")
        if (!GameItems.isNearMerchant(player.x, player.z)) return Outcome.Refused("Merchant is out of reach")
        if (player.gold < item.price) return Outcome.Refused("Not enough gold")

        val row = inventoryRepo.save(Inventory(playerId = playerId, itemId = item.id))
        inventories.getOrPut(playerId) { mutableListOf() } += SimItem(row.id, item.id, item.type)
        player.gold -= item.price
        updateMaxHp(player)
        saveProgress(player)
        return Outcome.Ok(snapshot(playerId))
    }

    /** Использовать расходник (зелье): строка инвентаря расходуется, эффект лечит клиент. */
    @Transactional
    fun use(playerId: Long, invId: Long): Outcome {
        updateWorld()
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        if (player.isDead) return Outcome.Refused("Player is dead")
        val item = inventories[playerId]?.find { it.id == invId } ?: return Outcome.Refused("No such item")
        if (!GameItems.isConsumable(item.type)) return Outcome.Refused("Item is not consumable")

        takeItem(playerId, invId)
        return Outcome.Ok(snapshot(playerId))
    }

    /** Продать предмет торговцу за половину цены. */
    @Transactional
    fun sell(playerId: Long, invId: Long): Outcome {
        updateWorld()
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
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
        updateWorld()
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

    /** Итог боя сообщает клиент (урон и награды считаются у него локально): сервер
     * хранит это, показывает остальным и пишет в базу. Уровень выводится из опыта. */
    @Transactional
    fun setState(playerId: Long, hp: Int, gold: Int, xp: Int): WorldSnapshot? {
        updateWorld()
        val player = activePlayer(playerId) ?: return null
        player.gold = gold.coerceAtLeast(0)
        player.xp = xp.coerceIn(0, Leveling.xpForLevel(Leveling.MAX_LEVEL))
        player.level = Leveling.levelForXp(player.xp)
        player.hp = hp.coerceAtLeast(0)
        updateMaxHp(player)
        if (player.hp <= 0) {
            if (!player.isDead) {
                player.isDead = true
                player.diedAt = clock()
                player.respawnTimer = Leveling.RESPAWN_SECONDS
            }
        } else {
            player.isDead = false
            player.respawnTimer = 0f
        }
        saveProgress(player)
        return snapshot(playerId)
    }

    /** Удар по крипу: урон зависит от уровня атакующего. Награды за убийство
     * начисляет клиент и сам сообщает итог командой STATE. */
    private fun hit(attacker: SimPlayer, target: SimEntity) {
        target.hp -= Leveling.attackDamage(attacker.level)
        if (target.hp <= 0) {
            // Крип умирает
            target.isDead = true
            target.diedAt = clock()
        }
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

    /** Мёртвые крипы возрождаются через [CREEP_RESPAWN_SECONDS] секунд с полным здоровьем. */
    private fun respawnCreeps() {
        val now = clock()
        for (entity in entities.values) {
            if (entity.isDead && now - entity.diedAt >= (CREEP_RESPAWN_SECONDS * 1_000_000_000L).toLong()) {
                entity.isDead = false
                entity.hp = entity.maxHp
                entity.diedAt = 0L
            }
        }
    }

    /** Мир без тика: крипы, возрождение игроков и лог движения обновляются лениво —
     * при каждом запросе клиента. */
    private fun updateWorld() {
        respawnCreeps()
        respawnPlayers()
        pruneMovementLogs()
    }

    private fun activePlayer(playerId: Long): SimPlayer? = players[playerId]?.also { it.lastSeenAt = clock() }

    private fun sessionIsActive(player: SimPlayer, now: Long): Boolean =
        now - player.lastSeenAt < SESSION_TIMEOUT_NANOS

    /** Мёртвый игрок возрождается через [Leveling.RESPAWN_SECONDS]: таймер считает сервер,
     * поэтому остальные игроки видят отсчёт. */
    private fun respawnPlayers() {
        val now = clock()
        for (player in players.values) {
            if (!player.isDead) continue
            val left = Leveling.RESPAWN_SECONDS - (now - player.diedAt) / 1_000_000_000.0
            if (left > 0.0) {
                player.respawnTimer = left.toFloat()
            } else {
                player.isDead = false
                player.hp = player.maxHp
                player.respawnTimer = 0f
            }
        }
    }

    /** Запись в лог движения идёт с каждой позой (до 20 в секунду на игрока), поэтому
     * в постоянной базе записи старше [LOG_RETENTION] удаляются — не чаще раза в час. */
    private fun pruneMovementLogs() {
        val now = clock()
        val last = lastLogPruneAt
        if (last != null && now - last < LOG_PRUNE_INTERVAL_NANOS) return
        lastLogPruneAt = now
        movementLogRepo.deleteByCreatedAtBefore(ZonedDateTime.now().minus(LOG_RETENTION))
    }

    @Transactional
    fun leave(playerId: Long): Boolean {
        val player = players.remove(playerId)
        inventories.remove(playerId)
        // Прогресс сохраняется и при выходе: hp мог измениться без убийств
        if (player != null) saveProgress(player)
        return true
    }

    internal fun setClockForTest(clock: () -> Long) {
        this.clock = clock
    }

    private fun spawnCreeps() {
        val creepPositions = listOf(
            Pair(5f, 5f), Pair(-5f, 5f), Pair(5f, -5f), Pair(-5f, -5f),
            Pair(0f, 8f), Pair(8f, 0f), Pair(-8f, 0f), Pair(0f, -8f),
        )
        for ((cx, cz) in creepPositions) {
            val entity = SimEntity(
                id = nextEntityId++,
                x = cx,
                y = 0f,
                z = cz,
                yaw = 0f,
                type = "creep",
                hp = CREEP_HP,
                maxHp = CREEP_HP,
                isDead = false,
                attackDamage = CREEP_ATTACK_DAMAGE,
                attackRange = CREEP_ATTACK_RANGE,
                attackDamagePerTick = CREEP_ATTACK_DAMAGE_PER_TICK,
                attackCooldown = 0f,
                lastUpdate = clock(),
                diedAt = 0L,
            )
            entities[entity.id] = entity
        }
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
            )
        },
        entities = entities.values.map { entity ->
            EntitySnapshot(
                id = entity.id,
                x = entity.x, y = entity.y, z = entity.z, yaw = entity.yaw,
                type = entity.type,
                hp = entity.hp, maxHp = entity.maxHp,
                isDead = entity.isDead,
            )
        },
        // Каталог лавки — всем, инвентарь — только тому, кто спросил
        shop = shopItems().map { ShopEntry(it.id, it.type, it.name, it.price) },
        inventory = inventories[selfId]?.map { InventoryEntry(it.id, it.itemId) } ?: emptyList(),
    )

    private class SimItem(val id: Long, val itemId: Long, val type: String)

    private class SimShopItem(val id: Long, val type: String, val name: String, val price: Int)

    private class SimPlayer(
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
    )

    private class SimEntity(
        val id: Long,
        var x: Float,
        var y: Float,
        var z: Float,
        var yaw: Float,
        val type: String,
        var hp: Int,
        val maxHp: Int,
        var isDead: Boolean,
        val attackDamage: Int,
        val attackRange: Float,
        val attackDamagePerTick: Int,
        var attackCooldown: Float,
        var lastUpdate: Long,
        var diedAt: Long,
    )

    private companion object {
        const val SPEED = 3f
        const val TURN_SPEED = 1.5f
        const val MAX_DT = 0.1f
        const val SESSION_TIMEOUT_NANOS = 30_000_000_000L
        // Карта на клиенте — пол от −30 до 30 (Chunk.createGround); дальше её края сервер не пускает
        const val LIMIT = 30f

        // Здоровье и урон игрока растут с уровнем — см. Leveling
        const val ATTACK_RANGE = 2.0f

        const val CREEP_HP = 80
        const val CREEP_ATTACK_DAMAGE = 8
        const val CREEP_ATTACK_RANGE = 1.5f
        const val CREEP_ATTACK_DAMAGE_PER_TICK = 5

        // Крип возрождается через 20 секунд после смерти
        const val CREEP_RESPAWN_SECONDS = 20f

        // Лог движения хранится сутки, уборка — не чаще раза в час
        const val LOG_PRUNE_INTERVAL_NANOS = 3_600_000_000_000L
        val LOG_RETENTION: Duration = Duration.ofDays(1)
    }
}
