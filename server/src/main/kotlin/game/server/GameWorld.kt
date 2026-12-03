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
        val actualPlayerId = if (playerId == 0L) {
            val player = Player(
                username = "player_${nextId}",
                passwordHash = "",
                displayName = "Player $nextId",
            )
            playerRepo.save(player).id
        } else {
            playerRepo.findById(playerId).orElse(null)?.id ?: return null
        }

        val index = players.size
        val player = SimPlayer(
            id = actualPlayerId,
            x = (index % 5) * SPAWN_SPACING,
            y = 0f,
            z = (index / 5) * SPAWN_SPACING,
            yaw = 0f,
            updatedAt = clock(),
            hp = Leveling.maxHp(1),
            maxHp = Leveling.maxHp(1),
            gold = 0,
            xp = 0,
            level = 1,
            isDead = false,
            respawnTimer = 0f,
        )
        players[actualPlayerId] = player

        // Спавн крипов если их ещё нет
        if (entities.isEmpty()) {
            spawnCreeps()
        }

        return snapshot(actualPlayerId)
    }

    @Transactional
    fun move(playerId: Long, forward: Int, strafe: Int, turn: Int): WorldSnapshot? {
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

    /** Удар по крипу: урон зависит от уровня атакующего, за убийство — золото и опыт. */
    private fun hit(attacker: SimPlayer, target: SimEntity) {
        target.hp -= Leveling.attackDamage(attacker.level)
        if (target.hp <= 0) {
            // Крип умирает
            target.isDead = true
            // Даем золото и опыт
            attacker.gold += target.goldReward
            gainXp(attacker, target.xpReward)
        }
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
        players.remove(playerId) != null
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
    )

    private companion object {
        const val SPEED = 3f
        const val TURN_SPEED = 1.5f
        const val MAX_DT = 0.1f
        const val SPAWN_SPACING = 2.5f
        const val LIMIT = 7.5f

        // Здоровье и урон игрока растут с уровнем — см. Leveling
        const val ATTACK_RANGE = 2.0f

        const val CREEP_HP = 80
        const val CREEP_GOLD = 15
        const val CREEP_XP = 25
        const val CREEP_ATTACK_DAMAGE = 8
        const val CREEP_ATTACK_RANGE = 1.5f
        const val CREEP_ATTACK_DAMAGE_PER_TICK = 5
    }
}
