package game.client

import game.shared.GameProtocol
import game.shared.WorldSnapshot
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal class GameResponseException(val status: Int, body: String) :
    IllegalStateException("Expected status 200, received $status: $body")

/**
 * HTTP session with the game server. OpenGL code reads [snapshot] and never calls the network directly.
 *
 * Физику своего персонажа (коллизии, прыжок) считает клиент; серверу он только
 * отправляет итоговое положение через [setPose]. Положение своего персонажа
 * серверными снимками не затирается — иначе локальная физика не работает.
 * Здоровье, золото и опыт — так же: бой считается на клиенте, итог уходит через [setState].
 */
class ServerLink(private val endpoint: URI) : AutoCloseable {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    private val pose = AtomicReference<Pose?>(null)
    private val state = AtomicReference<State?>(null)
    private val running = AtomicBoolean(false)
    private val exchangeLock = Any()
    private var syncThread: Thread? = null
    private var reportedSyncError = false

    var selfId: Long = -1
        private set

    @Volatile
    lateinit var snapshot: WorldSnapshot

    fun join(playerId: Long = 0): WorldSnapshot {
        val joined = GameProtocol.parseSnapshot(post(GameProtocol.joinRequest(playerId)))
        selfId = joined.selfId
        snapshot = joined
        return joined
    }

    fun move(forward: Int, strafe: Int, turn: Int): WorldSnapshot {
        val body = post(GameProtocol.moveRequest(selfId, forward, strafe, turn))
        return GameProtocol.parseSnapshot(body).also { snapshot = it }
    }

    fun reportPose(x: Float, y: Float, z: Float, yaw: Float): WorldSnapshot {
        val body = post(GameProtocol.poseRequest(selfId, x, y, z, yaw))
        return GameProtocol.parseSnapshot(body).also { snapshot = it }
    }

    /** Запоминает положение для следующей отправки; сам вызов сети не трогает. */
    fun setPose(x: Float, y: Float, z: Float, yaw: Float) {
        pose.set(Pose(x, y, z, yaw))
    }

    /** Запоминает итог боя для следующей отправки; сам вызов сети не трогает. */
    fun setState(hp: Int, gold: Int, xp: Int) {
        state.set(State(hp, gold, xp))
    }

    fun reportState(hp: Int, gold: Int, xp: Int): WorldSnapshot {
        val body = post(GameProtocol.stateRequest(selfId, hp, gold, xp))
        return GameProtocol.parseSnapshot(body).also { snapshot = it }
    }
    fun attack(targetId: Long? = null) = synchronized(exchangeLock) {
        try {
            val body = post(GameProtocol.attackRequest(selfId, targetId))
            snapshot = GameProtocol.parseSnapshot(body)
        } catch (e: Exception) {
            System.err.println("Attack failed: ${e.message}")
        }
    }

    /** Сделки с торговцем: успех обновляет снимок (в нём новый инвентарь), отказ — false. */
    fun buy(itemId: Long): Boolean = trade("Buy") { GameProtocol.buyRequest(selfId, itemId) }

    fun use(invId: Long): Boolean = trade("Use") { GameProtocol.useRequest(selfId, invId) }

    fun sell(invId: Long): Boolean = trade("Sell") { GameProtocol.sellRequest(selfId, invId) }

    fun drop(invId: Long): Boolean = trade("Drop") { GameProtocol.dropRequest(selfId, invId) }

    // Сделки и публикация состояния вызываются одним игровым потоком.
    private inline fun trade(what: String, request: () -> String): Boolean = synchronized(exchangeLock) {
        try {
            flushPending()
            val result = GameProtocol.parseSnapshot(post(request()))
            val own = result.players.first { it.id == selfId }
            // Баланс из сделки уже сохранён сервером. Следующий STATE не должен его откатить.
            state.get()?.let { pending ->
                val updated = pending.copy(gold = own.gold)
                state.set(updated)
                lastSentState = updated
            }
            snapshot = result
            true
        } catch (e: Exception) {
            System.err.println("$what failed: ${e.message}")
            false
        }
    }

    fun startSync() {
        check(selfId >= 0) { "Join the server before syncing" }
        running.set(true)
        syncThread = Thread(::syncLoop, "game-sync").also { it.start() }
    }

    override fun close() {
        running.set(false)
        val thread = syncThread
        if (thread == null) {
            leave()
        } else {
            thread.join()
        }
        http.close()
    }

    private fun syncLoop() {
        try {
            while (running.get()) {
                try {
                    synchronized(exchangeLock) {
                        if (running.get() && !flushPending()) refreshSnapshot()
                    }
                    reportedSyncError = false
                } catch (error: Exception) {
                    if (running.get() && !reportedSyncError) {
                        System.err.println("Sync failed: ${error.message}")
                        reportedSyncError = true
                    }
                }
                try {
                    Thread.sleep(50)
                } catch (_: InterruptedException) {
                    break
                }
            }
        } finally {
            Thread.interrupted()
            synchronized(exchangeLock) {
                try {
                    flushPending()
                } catch (error: Exception) {
                    System.err.println("Final sync failed: ${error.message}")
                } finally {
                    leave()
                }
            }
        }
    }

    private fun flushPending(): Boolean {
        var sent = false
        val currentPose = pose.get()
        if (currentPose != null && currentPose != lastSentPose) {
            reportPose(currentPose.x, currentPose.y, currentPose.z, currentPose.yaw)
            lastSentPose = currentPose
            sent = true
        }
        val currentState = state.get()
        if (currentState != null && currentState != lastSentState) {
            reportState(currentState.hp, currentState.gold, currentState.xp)
            lastSentState = currentState
            sent = true
        }
        return sent
    }

    private fun refreshSnapshot() {
        snapshot = GameProtocol.parseSnapshot(post(GameProtocol.snapshotRequest(selfId)))
    }

    private fun leave() {
        if (selfId < 0) return
        try {
            post(GameProtocol.leaveRequest(selfId))
            selfId = -1
        } catch (error: Exception) {
            System.err.println("Leave failed: ${error.message}")
        }
    }

    private fun post(message: String): String {
        val request = HttpRequest.newBuilder(endpoint)
            .timeout(Duration.ofSeconds(5))
            .header("Content-Type", "text/plain; charset=UTF-8")
            .POST(HttpRequest.BodyPublishers.ofString(message))
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() != 200) {
            throw GameResponseException(response.statusCode(), response.body())
        }
        return response.body()
    }

    // Доступ под exchangeLock.
    private var lastSentPose: Pose? = null
    private var lastSentState: State? = null

    private data class Pose(val x: Float, val y: Float, val z: Float, val yaw: Float)
    private data class State(val hp: Int, val gold: Int, val xp: Int)
}
