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

/** HTTP session with the game server. OpenGL code reads [snapshot] and never calls the network directly. */
class ServerLink(private val endpoint: URI) : AutoCloseable {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    private val intent = AtomicReference(MoveIntent(0, 0, 0))
    private val running = AtomicBoolean(false)
    private var syncThread: Thread? = null
    private var reportedSyncError = false

    var selfId: Long = -1
        private set

    @Volatile
    lateinit var snapshot: WorldSnapshot

    fun join(): WorldSnapshot {
        val joined = GameProtocol.parseSnapshot(post(GameProtocol.joinRequest()))
        selfId = joined.selfId
        snapshot = joined
        return joined
    }

    fun move(forward: Int, strafe: Int, turn: Int): WorldSnapshot {
        val body = post(GameProtocol.moveRequest(selfId, forward, strafe, turn))
        return GameProtocol.parseSnapshot(body).also { snapshot = it }
    }

    fun setIntent(forward: Int, strafe: Int, turn: Int) {
        intent.set(MoveIntent(forward, strafe, turn))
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
            thread.interrupt()
            thread.join(6_000)
        }
        http.close()
    }

    private fun syncLoop() {
        try {
            while (running.get()) {
                val step = intent.get()
                try {
                    move(step.forward, step.strafe, step.turn)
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
            leave()
        }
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
        check(response.statusCode() == 200) {
            "Expected status 200, received ${response.statusCode()}: ${response.body()}"
        }
        return response.body()
    }

    private data class MoveIntent(val forward: Int, val strafe: Int, val turn: Int)
}
