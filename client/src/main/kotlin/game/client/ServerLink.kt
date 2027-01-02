package game.client

import game.shared.GameApi
import game.shared.GameProtocol
import game.shared.WorldSnapshot
import game.shared.ShopEntry
import game.shared.Wardrobe
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.SecureRandom
import java.time.Duration
import java.util.HexFormat
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal class GameResponseException(val status: Int, body: String) :
    IllegalStateException("Expected status 200, received $status: $body")

/**
 * HTTP session with the game server. OpenGL code reads [snapshot] and never calls the network directly.
 *
 * Каждая команда подписана токеном сессии [token] — по нему сервер узнаёт игрока.
 *
 * Физику своего персонажа (коллизии, прыжок) считает клиент; серверу он только
 * отправляет итоговое положение через [setPose]. Положение своего персонажа
 * серверными снимками корректируется при смерти и возрождении. Бой и прогресс считаются на сервере.
 */
class ServerLink(private val endpoint: URI, private val token: String) : AutoCloseable {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    private val pose = AtomicReference<Pose?>(null)
    // Only the latest complete outfit matters, even if several slots changed in one frame.
    private data class PendingWardrobe(val value: Wardrobe)
    private val clothing = AtomicReference<PendingWardrobe?>(null)
    val pendingWardrobe get() = clothing.get()?.value
    fun dress(value: Wardrobe) = clothing.set(PendingWardrobe(value))

    private fun flushWardrobe() {
        val request = clothing.get() ?: return
        try {
            snapshot = readFrame(post("DRESS $selfId ${request.value.code}"))
        } catch (error: GameResponseException) {
            if (error.status == 503) {
                notice.set("Смена одежды ещё сохраняется")
                return
            }
            if (error.status != 400) throw error
            notice.set("Сервер отклонил смену одежды")
        }
        clothing.compareAndSet(request,null)
    }
    private val actions = ArrayBlockingQueue<Action>(8)
    private val running = AtomicBoolean(false)
    private val exchangeLock = Any()
    private var syncThread: Thread? = null
    private var reportedSyncError = false

    var selfId: Long = -1
        private set

    var sessionToken: String? = null
        private set

    /** Подставляет сохранённый секрет перед [join] уже существующим id. */
    fun adoptSession(token: String) {
        sessionToken = token
    }

    fun clearSession() {
        sessionToken = null
    }

    private data class CombatAck(val stream: String, val eventId: Long)
    @Volatile private var acknowledgedCombat: CombatAck? = null
    private var shopCatalog = emptyList<ShopEntry>()

    fun acknowledgeCombat(stream: String?, eventId: Long) {
        if (stream != null && snapshot.combatStream == stream) acknowledgedCombat = CombatAck(stream, eventId)
    }

    @Volatile var cityOverviewEnabled=false
    private var overviewRequestedAt=0L
    private fun readFrame(body: String): WorldSnapshot {
        val frame=GameProtocol.parseSnapshot(body)
        return frame.copy(shop=shopCatalog,cityOverview=if (cityOverviewEnabled)
            frame.cityOverview ?: (if (::snapshot.isInitialized) snapshot.cityOverview else null) else null)
    }

    @Volatile
    lateinit var snapshot: WorldSnapshot

    /** Без id в мир входит владелец секрета из [adoptSession]; с id — тот же игрок после обрыва связи. */
    fun join(playerId: Long = 0): WorldSnapshot {
        val joined = GameProtocol.parseSnapshot(post(GameProtocol.joinRequest(playerId)))
        selfId = joined.selfId
        shopCatalog = joined.shop
        snapshot = joined
        return joined
    }

    fun move(forward: Int, strafe: Int, turn: Int): WorldSnapshot {
        val body = post(GameProtocol.moveRequest(selfId, forward, strafe, turn))
        return readFrame(body).also { snapshot = it }
    }

