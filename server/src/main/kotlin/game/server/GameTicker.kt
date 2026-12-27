package game.server

import jakarta.annotation.PreDestroy
import org.springframework.stereotype.Component
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Мир идёт сам, а не только когда кто-то прислал HTTP-запрос: моб, возрождение
 * и отключение молчащих игроков. Команды с запросов берут тот же замок.
 */
@Component
class GameTicker(private val world: GameWorld) {
    private val running = AtomicBoolean(true)
    private val thread = Thread(this::loop, "game-tick")

    init {
        world.startPersistenceWriter()
        thread.isDaemon = true
        thread.start()
    }

    private fun loop() {
        while (running.get()) {
            val started = world.tickNanos()
            try {
                world.locked { world.updateWorld() }
                world.requestPersistence()
            } catch (error: Exception) {
                System.err.println("Game tick failed: ${error.message}")
            }
            val restMs = TICK_MS - (world.tickNanos() - started) / 1_000_000L
            if (restMs > 0) {
                try {
                    Thread.sleep(restMs)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
    }

    @PreDestroy
    fun stop() {
        running.set(false)
        thread.interrupt()
        thread.join(5_000)
        world.stopPersistenceWriter()
    }

    private companion object {
        const val TICK_MS = 50L
    }
}
