package game.server

import game.server.auth.PasswordHash
import game.server.auth.newSessionToken
import game.server.cache.CachedSession
import game.server.cache.CachedShopItem
import game.server.cache.GameCache
import game.server.entities.Inventory
import game.server.entities.Player
import game.server.entities.PurchaseRequest
import game.server.entities.PurchaseRequestKey
import game.server.repositories.InventoryRepository
import game.server.repositories.ItemRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.server.repositories.PurchaseRequestRepository
import game.server.repositories.WorldObjectRepository
import game.shared.ChestSnapshot
import game.shared.EntitySnapshot
import game.shared.HorseRules
import game.shared.HorseSnapshot
import game.shared.HorseSpawn
import game.shared.GameItems
import game.shared.InventoryEntry
import game.shared.Leveling
import game.shared.PlayerSnapshot
import game.shared.ShopEntry
import game.shared.WorldSnapshot
import game.shared.AdventureState
import game.shared.CombatEvent
import game.shared.CombatKind
import game.shared.QuestTarget
import game.shared.QuestType
import game.shared.Attribute
import game.shared.CharacterProgress
import game.server.entities.toProgress
import game.server.entities.withProgress
import game.shared.SkillBook
import game.shared.SwordGuard
import game.shared.Skill
import game.shared.Terrain
import game.shared.WorldCollision
import game.shared.Wardrobe
import game.shared.CreepNavigation
import game.shared.Laboratory
import game.shared.BellQuest
import game.shared.QuestInteraction
import game.shared.CreepCamp
import game.shared.WorldRules
import game.shared.CombatRules
import game.shared.AdventureRules
import game.shared.StaminaRules
import game.shared.CombatStance
import game.shared.StanceRules
import game.shared.Weapon
import game.shared.Flintlock
import game.shared.WoundKind
import game.shared.WoundRules
import game.shared.Wounds
import game.shared.Durability
import game.shared.StealthRules
import game.shared.ShotPoint
import game.shared.ShotTarget
import game.shared.BanditArms
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.ZonedDateTime
import java.util.HexFormat
import java.util.concurrent.atomic.AtomicBoolean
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
    private val purchaseRepo: PurchaseRequestRepository,
    private val objectRepo: WorldObjectRepository,
    transactionTemplate: TransactionTemplate? = null,
    transactionManager: PlatformTransactionManager? = null,
    private val cache: GameCache? = null,
) {
    // Spring Boot не создаёт бин TransactionTemplate: в бою шаблон собирается из менеджера,
    // иначе flush писал бы каждую строку своей транзакцией репозитория.
    private val transactions = transactionTemplate ?: transactionManager?.let { TransactionTemplate(it) }
    private val lock = Any()
    // Игроки с одинаковым индексом делят замок записи, остальные сохраняются независимо.
    private val persistOwnerLocks = Array(256) { Any() }
    private val purchaseRequestLocks = Array(256) { Any() }
    private val persistSignal = java.lang.Object()
    private val persistWriterRunning = AtomicBoolean(false)
    private var persistThread: Thread? = null
    @Volatile private var persistRequested = false
    @Volatile private var persistBusy = false
    @Volatile private var lastPersistError: Exception? = null
    private val players = LinkedHashMap<Long, SimPlayer>()
    private val sessionByPlayer = HashMap<Long, String>()
    private val random = SecureRandom()
    // Отдельный бросок для исхода выстрела: тесты могут сделать его воспроизводимым.
    private var fireRoll: () -> Float = { random.nextFloat() }
    private var woundChanceRoll: () -> Float = { random.nextFloat() }
    private var woundKindRoll: () -> Float = { random.nextFloat() }
    private var bleedChanceRoll: () -> Float = { random.nextFloat() }
    private var bleedKindRoll: () -> Float = { random.nextFloat() }
    private var worsenRoll: () -> Float = { random.nextFloat() }
    private var swordHitRoll: () -> Float = { random.nextFloat() }
    private val creeps = (CreepCamp.slots + Flintlock.bandit).map(::SimCreep)
    private val horses: LinkedHashMap<Long, SimHorse> =
        HorseRules.spawns.associateTo(linkedMapOf()) { it.id to SimHorse(it) }
    private class WatchGuard(val id: Long, val homeX: Float) {
        val navigation = CreepNavigation()
        var x = homeX
        var z = 30f
        var yaw = 0f
        var target = 0L
        var warnings = 0
        var nextWarning = 0L
        var hostile = false
        var nextAttack = 0L
        var strikeAt: Long? = null
        var attackEndsAt = 0L
        var weaponReadyAt = 0L
        var missingSince: Long? = null
    }
    private val watch = listOf(WatchGuard(2100,-4f),WatchGuard(2101,4f))
    private val townResidents = TownResidents()
    private val bullets = mutableListOf<FlyingShot>()
    private var nextCombatEvent = 0L
    private var chestOpen: Boolean? = null
    private var creepsLoaded = false
    private val pendingCreeps = mutableMapOf<Long, Pair<Long, game.server.repositories.CreepState>>()
    private val dirtyPositions = mutableSetOf<Long>()
    private val dirtyProgress = mutableSetOf<Long>()
    private val departed = mutableListOf<SimPlayer>()
    private val pendingInventoryInserts = mutableListOf<Pair<Long, SimItem>>()
    private val pendingInventoryDeletes = mutableListOf<Pair<Long, Long>>()
    private val pendingInventoryUpdates = LinkedHashMap<Long, InventoryUpdate>()
    // Отрицательные id живут только до первой успешной записи: ноль столкнул бы две покупки
    // и дал бы finishReloads списать патрон, который writePersistJob потом не удалит.
    private var nextTempInvId = -1L
    private val pendingPurchases = mutableListOf<PurchaseRequest>()
    private val uncommittedPurchases = HashSet<PurchaseRequestKey>()
    private val committedPurchases = LinkedHashSet<PurchaseRequestKey>()
    private var pendingChestOwner: Long? = null
    private var positionCheckpointDue = false
    private var logPruneBefore: ZonedDateTime? = null
    private var lastPositionSaveAt: Long? = null
    private val chest = ChestSnapshot(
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

    private fun loadShopCatalog(): List<SimShopItem> =
        cache?.shopCatalog()?.map { SimShopItem(it.id, it.type, it.name, it.price) }
            ?: itemRepo.findAll()
                .map { SimShopItem(it.id, it.type, it.name, it.price) }
                .also { loaded ->
                    cache?.putShopCatalog(loaded.map { CachedShopItem(it.id, it.type, it.name, it.price) })
                }

    private fun shopItems(): List<SimShopItem> =
        shopCache ?: loadShopCatalog().also { shopCache = it }

    /** Каталог лавки и сундук читаются до замка мира: снимок и вход не ждут базу внутри симуляции. */
    fun preloadPersistent() {
        val storedCreeps = if (!creepsLoaded) objectRepo.creeps().orEmpty() else emptyList()
        val catalog = shopCache ?: loadShopCatalog()
        val storedChest = chestOpen ?: objectRepo.isOpen(chest.id)
        synchronized(lock) {
            if (!creepsLoaded) {
                for (saved in storedCreeps) creeps.find { it.slot.id == saved.id }?.let { c ->
                    c.hp = saved.hp.coerceIn(0,c.maxHp)
                    c.x = saved.x
                    c.z = saved.z
                    c.yaw = saved.yaw
                    c.lootGold = saved.lootGold
                    c.looted = saved.looted
                    c.revision = saved.revision
                    c.respawnAt = saved.respawnAt
                    if (c.isDead) c.diedAt = clock() - CREEP_RESPAWN_NANOS +
                        ((saved.respawnAt-System.currentTimeMillis()).coerceAtLeast(0)*1_000_000)
                }
                creepsLoaded = true
            }
            if (shopCache == null) shopCache = catalog
            if (chestOpen == null) chestOpen = storedChest
        }
    }

    /** Повторы одного ключа проходят проверку БД и применение последовательно. */
    internal fun <T> withPurchaseReplay(playerId: Long, requestKey: String, apply: (Boolean) -> T): T {
        val key = PurchaseRequestKey(playerId, requestKey)
        val requestLock = purchaseRequestLocks[Math.floorMod(key.hashCode(), purchaseRequestLocks.size)]
        return synchronized(requestLock) { apply(purchaseRecorded(key)) }
    }

    private fun purchaseRecorded(key: PurchaseRequestKey): Boolean {
        if (locked { key in uncommittedPurchases || key in committedPurchases }) return true
        return purchaseRepo.existsById(key)
    }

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
        val saved = playerRepo.save(player.copy(sessionToken = token, lastLogin = ZonedDateTime.now()))
        rememberSession(saved)
        return saved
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
        val saved = playerRepo.save(player)
        rememberSession(saved)
        return saved
    }

    private fun rememberSession(player: Player) {
        val token = player.sessionToken ?: return
        cache?.putSession(token, CachedSession(player.id, player.displayName))
    }

    sealed interface JoinResult {
        data class Ok(val snapshot: WorldSnapshot, val token: String) : JoinResult
        data object Unknown : JoinResult
        data object Unauthorized : JoinResult
        data object Conflict : JoinResult
    }

    fun join(playerId: Long, token: String?): JoinResult {
        preloadPersistent()
        val loaded = loadJoiningPlayer(playerId, token)
        if (loaded !is JoinLoad.Ready) {
            return if (loaded is JoinLoad.Unknown) JoinResult.Unknown else JoinResult.Unauthorized
        }
        val dbPlayer = loaded.player
        val session = dbPlayer.sessionToken ?: return JoinResult.Unauthorized

        // Инвентарь игрока из базы; бонусы к характеристикам выводятся из его предметов
        val catalog = shopItems()
        val items = inventoryRepo.findByPlayerId(dbPlayer.id).mapNotNull { row ->
            catalog.find { it.id == row.itemId }?.let {
                SimItem(row.id, it.id, it.type, Durability.clamp(row.durability))
            }
        }.toMutableList()
        return locked { attachJoined(dbPlayer, session, items) }
    }

    private sealed interface JoinLoad {
        data class Ready(val player: Player) : JoinLoad
        data object Unknown : JoinLoad
        data object Unauthorized : JoinLoad
    }

    private fun loadJoiningPlayer(playerId: Long, token: String?): JoinLoad = when {
        playerId != 0L -> {
            val stored = playerRepo.findById(playerId).orElse(null) ?: return JoinLoad.Unknown
            if (!sameSecret(stored.sessionToken, token)) JoinLoad.Unauthorized else JoinLoad.Ready(stored)
        }
        // Токен однозначно указывает на строку игрока: так в мир входит аккаунт из
        // лаунчера и гость, чей секрет клиент сохранил. Неизвестный токен — отказ,
        // иначе чужой или отозванный секрет молча открывал бы нового гостя.
        token != null -> loadPlayerByToken(token)?.let { JoinLoad.Ready(it) } ?: JoinLoad.Unauthorized
        // Быстрый вход без аккаунта. Username уникален всегда (в т.ч. после
        // рестарта на постоянной БД), поэтому строится из времени, а nextId
        // остаётся видимым номером displayName. Секрет сессии — единственное
        // доказательство, что следующее окно — то же самое.
        else -> {
            val displayName = locked { "Player ${nextId++}" }
            val guest = playerRepo.save(Player(
                username = "player_${System.nanoTime()}",
                passwordHash = "",
                displayName = displayName,
                sessionToken = newSessionToken(),
            ))
            rememberSession(guest)
            JoinLoad.Ready(guest)
        }
    }

    private fun loadPlayerByToken(token: String): Player? {
        val cached = cache?.sessionByToken(token)
        if (cached != null) {
            val stored = playerRepo.findById(cached.playerId).orElse(null)
            if (stored != null && sameSecret(stored.sessionToken, token)) return stored
            cache.removeSession(token)
            return null
        }
        val stored = playerRepo.findBySessionToken(token) ?: return null
        cache?.putSession(token, CachedSession(stored.id, stored.displayName))
        return stored
    }

    private fun attachJoined(dbPlayer: Player, session: String, items: MutableList<SimItem>): JoinResult {
        if (isJoined(dbPlayer.id)) return JoinResult.Conflict
        // Сохраняем последнюю позу, если предыдущее окно закрылось без LEAVE.
        if (dbPlayer.id in players) leave(dbPlayer.id)
        val maxHp = maxHpFor(dbPlayer.level, items)
        val hp = dbPlayer.hp.coerceIn(0, maxHp)
        val now = clock()
        // Characters saved before the town was built may now be inside a house.
        val savedX = stored(dbPlayer.x)
        val savedZ = stored(dbPlayer.z)
        val insideTown = kotlin.math.abs(savedX) < 18f && savedZ in 21f..54f
        val relocate = insideTown && WorldCollision.blocked(savedX,stored(dbPlayer.y),savedZ)
        val spawnX = if (relocate) 0f else savedX
        val spawnZ = if (relocate) 36f else savedZ
        val player = SimPlayer(
            id = dbPlayer.id,
            // Вход там, где игрок вышел; первый вход начинается в начале координат.
            x = spawnX,
            y = if (relocate) 0f else maxOf(stored(dbPlayer.y), Terrain.walkingHeight(spawnX,spawnZ)),
            z = spawnZ,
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
            laboratory = dbPlayer.laboratory,
            bellQuest = dbPlayer.bellQuest,
            adventure = AdventureState(dbPlayer.questStep, dbPlayer.questCount),
            progress = dbPlayer.toProgress(),
            wardrobe = Wardrobe(dbPlayer.wardrobe),
            pistolLoaded = dbPlayer.pistolLoaded,
            staminaAt = now,
            lastMovedAt = now - IDLE_AFTER_NANOS,
            wounds = if (hp == 0) Wounds.NONE else Wounds(
                dbPlayer.legWound.coerceAtLeast(0f),
                dbPlayer.armWound.coerceAtLeast(0f),
                dbPlayer.legBleed.coerceAtLeast(0f),
                dbPlayer.armBleed.coerceAtLeast(0f),
                dbPlayer.legBleedRate.coerceAtLeast(0f),
                dbPlayer.armBleedRate.coerceAtLeast(0f),
            ),
            woundsAt = now,
            swordDurability = Durability.clamp(dbPlayer.swordDurability),
            pistolDurability = Durability.clamp(dbPlayer.pistolDurability),
        )
        players[player.id] = player
        inventories[player.id] = items
        sessionByPlayer[player.id] = session
        if (hp == 0) saveProgress(player)
        return JoinResult.Ok(snapshot(player.id), session)
    }

    fun move(playerId: Long, forward: Int, strafe: Int, turn: Int): WorldSnapshot? {
        val player = activePlayer(playerId) ?: return null
        val now = clock()
        player.wasSprinting = false
        updateStamina(player, now)
        if (player.isDead) return snapshot(playerId)
        val dt = player.consumeMovementTime(now)
        val yaw = player.yaw + turn * TURN_SPEED * dt
        val length = kotlin.math.hypot(forward.toFloat(), strafe.toFloat()).coerceAtLeast(1f)
        val step = WorldCollision.WALK_SPEED * WoundRules.speedFactor(player.wounds) * dt / length
        val nx = player.x + (sin(yaw) * forward + cos(yaw) * strafe) * step
        val nz = player.z + (-cos(yaw) * forward + sin(yaw) * strafe) * step
        val grounded = player.y <= Terrain.walkingHeight(player.x, player.z) + 0.02f
        fun walk(x: Float, z: Float): Triple<Float, Float, Float> {
            val ground = Terrain.walkingHeight(x.coerceIn(-LIMIT, LIMIT), z.coerceIn(-LIMIT, LIMIT))
            val y = if (grounded) ground else maxOf(player.y, ground)
            return WorldCollision.resolvePose(player.x, player.y, player.z, x, y, z, dt)
        }
        var next = walk(nx, nz)
        // Slide along a wall only when the diagonal step cannot advance.
        if (next.first == player.x && next.third == player.z && nx != player.x && nz != player.z) {
            next = walk(nx, player.z)
            if (next.first == player.x) next = walk(player.x, nz)
        }
        val moved = next.first != player.x || next.third != player.z
        updatePosition(player, next.first, next.second, next.third, yaw)
        if (moved) player.lastMovedAt = now

        return snapshot(playerId)
    }

    fun setPose(
        playerId: Long, x: Float, y: Float, z: Float, yaw: Float, respawnCount: Int?,
        blocking: Boolean = false, sprinting: Boolean = false, crouching: Boolean = false,
        galloping: Boolean = false,
    ): WorldSnapshot? {
        val player = activePlayer(playerId) ?: return null
        val now = clock()
        updateStamina(player, now)
        if (player.isDead || (respawnCount ?: 0) != player.respawnCount) return snapshot(playerId)
        val mounted = player.ridingHorseId != 0L && horses[player.ridingHorseId]?.riderId == player.id
        if (!mounted) {
            player.ridingHorseId = 0L
            player.galloping = false
        }
        // Присед — намерение игрока, как блок и бег: сервер лишь хранит его для
        // обнаружения врагами и раздаёт остальным в снимке. В седле не приседают.
        player.crouching = crouching && !mounted
        if (!player.blocking(now)) player.guard.update(false, now)
        // Во время уклонения нельзя поднять блок: сначала нужно закончить манёвр.
        val wantsBlock = blocking && !player.dodging(now) && !mounted
        // Поднятый блок отменяет ещё не разрешённый удар текущего взмаха.
        if (wantsBlock) cancelSwordSwing(player)
        player.guardAt = if (wantsBlock && CombatRules.canBlock(player.progress) && player.weapon == Weapon.SWORD &&
            !Durability.isBroken(player.swordDurability) && now >= player.weaponReadyAt) now else null
        player.guard.update(player.guardAt != null, now)
        val elapsed = player.consumeMovementTime(now)
        val fromX = player.x
        val fromZ = player.z
        player.galloping = galloping && mounted
        val (nx, ny, nz) = WorldCollision.resolvePose(
            player.x, player.y, player.z, x, y, z, elapsed, player.poseBudget,
            if (mounted) HorseRules.maxHorizontalSpeed(player.galloping)
            else WoundRules.maxHorizontalSpeed(player.wounds),
        )
        updatePosition(player, nx, ny, nz, yaw)
        val moved = kotlin.math.hypot(nx - fromX, nz - fromZ)
        if (moved > 0.0005f) player.lastMovedAt = now
        if (mounted) {
            syncMountedHorse(player)
            player.wasSprinting = false
            return snapshot(playerId)
        }
        // Бег клиент объявляет флагом SPRINT в POSE. Если он уже остановился из-за нуля,
        // запоздавший POSE без флага всё равно должен списать последний быстрый отрезок:
        // иначе сервер оставит 1–2 силы и не включит одышку.
        val fastStep = elapsed > 0f && moved > 0f && !player.dodging(now) &&
            moved / elapsed > (WorldCollision.WALK_SPEED + StaminaRules.SPRINT_SPEED_THRESHOLD) *
                WoundRules.speedFactor(player.wounds)
        val missedSprint = StaminaRules.SPRINT_DRAIN_PER_SECOND * elapsed
        if (!player.exhausted && fastStep &&
            (sprinting || player.wasSprinting && player.stamina <= missedSprint)
        ) {
            drainSprint(player, elapsed, now)
        }
        player.wasSprinting = sprinting && !player.exhausted

        return snapshot(playerId)
    }

    /**
     * Посадка в седло и спешивание. Лошадь свободна, пока на ней никто не едет;
     * сервер проверяет расстояние и занятость, а при спешивании сам выбирает
     * свободное место сбоку, чтобы всадник не оказался внутри ограды или стены.
     */
    fun ride(playerId: Long, horseId: Long): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Игрок не найден")
        val now = clock()
        if (player.isDead) return Outcome.Refused("Дождитесь возрождения")
        if (horseId == 0L) {
            if (player.ridingHorseId == 0L) return Outcome.Ok(snapshot(playerId))
            val horse = horses[player.ridingHorseId] ?: return Outcome.Ok(snapshot(playerId))
            val (x, y, z) = HorseRules.dismountPoint(horse.x, horse.z, horse.yaw)
            releaseHorse(player)
            updatePosition(player, x, y, z, horse.yaw)
            return Outcome.Ok(snapshot(playerId))
        }
        val horse = horses[horseId] ?: return Outcome.Refused("Лошадь не найдена")
        if (player.ridingHorseId == horseId) return Outcome.Ok(snapshot(playerId))
        if (player.ridingHorseId != 0L) return Outcome.Refused("Сначала спешьтесь")
        if (horse.riderId != 0L) return Outcome.Refused("Лошадь уже занята")
        val dy = Terrain.walkingHeight(horse.x, horse.z) - player.y
        if (!HorseRules.inMountReach(horse.x - player.x, dy, horse.z - player.z)) {
            return Outcome.Refused("Подойдите ближе к лошади")
        }
        cancelSwordSwing(player)
        player.guardAt = null
        player.guard.update(false, now)
        player.crouching = false
        player.galloping = false
        player.ridingHorseId = horseId
        horse.riderId = playerId
        horse.galloping = false
        // Всадник садится там, где стоит лошадь: она не проскакивает сквозь ограду к нему.
        updatePosition(player, horse.x, Terrain.walkingHeight(horse.x, horse.z), horse.z, player.yaw)
        horse.yaw = player.yaw
        return Outcome.Ok(snapshot(playerId))
    }

    private fun syncMountedHorse(player: SimPlayer) {
        val horse = horses[player.ridingHorseId] ?: return
        if (horse.riderId != player.id) return
        horse.x = player.x
        horse.z = player.z
        horse.yaw = player.yaw
        horse.galloping = player.galloping && !player.isDead
    }

    private fun releaseHorse(player: SimPlayer) {
        horses[player.ridingHorseId]?.let { if (it.riderId == player.id) {
            it.riderId = 0L
            it.galloping = false
        } }
        player.ridingHorseId = 0L
        player.galloping = false
    }

    /**
     * Уклонение исполняет сервер: он проверяет опору, блок, перезарядку, замах,
     * готовность оружия, свой откат и остаток выносливости. Направление берётся
     * из осей, которые клиент держал в момент нажатия, и его последнего yaw.
     * Отказ не тратит силы и не увеличивает серию — клиент сверит снимок и откатит прогноз.
     */
    fun dodge(playerId: Long, respawnCount: Int, forward: Int, strafe: Int): WorldSnapshot? {
        val player = activePlayer(playerId) ?: return null
        val now = clock()
        player.wasSprinting = false
        updateStamina(player, now)
        if (player.isDead || respawnCount != player.respawnCount) return snapshot(playerId)
        if (player.ridingHorseId != 0L) return snapshot(playerId)
        if (player.blocking(now) || player.reloadAt != null || player.dodging(now)) return snapshot(playerId)
        if (now < player.weaponReadyAt) return snapshot(playerId)
        val swingAge = player.lastSwingAt?.let { now - it }
        if (swingAge != null && swingAge < ATTACK_COOLDOWN_NANOS - DODGE_NETWORK_ALLOWANCE_NANOS) return snapshot(playerId)
        if (now + DODGE_NETWORK_ALLOWANCE_NANOS < player.dodgeReadyAt) return snapshot(playerId)
        if (!WorldCollision.grounded(player.x, player.y, player.z, DODGE_GROUND_TOLERANCE)) return snapshot(playerId)
        if (!StaminaRules.canDodge(player.stamina, player.exhausted)) return snapshot(playerId)

        val back = if (forward == 0 && strafe == 0) -1 else forward
        val length = kotlin.math.hypot(back.toFloat(), strafe.toFloat()).coerceAtLeast(1f)
        player.dodgeDirX = (sin(player.yaw) * back - cos(player.yaw) * strafe) / length
        player.dodgeDirZ = (-cos(player.yaw) * back - sin(player.yaw) * strafe) / length
        player.dodgeSerial++
        player.dodgeStartedAt = now
        player.dodgeReadyAt = now + StaminaRules.nanos(StaminaRules.DODGE_COOLDOWN_SECONDS)
        player.stamina = (player.stamina - StaminaRules.DODGE_COST).coerceAtLeast(0f)
        player.exhausted = StaminaRules.exhaustionState(player.stamina, player.exhausted)
        player.recoveryReadyAt = maxOf(
            player.recoveryReadyAt, now + StaminaRules.nanos(StaminaRules.RECOVERY_DELAY_SECONDS),
        )
        // Уклонение отменяет стойку и незавершённую связку, как и на клиенте.
        player.guardAt = null
        player.guard.update(false, now)
        cancelSwordSwing(player)
        return snapshot(playerId)
    }

    /**
     * Смена боевой стойки. Стоит выносливости и имеет короткий откат, но намеренно
     * не трогает замах, восстановление удара, перезарядку и оружие: стойка не может
     * служить способом сбросить чужое состояние или вернуть потраченные силы.
     */
    fun setStance(playerId: Long, respawnCount: Int, stance: CombatStance): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Игрок не найден")
        val now = clock()
        updateStamina(player, now)
        if (player.isDead) return Outcome.Refused("Дождитесь возрождения")
        if (respawnCount != player.respawnCount) return Outcome.Refused("Устаревшая жизнь персонажа")
        if (stance == player.stance) return Outcome.Ok(snapshot(playerId))
        if (!StanceRules.canSwitch(player.stamina, player.exhausted, now, player.stanceReadyAt))
            return Outcome.Refused("На смену стойки пока не хватает сил")
        player.stamina = (player.stamina - StanceRules.SWITCH_COST).coerceAtLeast(0f)
        player.exhausted = StaminaRules.exhaustionState(player.stamina, player.exhausted)
        // Только продлеваем задержку восстановления, никогда не сокращаем её.
        player.recoveryReadyAt = maxOf(
            player.recoveryReadyAt, now + StaminaRules.nanos(StaminaRules.RECOVERY_DELAY_SECONDS),
        )
        player.stance = stance
        player.stanceReadyAt = StanceRules.readyAt(now)
        return Outcome.Ok(snapshot(playerId))
    }

    /** Ранения и кровь тикают по часам сервера, пока герой в мире. Срок пишется при смене целой секунды. */
    private fun updateWounds(player: SimPlayer, now: Long) {
        val from = player.woundsAt
        if (now <= from) return
        player.woundsAt = now
        if (!player.wounds.afflicted) return
        val dt = ((now - from) / 1_000_000_000.0).toFloat().coerceAtLeast(0f)
        val before = player.wounds
        player.wounds = WoundRules.tick(before, dt, player.progress)
        var hpLost = 0
        if (!player.isDead && before.bleeding) {
            val drained = WoundRules.drain(before, dt, player.bleedCarry)
            hpLost = minOf(player.hp, drained.first)
            player.bleedCarry = drained.second
            if (hpLost > 0) {
                player.hp -= hpLost
                record(player, CombatKind.HURT, hpLost)
            }
        }
        val expired = before.afflicted && !player.wounds.afflicted
        if (expired || hpLost > 0 ||
            before.legSeconds.toInt() != player.wounds.legSeconds.toInt() ||
            before.armSeconds.toInt() != player.wounds.armSeconds.toInt() ||
            before.legBleedSeconds.toInt() != player.wounds.legBleedSeconds.toInt() ||
            before.armBleedSeconds.toInt() != player.wounds.armBleedSeconds.toInt()
        ) saveProgress(player)
        if (player.hp == 0 && !player.isDead) markDead(player, now)
    }

    /** Восстановление и одышка идут по часам сервера, пока игрок в мире. */
    private fun updateStamina(player: SimPlayer, now: Long) {
        player.exhausted = StaminaRules.exhaustionState(player.stamina, player.exhausted)
        val from = player.staminaAt
        if (now <= from) return
        player.staminaAt = now
        if (player.isDead) return
        var cursor = from
        while (cursor < now) {
            val dodgeEnd = player.dodgeStartedAt?.let { it + StaminaRules.nanos(StaminaRules.DODGE_SECONDS) }
            if (dodgeEnd != null && cursor < dodgeEnd) {
                // В самом уклонении силы не тратятся на бег и не восстанавливаются.
                cursor = minOf(now, dodgeEnd)
                continue
            }
            if (cursor < player.recoveryReadyAt) {
                cursor = minOf(now, player.recoveryReadyAt)
                continue
            }
            if (!WorldCollision.grounded(player.x, player.y, player.z)) {
                cursor = now
                continue
            }
            val idleAt = player.lastMovedAt + IDLE_AFTER_NANOS
            val idle = cursor >= idleAt
            val next = if (idle) now else minOf(now, idleAt)
            val seconds = (next - cursor) / 1_000_000_000f
            if (seconds > 0f) {
                player.stamina = (player.stamina + StaminaRules.recoveryPerSecond(idle) * seconds)
                    .coerceAtMost(StaminaRules.MAX)
                player.exhausted = StaminaRules.exhaustionState(player.stamina, player.exhausted)
            }
            cursor = next
        }
    }

    private fun drainSprint(player: SimPlayer, seconds: Float, now: Long) {
        if (player.isDead || player.dodging(now)) return
        player.stamina = (player.stamina - StaminaRules.SPRINT_DRAIN_PER_SECOND * seconds).coerceAtLeast(0f)
        player.exhausted = StaminaRules.exhaustionState(player.stamina, player.exhausted)
        player.recoveryReadyAt = maxOf(
            player.recoveryReadyAt, now + StaminaRules.nanos(StaminaRules.RECOVERY_DELAY_SECONDS),
        )
    }

    private fun meleeStaminaCost(player: SimPlayer): Float =
        CombatRules.meleeStaminaCost(player.progress.skillLevel(Skill.ONE_HANDED))

    private fun spendMeleeStamina(player: SimPlayer, now: Long): Boolean {
        val cost = meleeStaminaCost(player)
        if (!StaminaRules.canPay(player.stamina, player.exhausted, cost)) return false
        player.stamina = (player.stamina - cost).coerceAtLeast(0f)
        player.exhausted = StaminaRules.exhaustionState(player.stamina, player.exhausted)
        player.recoveryReadyAt = maxOf(
            player.recoveryReadyAt, now + StaminaRules.nanos(StaminaRules.RECOVERY_DELAY_SECONDS),
        )
        return true
    }

    private fun updatePosition(player: SimPlayer, x: Float, y: Float, z: Float, yaw: Float) {
        if (player.x == x && player.y == y && player.z == z && player.yaw == yaw) return
        player.x = x
        player.y = y
        player.z = z
        player.yaw = yaw
        dirtyPositions.add(player.id)
    }

    fun refresh(playerId: Long): WorldSnapshot? {
        activePlayer(playerId) ?: return null
        return snapshot(playerId)
    }

    private fun nearestCreep(player: SimPlayer, range: Float, id: Long? = null): SimCreep? =
        creeps.asSequence()
            .filter { !it.isDead && (id == null || it.slot.id == id) }
            .map { it to distanceTo(player, it.x, Terrain.walkingHeight(it.x, it.z), it.z) }
            .filter { it.second <= range * range }
            .minByOrNull { it.second }?.first

    private fun cancelSwordSwing(player: SimPlayer) {
        player.pendingAttackAt = null
        player.pendingAttackTargetId = null
        player.pendingAttackSerial = null
        player.swingLinking = false
    }

    private fun resetSwordSwing(player: SimPlayer) {
        cancelSwordSwing(player)
        player.lastSwingAt = null
        player.lastAttackAt = null
        player.lastHitSwingSerial = -1L
        player.swingStartsAtWindup = false
        player.swingStage = 1
        player.swingLinked = false
        player.paidSwingSerial = -1L
    }

    /** Направление взгляда крипа на сервере: та же формула, что и у игрока. */
    private fun creepLookX(creep: SimCreep) = sin(creep.yaw)
    private fun creepLookZ(creep: SimCreep) = -cos(creep.yaw)

    private fun isAwareOf(creep: SimCreep, player: SimPlayer, now: Long): Boolean =
        creep.alertPlayer == player.id && now < creep.alertUntil

    /**
     * Враг запомнил игрока: после удара или шума он разворачивается к обидчику
     * и некоторое время помнит о нём, даже потеряв из виду. Повторно
     * подкрасться со спины к уже встревоженному врагу нельзя.
     */
    private fun alertCreep(creep: SimCreep, player: SimPlayer, now: Long) {
        if (creep.isDead) return
        creep.alertPlayer = player.id
        creep.alertUntil = now + ALERT_MEMORY_NANOS
        creep.yaw = atan2(player.x - creep.x, creep.z - player.z)
    }

    /**
     * Скрытая атака: цель ещё не заметила атакующего, атакующий стоит у неё за
     * спиной, смотрит на неё и между ними нет стены. Расстояние до цели уже
     * проверил [nearestCreep]. Всё решает сервер и только в момент попадания.
     */
    private fun canBackstab(attacker: SimPlayer, creep: SimCreep, now: Long): Boolean {
        if (creep.isDead || isAwareOf(creep, attacker, now)) return false
        val dx = attacker.x - creep.x
        val dz = attacker.z - creep.z
        if (!StealthRules.inBackArc(creepLookX(creep), creepLookZ(creep), dx, dz)) return false
        // Атакующий должен смотреть на жертву, а не бить вслепую в другую сторону.
        if (!WorldRules.facingAttack(attacker.yaw, -dx, -dz)) return false
        // Тот же запас по высоте, что у клинка разбойника: стена или уступ его останавливают.
        return Flintlock.bladeClear(attacker.feet(), creep.feet())
    }

    private fun applySwordHit(attacker: SimPlayer, creep: SimCreep, now: Long) {
        if (attacker.lastHitSwingSerial == attacker.swingSerial) return
        val counter = attacker.counterAt?.let { now - it in 0L..(COUNTER_NANOS + CombatRules.NETWORK_ALLOWANCE) } == true
        if (!WoundRules.swordHits(attacker.wounds, swordHitRoll())) {
            attacker.pendingAttackAt = null
            attacker.pendingAttackTargetId = null
            attacker.pendingAttackSerial = null
            attacker.lastAttackAt = now
            attacker.lastHitSwingSerial = attacker.swingSerial
            attacker.counterAt = null
            // Неудачный замах рядом с врагом тоже выдаёт героя.
            alertCreep(creep, attacker, now)
            broadcastCombat(attacker, CombatEvent(
                ++nextCombatEvent, CombatKind.MISS, 0,
                attacker.x, attacker.y + 0.95f, attacker.z,
                attacker.x, attacker.y + 0.95f, attacker.z,
                attacker.id, creep.slot.id,
            ))
            return
        }
        // Скрытность проверяется до разворота жертвы и до начисления урона:
        // замеченный или развернувшийся враг бонуса уже не даёт.
        val backstab = canBackstab(attacker, creep, now)
        val kind = if (backstab) CombatKind.BACKSTAB else CombatRules.swordHit(attacker.progress, counter)
        val damageKind = if (backstab && attacker.progress.skillLevel(Skill.ONE_HANDED) == 100 && swordHitRoll() == 0f) {
            CombatKind.CRITICAL
        } else if (backstab) CombatKind.HIT else kind
        val base = CombatRules.meleeDamage(
            attacker.level, itemBonuses(attacker.id).damage, attacker.progress.meleeDamageBonus(), damageKind,
        )
        val raw = if (backstab) StealthRules.backstabDamage(
            base,
            attacker.progress.attribute(Attribute.DEXTERITY),
            attacker.progress.skillLevel(Skill.STEALTH),
        ) else base
        val power = StanceRules.outgoingDamage(
            Durability.meleeDamage(raw, attacker.swordDurability),
            attacker.swingStance,
        )
        wearSword(attacker)
        attacker.pendingAttackAt = null
        attacker.pendingAttackTargetId = null
        attacker.pendingAttackSerial = null
        // Жертва реагирует сразу: разворачивается к обидчику и запоминает его.
        alertCreep(creep, attacker, now)
        hitCreep(creep, attacker, power, Skill.ONE_HANDED, now, kind)
        attacker.lastAttackAt = now
        attacker.lastHitSwingSerial = attacker.swingSerial
        attacker.counterAt = null
    }

    /**
     * Отложенный удар взмаха исполняется ровно в момент попадания по серверным
     * часам. Если до него игрок умер, поднял блок, уклонился или сменил оружие,
     * отложенное действие уже отменено и урон не появится задним числом.
     */
    private fun resolvePendingSwordHits(now: Long) {
        for (player in players.values) {
            val due = player.pendingAttackAt ?: continue
            if (now < due) continue
            val serial = player.pendingAttackSerial ?: player.swingSerial
            val targetId = player.pendingAttackTargetId
            cancelSwordSwing(player)
            if (player.isDead || player.weapon != Weapon.SWORD || player.dodging(now) || player.blocking(now) ||
                player.swingSerial != serial || player.lastHitSwingSerial == serial) continue
            if (player.lastAttackAt?.let { now - it < ATTACK_COOLDOWN_NANOS - CombatRules.NETWORK_ALLOWANCE } == true) continue
            val creep = nearestCreep(player, CombatRules.PLAYER_ATTACK_RANGE, targetId) ?: continue
            applySwordHit(player, creep, now)
        }
    }

    fun attack(playerId: Long, targetId: Long?): Boolean {
        val attacker = activePlayer(playerId) ?: return false
        val now = clock()
        updateStamina(attacker, now)
        if (attacker.isDead || attacker.ridingHorseId != 0L ||
            attacker.weapon != Weapon.SWORD || Durability.isBroken(attacker.swordDurability) ||
            now < attacker.weaponReadyAt ||
            attacker.blocking(now) || attacker.dodging(now)) return false
        watch.filter { it.target == playerId && it.warnings >= 3 }.forEach { it.hostile = true }

        val creep = nearestCreep(attacker, CombatRules.PLAYER_ATTACK_RANGE, targetId)
        if (creep == null && targetId != null) return false
        val newSwing = attacker.lastSwingAt?.let { now - it < ATTACK_COOLDOWN_NANOS } != true
        // SWORD_WINDUP платит за взмах в его начале. Прямой ATTACK без замаха
        // (или повтор после окончания связки) списывает ту же цену один раз за взмах.
        if (newSwing || attacker.paidSwingSerial != attacker.swingSerial) {
            if (!spendMeleeStamina(attacker, now)) return false
        }
        if (newSwing) {
            cancelSwordSwing(attacker)
            attacker.swingSerial++
            attacker.lastSwingAt = now
            attacker.swingStance = attacker.stance
            attacker.swingStartsAtWindup = false
            attacker.swingStage = 1
            attacker.swingLinked = false
            attacker.swingLinking = false
        }
        attacker.paidSwingSerial = attacker.swingSerial
        if (creep == null) return true
        if (attacker.lastHitSwingSerial == attacker.swingSerial ||
            attacker.pendingAttackSerial == attacker.swingSerial) return true
        if (attacker.swingStartsAtWindup) {
            val contactAt = (attacker.lastSwingAt ?: now) +
                (WorldRules.SWORD_CONTACT_SECONDS * 1_000_000_000L).toLong()
            if (now < contactAt) {
                // Команда пришла раньше видимого попадания из-за задержки сети:
                // удар случится в единый момент контакта, а не в начале замаха.
                attacker.pendingAttackAt = contactAt
                attacker.pendingAttackTargetId = targetId
                attacker.pendingAttackSerial = attacker.swingSerial
                return true
            }
        }
        if (attacker.lastAttackAt?.let { now - it < ATTACK_COOLDOWN_NANOS - CombatRules.NETWORK_ALLOWANCE } == true) return true
        applySwordHit(attacker, creep, now)
        return true
    }

    fun swordWindup(playerId: Long, respawnCount: Int, stage: Int, linked: Boolean): Boolean {
        val player = activePlayer(playerId) ?: return false
        val now = clock()
        updateStamina(player, now)
        if (player.isDead || player.ridingHorseId != 0L ||
            player.respawnCount != respawnCount || player.weapon != Weapon.SWORD ||
            Durability.isBroken(player.swordDurability) ||
            now < player.weaponReadyAt || player.blocking(now) || player.dodging(now)) return false
        val age = player.lastSwingAt?.let { now - it }
        if (age != null && age < ATTACK_COOLDOWN_NANOS) {
            val nextStage = player.swingStage % 3 + 1
            if (age < ATTACK_COOLDOWN_NANOS - CombatRules.NETWORK_ALLOWANCE || stage != nextStage) return true
        }
        if (!spendMeleeStamina(player, now)) return false
        cancelSwordSwing(player)
        player.swingSerial++
        player.paidSwingSerial = player.swingSerial
        player.lastSwingAt = now
        player.swingStance = player.stance
        player.swingStartsAtWindup = true
        player.swingStage = stage
        player.swingLinked = linked
        player.swingLinking = false
        return true
    }

    fun swordLink(playerId: Long, respawnCount: Int): Boolean {
        val player = activePlayer(playerId) ?: return false
        val now = clock()
        if (player.isDead || player.ridingHorseId != 0L ||
            player.respawnCount != respawnCount || player.weapon != Weapon.SWORD ||
            player.blocking(now) || player.dodging(now)) return false
        if (player.swingStage == 2 &&
            player.lastSwingAt?.let { now - it in 0 until ATTACK_COOLDOWN_NANOS } == true) {
            player.swingLinking = true
        }
        return true
    }

    private fun hitCreep(creep: SimCreep, attacker: SimPlayer, power: Int, skill: Skill, now: Long, kind: CombatKind = CombatKind.HIT) {
        val dealt = minOf(creep.hp, power)
        if (creep.hp == dealt) {
            val kill = AdventureRules.afterCreepKill(
                attacker.adventure, attacker.progress, attacker.laboratory,
                creep.bandit, creep.slot.id == Laboratory.GUARDIAN, skill,
            )
            reward(attacker, 0, kill.xp, attacker.copy(laboratory = kill.laboratory, progress = kill.progress))
            creep.lootGold = kill.gold
            creep.looted = false
            attacker.laboratory = kill.laboratory
            creep.diedAt = now
        }
        creep.hp -= dealt
        if (creep.isDead) creep.respawnAt = System.currentTimeMillis() + CREEP_RESPAWN_NANOS/1_000_000
        queueCreep(creep, attacker.id)
        val hitY = Terrain.walkingHeight(creep.x, creep.z) + 0.85f
        broadcastCombat(attacker, CombatEvent(
            ++nextCombatEvent, kind, dealt, creep.x, hitY, creep.z,
            attacker.x, attacker.y + 0.95f, attacker.z, attacker.id, creep.slot.id,
        ))
    }

    fun equip(id: Long, weapon: Weapon): Outcome {
        val player = activePlayer(id) ?: return Outcome.Refused("Игрок не найден")
        if (player.isDead) return Outcome.Refused("Дождитесь возрождения")
        if (player.weapon != weapon) {
            resetSwordSwing(player)
            player.weapon = weapon
            player.weaponReadyAt = clock() + (Flintlock.DRAW_SECONDS * 1_000_000_000L).toLong()
            player.reloadAt = null
            player.guardAt = null
            player.counterAt = null
        }
        return Outcome.Ok(snapshot(id))
    }

    fun reload(id: Long): Outcome {
        val player = activePlayer(id) ?: return Outcome.Refused("Игрок не найден")
        val now = clock()
        if (player.isDead || player.ridingHorseId != 0L || player.weapon != Weapon.PISTOL || now < player.weaponReadyAt)
            return Outcome.Refused("Пистолет ещё не готов")
        if (player.pistolLoaded || player.reloadAt != null) return Outcome.Ok(snapshot(id))
        if (ammo(id) == null) return Outcome.Refused("Нет пуль")
        player.reloadAt = now + (Flintlock.reloadSeconds(player.progress.skillLevel(Skill.PISTOLS)) * 1_000_000_000L).toLong()
        return Outcome.Ok(snapshot(id))
    }

    fun fire(id: Long, pitch: Float): Outcome {
        val player = activePlayer(id) ?: return Outcome.Refused("Игрок не найден")
        val now = clock()
        if (player.isDead || player.ridingHorseId != 0L || player.weapon != Weapon.PISTOL || now < player.weaponReadyAt)
            return Outcome.Refused("Пистолет ещё не готов")
        if (!player.pistolLoaded) return Outcome.Refused("Пистолет не заряжен")
        if (Durability.isBroken(player.pistolDurability)) return Outcome.Refused("Пистолет сломан")
        watch.filter { it.target == id && it.warnings >= 3 }.forEach { it.hostile = true }
        val damageFactor = Durability.factor(player.pistolDurability)
        val spreadFactor = Durability.spreadMultiplier(player.pistolDurability)
        player.pistolLoaded = false
        player.pistolDurability = Durability.wear(player.pistolDurability, Durability.PISTOL_SHOT_WEAR)
        saveProgress(player)
        // Заряд расходуется в любом случае. Осечка не создаёт пулю, дым и выстрел;
        // повторный FIRE до перезарядки отклоняется до броска, поэтому не переигрывает исход.
        if (Flintlock.misfires(player.progress.skillLevel(Skill.PISTOLS), fireRoll())) {
            emitMisfire(player, Flintlock.muzzle(player.feet()))
            return Outcome.Ok(snapshot(id))
        }
        startShot(player.feet(), player.yaw, pitch,
            WoundRules.pistolSpread(
                Flintlock.spread(player.progress.attribute(Attribute.DEXTERITY), player.progress.skillLevel(Skill.PISTOLS)),
                player.wounds,
            ) * spreadFactor,
            player, player.stance, damageFactor)
        return Outcome.Ok(snapshot(id))
    }

    private fun ammo(id: Long) = inventories[id]?.firstOrNull { it.type == GameItems.PISTOL_AMMO }

    private fun finishReloads(now: Long) {
        for (player in players.values) {
            val deadline = player.reloadAt ?: continue
            if (now < deadline) continue
            val round = ammo(player.id)
            if (!player.isDead && round != null) {
                saveProgress(player.copy(pistolLoaded = true))
                queueInventoryDelete(player.id, round)
                inventories[player.id]?.remove(round)
                player.pistolLoaded = true
            }
            player.reloadAt = null
        }
    }

    private fun startShot(
        feet: ShotPoint, yaw: Float, pitch: Float, spread: Float, shooter: SimPlayer?,
        stance: CombatStance = CombatStance.NEUTRAL,
        damageFactor: Float = 1f,
    ) {
        val muzzle = Flintlock.muzzle(feet)
        townResidents.shot(muzzle, clock())
        bullets += FlyingShot(Flintlock.fire(muzzle, yaw, pitch, spread), shooter, stance, damageFactor)
        for (observer in players.values) {
            if (observer.feet().distanceSquared(muzzle) < 28f * 28f)
                record(observer, CombatKind.SHOT, 0, muzzle.x, muzzle.y, muzzle.z)
        }
    }

    /** Осечку видят и слышат все ближние игроки; пули и порохового облака нет. */
    private fun emitMisfire(shooter: SimPlayer, muzzle: ShotPoint) {
        val event = CombatEvent(
            ++nextCombatEvent, CombatKind.MISFIRE, 0,
            muzzle.x, muzzle.y, muzzle.z,
            shooter.x, shooter.y + 0.95f, shooter.z,
            attackerId = shooter.id,
        )
        for (observer in players.values) {
            if (observer.feet().distanceSquared(muzzle) < 28f * 28f) observer.receive(event)
        }
    }

    private fun advanceShots(now: Long, dt: Float) {
        if (bullets.isEmpty()) return
        val hostileTargets = creeps.filterNot { it.isDead }.map {
            ShotTarget(it.slot.id, it.feet(), if (it.bandit) 0.31f else 0.35f, if (it.bandit) 1.55f else 1.4f)
        }
        val playerTargets = players.values.filterNot { it.isDead }.map { ShotTarget(it.id, it.feet(), 0.31f, 1.5f) }
        val iterator = bullets.iterator()
        while (iterator.hasNext()) {
            val shot = iterator.next()
            val owner = shot.owner
            if (owner != null && players[owner.id] !== owner) {
                iterator.remove()
                continue
            }
            val result = shot.projectile.advance(dt, if (owner == null) playerTargets else hostileTargets) ?: continue
            iterator.remove()
            val id = result.targetId ?: continue
            val damage = maxOf(1, (Flintlock.damage(result.elapsed, owner == null) * shot.damageFactor).toInt())
            if (owner == null) {
                players[id]?.takeUnless { it.isDead }?.let { hurtPlayer(it, damage, now) }
            } else {
                creeps.firstOrNull { it.slot.id == id && !it.isDead }?.let {
                    hitCreep(it, owner, StanceRules.outgoingDamage(damage, shot.stance), Skill.PISTOLS, now,
                        CombatKind.SHOT_HIT)
                }
            }
        }
    }

    private fun broadcastCombat(source: SimPlayer, event: CombatEvent) {
        for (observer in players.values) {
            if (observer.feet().distanceSquared(source.feet()) < 28f * 28f) observer.receive(event)
        }
    }

    private fun record(
        player: SimPlayer, kind: CombatKind, amount: Int,
        x: Float = player.x, y: Float = player.y + 1.5f, z: Float = player.z,
    ) {
        player.receive(CombatEvent(
            ++nextCombatEvent, kind, amount, x, y, z, player.x, player.y + 0.95f, player.z,
        ))
    }

    fun dress(playerId: Long, wardrobe: Wardrobe): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Игрок не найден")
        if (player.isDead) return Outcome.Refused("Дождитесь возрождения")
        if (player.wardrobe != wardrobe) {
            saveProgress(player.copy(wardrobe = wardrobe))
            player.wardrobe = wardrobe
        }
        return Outcome.Ok(snapshot(playerId))
    }

    fun raiseAttribute(playerId: Long, attribute: Attribute, target: Int): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Игрок не найден")
        if (player.isDead) return Outcome.Refused("Дождитесь возрождения")
        val raised = player.progress.raise(attribute, player.level, target)
            ?: return Outcome.Refused("Повышение атрибута недоступно")
        if (raised !== player.progress) {
            saveProgress(player.copy(progress = raised))
            player.progress = raised
        }
        return Outcome.Ok(snapshot(playerId))
    }

    fun interact(playerId: Long, targetId: Long): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        if (player.isDead) return Outcome.Refused("Player is dead")
        watch.firstOrNull { it.id == targetId }?.let { guard ->
            if (guard.target != playerId || guard.warnings < 3 || guard.hostile ||
                distanceTo(player,guard.x,Terrain.walkingHeight(guard.x,guard.z),guard.z) > 9f)
                return Outcome.Refused("Задержание недоступно")
            resetSwordSwing(player)
            player.weapon = Weapon.HOLSTERED
            player.weaponReadyAt = clock() + (Flintlock.DRAW_SECONDS*1_000_000_000L).toLong()
            player.gold = (player.gold-300).coerceAtLeast(0)
            saveProgress(player)
            watch.filter { it.target == playerId }.forEach {
                it.target = 0
                it.warnings = 0
                it.hostile = false
                it.strikeAt = null
                it.attackEndsAt = 0L
            }
            return Outcome.Ok(snapshot(playerId))
        }
        creeps.firstOrNull { it.slot.id == targetId }?.let { corpse ->
            if (!corpse.isDead) return Outcome.Refused("Противник ещё жив")
            if (distanceTo(player, corpse.x, Terrain.walkingHeight(corpse.x,corpse.z),corpse.z) > WorldRules.INTERACTION_RANGE)
                return Outcome.Refused("Тело слишком далеко")
            if (corpse.looted) return Outcome.Refused("Тело уже обыскано")
            val type = if (corpse.bandit) GameItems.PISTOL_AMMO else GameItems.POTION
            shopItems().firstOrNull { it.type == type }?.let { item ->
                val row = SimItem(nextTempInvId--, item.id, item.type)
                inventories.getOrPut(playerId) { mutableListOf() } += row
                pendingInventoryInserts += playerId to row
            }
            player.gold += corpse.lootGold
            corpse.looted = true
            queueCreep(corpse, playerId)
            saveProgress(player)
            return Outcome.Ok(snapshot(playerId))
        }
        if (targetId == GameItems.MERCHANT_ID) {
            if (!GameItems.isNearMerchant(player.x, player.z) || kotlin.math.abs(player.y) > WorldRules.INTERACTION_RANGE) {
                return Outcome.Refused("Торговец слишком далеко")
            }
            val talk = AdventureRules.talkToMerchant(player.adventure, player.progress)
            if (talk.completed) {
                reward(player, talk.gold, talk.xp, player.copy(progress = talk.progress))
            } else saveProgress(player)
            return Outcome.Ok(snapshot(playerId))
        }
        QuestInteraction.find(targetId)?.let { target ->
            if (!target.near(player.x, player.y, player.z)) return Outcome.Refused("Слишком далеко")
            val stage = when (target) {
                is BellQuest.Target -> player.bellQuest
                is Laboratory.Station -> player.laboratory
            }
            val guardianDefeated = target == Laboratory.Station.SAMPLE &&
                creeps.any { it.slot.id == Laboratory.GUARDIAN && it.isDead }
            target.advance(stage, guardianDefeated)?.let { change ->
                val updated = when (target) {
                    is BellQuest.Target -> player.copy(bellQuest = change.stage)
                    is Laboratory.Station -> player.copy(laboratory = change.stage,
                        progress = target.practice(player.progress, change.stage))
                }
                val gold = if (target is Laboratory.Station) target.payout(change, player.progress) else change.gold
                if (gold == 0 && change.xp == 0) saveProgress(updated)
                else reward(player, gold, change.xp, updated)
                player.bellQuest = updated.bellQuest
                player.laboratory = updated.laboratory
                player.progress = updated.progress
            }
            return Outcome.Ok(snapshot(playerId))
        }
        if (targetId != chest.id) return Outcome.Refused("Unknown chest")
        val range = WorldRules.INTERACTION_RANGE
        if (distanceTo(player, chest.x, chest.y, chest.z) > range * range) {
            return Outcome.Refused("Chest is out of reach")
        }
        if (isChestOpen()) return Outcome.Ok(snapshot(playerId))
        pendingChestOwner = playerId
        player.adventure.progress(QuestType.COLLECT, QuestTarget.CHEST)
        reward(player, CombatRules.CHEST_GOLD_REWARD, 0)
        chestOpen = true
        return Outcome.Ok(snapshot(playerId))
    }

    private fun isChestOpen(): Boolean = chestOpen == true

    private fun distanceTo(player: SimPlayer, x: Float, y: Float, z: Float) =
        WorldRules.distanceSquared(x - player.x, y - player.y, z - player.z)

    private fun itemBonuses(playerId: Long) =
        GameItems.bonusOfInstances(inventories[playerId].orEmpty().map { it.type to it.durability })

    private fun activeSwordItem(playerId: Long): SimItem? =
        inventories[playerId].orEmpty()
            .filter { it.type == GameItems.SWORD }
            .maxWithOrNull(compareBy<SimItem> { it.durability }.thenByDescending { it.id })

    /** Износ клинка после удара или принятого блока: свой клинок и лучший запасной из рюкзака. */
    private fun wearSword(player: SimPlayer) {
        player.swordDurability = Durability.wear(player.swordDurability, Durability.SWORD_HIT_WEAR)
        activeSwordItem(player.id)?.let { item ->
            val next = Durability.wear(item.durability, Durability.SWORD_HIT_WEAR)
            if (next != item.durability) {
                item.durability = next
                markInventoryUpdate(player.id, item)
            }
        }
        saveProgress(player)
    }

    private fun markInventoryUpdate(playerId: Long, item: SimItem) {
        if (item.id <= 0L) return
        pendingInventoryUpdates[item.id] = InventoryUpdate(playerId, item.id, Durability.clamp(item.durability))
    }

    private fun reward(player: SimPlayer, gold: Int, xp: Int, progress: SimPlayer = player) {
        val updated = progress.copy(
            gold = (player.gold.toLong() + gold).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            xp = (player.xp + xp).coerceAtMost(Leveling.xpForLevel(Leveling.MAX_LEVEL)),
        )
        val level = Leveling.levelForXp(updated.xp)
        if (level > updated.level) {
            updated.level = level
            updateMaxHp(updated)
            if (!updated.isDead) updated.hp = updated.maxHp
        }
        saveProgress(updated)
        player.progress = updated.progress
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
    fun buy(playerId: Long, itemId: Long, requestKey: String? = null): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        val key = requestKey?.let { PurchaseRequestKey(playerId, it) }
        if (key != null && (key in uncommittedPurchases || key in committedPurchases)) {
            return Outcome.Ok(snapshot(playerId))
        }
        if (player.isDead) return Outcome.Refused("Player is dead")
        val item = shopItems().find { it.id == itemId } ?: return Outcome.Refused("Unknown item")
        if (!GameItems.isNearMerchant(player.x, player.z)) return Outcome.Refused("Merchant is out of reach")
        if (player.gold < item.price) return Outcome.Refused("Not enough gold")

        val row = SimItem(nextTempInvId--, item.id, item.type)
        inventories.getOrPut(playerId) { mutableListOf() } += row
        pendingInventoryInserts += playerId to row
        player.gold -= item.price
        val previousMaxHp = player.maxHp
        updateMaxHp(player)
        player.hp += player.maxHp - previousMaxHp
        saveProgress(player)
        if (key != null) {
            uncommittedPurchases += key
            pendingPurchases += PurchaseRequest(key, item.id)
        }
        return Outcome.Ok(snapshot(playerId))
    }

    /** Использовать расходник (зелье) и сохранить восстановленное здоровье. */
    fun use(playerId: Long, invId: Long): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        if (player.isDead) return Outcome.Refused("Player is dead")
        val item = inventories[playerId]?.find { it.id == invId } ?: return Outcome.Refused("No such item")
        SkillBook.forItem(item.type)?.let { book ->
            val studied = player.progress.read(book) ?: return Outcome.Refused("Эта книга уже прочитана")
            queueInventoryDelete(playerId, item)
            saveProgress(player.copy(progress = studied))
            player.progress = studied
            inventories[playerId]?.remove(item)
            return Outcome.Ok(snapshot(playerId))
        }
        if (!GameItems.isConsumable(item.type)) return Outcome.Refused("Item is not consumable")
        if (GameItems.treatsWounds(item.type) && !player.wounds.afflicted)
            return Outcome.Refused("Перевязывать нечего")

        takeItem(playerId, invId)
        if (GameItems.treatsWounds(item.type)) {
            player.wounds = WoundRules.treat(player.wounds, player.progress)
            player.bleedCarry = 0f
            saveProgress(player)
            return Outcome.Ok(snapshot(playerId))
        }
        val amount = minOf(player.maxHp - player.hp, GameItems.statsOf(item.type).heal)
        player.hp += amount
        if (amount > 0) record(player, CombatKind.HEAL, amount)
        saveProgress(player)
        return Outcome.Ok(snapshot(playerId))
    }

    /** Продать предмет торговцу: цена зависит от прочности конкретного экземпляра. */
    fun sell(playerId: Long, invId: Long): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        if (player.isDead) return Outcome.Refused("Player is dead")
        if (!GameItems.isNearMerchant(player.x, player.z)) return Outcome.Refused("Merchant is out of reach")
        val item = takeItem(playerId, invId) ?: return Outcome.Refused("No such item")

        val basePrice = shopItems().find { it.id == item.itemId }?.price ?: 0
        val durability = if (GameItems.isWeapon(item.type)) item.durability else Durability.MAX
        player.gold += Durability.sellPrice(basePrice, durability)
        updateMaxHp(player)
        saveProgress(player)
        return Outcome.Ok(snapshot(playerId))
    }

    /** Выбросить предмет — без возврата золота. */
    fun drop(playerId: Long, invId: Long): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        takeItem(playerId, invId) ?: return Outcome.Refused("No such item")

        updateMaxHp(player)
        saveProgress(player)
        return Outcome.Ok(snapshot(playerId))
    }

    /**
     * Ремонт у мастера: торговец чинит конкретный экземпляр из рюкзака или
     * собственное оружие героя. Цена растёт с недостающей прочностью.
     */
    fun repair(playerId: Long, invId: Long? = null, weapon: Weapon? = null): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        if (player.isDead) return Outcome.Refused("Player is dead")
        if (!GameItems.isNearMerchant(player.x, player.z)) return Outcome.Refused("Мастер слишком далеко")
        if (weapon != null) {
            val current = when (weapon) {
                Weapon.SWORD -> player.swordDurability
                Weapon.PISTOL -> player.pistolDurability
                Weapon.HOLSTERED -> return Outcome.Refused("Неизвестное оружие")
            }
            if (current >= Durability.MAX) return Outcome.Refused("Оружие уже исправно")
            val basePrice = if (weapon == Weapon.SWORD) Durability.BASE_SWORD_PRICE else Durability.BASE_PISTOL_PRICE
            val cost = Durability.repairCost(current, basePrice)
            if (player.gold < cost) return Outcome.Refused("Не хватает золота")
            player.gold -= cost
            when (weapon) {
                Weapon.SWORD -> player.swordDurability = Durability.MAX
                Weapon.PISTOL -> player.pistolDurability = Durability.MAX
                Weapon.HOLSTERED -> Unit
            }
            saveProgress(player)
            return Outcome.Ok(snapshot(playerId))
        }
        val item = inventories[playerId]?.find { it.id == invId } ?: return Outcome.Refused("No such item")
        if (!GameItems.isWeapon(item.type)) return Outcome.Refused("Это не оружие")
        if (item.durability >= Durability.MAX) return Outcome.Refused("Оружие уже исправно")
        val basePrice = shopItems().find { it.id == item.itemId }?.price ?: 0
        val cost = Durability.repairCost(item.durability, basePrice)
        if (cost <= 0) return Outcome.Refused("Ремонт недоступен")
        if (player.gold < cost) return Outcome.Refused("Не хватает золота")
        player.gold -= cost
        item.durability = Durability.MAX
        markInventoryUpdate(playerId, item)
        saveProgress(player)
        return Outcome.Ok(snapshot(playerId))
    }

    /** Убирает предмет из инвентаря игрока (из базы и из памяти); null, если такого у него нет. */
    private fun takeItem(playerId: Long, invId: Long): SimItem? {
        val items = inventories[playerId] ?: return null
        val item = items.find { it.id == invId } ?: return null
        queueInventoryDelete(playerId, item)
        items.remove(item)
        return item
    }

    /** Пока строки нет в базе, расход снимает отложенную вставку; иначе в очередь удаления идёт текущий id. */
    private fun queueInventoryDelete(playerId: Long, item: SimItem) {
        if (item.id > 0L) {
            pendingInventoryUpdates.remove(item.id)
            pendingInventoryDeletes += playerId to item.id
            return
        }
        val pending = pendingInventoryInserts.indexOfFirst { (_, row) -> row === item }
        if (pending >= 0) {
            pendingInventoryInserts.removeAt(pending)
            return
        }
        pendingInventoryDeletes += playerId to item.id
    }

    private fun remapInventoryDelete(from: Long, to: Long): Boolean {
        var remapped = false
        for (i in pendingInventoryDeletes.indices) {
            val (owner, id) = pendingInventoryDeletes[i]
            if (id == from) {
                pendingInventoryDeletes[i] = owner to to
                remapped = true
            }
        }
        return remapped
    }

    /** Максимальное здоровье уровня плюс бонусы от предметов игрока. */
    private fun maxHpFor(level: Int, items: List<SimItem>): Int =
        Leveling.maxHp(level) + GameItems.bonusOf(items.map { it.type }).hp

    /** Пересчитывает предел здоровья после изменения инвентаря и ограничивает текущее здоровье. */
    private fun updateMaxHp(player: SimPlayer) {
        player.maxHp = maxHpFor(player.level, inventories[player.id] ?: emptyList())
        if (player.hp > player.maxHp) player.hp = player.maxHp
    }

    /** Помечает прогресс игрока к записи после замка: золото, опыт, уровень, здоровье и поза. */
    private fun saveProgress(player: SimPlayer) {
        dirtyProgress.add(player.id)
        dirtyPositions.add(player.id)
    }

    /** Сохранённая координата, если она конечна и в пределах карты; иначе начало координат. */
    private fun stored(value: Float, fallback: Float = 0f) =
        value.takeIf { it.isFinite() }?.coerceIn(-LIMIT, LIMIT) ?: fallback

    // Вызывается под [locked]: и с тика, и перед командой, чтобы догнать часы тестов.
    internal fun updateWorld() {
        val now = clock()
        dropExpired(now)
        respawnPlayers(now)
        markPositionCheckpoint(now)
        finishReloads(now)
        for (player in players.values) {
            updateStamina(player, now)
            updateWounds(player, now)
        }
        resolvePendingSwordHits(now)
        updateCamp(now)
        markLogPrune(now)
    }

    /** Молчащий игрок выходит из мира. Прогресс и секрет сессии в базе остаются. */
    private fun dropExpired(now: Long) {
        val stale = players.values.filter { now - it.lastSeenAt >= SESSION_TIMEOUT_NANOS }.map { it.id }
        for (id in stale) leave(id)
    }

    private fun markPositionCheckpoint(now: Long) {
        val last = lastPositionSaveAt
        if (last != null && now - last < POSITION_SAVE_INTERVAL_NANOS) return
        positionCheckpointDue = true
        lastPositionSaveAt = now
    }

    private fun updateCamp(now: Long) {
        val dt = lastTickAt?.let { ((now - it) / 1_000_000_000.0).toFloat().coerceIn(0f, MAX_DT) } ?: 0f
        lastTickAt = now
        townResidents.update(now, now/1_000_000_000.0, dt,
            players.values.filter { !it.isDead && sessionIsActive(it,now) && it.weapon != Weapon.HOLSTERED }.map { it.feet() })
        advanceShots(now, dt)
        for (creep in creeps) {
            val before = listOf(creep.hp,creep.x,creep.z,creep.yaw)
            updateCreep(creep, now, dt)
            if (before != listOf(creep.hp,creep.x,creep.z,creep.yaw)) queueCreep(creep, GLOBAL_OWNER)
        }
        updateWatch(now,dt)
    }

    private fun updateWatch(now: Long, dt: Float) {
        for ((index,guard) in watch.withIndex()) {
            val tracked = players[guard.target]
            if (guard.target != 0L && (tracked == null || !sessionIsActive(tracked,now))) {
                if (guard.missingSince == null) guard.missingSince = now
                if (now - guard.missingSince!! < 60_000_000_000L) continue
            } else guard.missingSince = null
            var target = players[guard.target]?.takeIf {
                !it.isDead && sessionIsActive(it,now) && (guard.hostile || guard.warnings >= 3 || it.weapon != Weapon.HOLSTERED) &&
                    distanceTo(it,guard.x,Terrain.walkingHeight(guard.x,guard.z),guard.z) < 225f
            }
            if (target == null) {
                guard.target = 0
                guard.warnings = 0
                guard.hostile = false
                guard.strikeAt = null
                guard.attackEndsAt = 0L
                guard.missingSince = null
                guard.navigation.reset()
                target = players.values.filter {
                    !it.isDead && sessionIsActive(it,now) && it.weapon != Weapon.HOLSTERED &&
                        distanceTo(it,guard.x,Terrain.walkingHeight(guard.x,guard.z),guard.z) < 36f
                }.minByOrNull { distanceTo(it,guard.x,Terrain.walkingHeight(guard.x,guard.z),guard.z) }
                if (target == null) {
                    val incident = watch.firstOrNull { it !== guard && it.target != 0L && it.warnings >= 3 }
                    target = incident?.let { players[it.target] }?.takeIf {
                        !it.isDead && sessionIsActive(it, now) &&
                            distanceTo(it, guard.x, Terrain.walkingHeight(guard.x, guard.z), guard.z) < 225f
                    }
                    if (target != null) {
                        guard.warnings = 3
                        guard.hostile = incident!!.hostile
                        guard.weaponReadyAt = now + (Flintlock.DRAW_SECONDS * 1_000_000_000L).toLong()
                    }
                }
                if (target != null) { guard.target = target.id; guard.nextWarning = now }
            }
            if (target != null) {
                val incident = watch.firstOrNull { it !== guard && it.target == target.id && it.warnings >= 3 }
                if (incident != null && guard.warnings < 3) {
                    guard.warnings = 3
                    guard.weaponReadyAt = now + (Flintlock.DRAW_SECONDS * 1_000_000_000L).toLong()
                }
                if (incident?.hostile == true) guard.hostile = true
            }
            val phase = ((System.currentTimeMillis()/1000.0 + index*34) % 68).toFloat()
            val patrolZ = 23f + (if (phase < 34f) phase/34f else (68f-phase)/34f)*25f
            val dx = (target?.x ?: guard.homeX)-guard.x
            val dz = (target?.z ?: patrolZ)-guard.z
            val distance = kotlin.math.hypot(dx,dz)
            if (now >= guard.attackEndsAt && distance > if (target == null) 0.1f else 1.2f) {
                val speed = if (target != null && guard.warnings >= 3) 3f else 1.4f
                val step = if (target == null) dt*speed else minOf(dt*speed, (distance - 1.2f).coerceAtLeast(0f))
                val (nx,nz) = guard.navigation.step(guard.x,guard.z,target?.x ?: guard.homeX,target?.z ?: patrolZ,step)
                if (nx != guard.x || nz != guard.z) guard.yaw = atan2(nx-guard.x,nz-guard.z)
                guard.x = nx
                guard.z = nz
            }
            if (target != null && distance < 6f && guard.warnings < 3 && now >= guard.nextWarning) {
                guard.warnings++
                if (guard.warnings == 3) guard.weaponReadyAt = now + (Flintlock.DRAW_SECONDS * 1_000_000_000L).toLong()
                guard.nextWarning = now + 4_000_000_000L
            }
            val strikeAt = guard.strikeAt
            if (strikeAt != null && now >= strikeAt) {
                guard.strikeAt = null
                if (target == null || !guard.hostile ||
                    distanceTo(target,guard.x,Terrain.walkingHeight(guard.x,guard.z),guard.z) >= 1.7f * 1.7f ||
                    !guard.navigation.canReach(guard.x,guard.z,target.x,target.z)) continue
                val damage = StanceRules.incomingDamage(
                    CombatRules.mitigatedDamage(15, itemBonuses(target.id).defense, target.wardrobe.protection),
                    target.stance,
                )
                val blocked = if (target.blocking(now))
                    target.guard.absorb(damage, target.yaw, guard.x-target.x, guard.z-target.z,
                        now, strikeAt - 250_000_000L, target.progress, target.stance) else 0
                if (blocked > 0) {
                    wearSword(target)
                    val parried = blocked == damage
                    broadcastCombat(target, CombatEvent(++nextCombatEvent,
                        if (parried) CombatKind.PARRY else CombatKind.ABSORBED, blocked,
                        target.x, target.y + 1.75f, target.z, guard.x, target.y + 0.95f, guard.z,
                        target.id, guard.id))
                    if (parried) {
                        guard.nextAttack = now + (CombatRules.STAGGER_SECONDS * 1e9).toLong()
                        if (CombatRules.canCounter(target.progress)) target.counterAt = now
                    }
                }
                hurtPlayer(target, damage - blocked, now, mitigated = true)
                if (target.isDead) {
                    target.gold = (target.gold - 1000).coerceAtLeast(0)
                    saveProgress(target)
                }
            } else if (strikeAt == null && target != null && guard.hostile &&
                distanceTo(target,guard.x,Terrain.walkingHeight(guard.x,guard.z),guard.z) < 1.5f * 1.5f &&
                guard.navigation.canReach(guard.x,guard.z,target.x,target.z) &&
                now >= guard.nextAttack && now >= guard.weaponReadyAt && now >= guard.attackEndsAt) {
                guard.yaw = atan2(target.x - guard.x, target.z - guard.z)
                guard.strikeAt = now + 250_000_000L
                guard.attackEndsAt = now + 500_000_000L
                guard.nextAttack = now + 1_200_000_000L
            }
        }
    }

    private fun updateCreep(creep: SimCreep, now: Long, dt: Float) {
        if (creep.isDead) {
            if (now - creep.diedAt >= CREEP_RESPAWN_NANOS) {
                creep.hp = creep.maxHp
                creep.looted = false
                creep.lootGold = 0
                creep.arms = BanditArms()
                creep.navigation.reset()
                creep.strikeAt = null
                creep.x = creep.slot.x
                creep.z = creep.slot.z
                creep.yaw = 0f
                creep.lastAttackAt = null
                creep.alertPlayer = 0L
                creep.alertUntil = 0L
            }
            return
        }
        if (dt == 0f || now < creep.staggerUntil) return

        creep.strikeAt?.let { deadline ->
            if (now >= deadline) {
                creep.strikeAt = null
                creep.lastAttackAt = now
                val heavy = creep.slot.id == Laboratory.GUARDIAN
                val reach = when {
                    heavy -> CombatRules.GUARDIAN_STRIKE_RANGE
                    creep.bandit -> CombatRules.BANDIT_REACH
                    else -> CombatRules.CREEP_ATTACK_RANGE
                }
                val victim = players[creep.victim]
                if (victim != null && !victim.isDead && sessionIsActive(victim,now) &&
                    distanceTo(victim,creep.x,Terrain.walkingHeight(creep.x,creep.z),creep.z) <=
                        reach * reach &&
                    (if (creep.bandit) Flintlock.bladeClear(creep.feet(), victim.feet())
                     else creep.navigation.canReach(creep.x, creep.z, victim.x, victim.z)))
                    damagePlayer(victim, creep, now, heavy, deadline - CombatRules.WINDUP_NANOS)
            }
            return
        }
        val (player, distance) = creepTarget(creep, now) ?: run {
            if (creep.bandit) creep.arms.update(dt, Float.POSITIVE_INFINITY, false)
            moveCreep(creep, creep.slot.x, creep.slot.z, CombatRules.CREEP_SPEED * dt)
            return
        }
        if (creep.bandit) {
            val origin = Flintlock.muzzle(creep.feet())
            val goal = player.feet().let { it.copy(y = it.y + 1.05f) }
            val clear = Flintlock.clearLine(origin, goal)
            creep.yaw = atan2(player.x - creep.x, creep.z - player.z)
            when (creep.arms.update(dt, sqrt(distance), clear)) {
                BanditArms.Action.APPROACH -> moveCreep(creep, player.x, player.z, CombatRules.CREEP_SPEED * dt)
                BanditArms.Action.SWING -> creep.beginSwing(player, now)
                BanditArms.Action.FIRE -> startShot(
                    creep.feet(), creep.yaw, Flintlock.pitch(origin, goal), CombatRules.BANDIT_SHOT_SPREAD, null,
                )
                BanditArms.Action.WAIT -> Unit
            }
            return
        }
        if (distance <= CombatRules.CREEP_ATTACK_RANGE * CombatRules.CREEP_ATTACK_RANGE &&
            creep.navigation.canReach(creep.x,creep.z,player.x,player.z)) {
            if (creep.lastAttackAt?.let { now - it < CREEP_ATTACK_COOLDOWN_NANOS } != true) {
                creep.beginSwing(player, now)
            }
        } else {
            moveCreep(creep, player.x, player.z, CombatRules.CREEP_SPEED * dt)
        }
    }

    /**
     * Кого крип замечает в этот тик. Видит в переднем секторе; присевшего — вдвое
     * ближе, а со спины его выдают лишь шаги вплотную. Замеченного игрока крип
     * помнит [ALERT_MEMORY_NANOS] секунд после того, как потерял из виду: за это
     * время он преследует его по последнему известному направлению (по текущей
     * позиции, как и раньше), но память не продлевает.
     */
    private fun creepTarget(creep: SimCreep, now: Long): Pair<SimPlayer, Float>? {
        val creepY = Terrain.walkingHeight(creep.x, creep.z)
        val lookX = creepLookX(creep)
        val lookZ = creepLookZ(creep)
        fun distanceSquared(player: SimPlayer) =
            distanceTo(player, creep.x, creepY, creep.z)

        val spotted = players.values.asSequence()
            .filter { !it.isDead && sessionIsActive(it, now) }
            .map { it to distanceSquared(it) }
            .filter { (player, distanceSquared) ->
                val distance = sqrt(distanceSquared)
                val range = player.progress.detectionRange(
                    player.wardrobe.detectionRange + if (creep.bandit) CombatRules.BANDIT_DETECTION_BONUS else 0f,
                )
                StealthRules.notices(
                    lookX, lookZ, player.x - creep.x, player.z - creep.z, distance, range, player.crouching,
                )
            }
            .minByOrNull { (_, distanceSquared) -> distanceSquared }
        if (spotted != null) {
            val (player, distanceSquared) = spotted
            creep.alertPlayer = player.id
            creep.alertUntil = now + ALERT_MEMORY_NANOS
            return player to sqrt(distanceSquared)
        }
        if (creep.alertPlayer != 0L && now < creep.alertUntil) {
            val known = players[creep.alertPlayer]
            if (known != null && !known.isDead && sessionIsActive(known, now)) {
                val distanceSquared = distanceSquared(known)
                if (distanceSquared <= LOSE_PLAYER_RANGE * LOSE_PLAYER_RANGE) {
                    return known to sqrt(distanceSquared)
                }
            }
        }
        creep.alertPlayer = 0L
        creep.alertUntil = 0L
        return null
    }

    private fun moveCreep(creep: SimCreep, x: Float, z: Float, maxStep: Float) {
        val (nextX,nextZ) = creep.navigation.step(creep.x,creep.z,x,z,maxStep)
        if (nextX != creep.x || nextZ != creep.z) creep.yaw = atan2(nextX-creep.x,creep.z-nextZ)
        creep.x = nextX
        creep.z = nextZ
    }

    private fun damagePlayer(player: SimPlayer, creep: SimCreep, now: Long, heavy: Boolean, windupAt: Long) {
        val damage = StanceRules.incomingDamage(
            CombatRules.mitigatedDamage(
                CombatRules.creepHitDamage(heavy), itemBonuses(player.id).defense, player.wardrobe.protection,
            ),
            player.stance,
        )
        val blocked = if (!heavy && player.blocking(now))
            player.guard.absorb(damage, player.yaw, creep.x-player.x, creep.z-player.z, now, windupAt,
                player.progress, player.stance) else 0
        if (blocked > 0) {
            wearSword(player)
            val parried = blocked == damage
            val event = CombatEvent(
                ++nextCombatEvent, if (parried) CombatKind.PARRY else CombatKind.ABSORBED,
                blocked, player.x, player.y + 1.75f, player.z,
                creep.x, player.y + 0.95f, creep.z, player.id, creep.slot.id,
            )
            broadcastCombat(player, event)
            if (parried) {
                creep.staggerUntil = now + (CombatRules.STAGGER_SECONDS * 1e9).toLong()
                if (CombatRules.canCounter(player.progress)) player.counterAt = now
                return
            }
        }
        hurtPlayer(player, damage - blocked, now, mitigated = true)
    }

    private fun hurtPlayer(player: SimPlayer, power: Int, now: Long, mitigated: Boolean = false) {
        val damage = if (mitigated) power else StanceRules.incomingDamage(
            CombatRules.mitigatedDamage(power, itemBonuses(player.id).defense, player.wardrobe.protection),
            player.stance,
        )
        val dealt = minOf(player.hp, damage)
        if (dealt == 0) return
        record(player, CombatKind.HURT, dealt)
        val hp = player.hp - dealt
        saveProgress(player.copy(hp = hp))
        player.hp = hp
        val wounded = WoundRules.consider(
            dealt, player.wounds, player.progress,
            woundChanceRoll(), woundKindRoll(), bleedChanceRoll(), bleedKindRoll(), worsenRoll(),
        )
        if (wounded != player.wounds) {
            player.wounds = wounded
            player.woundsAt = now
            saveProgress(player)
        }
        if (hp == 0) markDead(player, now)
    }

    private fun markDead(player: SimPlayer, now: Long) {
        releaseHorse(player)
        player.isDead = true
        cancelSwordSwing(player)
        player.counterAt = null
        player.guardAt = null
        player.reloadAt = null
        player.dodgeStartedAt = null
        player.stamina = StaminaRules.MAX
        player.exhausted = false
        player.wasSprinting = false
        player.stance = CombatStance.NEUTRAL
        player.stanceReadyAt = Long.MIN_VALUE
        player.swingStance = CombatStance.NEUTRAL
        player.crouching = false
        player.staminaAt = now
        player.recoveryReadyAt = Long.MIN_VALUE
        player.diedAt = now
        player.respawnTimer = Leveling.RESPAWN_SECONDS
        player.wounds = Wounds.NONE
        player.bleedCarry = 0f
        player.woundsAt = now
        saveProgress(player)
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
                player.wounds = Wounds.NONE
                player.bleedCarry = 0f
                player.woundsAt = now
                saveProgress(player.copy(hp = player.maxHp, x = 0f, y = 0f, z = 0f))
                player.isDead = false
                player.hp = player.maxHp
                player.respawnTimer = 0f
                player.x = 0f
                player.y = 0f
                player.z = 0f
                player.updatedAt = now
                player.poseBudget = WorldCollision.PoseBudget()
                player.lastAttackAt = null
                player.lastHitSwingSerial = -1L
                player.respawnCount++
                player.counterAt = null
                player.weapon = Weapon.SWORD
                player.weaponReadyAt = Long.MIN_VALUE
                player.stamina = StaminaRules.MAX
                player.exhausted = false
                player.wasSprinting = false
                player.stance = CombatStance.NEUTRAL
                player.stanceReadyAt = Long.MIN_VALUE
                player.swingStance = CombatStance.NEUTRAL
                player.crouching = false
                player.ridingHorseId = 0L
                player.galloping = false
                player.staminaAt = now
                player.recoveryReadyAt = Long.MIN_VALUE
                player.lastMovedAt = now - IDLE_AFTER_NANOS
                player.dodgeStartedAt = null
                player.dodgeReadyAt = Long.MIN_VALUE
                player.dodgeDirX = 0f
                player.dodgeDirZ = 0f
                cancelSwordSwing(player)
                player.lastSwingAt = null
                player.swingSerial = 0
                player.paidSwingSerial = -1L
                player.swingStartsAtWindup = false
                player.swingStage = 1
                player.swingLinked = false
            }
        }
    }

    /** Старые строки лога движения удаляются не чаще раза в час, уже вне замка мира. */
    private fun markLogPrune(now: Long) {
        val last = lastLogPruneAt
        if (last != null && now - last < LOG_PRUNE_INTERVAL_NANOS) return
        logPruneBefore = ZonedDateTime.now().minus(LOG_RETENTION)
        lastLogPruneAt = now
    }

    fun leave(playerId: Long): Boolean {
        val player = players.remove(playerId) ?: return false
        releaseHorse(player)
        dirtyPositions.remove(playerId)
        dirtyProgress.remove(playerId)
        departed += player.copy()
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

    internal fun setFireRollForTest(roll: () -> Float) {
        fireRoll = roll
    }

    internal fun setWoundRollsForTest(
        chance: Float,
        kind: Float,
        bleed: Float = 1f,
        bleedKind: Float = 0.1f,
        worsen: Float = 1f,
    ) {
        woundChanceRoll = { chance }
        woundKindRoll = { kind }
        bleedChanceRoll = { bleed }
        bleedKindRoll = { bleedKind }
        worsenRoll = { worsen }
    }

    internal fun setSwordHitRollForTest(roll: Float) {
        swordHitRoll = { roll }
    }

    /** Только для тестов: поставить живого крипа в точку и задать ему направление взгляда. */
    internal fun placeCreepForTest(id: Long, x: Float, z: Float, yaw: Float) {
        val creep = creeps.firstOrNull { it.slot.id == id } ?: return
        creep.x = x
        creep.z = z
        creep.yaw = yaw
        creep.alertPlayer = 0L
        creep.alertUntil = 0L
        creep.navigation.reset()
        creep.strikeAt = null
    }

    internal fun inflictWoundForTest(playerId: Long, kind: WoundKind) {
        val player = players[playerId] ?: return
        player.wounds = WoundRules.apply(player.wounds, kind, player.progress)
        player.woundsAt = clock()
        saveProgress(player)
    }

    internal fun inflictBleedForTest(playerId: Long, kind: WoundKind, damage: Int = 12) {
        val player = players[playerId] ?: return
        player.wounds = WoundRules.applyBleed(player.wounds, kind, damage, player.progress)
        player.woundsAt = clock()
        saveProgress(player)
    }

    internal fun setGearDurabilityForTest(playerId: Long, sword: Int? = null, pistol: Int? = null) {
        val player = players[playerId] ?: return
        if (sword != null) player.swordDurability = Durability.clamp(sword)
        if (pistol != null) player.pistolDurability = Durability.clamp(pistol)
        saveProgress(player)
    }

    internal fun setItemDurabilityForTest(playerId: Long, invId: Long, durability: Int) {
        val item = inventories[playerId]?.find { it.id == invId } ?: return
        item.durability = Durability.clamp(durability)
        markInventoryUpdate(playerId, item)
    }

    /** Память процесса пропала, база — нет. Так тест изображает аварийную остановку. */
    internal fun discardMemoryForTest() {
        awaitPersistence()
        flushPersistence()
        chestOpen = null
        dirtyPositions.clear()
        dirtyProgress.clear()
        departed.clear()
        pendingInventoryInserts.clear()
        pendingInventoryDeletes.clear()
        pendingInventoryUpdates.clear()
        pendingPurchases.clear()
        uncommittedPurchases.clear()
        committedPurchases.clear()
        pendingChestOwner = null
        positionCheckpointDue = false
        logPruneBefore = null
        lastPositionSaveAt = null
        lastLogPruneAt = null
        players.clear()
        inventories.clear()
        sessionByPlayer.clear()
        shopCache = null
    }

    /** Фоновый писатель: тик и HTTP только будят его, запись в базу их не держит. */
    fun startPersistenceWriter() {
        if (!persistWriterRunning.compareAndSet(false, true)) return
        persistThread = Thread(this::persistLoop, "game-persist").also { thread ->
            thread.isDaemon = true
            thread.start()
        }
    }

    fun stopPersistenceWriter() {
        if (persistWriterRunning.compareAndSet(true, false)) {
            synchronized(persistSignal) { persistSignal.notifyAll() }
            persistThread?.join(5_000)
            persistThread = null
        }
        flushPersistence()
    }

    /** Будит писателя. Без фонового потока пишет сразу — так живут тесты без тикера. */
    fun requestPersistence() {
        if (!persistWriterRunning.get()) {
            flushPersistence()
            return
        }
        synchronized(persistSignal) {
            persistRequested = true
            persistSignal.notifyAll()
        }
    }

    /**
     * Ждёт записи изменений. С [playerId] — только данных этого игрока, не всей очереди:
     * медленная база другого игрока или непрерывный поток тиков не задерживают ответ.
     * Без аргумента ждёт, пока опустеет вся очередь.
     */
    fun awaitPersistence(playerId: Long? = null) {
        if (playerId != null) {
            if (!persistWriterRunning.get()) {
                flushOwner(playerId)
                return
            }
            requestPersistence()
            flushOwner(playerId)
            return
        }
        if (!persistWriterRunning.get()) {
            flushPersistence()
            return
        }
        requestPersistence()
        synchronized(persistSignal) {
            while (persistWriterRunning.get()) {
                val pending = persistRequested || persistBusy || locked { hasPendingPersist() }
                if (!pending) {
                    lastPersistError?.let { throw it }
                    return
                }
                val error = lastPersistError
                if (error != null && !persistBusy && !persistRequested) throw error
                persistSignal.wait(50)
            }
        }
        flushPersistence()
    }

    /** Для JOIN по токену: узнать id аккаунта до ожидания его записи. */
    fun awaitJoinPersistence(playerId: Long, token: String?): Long? {
        val target = when {
            playerId != 0L -> playerId
            token != null -> cache?.sessionByToken(token)?.playerId
                ?: playerRepo.findBySessionToken(token)?.let { player ->
                    cache?.putSession(token, CachedSession(player.id, player.displayName))
                    player.id
                }
            else -> null
        }
        if (target != null) awaitPersistence(target)
        return target
    }

    /** Пишет накопленные изменения в базу. Вызывать после [locked], не внутри него.
     *  Границу транзакции держит [transactions]: коммит заканчивается до назначения id. */
    fun flushPersistence() {
        var firstError: Exception? = null
        try {
            for (owner in locked {
                if (positionCheckpointDue && dirtyPositions.isEmpty()) positionCheckpointDue = false
                pendingOwners()
            }) {
                try {
                    flushOwner(owner)
                } catch (error: Exception) {
                    if (firstError == null) firstError = error else error.printStackTrace()
                }
            }
        } finally {
            synchronized(persistSignal) { persistSignal.notifyAll() }
        }
        firstError?.let { throw it }
    }

    private fun ownerLock(owner: Long): Any =
        persistOwnerLocks[Math.floorMod(owner.hashCode(), persistOwnerLocks.size)]

    /** Один владелец = один игрок (или [GLOBAL_OWNER] для общих изменений мира). */
    private fun flushOwner(owner: Long) {
        synchronized(ownerLock(owner)) {
            do {
                val job = locked { captureOwnerJob(owner) } ?: return
                try {
                    val write = { writePersistJob(job) }
                    if (transactions == null) write() else transactions.executeWithoutResult { write() }
                } catch (error: Exception) {
                    locked { restorePersistJob(job) }
                    throw error
                }
                val followUp = locked {
                    for (purchase in job.purchases) {
                        uncommittedPurchases.remove(purchase.id)
                        committedPurchases += purchase.id
                        if (committedPurchases.size > PURCHASE_CACHE_SIZE) {
                            committedPurchases.remove(committedPurchases.first())
                        }
                    }
                    var changed = false
                    for ((insert, id) in job.insertedIds) {
                        val item = insert.item
                        val tempId = item.id
                        item.id = id
                        if (remapInventoryDelete(tempId, id)) {
                            changed = true
                        } else if (item.durability != insert.durability) {
                            markInventoryUpdate(owner, item)
                            changed = true
                        }
                    }
                    changed
                }
            } while (followUp)
        }
    }

    private fun persistLoop() {
        while (persistWriterRunning.get()) {
            synchronized(persistSignal) {
                if (!persistRequested && persistWriterRunning.get()) {
                    persistSignal.wait(if (lastPersistError != null) 200L else 0L)
                }
                persistRequested = false
            }
            if (!persistWriterRunning.get()) break
            persistBusy = true
            try {
                while (persistWriterRunning.get()) {
                    flushPersistence()
                    lastPersistError = null
                    if (!locked { hasPendingPersist() }) break
                }
            } catch (error: Exception) {
                lastPersistError = error
                System.err.println("Game persist failed: ${error.message}")
            } finally {
                persistBusy = false
                synchronized(persistSignal) { persistSignal.notifyAll() }
            }
        }
    }

    private fun queueCreep(c: SimCreep, owner: Long) {
        c.revision++
        val pendingOwner = pendingCreeps[c.slot.id]?.first
        pendingCreeps[c.slot.id] = (if (owner == GLOBAL_OWNER) pendingOwner ?: owner else owner) to
            game.server.repositories.CreepState(c.slot.id,c.revision,c.hp,c.x,c.z,c.yaw,
                c.respawnAt,c.lootGold,c.looted)
    }

    private fun hasPendingPersist(): Boolean = pendingCreeps.isNotEmpty() ||
        dirtyProgress.isNotEmpty() || departed.isNotEmpty() ||
            pendingInventoryInserts.isNotEmpty() || pendingInventoryDeletes.isNotEmpty() ||
            pendingInventoryUpdates.isNotEmpty() ||
            pendingPurchases.isNotEmpty() || pendingChestOwner != null || logPruneBefore != null ||
            positionCheckpointDue

    private fun pendingOwners(): Set<Long> {
        val owners = LinkedHashSet<Long>()
        owners += pendingCreeps.values.map { it.first }
        owners += dirtyProgress
        owners += departed.map { it.id }
        owners += pendingInventoryInserts.map { it.first }
        owners += pendingInventoryDeletes.map { it.first }
        owners += pendingInventoryUpdates.values.map { it.owner }
        owners += pendingPurchases.map { it.id.playerId }
        if (positionCheckpointDue) owners += dirtyPositions
        pendingChestOwner?.let { owners += it }
        if (logPruneBefore != null) owners += GLOBAL_OWNER
        return owners
    }

    private fun captureOwnerJob(owner: Long): PersistJob? {
        reconcilePendingInventory()
        if (owner == GLOBAL_OWNER) {
            val pruneBefore = logPruneBefore
            val states = pendingCreeps.values.filter { it.first == owner }
            if (pruneBefore == null && states.isEmpty()) return null
            pendingCreeps.entries.removeAll { it.value.first == owner }
            logPruneBefore = null
            return PersistJob(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), null, pruneBefore, creeps = states)
        }
        val chestOwner = pendingChestOwner?.takeIf { it == owner }
        val wasDirtyProgress = owner in dirtyProgress
        val departedPlayer = departed.find { it.id == owner }
        val progress = when {
            wasDirtyProgress -> (players[owner] ?: departedPlayer)?.let(::progressWrite)
            departedPlayer != null -> progressWrite(departedPlayer)
            else -> null
        }
        check(chestOwner == null || progress != null) { "Missing progress for chest reward owner $owner" }
        val checkpointDue = positionCheckpointDue
        val position = if (checkpointDue && owner in dirtyPositions) {
            val player = players[owner]
            if (player != null && !player.isDead && !wasDirtyProgress) {
                PositionWrite(player.id, player.x, player.y, player.z, player.yaw)
            } else null
        } else null
        val inserts = pendingInventoryInserts.filter { it.first == owner }.map { (_, item) ->
            InventoryInsert(owner, item, item.itemId, Durability.clamp(item.durability))
        }
        val deletes = pendingInventoryDeletes.filter { it.first == owner }
        val updates = pendingInventoryUpdates.values.filter { it.owner == owner }
        val purchases = pendingPurchases.filter { it.id.playerId == owner }
        if (checkpointDue && owner in dirtyPositions) {
            dirtyPositions.remove(owner)
            if (dirtyPositions.isEmpty()) positionCheckpointDue = false
        }
        val states = pendingCreeps.values.filter { it.first == owner }
        if (states.isEmpty() && progress == null && position == null && inserts.isEmpty() && deletes.isEmpty() &&
            updates.isEmpty() && purchases.isEmpty()) {
            return null
        }
        if (wasDirtyProgress) dirtyProgress.remove(owner)
        pendingCreeps.entries.removeAll { it.value.first == owner }
        val leaving = if (departedPlayer != null) {
            departed.removeAll { it.id == owner }
            listOf(departedPlayer)
        } else emptyList()
        if (inserts.isNotEmpty()) pendingInventoryInserts.removeAll { it.first == owner }
        if (deletes.isNotEmpty()) pendingInventoryDeletes.removeAll { it.first == owner }
        for (update in updates) pendingInventoryUpdates.remove(update.id)
        if (purchases.isNotEmpty()) pendingPurchases.removeAll { it.id.playerId == owner }
        if (chestOwner != null) pendingChestOwner = null
        return PersistJob(
            progress?.let(::listOf) ?: emptyList(),
            position?.let(::listOf) ?: emptyList(),
            inserts, deletes, purchases, chestOwner, null, leaving, creeps = states, updates = updates,
        )
    }

    private fun restorePersistJob(job: PersistJob) {
        for ((owner,state) in job.creeps) {
            if ((pendingCreeps[state.id]?.second?.revision ?: -1) < state.revision)
                pendingCreeps[state.id] = owner to state
        }
        val departedIds = job.departed.mapTo(HashSet()) { it.id }
        dirtyProgress += job.progress.map { it.id }.filter { it in players || it !in departedIds }
        dirtyPositions += job.positions.map { it.id }
        val present = departed.mapTo(HashSet()) { it.id }
        for (player in job.departed) {
            if (player.id !in present && player.id !in players) departed += player
        }
        pendingInventoryInserts += job.inserts.map { it.owner to it.item }
        pendingInventoryDeletes += job.deletes
        for (update in job.updates) {
            if (pendingInventoryDeletes.none { it.second == update.id }) {
                pendingInventoryUpdates.putIfAbsent(update.id, update)
            }
        }
        pendingPurchases += job.purchases
        if (job.chestOwner != null) pendingChestOwner = job.chestOwner
        if (job.pruneBefore != null) logPruneBefore = job.pruneBefore
        if (job.positions.isNotEmpty()) positionCheckpointDue = true
    }

    /** После неудачной записи вставка и расход одного временного id снова лежат в одной очереди. */
    private fun reconcilePendingInventory() {
        val cancelled = pendingInventoryInserts.mapNotNull { (_, item) ->
            item.id.takeIf { tempId -> tempId < 0L && pendingInventoryDeletes.any { it.second == tempId } }
        }.toHashSet()
        if (cancelled.isEmpty()) return
        pendingInventoryInserts.removeAll { (_, item) -> item.id in cancelled }
        pendingInventoryDeletes.removeAll { it.second in cancelled }
    }

    private fun writePersistJob(job: PersistJob) {
        for ((_,state) in job.creeps) objectRepo.saveCreep(state)
        for (row in job.progress) {
            val dbPlayer = playerRepo.findById(row.id).orElse(null)
            if (dbPlayer == null) {
                check(job.chestOwner != row.id) { "Missing player for chest reward owner ${row.id}" }
                continue
            }
            playerRepo.save(dbPlayer.withProgress(row.characterProgress).copy(
                gold = row.gold,
                xp = row.xp,
                pistolLoaded = row.pistolLoaded,
                legWound = row.legWound,
                armWound = row.armWound,
                legBleed = row.legBleed,
                armBleed = row.armBleed,
                legBleedRate = row.legBleedRate,
                armBleedRate = row.armBleedRate,
                swordDurability = row.swordDurability,
                pistolDurability = row.pistolDurability,
                wardrobe = row.wardrobe,
                questStep = row.questStep,
                questCount = row.questCount,
                bellQuest = row.bellQuest,
                laboratory = row.laboratory,
                level = row.level,
                hp = row.hp,
                x = row.x,
                y = row.y,
                z = row.z,
                yaw = row.yaw,
            ))
        }
        for (row in job.positions) {
            playerRepo.savePosition(row.id, row.x, row.y, row.z, row.yaw)
        }
        for (insert in job.inserts) {
            val saved = inventoryRepo.save(Inventory(
                playerId = insert.owner, itemId = insert.itemId, durability = insert.durability,
            ))
            job.insertedIds += insert to saved.id
        }
        for (update in job.updates) {
            inventoryRepo.updateDurability(update.id, update.durability)
        }
        for ((_, id) in job.deletes) {
            if (id > 0L) inventoryRepo.deleteById(id)
        }
        for (purchase in job.purchases) purchaseRepo.save(purchase)
        if (job.chestOwner != null) check(objectRepo.open(chest.id)) { "Could not persist opening chest ${chest.id}" }
        job.pruneBefore?.let { movementLogRepo.deleteByCreatedAtBefore(it) }
    }

    private fun progressWrite(player: SimPlayer) = ProgressWrite(
        id = player.id,
        gold = player.gold,
        xp = player.xp,
        characterProgress = player.progress,
        pistolLoaded = player.pistolLoaded,
        legWound = player.wounds.legSeconds,
        armWound = player.wounds.armSeconds,
        legBleed = player.wounds.legBleedSeconds,
        armBleed = player.wounds.armBleedSeconds,
        legBleedRate = player.wounds.legBleedRate,
        armBleedRate = player.wounds.armBleedRate,
        swordDurability = Durability.clamp(player.swordDurability),
        pistolDurability = Durability.clamp(player.pistolDurability),
        wardrobe = player.wardrobe.code,
        questStep = player.adventure.questStep,
        questCount = player.adventure.questCount,
        bellQuest = player.bellQuest,
        laboratory = player.laboratory,
        level = player.level,
        hp = player.hp,
        x = player.x,
        y = player.y,
        z = player.z,
        yaw = player.yaw,
    )

    internal fun snapshot(selfId: Long): WorldSnapshot {
        val now = clock()
        return WorldSnapshot(
        selfId = selfId,
        players = players.values.map { player ->
            PlayerSnapshot(
                id = player.id,
                x = player.x, y = player.y, z = player.z, yaw = player.yaw,
                hp = player.hp, maxHp = player.maxHp,
                gold = player.gold, xp = player.xp, level = player.level,
                isDead = player.isDead, respawnTimer = player.respawnTimer,
                respawnCount = player.respawnCount,
                wardrobe = player.wardrobe,
                blocking = player.blocking(now),
                bellQuest = player.bellQuest, laboratory = player.laboratory,
                weapon = player.weapon, pistolLoaded = player.pistolLoaded,
                reloadSeconds = player.reloadAt?.let { ((it - now) / 1_000_000_000f).coerceAtLeast(0f) } ?: 0f,
                swordSkill = player.progress.skillLevel(Skill.ONE_HANDED),
                swordSwing = player.swingSerial,
                swordSwingAge = player.lastSwingAt?.let { ((now - it) / 1_000_000_000f).coerceIn(0f, 1f) } ?: 0f,
                swordSwingStartsAtWindup = player.swingStartsAtWindup,
                swordSwingStage = player.swingStage, swordSwingLinked = player.swingLinked,
                swordSwingLinking = player.swingLinking,
                stamina = player.stamina,
                exhausted = player.exhausted,
                dodgeSerial = player.dodgeSerial,
                dodgeAge = player.dodgeStartedAt?.let { ((now - it) / 1_000_000_000f) }
                    ?.takeIf { it >= 0f && it < StaminaRules.DODGE_SECONDS } ?: -1f,
                dodgeDirX = player.dodgeDirX,
                dodgeDirZ = player.dodgeDirZ,
                stance = player.stance,
                legWound = player.wounds.legSeconds,
                armWound = player.wounds.armSeconds,
                legBleed = player.wounds.legBleedSeconds,
                armBleed = player.wounds.armBleedSeconds,
                legBleedRate = player.wounds.legBleedRate,
                armBleedRate = player.wounds.armBleedRate,
                swordDurability = Durability.clamp(player.swordDurability),
                pistolDurability = Durability.clamp(player.pistolDurability),
                crouching = player.crouching,
                ridingHorseId = player.ridingHorseId,
                galloping = player.galloping,
            )
        },
        entities = creeps.map { creep ->
            EntitySnapshot(
                id = creep.slot.id,
                x = creep.x, y = Terrain.walkingHeight(creep.x, creep.z), z = creep.z, yaw = creep.yaw,
                type = if (creep.bandit) Flintlock.BANDIT_TYPE else WorldRules.CREEP_TYPE,
                hp = creep.hp, maxHp = creep.maxHp,
                isDead = creep.isDead,
                windup = creep.strikeAt != null && !creep.isDead,
                weapon = if (creep.bandit) creep.arms.weapon else Weapon.SWORD,
                attackProgress = if (creep.bandit && creep.strikeAt != null && !creep.isDead)
                    (1f - (creep.strikeAt!! - now) / CombatRules.WINDUP_NANOS.toFloat()).coerceIn(0f, 1f) else -1f,
            )
        } + watch.map { guard ->
            EntitySnapshot(guard.id,guard.x,Terrain.walkingHeight(guard.x,guard.z),guard.z,
                guard.yaw,WorldRules.CITY_GUARD_TYPE,guard.warnings,3,
                windup = guard.target == selfId,
                weapon = if (guard.warnings >= 3) Weapon.SWORD else Weapon.HOLSTERED,
                attackProgress = if (now < guard.attackEndsAt)
                    ((now - (guard.attackEndsAt - 500_000_000L)) / 500_000_000f).coerceIn(0f, 1f) else -1f)
        } + townResidents.snapshots(),
        chests = listOf(chest.copy(isOpen = isChestOpen())),
        // Каталог лавки — всем, инвентарь — только тому, кто спросил
        shop = shopItems().map { ShopEntry(it.id, it.type, it.name, it.price) },
        inventory = inventories[selfId]?.map { InventoryEntry(it.id, it.itemId, it.durability) } ?: emptyList(),
        adventure = players[selfId]?.let { it.adventure.snapshot() },
        combat = players[selfId]?.combat?.toList().orEmpty(),
        progress = players[selfId]?.progress,
        projectiles = bullets.map { it.projectile.view() },
        worldTimeMillis = System.currentTimeMillis(),
        horses = horses.values.map { horse ->
            HorseSnapshot(
                id = horse.id,
                x = horse.x,
                y = Terrain.walkingHeight(horse.x, horse.z),
                z = horse.z,
                yaw = horse.yaw,
                riderId = horse.riderId,
                galloping = horse.galloping,
            )
        },
    )
    }

    private data class FlyingShot(
        val projectile: Flintlock.Projectile, val owner: SimPlayer?, val stance: CombatStance = CombatStance.NEUTRAL,
        val damageFactor: Float = 1f,
    )

    private data class ProgressWrite(
        val id: Long,
        val gold: Int,
        val xp: Int,
        val characterProgress: CharacterProgress,
        val pistolLoaded: Boolean,
        val legWound: Float,
        val armWound: Float,
        val legBleed: Float,
        val armBleed: Float,
        val legBleedRate: Float,
        val armBleedRate: Float,
        val swordDurability: Int,
        val pistolDurability: Int,
        val wardrobe: Int,
        val questStep: Int,
        val questCount: Int,
        val bellQuest: Int,
        val laboratory: Int,
        val level: Int,
        val hp: Int,
        val x: Float,
        val y: Float,
        val z: Float,
        val yaw: Float,
    )

    private data class PositionWrite(val id: Long, val x: Float, val y: Float, val z: Float, val yaw: Float)

    private data class InventoryInsert(val owner: Long, val item: SimItem, val itemId: Long, val durability: Int)
    private data class InventoryUpdate(val owner: Long, val id: Long, val durability: Int)

    private class PersistJob(
        val progress: List<ProgressWrite>,
        val positions: List<PositionWrite>,
        val inserts: List<InventoryInsert>,
        val deletes: List<Pair<Long, Long>>,
        val purchases: List<PurchaseRequest>,
        val chestOwner: Long?,
        val pruneBefore: ZonedDateTime?,
        val departed: List<SimPlayer> = emptyList(),
        val creeps: List<Pair<Long, game.server.repositories.CreepState>> = emptyList(),
        val updates: List<InventoryUpdate> = emptyList(),
        val insertedIds: MutableList<Pair<InventoryInsert, Long>> = mutableListOf(),
    )

    private class SimItem(
        var id: Long,
        val itemId: Long,
        val type: String,
        var durability: Int = Durability.MAX,
    )

    private class SimShopItem(val id: Long, val type: String, val name: String, val price: Int)

    private fun SimPlayer.consumeMovementTime(now: Long): Float {
        val elapsed = now - updatedAt
        if (elapsed <= 0) return 0f
        updatedAt = now
        return (elapsed / 1_000_000_000.0).toFloat().coerceAtMost(WorldCollision.POSE_BUDGET_SECONDS)
    }

    private data class SimPlayer(
        val id: Long,
        var x: Float,
        var y: Float,
        var z: Float,
        var yaw: Float,
        var updatedAt: Long,
        var poseBudget: WorldCollision.PoseBudget = WorldCollision.PoseBudget(),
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
        var lastHitSwingSerial: Long = -1L,
        var pendingAttackAt: Long? = null,
        var pendingAttackTargetId: Long? = null,
        var pendingAttackSerial: Long? = null,
        var swingSerial: Long = 0,
        var lastSwingAt: Long? = null,
        var swingStartsAtWindup: Boolean = false,
        var swingStage: Int = 1,
        var swingLinked: Boolean = false,
        var swingLinking: Boolean = false,
        var paidSwingSerial: Long = -1L,
        var stamina: Float = StaminaRules.MAX,
        var exhausted: Boolean = false,
        var wasSprinting: Boolean = false,
        var staminaAt: Long,
        var recoveryReadyAt: Long = Long.MIN_VALUE,
        var lastMovedAt: Long,
        var dodgeStartedAt: Long? = null,
        var dodgeReadyAt: Long = Long.MIN_VALUE,
        var dodgeSerial: Long = 0,
        var dodgeDirX: Float = 0f,
        var dodgeDirZ: Float = 0f,
        var respawnCount: Int = 0,
        var adventure: AdventureState = AdventureState(),
        var progress: CharacterProgress = CharacterProgress.START,
        var wardrobe: Wardrobe = Wardrobe(),
        val combat: ArrayDeque<CombatEvent> = ArrayDeque(),
        var counterAt: Long? = null,
        var guardAt: Long? = null,
        val guard: SwordGuard = SwordGuard(CombatRules.NETWORK_ALLOWANCE),
        var stance: CombatStance = CombatStance.NEUTRAL,
        var stanceReadyAt: Long = Long.MIN_VALUE,
        /** Стойка, в которой начат текущий взмах: удар не меняет множитель на лету. */
        var swingStance: CombatStance = CombatStance.NEUTRAL,
        var laboratory: Int = 0,
        var bellQuest: Int = 0,
        var weapon: Weapon = Weapon.SWORD,
        var pistolLoaded: Boolean = true,
        var reloadAt: Long? = null,
        var weaponReadyAt: Long = Long.MIN_VALUE,
        var wounds: Wounds = Wounds.NONE,
        var woundsAt: Long = 0L,
        var bleedCarry: Float = 0f,
        var swordDurability: Int = Durability.MAX,
        var pistolDurability: Int = Durability.MAX,
        var crouching: Boolean = false,
        var ridingHorseId: Long = 0L,
        var galloping: Boolean = false,
    ) {
        fun feet() = ShotPoint(x, y, z)
        fun receive(event: CombatEvent) {
            if (combat.size == 16) combat.removeFirst()
            combat.addLast(event)
        }

        fun blocking(now: Long) = !isDead && guardAt?.let { now - it in 0L..650_000_000L } == true
        fun dodging(now: Long): Boolean {
            val started = dodgeStartedAt ?: return false
            return now >= started && now - started < StaminaRules.nanos(StaminaRules.DODGE_SECONDS)
        }
    }

    private class SimCreep(val slot: CreepCamp.Spawn) {
        var revision = 0L
        var respawnAt = 0L
        var looted = false
        var lootGold = 0
        val navigation = CreepNavigation()
        var x = slot.x
        var z = slot.z
        var yaw = 0f
        val bandit = slot == Flintlock.bandit
        val maxHp = if (bandit) Flintlock.BANDIT_HP else CreepCamp.HP
        var staggerUntil = Long.MIN_VALUE
        var arms = BanditArms()
        var hp = maxHp
        fun feet() = ShotPoint(x, Terrain.walkingHeight(x, z), z)
        val isDead get() = hp == 0
        var lastAttackAt: Long? = null
        var diedAt = 0L
        var strikeAt: Long? = null
        var victim = 0L
        /** Игрок, которого крип заметил или который его ударил; 0 — никого. */
        var alertPlayer: Long = 0L
        var alertUntil: Long = 0L

        fun beginSwing(player: SimPlayer, now: Long) {
            victim = player.id
            strikeAt = now + if (slot.id == Laboratory.GUARDIAN) GUARDIAN_WINDUP_NANOS else CombatRules.WINDUP_NANOS
            yaw = atan2(player.x - x, z - player.z)
        }
    }

    private class SimHorse(spawn: HorseSpawn) {
        val id = spawn.id
        var x = spawn.x
        var z = spawn.z
        var yaw = spawn.yaw
        var riderId = 0L
        var galloping = false
    }

    private companion object {
        // Игроки получают id >= 1, поэтому 0 — владелец общих данных (сундук и уборка лога)
        const val GLOBAL_OWNER = 0L
        private const val PURCHASE_CACHE_SIZE = 1024
        const val TURN_SPEED = 1.5f
        const val MAX_DT = 0.1f
        const val POSITION_SAVE_INTERVAL_NANOS = 5_000_000_000L
        const val SESSION_TIMEOUT_NANOS = 30_000_000_000L
        const val IDLE_AFTER_NANOS = 100_000_000L
        const val DODGE_NETWORK_ALLOWANCE_NANOS = 100_000_000L
        const val DODGE_GROUND_TOLERANCE = 0.2f
        // Карта на клиенте — пол от −30 до 30 (Chunk.createGround); дальше её края сервер не пускает
        const val LIMIT = WorldCollision.MAP_LIMIT

        // Здоровье и урон игрока растут с уровнем — см. Leveling
        val ATTACK_COOLDOWN_NANOS = (WorldRules.ATTACK_COOLDOWN * 1_000_000_000L).toLong()

        val CREEP_ATTACK_COOLDOWN_NANOS = (CombatRules.CREEP_ATTACK_COOLDOWN * 1_000_000_000L).toLong()
        const val CREEP_RESPAWN_NANOS = CreepCamp.RESPAWN_SECONDS * 1_000_000_000L
        val ALERT_MEMORY_NANOS = (StealthRules.ALERT_MEMORY_SECONDS * 1_000_000_000L).toLong()
        const val LOSE_PLAYER_RANGE = 14f
        val COUNTER_NANOS = (CombatRules.COUNTER_SECONDS * 1_000_000_000L).toLong()
        val GUARDIAN_WINDUP_NANOS = (CombatRules.GUARDIAN_WINDUP_SECONDS * 1_000_000_000L).toLong()

        // Лог движения хранится сутки, уборка — не чаще раза в час
        const val LOG_PRUNE_INTERVAL_NANOS = 3_600_000_000_000L
        val LOG_RETENTION: Duration = Duration.ofDays(1)
    }
}
