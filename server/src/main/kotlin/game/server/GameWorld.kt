package game.server

import game.server.auth.PasswordHash
import game.server.auth.newSessionToken
import game.server.entities.Inventory
import game.server.entities.MovementLog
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
import game.shared.GameItems
import game.shared.InventoryEntry
import game.shared.Leveling
import game.shared.PlayerSnapshot
import game.shared.ShopEntry
import game.shared.WorldSnapshot
import game.shared.AdventureState
import game.shared.CombatEvent
import game.shared.CombatKind
import game.shared.FirstQuest
import game.shared.QuestTarget
import game.shared.QuestType
import game.shared.Attribute
import game.shared.CharacterProgress
import game.shared.SkillBook
import game.shared.SkillStage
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
import game.shared.Weapon
import game.shared.Flintlock
import game.shared.ShotPoint
import game.shared.ShotTarget
import game.shared.BanditArms
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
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
    private val purchaseRepo: PurchaseRequestRepository,
    private val objectRepo: WorldObjectRepository,
    private val transactions: TransactionTemplate? = null,
) {
    private val lock = Any()
    private val players = LinkedHashMap<Long, SimPlayer>()
    private val sessionByPlayer = HashMap<Long, String>()
    private val random = SecureRandom()
    private val creeps = (CreepCamp.slots + Flintlock.bandit).map(::SimCreep)
    private val bullets = mutableListOf<FlyingShot>()
    private var nextCombatEvent = 0L
    private var chestOpen: Boolean? = null
    private val dirtyPositions = mutableSetOf<Long>()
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
            progress = CharacterProgress.decode(dbPlayer.characterProgress),
            wardrobe = Wardrobe(dbPlayer.wardrobe),
            pistolLoaded = dbPlayer.pistolLoaded,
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
        val dt = player.consumeMovementTime(clock())
        val yaw = player.yaw + turn * TURN_SPEED * dt
        val length = kotlin.math.hypot(forward.toFloat(), strafe.toFloat()).coerceAtLeast(1f)
        val step = WorldCollision.WALK_SPEED * dt / length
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
        updatePosition(player, next.first, next.second, next.third, yaw)
        movementLogRepo.save(MovementLog(
            playerId = playerId,
            x = player.x, y = player.y, z = player.z, yaw = player.yaw
        ))

        return snapshot(playerId)
    }

    @Transactional
    fun setPose(playerId: Long, x: Float, y: Float, z: Float, yaw: Float, respawnCount: Int?, blocking: Boolean = false): WorldSnapshot? {
        val player = activePlayer(playerId) ?: return null
        if (player.isDead || (respawnCount ?: 0) != player.respawnCount) return snapshot(playerId)
        val now = clock()
        player.guardAt = if (blocking && player.weapon == Weapon.SWORD && now >= player.weaponReadyAt) now else null
        val elapsed = player.consumeMovementTime(now)
        val (nx, ny, nz) = WorldCollision.resolvePose(player.x, player.y, player.z, x, y, z, elapsed, player.poseBudget)
        updatePosition(player, nx, ny, nz, yaw)
        movementLogRepo.save(MovementLog(
            playerId = playerId,
            x = player.x, y = player.y, z = player.z, yaw = player.yaw
        ))

        return snapshot(playerId)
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

    fun attack(playerId: Long, targetId: Long?): Boolean {
        val attacker = activePlayer(playerId) ?: return false
        val now = clock()
        if (attacker.isDead || attacker.weapon != Weapon.SWORD || now < attacker.weaponReadyAt || attacker.blocking(now)) return false

        val creep = nearestCreep(attacker, ATTACK_RANGE, targetId) ?: return targetId == null
        if (attacker.lastAttackAt?.let { now - it < ATTACK_COOLDOWN_NANOS } == true) return true
        val damage = Leveling.attackDamage(attacker.level) + itemBonuses(attacker.id).damage +
            attacker.progress.meleeDamageBonus()
        val counter = attacker.counterAt?.let { now - it <= COUNTER_NANOS } == true
        val power = if (counter) damage + damage / 3 else damage
        hitCreep(creep, attacker, power, Skill.ONE_HANDED, now, counter)
        attacker.lastAttackAt = now
        attacker.counterAt = null
        return true
    }

    private fun hitCreep(creep: SimCreep, attacker: SimPlayer, power: Int, skill: Skill, now: Long, counter: Boolean = false) {
        val dealt = minOf(creep.hp, power)
        if (creep.hp == dealt) {
            val quest = AdventureState(attacker.adventure.questStep, attacker.adventure.questCount)
            if (!creep.bandit) quest.progress(QuestType.KILL, QuestTarget.CREEP)
            val lab = if (creep.slot.id == Laboratory.GUARDIAN &&
                attacker.laboratory in Laboratory.UNSTARTED..Laboratory.BRIEFED) Laboratory.CABINET_UNLOCKED
                else attacker.laboratory
            val trained = attacker.progress.practice(skill, CharacterProgress.COMBAT_XP)
            reward(attacker, CREEP_GOLD_REWARD, CREEP_XP_REWARD,
                attacker.copy(adventure = quest, laboratory = lab, progress = trained))
            attacker.adventure = quest
            attacker.laboratory = lab
            creep.diedAt = now
        }
        creep.hp -= dealt
        record(attacker, if (counter) CombatKind.CRITICAL else CombatKind.HIT, dealt,
            creep.x, Terrain.walkingHeight(creep.x, creep.z) + 0.85f, creep.z)
    }

    fun equip(id: Long, weapon: Weapon): Outcome {
        val player = activePlayer(id) ?: return Outcome.Refused("Игрок не найден")
        if (player.isDead) return Outcome.Refused("Дождитесь возрождения")
        if (player.weapon != weapon) {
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
        if (player.isDead || player.weapon != Weapon.PISTOL || now < player.weaponReadyAt)
            return Outcome.Refused("Пистолет ещё не готов")
        if (player.pistolLoaded || player.reloadAt != null) return Outcome.Ok(snapshot(id))
        if (ammo(id) == null) return Outcome.Refused("Нет пуль")
        player.reloadAt = now + (Flintlock.reloadSeconds(player.progress.skillLevel(Skill.PISTOLS)) * 1_000_000_000L).toLong()
        return Outcome.Ok(snapshot(id))
    }

    fun fire(id: Long, pitch: Float): Outcome {
        val player = activePlayer(id) ?: return Outcome.Refused("Игрок не найден")
        if (player.isDead || player.weapon != Weapon.PISTOL || clock() < player.weaponReadyAt)
            return Outcome.Refused("Пистолет ещё не готов")
        if (!player.pistolLoaded) return Outcome.Refused("Пистолет не заряжен")
        saveProgress(player.copy(pistolLoaded = false))
        player.pistolLoaded = false
        startShot(player.feet(), player.yaw, pitch,
            Flintlock.spread(player.progress.attribute(Attribute.DEXTERITY), player.progress.skillLevel(Skill.PISTOLS)), player)
        return Outcome.Ok(snapshot(id))
    }

    private fun ammo(id: Long) = inventories[id]?.firstOrNull { it.type == GameItems.PISTOL_AMMO }

    private fun finishReloads(now: Long) {
        for (player in players.values) {
            val deadline = player.reloadAt ?: continue
            if (now < deadline) continue
            val round = ammo(player.id)
            if (!player.isDead && round != null) {
                val persist = {
                    saveProgress(player.copy(pistolLoaded = true))
                    inventoryRepo.deleteById(round.id)
                }
                if (transactions == null) persist() else transactions.executeWithoutResult { persist() }
                inventories[player.id]?.remove(round)
                player.pistolLoaded = true
            }
            player.reloadAt = null
        }
    }

    private fun startShot(feet: ShotPoint, yaw: Float, pitch: Float, spread: Float, shooter: SimPlayer?) {
        val muzzle = Flintlock.muzzle(feet)
        bullets += FlyingShot(Flintlock.fire(muzzle, yaw, pitch, spread), shooter)
        for (observer in players.values) {
            if (observer.feet().distanceSquared(muzzle) < 28f * 28f)
                record(observer, CombatKind.SHOT, 0, muzzle.x, muzzle.y, muzzle.z)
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
            val damage = Flintlock.damage(result.elapsed, owner == null)
            if (owner == null) {
                players[id]?.takeUnless { it.isDead }?.let { hurtPlayer(it, damage, now) }
            } else {
                creeps.firstOrNull { it.slot.id == id && !it.isDead }?.let {
                    hitCreep(it, owner, damage, Skill.PISTOLS, now)
                }
            }
        }
    }

    private fun record(
        player: SimPlayer, kind: CombatKind, amount: Int,
        x: Float = player.x, y: Float = player.y + 1.5f, z: Float = player.z,
    ) {
        if (player.combat.size == 16) player.combat.removeFirst()
        player.combat.addLast(CombatEvent(
            ++nextCombatEvent, kind, amount, x, y, z, player.x, player.y + 0.95f, player.z,
        ))
    }

    @Transactional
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

    @Transactional
    fun interact(playerId: Long, targetId: Long): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        if (player.isDead) return Outcome.Refused("Player is dead")
        if (targetId == GameItems.MERCHANT_ID) {
            if (!GameItems.isNearMerchant(player.x, player.z) || kotlin.math.abs(player.y) > WorldRules.INTERACTION_RANGE) {
                return Outcome.Refused("Торговец слишком далеко")
            }
            if (player.adventure.progress(QuestType.TALK, QuestTarget.MERCHANT)) {
                reward(player, FirstQuest.GOLD, FirstQuest.XP, player.copy(
                    progress = player.progress.practice(Skill.ELOQUENCE, CharacterProgress.TASK_XP),
                ))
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
        if (objectRepo.open(chest.id)) {
            val before = player.copy()
            val questStep = player.adventure.questStep
            val questCount = player.adventure.questCount
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
                    override fun afterCompletion(status: Int) {
                        if (status == TransactionSynchronization.STATUS_COMMITTED) return
                        chestOpen = null
                        player.gold = before.gold
                        player.xp = before.xp
                        player.level = before.level
                        player.maxHp = before.maxHp
                        player.hp = before.hp
                        player.adventure.questStep = questStep
                        player.adventure.questCount = questCount
                    }
                })
            }
            player.adventure.progress(QuestType.COLLECT, QuestTarget.CHEST)
            reward(player, CHEST_GOLD_REWARD, 0)
        }
        chestOpen = true
        return Outcome.Ok(snapshot(playerId))
    }

    private fun isChestOpen(): Boolean =
        chestOpen ?: objectRepo.isOpen(chest.id).also { chestOpen = it }

    private fun distanceTo(player: SimPlayer, x: Float, y: Float, z: Float) =
        WorldRules.distanceSquared(x - player.x, y - player.y, z - player.z)

    private fun itemBonuses(playerId: Long) = GameItems.bonusOf(inventories[playerId].orEmpty().map { it.type })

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
    @Transactional
    fun buy(playerId: Long, itemId: Long, requestKey: String? = null): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        if (requestKey != null && purchaseRepo.existsById(PurchaseRequestKey(playerId, requestKey))) {
            return Outcome.Ok(snapshot(playerId))
        }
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
        if (requestKey != null) {
            purchaseRepo.save(PurchaseRequest(PurchaseRequestKey(playerId, requestKey), item.id))
        }
        return Outcome.Ok(snapshot(playerId))
    }

    /** Использовать расходник (зелье) и сохранить восстановленное здоровье. */
    @Transactional
    fun use(playerId: Long, invId: Long): Outcome {
        val player = activePlayer(playerId) ?: return Outcome.Refused("Unknown player")
        if (player.isDead) return Outcome.Refused("Player is dead")
        val item = inventories[playerId]?.find { it.id == invId } ?: return Outcome.Refused("No such item")
        SkillBook.forItem(item.type)?.let { book ->
            val studied = player.progress.read(book) ?: return Outcome.Refused("Эта книга уже прочитана")
            inventoryRepo.deleteById(invId)
            saveProgress(player.copy(progress = studied))
            player.progress = studied
            inventories[playerId]?.remove(item)
            return Outcome.Ok(snapshot(playerId))
        }
        if (!GameItems.isConsumable(item.type)) return Outcome.Refused("Item is not consumable")

        takeItem(playerId, invId)
        val amount = minOf(player.maxHp - player.hp, GameItems.statsOf(item.type).heal)
        player.hp += amount
        if (amount > 0) record(player, CombatKind.HEAL, amount)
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
            characterProgress = player.progress.encode(includeRighteousness = true),
            pistolLoaded = player.pistolLoaded,
            wardrobe = player.wardrobe.code,
            questStep = player.adventure.questStep,
            questCount = player.adventure.questCount,
            bellQuest = player.bellQuest, laboratory = player.laboratory,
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
        savePositions(now)
        finishReloads(now)
        updateCamp(now)
        pruneMovementLogs(now)
    }

    /** Молчащий игрок выходит из мира. Прогресс и секрет сессии в базе остаются. */
    private fun dropExpired(now: Long) {
        val stale = players.values.filter { now - it.lastSeenAt >= SESSION_TIMEOUT_NANOS }.map { it.id }
        for (id in stale) leave(id)
    }

    private fun savePositions(now: Long) {
        val last = lastPositionSaveAt
        if (last != null && now - last < POSITION_SAVE_INTERVAL_NANOS) return
        val pending = dirtyPositions.iterator()
        while (pending.hasNext()) {
            val player = players.getValue(pending.next())
            if (!player.isDead) playerRepo.savePosition(player.id, player.x, player.y, player.z, player.yaw)
            pending.remove()
        }
        lastPositionSaveAt = now
    }

    private fun updateCamp(now: Long) {
        val dt = lastTickAt?.let { ((now - it) / 1_000_000_000.0).toFloat().coerceIn(0f, MAX_DT) } ?: 0f
        lastTickAt = now
        advanceShots(now, dt)
        for (creep in creeps) updateCreep(creep, now, dt)
    }

    private fun updateCreep(creep: SimCreep, now: Long, dt: Float) {
        if (creep.isDead) {
            if (now - creep.diedAt >= CREEP_RESPAWN_NANOS) {
                creep.hp = creep.maxHp
                creep.arms = BanditArms()
                creep.navigation.reset()
                creep.strikeAt = null
                creep.x = creep.slot.x
                creep.z = creep.slot.z
                creep.yaw = 0f
                creep.lastAttackAt = null
            }
            return
        }
        if (dt == 0f) return

        creep.strikeAt?.let { deadline ->
            if (now >= deadline) {
                creep.strikeAt = null
                creep.lastAttackAt = now
                val victim = players[creep.victim]
                if (victim != null && !victim.isDead && sessionIsActive(victim,now) &&
                    distanceTo(victim,creep.x,Terrain.walkingHeight(creep.x,creep.z),creep.z) <= 1.7f*1.7f &&
                    creep.navigation.canReach(creep.x,creep.z,victim.x,victim.z))
                    damagePlayer(victim,creep,now,heavy = true)
            }
            return
        }
        val target = players.values.asSequence()
            .filter { !it.isDead && sessionIsActive(it, now) }
            .map { it to distanceTo(it, creep.x, Terrain.walkingHeight(creep.x, creep.z), creep.z) }
            .filter { (target, distance) ->
                val range = target.progress.detectionRange(target.wardrobe.detectionRange + if (creep.bandit) 1f else 0f)
                distance <= range * range
            }
            .minByOrNull { (_, distance) -> distance }
        val (player, distance) = target ?: run {
            if (creep.bandit) creep.arms.update(dt, Float.POSITIVE_INFINITY, false)
            moveCreep(creep, creep.slot.x, creep.slot.z, CREEP_SPEED * dt)
            return
        }
        if (creep.bandit) {
            val origin = Flintlock.muzzle(creep.feet())
            val goal = player.feet().let { it.copy(y = it.y + 1.05f) }
            val clear = Flintlock.clearLine(origin, goal)
            creep.yaw = atan2(player.x - creep.x, creep.z - player.z)
            when (creep.arms.update(dt, sqrt(distance), clear)) {
                BanditArms.Action.APPROACH -> moveCreep(creep, player.x, player.z, CREEP_SPEED * dt)
                BanditArms.Action.SWING -> damagePlayer(player, creep, now)
                BanditArms.Action.FIRE -> startShot(creep.feet(), creep.yaw, Flintlock.pitch(origin, goal), 0.14f, null)
                BanditArms.Action.WAIT -> Unit
            }
            return
        }
        if (distance <= CREEP_ATTACK_RANGE * CREEP_ATTACK_RANGE &&
            creep.navigation.canReach(creep.x,creep.z,player.x,player.z)) {
            if (creep.lastAttackAt?.let { now - it < CREEP_ATTACK_COOLDOWN_NANOS } != true) {
                if (creep.slot.id == Laboratory.GUARDIAN) {
                    creep.victim = player.id
                    creep.strikeAt = now + 750_000_000L
                    creep.yaw = atan2(player.x-creep.x,creep.z-player.z)
                } else {
                    damagePlayer(player, creep, now)
                    creep.lastAttackAt = now
                }
            }
        } else {
            moveCreep(creep, player.x, player.z, CREEP_SPEED * dt)
        }
    }

    private fun moveCreep(creep: SimCreep, x: Float, z: Float, maxStep: Float) {
        val (nextX,nextZ) = creep.navigation.step(creep.x,creep.z,x,z,maxStep)
        if (nextX != creep.x || nextZ != creep.z) creep.yaw = atan2(nextX-creep.x,creep.z-nextZ)
        creep.x = nextX
        creep.z = nextZ
    }

    private fun damagePlayer(player: SimPlayer, creep: SimCreep, now: Long, heavy: Boolean = false) {
        val damage = maxOf(1, (if (heavy) 18 else CREEP_ATTACK_DAMAGE) - itemBonuses(player.id).defense - player.wardrobe.protection)
        val blocked = if (!heavy && player.blocking(now))
            WorldRules.blockedDamage(damage, player.yaw, creep.x-player.x, creep.z-player.z) else 0
        if (blocked > 0 && player.progress.skillStage(Skill.ONE_HANDED) >= SkillStage.TRAINED) player.counterAt = now
        if (blocked > 0) record(player, CombatKind.ABSORBED, blocked, y = player.y + 1.75f)
        hurtPlayer(player, damage - blocked, now, mitigated = true)
    }

    private fun hurtPlayer(player: SimPlayer, power: Int, now: Long, mitigated: Boolean = false) {
        val damage = if (mitigated) power else maxOf(1, power - itemBonuses(player.id).defense - player.wardrobe.protection)
        val dealt = minOf(player.hp, damage)
        if (dealt == 0) return
        record(player, CombatKind.HURT, dealt)
        val hp = player.hp - dealt
        saveProgress(player.copy(hp = hp))
        player.hp = hp
        if (hp == 0) {
            player.isDead = true
            player.guardAt = null
            player.reloadAt = null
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
                player.poseBudget = WorldCollision.PoseBudget()
                player.lastAttackAt = null
                player.respawnCount++
                player.counterAt = null
                player.weapon = Weapon.SWORD
                player.weaponReadyAt = Long.MIN_VALUE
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
        dirtyPositions.remove(playerId)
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

    /** Память процесса пропала, база — нет. Так тест изображает аварийную остановку. */
    internal fun discardMemoryForTest() {
        chestOpen = null
        dirtyPositions.clear()
        lastPositionSaveAt = null
        players.clear()
        inventories.clear()
        sessionByPlayer.clear()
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
                wardrobe = player.wardrobe,
                blocking = player.blocking(clock()),
                bellQuest = player.bellQuest, laboratory = player.laboratory,
                weapon = player.weapon, pistolLoaded = player.pistolLoaded,
                reloadSeconds = player.reloadAt?.let { ((it - clock()) / 1_000_000_000f).coerceAtLeast(0f) } ?: 0f,
            )
        },
        entities = creeps.map { creep ->
            EntitySnapshot(
                id = creep.slot.id,
                x = creep.x, y = Terrain.walkingHeight(creep.x, creep.z), z = creep.z, yaw = creep.yaw,
                type = if (creep.bandit) Flintlock.BANDIT_TYPE else WorldRules.CREEP_TYPE,
                hp = creep.hp, maxHp = creep.maxHp,
                isDead = creep.isDead,
                windup = (creep.strikeAt != null || creep.bandit && creep.arms.swinging) && !creep.isDead,
                weapon = if (creep.bandit) creep.arms.weapon else Weapon.SWORD,
            )
        },
        chests = listOf(chest.copy(isOpen = isChestOpen())),
        // Каталог лавки — всем, инвентарь — только тому, кто спросил
        shop = shopItems().map { ShopEntry(it.id, it.type, it.name, it.price) },
        inventory = inventories[selfId]?.map { InventoryEntry(it.id, it.itemId) } ?: emptyList(),
        adventure = players[selfId]?.let { it.adventure.snapshot() },
        combat = players[selfId]?.combat?.toList().orEmpty(),
        progress = players[selfId]?.progress,
        projectiles = bullets.map { it.projectile.view() },
    )

    private data class FlyingShot(val projectile: Flintlock.Projectile, val owner: SimPlayer?)

    private class SimItem(val id: Long, val itemId: Long, val type: String)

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
        var respawnCount: Int = 0,
        var adventure: AdventureState = AdventureState(),
        var progress: CharacterProgress = CharacterProgress.START,
        var wardrobe: Wardrobe = Wardrobe(),
        val combat: ArrayDeque<CombatEvent> = ArrayDeque(),
        var counterAt: Long? = null,
        var guardAt: Long? = null,
        var laboratory: Int = 0,
        var bellQuest: Int = 0,
        var weapon: Weapon = Weapon.SWORD,
        var pistolLoaded: Boolean = true,
        var reloadAt: Long? = null,
        var weaponReadyAt: Long = Long.MIN_VALUE,
    ) {
        fun feet() = ShotPoint(x, y, z)
        fun blocking(now: Long) = !isDead && guardAt?.let { now - it in 0L..650_000_000L } == true
    }

    private class SimCreep(val slot: CreepCamp.Spawn) {
        val navigation = CreepNavigation()
        var x = slot.x
        var z = slot.z
        var yaw = 0f
        val bandit = slot == Flintlock.bandit
        val maxHp = if (bandit) Flintlock.BANDIT_HP else CreepCamp.HP
        var arms = BanditArms()
        var hp = maxHp
        fun feet() = ShotPoint(x, Terrain.walkingHeight(x, z), z)
        val isDead get() = hp == 0
        var lastAttackAt: Long? = null
        var diedAt = 0L
        var strikeAt: Long? = null
        var victim = 0L
    }

    private companion object {
        const val TURN_SPEED = 1.5f
        const val MAX_DT = 0.1f
        const val POSITION_SAVE_INTERVAL_NANOS = 5_000_000_000L
        const val SESSION_TIMEOUT_NANOS = 30_000_000_000L
        // Карта на клиенте — пол от −30 до 30 (Chunk.createGround); дальше её края сервер не пускает
        const val LIMIT = WorldCollision.MAP_LIMIT

        // Здоровье и урон игрока растут с уровнем — см. Leveling
        const val ATTACK_RANGE = 2.0f
        val ATTACK_COOLDOWN_NANOS = (WorldRules.ATTACK_COOLDOWN * 1_000_000_000L).toLong()

        const val CREEP_SPEED = 2.5f
        const val CREEP_ATTACK_DAMAGE = 10
        const val CREEP_ATTACK_RANGE = 1.5f
        const val CREEP_ATTACK_COOLDOWN_NANOS = 1_000_000_000L
        const val CREEP_RESPAWN_NANOS = CreepCamp.RESPAWN_SECONDS * 1_000_000_000L
        const val COUNTER_NANOS = 1_200_000_000L
        const val CREEP_GOLD_REWARD = 15
        const val CREEP_XP_REWARD = 25
        const val CHEST_GOLD_REWARD = 50

        // Лог движения хранится сутки, уборка — не чаще раза в час
        const val LOG_PRUNE_INTERVAL_NANOS = 3_600_000_000_000L
        val LOG_RETENTION: Duration = Duration.ofDays(1)
    }
}