    fun reportPose(
        x: Float, y: Float, z: Float, yaw: Float, respawnCount: Int = ownRespawnCount(),
        blocking: Boolean = false, sprinting: Boolean = false, crouching: Boolean = false,
        galloping: Boolean = false,
    ): WorldSnapshot {
        val body = post(GameProtocol.poseRequest(
            selfId, x, y, z, yaw, respawnCount, blocking, sprinting, crouching, galloping,
        ))
        return readFrame(body).also { snapshot = it }
    }

    /** Запоминает положение для следующей отправки; сам вызов сети не трогает. */
    fun setPose(
        x: Float, y: Float, z: Float, yaw: Float, respawnCount: Int,
        blocking: Boolean = false, sprinting: Boolean = false, crouching: Boolean = false,
        galloping: Boolean = false,
    ) {
        pose.set(Pose(x, y, z, yaw, respawnCount, blocking, sprinting, crouching, galloping))
    }

    /** Посадка в седло выбранной лошади; ноль — спешиться. */
    fun ride(horseId: Long) {
        enqueue(Action(
            GameProtocol.rideRequest(selfId, horseId), ownRespawnCount(),
            failureNote = if (horseId == 0L) "Не удалось спешиться" else "Не удалось сесть в седло",
        ))
    }

    fun equipWeapon(weapon: game.shared.Weapon) {
        enqueue(Action(GameProtocol.equipRequest(selfId, weapon), ownRespawnCount(), retryable = true))
    }

    fun reloadPistol() {
        enqueue(Action(GameProtocol.reloadRequest(selfId), ownRespawnCount(), failureNote = "Перезарядка недоступна"))
    }

    fun firePistol(pitch: Float) {
        enqueue(Action(GameProtocol.fireRequest(selfId, pitch), ownRespawnCount()))
    }

    fun attack(respawnCount: Int) {
        enqueue(Action(GameProtocol.attackRequest(selfId), respawnCount))
    }

    fun swordWindup(respawnCount: Int, stage: Int, linked: Boolean) {
        enqueue(Action(GameProtocol.swordWindupRequest(selfId, respawnCount, stage, linked), respawnCount))
    }

    fun swordLink(respawnCount: Int) {
        enqueue(Action(GameProtocol.swordLinkRequest(selfId, respawnCount), respawnCount))
    }

    /** Просит сервер исполнить уклонение; предсказанный рывок уже идёт локально. */
    fun dodge(respawnCount: Int, forward: Int, strafe: Int): Boolean {
        val queued = actions.offer(Action(GameProtocol.dodgeRequest(selfId, respawnCount, forward, strafe), respawnCount))
        if (!queued) notice.set("Сервер не успевает принять действие")
        return queued
    }

    /** Просит сервер сменить стойку. Итог придёт строкой G в следующем снимке. */
    fun stance(respawnCount: Int, stance: game.shared.CombatStance) {
        enqueue(Action(
            GameProtocol.stanceRequest(selfId, respawnCount, stance), respawnCount,
            failureNote = "Смена стойки сейчас недоступна",
        ))
    }

    fun interact(targetId: Long, respawnCount: Int) {
        enqueue(Action(
            GameProtocol.interactRequest(selfId, targetId), respawnCount,
            retryable = true, tradeKey = newRequestKey(),
        ))
    }

    private fun enqueue(action: Action) {
        if (!actions.offer(action)) notice.set("Сервер не успевает принять действие")
    }

    /** Сделки с торговцем: успех обновляет снимок (в нём новый инвентарь), отказ — false. */
    fun buy(itemId: Long): Boolean = trade("Buy") { GameProtocol.buyRequest(selfId, itemId) }

    /**
     * Покупка из игрового потока. Ключ запроса один на всю очередь повторов:
     * если ответ потерялся, сервер не спишет золото второй раз.
     */
    fun offerBuy(itemId: Long, successNote: String, failureNote: String): Boolean =
        offer(
            GameProtocol.buyRequest(selfId, itemId, newRequestKey()),
            successNote,
            failureNote,
            retryable = true,
        )

