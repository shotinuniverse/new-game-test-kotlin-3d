package game.server

import game.server.world.entities.SimItem
import game.server.world.entities.SimPlayer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import game.server.entities.Inventory
import game.server.entities.PurchaseRequest
import game.server.entities.PurchaseRequestKey
import game.server.repositories.InventoryRepository
import game.server.repositories.CreepState
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.server.repositories.PurchaseRequestRepository
import game.server.repositories.WorldObjectRepository
import game.shared.Durability
import game.shared.SiteProfile
import org.springframework.transaction.support.TransactionTemplate
import java.time.ZonedDateTime

/** Очередь меняется под замком мира. Писатель освобождает его на время транзакции. */
internal class WorldPersistence(
    private val lock: Any,
    private val players: Map<Long, SimPlayer>,
    private val chestId: Long,
    private val playerRepo: PlayerRepository,
    private val movementLogRepo: MovementLogRepository,
    private val inventoryRepo: InventoryRepository,
    private val purchaseRepo: PurchaseRequestRepository,
    private val objectRepo: WorldObjectRepository,
    private val transactions: TransactionTemplate?,
    private val sites: SiteProfile = SiteProfile.LEGACY,
) {
    private val persistOwnerLocks = Array(256) { Any() }
    private val signal = Object()
    private var thread: Thread? = null
    private var running = false
    private var ownerWriters: ExecutorService? = null
    private var requested = false
    private val waiters = LinkedHashMap<Long?, MutableList<CompletableFuture<Unit>>>()

    private inline fun <T> locked(block: () -> T): T = synchronized(lock, block)

    private val pendingCreeps = mutableMapOf<Long, Pair<Long, CreepState>>()
    private val dirtyPositions = mutableSetOf<Long>()
    private val dirtyEquipment = mutableSetOf<Long>()
    private val dirtyProgress = mutableSetOf<Long>()
    private val savedSnapshots = mutableMapOf<Long, ProgressSnapshot>()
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
    fun markPosition(owner: Long) { dirtyPositions += owner }

    fun markEquipment(owner: Long) { dirtyEquipment += owner }

    internal fun pendingDirtyProgressCountForTest(): Int = locked { dirtyProgress.size }

    fun markProgress(owner: Long) {
        dirtyProgress += owner
    }

    fun trackLoaded(player: game.server.entities.Player) {
        locked { savedSnapshots[player.id] = ProgressSnapshot.fromDb(player) }
    }

    fun markDeparted(player: SimPlayer) {
        dirtyPositions.remove(player.id)
        dirtyProgress.remove(player.id)
        departed += player.copy()
    }

    fun queueItem(owner: Long, itemId: Long, type: String): SimItem =
        SimItem(nextTempInvId--, itemId, type).also { pendingInventoryInserts += owner to it }

    fun queuePurchase(key: PurchaseRequestKey, itemId: Long) {
        uncommittedPurchases += key
        pendingPurchases += PurchaseRequest(key, itemId)
    }

    fun knowsPurchase(key: PurchaseRequestKey): Boolean = key in uncommittedPurchases || key in committedPurchases

    fun queueChest(owner: Long) { pendingChestOwner = owner }

    fun checkpointPositions() { positionCheckpointDue = true }

    fun pruneLogs(before: ZonedDateTime) { logPruneBefore = before }

    fun queueCreep(owner: Long, state: CreepState) {
        val previousOwner = pendingCreeps[state.id]?.first
        pendingCreeps[state.id] = (if (owner == GLOBAL_OWNER) previousOwner ?: owner else owner) to state
    }

    fun clear() {
        pendingCreeps.clear()
        nextTempInvId = -1L
        dirtyPositions.clear()
        dirtyEquipment.clear()
        dirtyProgress.clear()
        savedSnapshots.clear()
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
    }

    @Synchronized
    fun start() = synchronized(signal) {
        if (running) return@synchronized
        check(thread?.isAlive != true && ownerWriters?.isTerminated != false) { "Persistence writers are still stopping" }
        running = true
        ownerWriters = Executors.newFixedThreadPool(4, Thread.ofPlatform().daemon().name("game-persist-owner-", 0).factory())
        thread = Thread(::runWriter, "game-persist").also {
            it.isDaemon = true
            it.start()
        }
    }

    @Synchronized
    fun stop() {
        val writer = synchronized(signal) {
            running = false
            signal.notifyAll()
            ownerWriters?.shutdown()
            thread
        }
        try {
            writer?.join(5_000)
            if (writer?.isAlive == true) writer.interrupt()
            check(writer?.isAlive != true) { "Persistence writer did not stop" }
            check(ownerWriters?.awaitTermination(5, TimeUnit.SECONDS) != false) { "Owner writers did not stop" }
            checkpointPositions()
            flushPersistence()
        } finally {
            synchronized(signal) {
                if (writer?.isAlive != true) thread = null
                val writers = ownerWriters
                if (writers == null || writers.isTerminated) ownerWriters = null
                requested = false
            }
        }
    }

    fun request() {
        synchronized(signal) {
            if (thread?.isAlive == true) {
                check(running) { "Persistence writer is stopping" }
                requested = true
                signal.notifyAll()
                return
            }
        }
        flushPersistence()
    }

    /** A batch includes the writes queued before it, even if another batch is in flight. */
    fun await(owner: Long? = null) {
        val completion = synchronized(signal) {
            when {
                thread?.isAlive != true -> null
                !running -> error("Persistence writer is stopping")
                else -> CompletableFuture<Unit>().also {
                    waiters.getOrPut(owner) {
                        requireNotNull(ownerWriters).execute { flushWaiters(owner) }
                        mutableListOf()
                    }.add(it)
                }
            }
        }
        if (completion == null) {
            flush(owner)
            return
        }
        try {
            completion.get(5, TimeUnit.SECONDS)
        } catch (error: ExecutionException) {
            throw (error.cause ?: error)
        } finally {
            synchronized(signal) {
                waiters[owner]?.let {
                    it.remove(completion)
                }
            }
        }
    }

    private fun flush(owner: Long?) {
        if (owner == null) flushPersistence() else flushOwner(owner)
    }

    private fun flushWaiters(owner: Long?) {
        while (true) {
            val batch = synchronized(signal) {
                val pending = waiters.getValue(owner)
                if (pending.isEmpty()) {
                    waiters.remove(owner)
                    return
                }
                pending.toList().also { pending.clear() }
            }
            try {
                flush(owner)
                batch.forEach { it.complete(Unit) }
            } catch (error: Exception) {
                batch.forEach { it.completeExceptionally(error) }
                synchronized(signal) {
                    if (running) {
                        requested = true
                        signal.notifyAll()
                    }
                }
            }
        }
    }

    private fun runWriter() {
        var retry = false
        while (true) {
            synchronized(signal) {
                while (running && !requested) {
                    signal.wait(if (retry) 200 else 0)
                    if (retry) break
                }
                if (!running) return
                requested = false
            }
            retry = try {
                flushPersistence()
                false
            } catch (error: Exception) {
                System.err.println("Game persist failed: ${error.message}")
                true
            }
        }
    }

    /** Пока строки нет в базе, расход снимает отложенную вставку; иначе в очередь удаления идёт текущий id. */
    fun queueInventoryDelete(playerId: Long, item: SimItem) {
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

    fun markInventoryUpdate(playerId: Long, item: SimItem) {
        if (item.id <= 0L) return
        pendingInventoryUpdates[item.id] = InventoryUpdate(playerId, item.id, Durability.clamp(item.durability), item.loaded)
    }

    /** Пишет накопленные изменения в базу. Вызывать после [locked], не внутри него.
     *  Границу транзакции держит [transactions]: коммит заканчивается до назначения id. */
    fun flushPersistence() {
        var firstError: Exception? = null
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
                    for (row in job.progress) {
                        savedSnapshots[row.id] = row.snapshot
                    }
                    for (player in job.departed) {
                        if (player.id !in players && player.id !in dirtyProgress && departed.none { it.id == player.id }) {
                            savedSnapshots.remove(player.id)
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

    private fun pendingOwners(): Set<Long> {
        val owners = LinkedHashSet<Long>()
        owners += pendingCreeps.values.map { it.first }
        owners += dirtyProgress
        owners += dirtyEquipment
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
        val source = if (wasDirtyProgress || departedPlayer != null) (players[owner] ?: departedPlayer) else null
        val snapshot = source?.let { ProgressSnapshot.fromSim(it) }
        val mask = snapshot?.changedMask(savedSnapshots[owner]) ?: 0
        val progress = if (snapshot != null && (mask != 0 || chestOwner != null)) {
            ProgressWrite(owner, snapshot, mask)
        } else null
        check(chestOwner == null || (players[owner] != null || departedPlayer != null)) { "Missing progress for chest reward owner $owner" }
        val checkpointDue = positionCheckpointDue
        val position = when {
            departedPlayer != null -> PositionWrite(departedPlayer.id, departedPlayer.x, departedPlayer.y, departedPlayer.z, departedPlayer.yaw)
            checkpointDue && owner in dirtyPositions -> {
                val player = players[owner]
                if (player != null && !player.isDead) PositionWrite(player.id, player.x, player.y, player.z, player.yaw) else null
            }
            else -> null
        }
        val equipmentPair = if (owner in dirtyEquipment) (players[owner]?.equipment ?: departedPlayer?.equipment)?.let { owner to it } else null
        dirtyEquipment.remove(owner)
        val inserts = pendingInventoryInserts.filter { it.first == owner }.map { (_, item) ->
            InventoryInsert(owner, item, item.itemId, Durability.clamp(item.durability))
        }
        val deletes = pendingInventoryDeletes.filter { it.first == owner }
        val updates = pendingInventoryUpdates.values.filter { it.owner == owner }
        val purchases = pendingPurchases.filter { it.id.playerId == owner }
        // Снимаем признаки ДО возможного раннего выхода: иначе при нулевой маске или мёртвом игроке они залипают.
        if (wasDirtyProgress) dirtyProgress.remove(owner)
        if (checkpointDue && owner in dirtyPositions) {
            dirtyPositions.remove(owner)
            if (dirtyPositions.isEmpty()) positionCheckpointDue = false
        }
        val states = pendingCreeps.values.filter { it.first == owner }
        if (states.isEmpty() && progress == null && position == null && inserts.isEmpty() && deletes.isEmpty() &&
            updates.isEmpty() && purchases.isEmpty() && equipmentPair == null) {
            return null
        }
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
            inserts, deletes, purchases, chestOwner, null, leaving, creeps = states, updates = updates, equipment = equipmentPair,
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
        job.equipment?.let { (owner, _) -> dirtyEquipment += owner }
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
            val s = row.snapshot
            val mask = row.mask
            if (mask and ProgressSnapshot.MASK_WALLET != 0) playerRepo.updateWallet(row.id, s.gold)
            if (mask and ProgressSnapshot.MASK_VITALS != 0) playerRepo.updateVitals(row.id, s.hp)
            if (mask and ProgressSnapshot.MASK_WOUNDS != 0) {
                playerRepo.updateWounds(row.id, s.legWound, s.armWound, s.legBleed, s.armBleed, s.legBleedRate, s.armBleedRate)
            }
            if (mask and ProgressSnapshot.MASK_PROGRESS != 0) playerRepo.updateProgressValues(row.id, s.xp, s.level)
            if (mask and ProgressSnapshot.MASK_QUEST != 0) {
                playerRepo.updateQuestState(row.id, s.questStep, s.questCount, s.bellQuest, s.laboratory)
            }
            if (mask and ProgressSnapshot.MASK_WARDROBE != 0) {
                playerRepo.saveOutfitPresets(row.id, s.wardrobe)
            }
            if (mask and ProgressSnapshot.MASK_ATTRIBUTES != 0) playerRepo.updateAttributes(row.id, s.attributes)
            if (mask and ProgressSnapshot.MASK_SKILLS != 0) playerRepo.updateSkills(row.id, s.skills)
        }
        job.equipment?.let { (owner, eq) -> playerRepo.saveEquipment(owner, eq) }
        for (row in job.positions) {
            if (sites == SiteProfile.CITY) playerRepo.saveCityPosition(row.id,row.x,row.y,row.z,row.yaw)
            else playerRepo.savePosition(row.id, row.x, row.y, row.z, row.yaw)
        }
        for (insert in job.inserts) {
            val saved = inventoryRepo.save(Inventory(
                playerId = insert.owner, itemId = insert.itemId, durability = insert.durability,
            ))
            job.insertedIds += insert to saved.id
        }
        for (update in job.updates) {
            inventoryRepo.updateWeaponState(update.id, update.durability, update.loaded)
        }
        for ((_, id) in job.deletes) {
            if (id > 0L) inventoryRepo.deleteById(id)
        }
        for (purchase in job.purchases) purchaseRepo.save(purchase)
        if (job.chestOwner != null) check(objectRepo.open(chestId)) { "Could not persist opening chest $chestId" }
        job.pruneBefore?.let { movementLogRepo.deleteByCreatedAtBefore(it) }
    }

    private data class ProgressWrite(
        val id: Long,
        val snapshot: ProgressSnapshot,
        val mask: Int,
    )

    private data class PositionWrite(val id: Long, val x: Float, val y: Float, val z: Float, val yaw: Float)

    private data class InventoryInsert(val owner: Long, val item: SimItem, val itemId: Long, val durability: Int)
    private data class InventoryUpdate(val owner: Long, val id: Long, val durability: Int, val loaded: Boolean?)

    private class PersistJob(
        val progress: List<ProgressWrite>,
        val positions: List<PositionWrite>,
        val inserts: List<InventoryInsert>,
        val deletes: List<Pair<Long, Long>>,
        val purchases: List<PurchaseRequest>,
        val chestOwner: Long?,
        val pruneBefore: ZonedDateTime?,
        val departed: List<SimPlayer> = emptyList(),
        val creeps: List<Pair<Long, CreepState>> = emptyList(),
        val updates: List<InventoryUpdate> = emptyList(),
        val equipment: Pair<Long, game.shared.PlayerEquipment>? = null,
        val insertedIds: MutableList<Pair<InventoryInsert, Long>> = mutableListOf(),
    )

    companion object {
        const val GLOBAL_OWNER = 0L
        private const val PURCHASE_CACHE_SIZE = 1024
    }
}
