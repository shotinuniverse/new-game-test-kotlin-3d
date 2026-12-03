package game.server

import game.server.entities.MovementLog
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.server.entities.Player
import game.shared.EntitySnapshot
import game.shared.Leveling
import game.shared.PlayerSnapshot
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
) {
    private val players = LinkedHashMap<Long, SimPlayer>()
    private val entities = LinkedHashMap<Long, SimEntity>()
    private var nextId = 1L
    private var nextEntityId = 1000L
    private var clock: () -> Long = System::nanoTime
    // Время последней уборки лога движения по clock(); null — уборки ещё не было
    private var lastLogPruneAt: Long? = null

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
            playerRepo.findById(playerId).orElse(null) ?: return null
        }

        // Прогресс (золото, опыт, уровень) загружается из БД; hp вне диапазона
        // (например, 0 — игрок вышел мёртвым) значит «лечимся полностью»
        val maxHp = Leveling.maxHp(dbPlayer.level)
        val hp = dbPlayer.hp.takeIf { it in 1..maxHp } ?: maxHp
        val player = SimPlayer(
            id = dbPlayer.id,
            // Вход там, где игрок вышел; кто играет впервые — в начале координат,
            // там же клиент возрождает игрока после смерти
            x = stored(dbPlayer.x),
            y = stored(dbPlayer.y),
            z = stored(dbPlayer.z),
            yaw = dbPlayer.yaw.takeIf { it.isFinite() } ?: 0f,
            updatedAt = clock(),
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

        // Спавн крипов если их ещё нет
        if (entities.isEmpty()) {
            spawnCreeps()
        }

        return snapshot(player.id)
    }

    @Transactional
    fun move(playerId: Long, forward: Int, strafe: Int, turn: Int): WorldSnapshot? {
        updateWorld()
        val player = players[playerId] ?: return null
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
        val player = players[playerId] ?: return null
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
    fun attack(playerId: Long, targetId: Long?): Boolean {
        updateWorld()
        val attacker = players[playerId] ?: return false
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

    /** Здоровье игрока считает клиент (крипы бьют локально) и сообщает итог: сервер хранит
     * его, показывает остальным и по нему понимает, что игрок умер. */
    @Transactional
    fun setHp(playerId: Long, hp: Int): WorldSnapshot? {
        updateWorld()
        val player = players[playerId] ?: return null
        player.hp = hp.coerceIn(0, player.maxHp)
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
        return snapshot(playerId)
    }

    /** Удар по крипу: урон зависит от уровня атакующего, за убийство — золото и опыт. */
    private fun hit(attacker: SimPlayer, target: SimEntity) {
        target.hp -= Leveling.attackDamage(attacker.level)
        if (target.hp <= 0) {
            // Крип умирает
            target.isDead = true
            target.diedAt = clock()
            // Даем золото и опыт
            attacker.gold += target.goldReward
            gainXp(attacker, target.xpReward)
            saveProgress(attacker)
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

    /** Начисляет опыт; с новым уровнем растёт здоровье, игрок полностью лечится. */
    private fun gainXp(player: SimPlayer, amount: Int) {
        player.xp = minOf(player.xp + amount, Leveling.xpForLevel(Leveling.MAX_LEVEL))
        val level = Leveling.levelForXp(player.xp)
        if (level > player.level) {
            player.level = level
            player.maxHp = Leveling.maxHp(level)
            player.hp = player.maxHp
        }
    }

    @Transactional
    fun leave(playerId: Long): Boolean {
        val player = players.remove(playerId)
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
                goldReward = CREEP_GOLD,
                xpReward = CREEP_XP,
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
    )

    private class SimPlayer(
        val id: Long,
        var x: Float,
        var y: Float,
        var z: Float,
        var yaw: Float,
        var updatedAt: Long,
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
        val goldReward: Int,
        val xpReward: Int,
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
        // Карта на клиенте — пол от −30 до 30 (Chunk.createGround); дальше её края сервер не пускает
        const val LIMIT = 30f

        // Здоровье и урон игрока растут с уровнем — см. Leveling
        const val ATTACK_RANGE = 2.0f

        const val CREEP_HP = 80
        const val CREEP_GOLD = 15
        const val CREEP_XP = 25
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