    fun equipItem(invId: Long): Boolean = offerInventoryTrade(GameProtocol.equipItemRequest(selfId, invId), "Оружие в руках", "Не удалось экипировать предмет")

    fun use(invId: Long): Boolean = trade("Use") { GameProtocol.useRequest(selfId, invId) }

    fun sell(invId: Long): Boolean = trade("Sell") { GameProtocol.sellRequest(selfId, invId) }

    fun drop(invId: Long): Boolean = trade("Drop") { GameProtocol.dropRequest(selfId, invId) }

    /** Ставит сделку в очередь потока синхронизации. Игровой поток отсюда сеть не вызывает. */
    fun offer(
        request: String,
        successNote: String,
        failureNote: String,
        retryable: Boolean = false,
        tradeKey: String? = if (retryable) newRequestKey() else null,
    ): Boolean =
        actions.offer(Action(request, ownRespawnCount(), successNote, failureNote, retryable, tradeKey))

    fun offerInventoryTrade(request: String, successNote: String, failureNote: String): Boolean =
        actions.offer(Action(request, ownRespawnCount(), successNote, failureNote, retryable = true, tradeKey = newRequestKey()))

    fun pollNotice(): String? = notice.getAndSet(null)

    private inline fun trade(what: String, request: () -> String): Boolean = synchronized(exchangeLock) {
        try {
            flushPose()
            snapshot = readFrame(post(request()))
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
                        if (running.get()) {
                            if (!flushPose()) refreshSnapshot()
                            flushActions()
                            flushWardrobe()
                        }
                    }
                    reportedSyncError = false
                } catch (error: Exception) {
                    if (running.get() && tryReconnect(error)) {
                        reportedSyncError = false
                    } else if (running.get() && !reportedSyncError) {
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
                    flushPose()
                    flushWardrobe()
                } catch (error: Exception) {
                    System.err.println("Final sync failed: ${error.message}")
                } finally {
                    leave()
                }
            }
        }
    }

    private fun ownRespawnCount() = snapshot.players.first { it.id == selfId }.respawnCount

    private fun flushPose(): Boolean {
        val currentPose = pose.get() ?: return false
        if (currentPose.respawnCount != ownRespawnCount()) return false
        val now = System.nanoTime()
        if (currentPose == lastSentPose && (!currentPose.blocking || now - sentAt < 200_000_000L)) return false
        reportPose(
            currentPose.x, currentPose.y, currentPose.z, currentPose.yaw,
            currentPose.respawnCount, currentPose.blocking, currentPose.sprinting, currentPose.crouching,
            currentPose.galloping,
        )
        sentAt = now
        lastSentPose = currentPose
        return true
    }

    private fun flushActions() {
        while (true) {
            val action = inflight ?: actions.poll() ?: return
            val own = snapshot.players.first { it.id == selfId }
            if (inflight == null && (own.isDead || action.respawnCount != own.respawnCount)) {
                inflight = null
                continue
            }
            if (action.retryable) inflight = action
            try {
                snapshot = readFrame(post(action.request, action.tradeKey))
                inflight = null
                if (action.successNote != null) notice.set(action.successNote)
            } catch (error: GameResponseException) {
                if (error.status == 503 && action.retryable) {
                    notice.set("Сделка ещё обрабатывается")
                    return
                }
                if (error.status != 400) throw error
                inflight = null
                action.failureNote?.let(notice::set)
            } catch (error: Exception) {
                if (action.retryable) {
                    notice.set("Сделка ещё обрабатывается")
                    return
                }
                throw error
            }
        }
    }

    private fun refreshSnapshot() {
        snapshot = readFrame(post(GameProtocol.snapshotRequest(selfId)))
    }

    private fun leave() {
        if (selfId < 0) return
        repeat(5) { attempt ->
            try {
                post(GameProtocol.leaveRequest(selfId))
                selfId = -1
                return
            } catch (error: GameResponseException) {
                if (error.status != 503 || attempt == 4) {
                    System.err.println("Leave failed: ${error.message}")
                    return
                }
                if (!pauseLeaveRetry()) return
            } catch (error: Exception) {
                if (attempt == 4) {
                    System.err.println("Leave failed: ${error.message}")
                    return
                }
                if (!pauseLeaveRetry()) return
            }
        }
    }

    private fun tryReconnect(error: Exception): Boolean {
        if (sessionToken == null || selfId <= 0) return false
        if (error is GameResponseException && error.status != 400) return false
        if (error.message?.contains("protocol", ignoreCase = true) == true) return false
        val now = System.nanoTime()
        if (now < reconnectNotBefore) return false
        reconnectNotBefore = now + 1_000_000_000L
        return try {
            join(selfId)
            true
        } catch (again: GameResponseException) {
            again.status == 409
        } catch (_: Exception) {
            false
        }
    }

    private fun pauseLeaveRetry(): Boolean = try {
        Thread.sleep(200)
        true
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }

    private fun persistTimeout(message: String, tradeKey: String?): Boolean =
        tradeKey != null ||
            message.startsWith("LEAVE") || message.startsWith("DRESS") ||
            message.startsWith("EQUIP") || message.startsWith("RAISE") ||
            message.startsWith("INTERACT") || message.startsWith("BUY") ||
            message.startsWith("USE") || message.startsWith("SELL") ||
            message.startsWith("DROP") || message.startsWith("REPAIR")

    private fun post(message: String, tradeKey: String? = null): String {
        val builder = HttpRequest.newBuilder(endpoint)
            .timeout(Duration.ofSeconds(if (persistTimeout(message, tradeKey)) 8 else 5))
            .header("Authorization", GameApi.authorization(token))
            .header("Content-Type", "text/plain; charset=UTF-8")
            .header(GameProtocol.VERSION_HEADER, GameProtocol.VERSION.toString())
        val now=System.nanoTime()
        if (cityOverviewEnabled && selfId>0 && now-overviewRequestedAt>=1_000_000_000L) {
            builder.header("X-City-Overview","1")
            overviewRequestedAt=now
        }
        if (!message.startsWith("JOIN")) acknowledgedCombat?.let {
            builder.header(GameProtocol.COMBAT_ACK_HEADER, it.eventId.toString())
            builder.header(GameProtocol.COMBAT_STREAM_HEADER, it.stream)
        }
        tradeKey?.let { builder.header(GameProtocol.TRADE_KEY_HEADER, it) }
        sessionToken?.let { builder.header(GameProtocol.SESSION_HEADER, it) }
        val request = builder.POST(HttpRequest.BodyPublishers.ofString(message)).build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        response.headers().firstValue(GameProtocol.SESSION_HEADER).ifPresent { sessionToken = it }
        if (response.statusCode() != 200) {
            throw GameResponseException(response.statusCode(), response.body())
        }
        val remote = response.headers().firstValue(GameProtocol.VERSION_HEADER).orElse(null)
        if (!GameProtocol.protocolMatches(remote)) {
            throw GameResponseException(426, "Protocol ${GameProtocol.VERSION} required")
        }
        return response.body()
    }

    // Доступ под exchangeLock.
    private var sentAt = 0L
    private var lastSentPose: Pose? = null
    private var reconnectNotBefore = 0L
    private var inflight: Action? = null
    private val notice = AtomicReference<String?>(null)
    private val random = SecureRandom()

    /** Ключ повтора покупки: сервер запоминает его и не списывает золото второй раз. */
    private fun newRequestKey(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return HexFormat.of().formatHex(bytes)
    }

    private data class Pose(
        val x: Float, val y: Float, val z: Float, val yaw: Float,
        val respawnCount: Int, val blocking: Boolean, val sprinting: Boolean,
        val crouching: Boolean = false,
        val galloping: Boolean = false,
    )
    private data class Action(
        val request: String,
        val respawnCount: Int,
        val successNote: String? = null,
        val failureNote: String? = null,
        val retryable: Boolean = false,
        val tradeKey: String? = null,
    )
}
