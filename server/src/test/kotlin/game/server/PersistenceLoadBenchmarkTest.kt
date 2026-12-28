package game.server

import game.server.repositories.InventoryRepository
import game.server.repositories.ItemRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.server.repositories.PurchaseRequestRepository
import game.server.repositories.WorldObjectRepository
import game.shared.Wardrobe
import game.shared.WearSlot
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.transaction.PlatformTransactionManager
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

/**
 * Сопоставимый стенд сохранения: один и тот же сценарий до и после перехода на JDBC
 * и декомпозицию. Без GameTicker и фоновой очереди — все записи синхронные.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.NONE,
    properties = [
        "game.redis.enabled=false",
        "spring.flyway.baseline-on-migrate=true",
    ],
)
@EnabledIfEnvironmentVariable(named = "GAME_BENCH", matches = "true")
class PersistenceLoadBenchmarkTest {
    @Autowired private lateinit var jdbc: JdbcTemplate
    @Autowired private lateinit var playerRepo: PlayerRepository
    @Autowired private lateinit var movementLogRepo: MovementLogRepository
    @Autowired private lateinit var itemRepo: ItemRepository
    @Autowired private lateinit var inventoryRepo: InventoryRepository
    @Autowired private lateinit var purchaseRepo: PurchaseRequestRepository
    @Autowired private lateinit var objectRepo: WorldObjectRepository
    @Autowired private lateinit var transactionManager: PlatformTransactionManager

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun datasource(registry: DynamicPropertyRegistry) {
            val url = System.getenv("BENCH_DB_URL") ?: "jdbc:h2:mem:bench_default;MODE=MySQL;DB_CLOSE_DELAY=-1"
            registry.add("spring.datasource.url") { url }
            registry.add("spring.datasource.username") { System.getenv("BENCH_DB_USER") ?: "sa" }
            registry.add("spring.datasource.password") { System.getenv("BENCH_DB_PASSWORD") ?: "" }
            val driver = if (url.startsWith("jdbc:postgresql")) "org.postgresql.Driver" else "org.h2.Driver"
            registry.add("spring.datasource.driver-class-name") { driver }
            if (url.startsWith("jdbc:postgresql")) {
                registry.add("spring.flyway.locations") { "classpath:db/postgresql" }
                registry.add("spring.flyway.driver-class-name") { "org.postgresql.Driver" }
                registry.add("spring.jpa.database-platform") { "org.hibernate.dialect.PostgreSQLDialect" }
                registry.add("spring.jpa.properties.hibernate.dialect") { "org.hibernate.dialect.PostgreSQLDialect" }
            }
        }
    }

    @Test
    fun runBenchmark() {
        val world = GameWorld(
            playerRepo, movementLogRepo, itemRepo, inventoryRepo, purchaseRepo, objectRepo,
            transactionManager = transactionManager,
        )
        var nowNanos = 1_000_000_000L
        world.setClockForTest({ nowNanos })
        val isPg = System.getenv("BENCH_DB_URL")?.startsWith("jdbc:postgresql") == true
        val stamp = System.currentTimeMillis().toString(36)
        val players = (1..24).map { index ->
            val session = world.accounts.register("b${stamp}$index", "bench-pass")
            val joined = world.join(session.playerId, session.token)
            check(joined is GameWorld.JoinResult.Ok) { "Join failed: $joined" }
            session.playerId to session.token
        }
        repeat(10) { round ->
            for ((id, _) in players) {
                world.locked { world.setPose(id, (round % 3) * 0.05f, 0f, (round % 4) * 0.05f, 0f, null) }
            }
            nowNanos += 6_000_000_000L
            world.locked { world.updateWorld() }
            world.flushPersistence()
        }
        world.flushPersistence()

        val label = if (isPg) "postgresql" else "h2"
        val posSamples = LongArray(30)
        if (isPg) jdbc.execute("SELECT pg_stat_statements_reset()")
        repeat(30) { round ->
            for ((id, _) in players) {
                world.locked { world.setPose(id, 0.3f + (round % 2) * 0.05f, 0f, (id % 5) * 0.05f, 0f, null) }
            }
            nowNanos += 6_000_000_000L
            world.locked { world.updateWorld() }
            val start = System.nanoTime()
            world.flushPersistence()
            posSamples[round] = System.nanoTime() - start
        }
        val posSql = if (isPg) sqlSummary() else emptyList()
        val posCalls = if (isPg) statementCalls("update players%") else -1L

        val dressSamples = LongArray(120)
        var dressFailures = 0
        var firstDressError: String? = null
        if (isPg) jdbc.execute("SELECT pg_stat_statements_reset()")
        repeat(120) { index ->
            val (id, _) = players[index % players.size]
            val round = index / players.size
            val code = if (round % 2 == 0) Wardrobe().toggle(WearSlot.HEAD).code else Wardrobe().code
            val start = System.nanoTime()
            try {
                world.dress(id, Wardrobe(code))
                world.flushPersistence()
            } catch (e: Exception) {
                dressFailures++
                if (firstDressError == null) firstDressError = e.message
            }
            dressSamples[index] = System.nanoTime() - start
        }
        val dressSql = if (isPg) sqlSummary() else emptyList()
        val dressPosCalls = if (isPg) positionWriteCalls() else -1L

        val pool = Executors.newFixedThreadPool(4)
        val concurrentStart = System.nanoTime()
        val concurrentErrors = java.util.concurrent.atomic.AtomicInteger()
        val futures = (0 until 16).map { thread ->
            pool.submit {
                repeat(10) { step ->
                    try {
                        val (id, _) = players[(thread * 7 + step) % players.size]
                        world.locked { world.setPose(id, (step % 4) * 0.05f, 0f, thread * 0.01f, 0f, null) }
                        nowNanos += 6_000_000_000L
                        world.locked { world.updateWorld() }
                        world.flushPersistence()
                    } catch (_: Exception) {
                        concurrentErrors.incrementAndGet()
                    }
                }
            }
        }
        futures.forEach { it.get(30, TimeUnit.SECONDS) }
        pool.shutdown()
        val concurrentMs = (System.nanoTime() - concurrentStart) / 1_000_000.0

        val report = buildString {
            appendLine("BENCH_RESULT profile=$label (24 игрока, синхронный flush вне замка мира)")
            appendLine("  position_checkpoint_24_players_ms p50=${p(posSamples, 50)} p95=${p(posSamples, 95)} p99=${p(posSamples, 99)}")
            if (isPg) appendLine("  position_batch_update_players_calls=$posCalls (за 30 батчей)")
            appendLine("  dress_flush_ms p50=${p(dressSamples, 50)} p95=${p(dressSamples, 95)} p99=${p(dressSamples, 99)} failures=$dressFailures ${firstDressError?.take(160).orEmpty()}")
            if (isPg) {
                appendLine("  dress_position_writes=$dressPosCalls (для 120 смен одежды)")
                appendLine("  dress_sql_top:")
                dressSql.take(8).forEach { appendLine("    $it") }
            }
            appendLine("  concurrent_16threads_x10_move_flush_ms_total=${"%.2f".format(concurrentMs)} errors=${concurrentErrors.get()}")
        }
        val outDir = java.io.File("build/bench").apply { mkdirs() }
        java.io.File(outDir, "bench-$label-${System.currentTimeMillis()}.txt").writeText(report)
        println(report)
    }

    private fun sqlSummary(): List<String> {
        val rows: List<Pair<Long, String>> = jdbc.query(
            "SELECT calls, left(query, 110) FROM pg_stat_statements WHERE query NOT ILIKE '%pg_stat_statements%' ORDER BY calls DESC",
            org.springframework.jdbc.core.RowMapper { r, _ -> Pair(r.getLong(1), r.getString(2)) },
        )
        return rows.map { "${it.first} × ${it.second}" }
    }

    private fun statementCalls(prefix: String): Long = jdbc.queryForObject(
        "SELECT COALESCE(SUM(calls), 0) FROM pg_stat_statements WHERE lower(query) LIKE lower(?)",
        Long::class.java,
        prefix,
    ) ?: 0L

    private fun positionWriteCalls(): Long = statementCalls("update players%")

    private fun p(values: LongArray, p: Int): Double {
        val sorted = values.sorted()
        val index = ((p / 100.0) * (sorted.size - 1)).roundToLong().toInt()
        return (sorted[index] / 1_000_000.0 * 1000).roundToLong() / 1000.0
    }
}
