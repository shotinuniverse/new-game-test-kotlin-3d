package game.server

import game.server.auth.Accounts
import game.server.cache.GameCache
import game.server.repositories.InventoryRepository
import game.server.repositories.ItemRepository
import game.server.repositories.MovementLogRepository
import game.server.repositories.PlayerRepository
import game.server.repositories.PurchaseRequestRepository
import game.server.repositories.WorldObjectRepository
import game.server.world.CombatEventSystem
import game.server.world.CombatRolls
import game.server.world.CreepCombat
import game.server.world.CreepSystem
import game.server.world.DamageSystem
import game.server.world.HorseSystem
import game.server.world.InteractionSystem
import game.server.world.InventorySystem
import game.server.world.MeleeCombatSystem
import game.server.world.PlayerMovementSystem
import game.server.world.PlayerPresence
import game.server.world.PlayerProgressSystem
import game.server.world.PlayerSessionSystem
import game.server.world.PlayerVitalsSystem
import game.server.world.RangedCombatSystem
import game.server.world.ShopCatalog
import game.server.world.TradeSystem
import game.server.world.WatchSystem
import game.server.world.WorldSnapshotFactory
import game.server.world.WorldState
import game.shared.Attribute
import game.shared.CombatStance
import game.shared.Durability
import game.shared.Wardrobe
import game.shared.Weapon
import game.shared.WorldSnapshot
import game.shared.WoundKind
import game.shared.WoundRules
import java.time.Duration
import java.time.ZoneOffset
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate

@Component
class GameWorld(
    playerRepo: PlayerRepository,
    movementLogRepo: MovementLogRepository,
    itemRepo: ItemRepository,
    inventoryRepo: InventoryRepository,
    purchaseRepo: PurchaseRequestRepository,
    private val objectRepo: WorldObjectRepository,
    transactionTemplate: TransactionTemplate? = null,
    transactionManager: PlatformTransactionManager? = null,
    cache: GameCache? = null,
    internal val accounts: Accounts = Accounts(playerRepo, cache),
    weaponCatalog: game.server.world.WeaponCatalog? = null,
) {
    private val clock get() = accounts.clock

    // Spring Boot не создаёт бин TransactionTemplate: в бою шаблон собирается из менеджера,
    // иначе flush писал бы каждую строку своей транзакцией репозитория.
    private val transactions = transactionTemplate ?: transactionManager?.let { TransactionTemplate(it) }
    private val lock = Any()

    private val sites = WorldProfile.read()
    private val state = WorldState(sites)

    private val persistence = WorldPersistence(
        lock, state.players, state.chest.location.id, playerRepo, movementLogRepo, inventoryRepo, purchaseRepo, objectRepo, transactions, sites,
    )

    private val presence = PlayerPresence(
        currentClock = { clock },
        players = state.players,
    )

    private val progressSystem = PlayerProgressSystem(
        presence = presence,
        inventories = state.inventories,
        snapshot = ::snapshot,
        persistence = persistence,
    )

    private val horseSystem = HorseSystem(
        progressSystem = progressSystem,
        presence = presence,
        currentClock = { clock },
        horses = state.horses,
        snapshot = ::snapshot,
    )

    private val events = CombatEventSystem(
        players = state.players,
    )

    private val vitals = PlayerVitalsSystem(
        horseSystem = horseSystem,
        progressSystem = progressSystem,
        events = events,
        players = state.players,
        sites = sites,
    )

    private val movement = PlayerMovementSystem(
        horseSystem = horseSystem,
        vitals = vitals,
        progressSystem = progressSystem,
        presence = presence,
        currentClock = { clock },
        snapshot = ::snapshot,
        canBlockWeapon = { p -> game.shared.WeaponRules.canBlockWith(currentWeaponDef(p), p.progress) },
        sites = sites,
    )

    private val inventory = InventorySystem(
        progressSystem = progressSystem,
        events = events,
        presence = presence,
        inventories = state.inventories,
        snapshot = ::snapshot,
        persistence = persistence,
    )

    private val catalog = ShopCatalog(
        itemRepo = itemRepo,
        cache = cache,
    )

    private val trade = TradeSystem(
        progressSystem = progressSystem,
        inventory = inventory,
        presence = presence,
        catalog = catalog,
        inventories = state.inventories,
        snapshot = ::snapshot,
        purchaseRepo = purchaseRepo,
        persistence = persistence,
        lock = lock,
        sites = sites,
    )

    private val creepCombat = CreepCombat(
        progressSystem = progressSystem,
        events = events,
        currentClock = { clock },
        persistence = persistence,
    )

    private val interaction = InteractionSystem(
        progressSystem = progressSystem,
        creepCombat = creepCombat,
        presence = presence,
        catalog = catalog,
        currentClock = { clock },
        inventories = state.inventories,
        creeps = state.creeps,
        watch = state.watch,
        chest = state.chest,
        snapshot = ::snapshot,
        persistence = persistence,
        sites = sites,
    )

    private val rolls = CombatRolls()

    private val damageSystem = DamageSystem(
        vitals = vitals,
        progressSystem = progressSystem,
        inventory = inventory,
        events = events,
        rolls = rolls,
    )

    private val melee = MeleeCombatSystem(
        vitals = vitals,
        inventory = inventory,
        events = events,
        creepCombat = creepCombat,
        presence = presence,
        rolls = rolls,
        currentClock = { clock },
        players = state.players,
        creeps = state.creeps,
        watch = state.watch,
        snapshot = ::snapshot,
        weaponDefFor = ::currentWeaponDef,
        hasEquippedMelee = { p -> inventory.equippedMeleeItem(p.id) != null },
    )

    private val weaponCatalogRef = weaponCatalog
    private val equipmentSystem = game.server.world.EquipmentSystem(
        presence = presence,
        inventories = state.inventories,
        persistence = persistence,
        snapshot = ::snapshot,
        currentClock = { clock },
    )

    private val ranged = RangedCombatSystem(
        progressSystem = progressSystem,
        inventory = inventory,
        events = events,
        damageSystem = damageSystem,
        creepCombat = creepCombat,
        presence = presence,
        rolls = rolls,
        currentClock = { clock },
        players = state.players,
        inventories = state.inventories,
        creeps = state.creeps,
        watch = state.watch,
        townResidents = state.townResidents,
        bullets = state.bullets,
        snapshot = ::snapshot,
        persistence = persistence,
        sites = sites,
    )

    private val watchSystem = WatchSystem(
        progressSystem = progressSystem,
        inventory = inventory,
        events = events,
        damageSystem = damageSystem,
        presence = presence,
        currentClock = { clock },
        players = state.players,
        watch = state.watch,
    )

    private val creepSystem = CreepSystem(
        damageSystem = damageSystem,
        creepCombat = creepCombat,
        ranged = ranged,
        presence = presence,
        players = state.players,
        creeps = state.creeps,
    )

    private val sessions = PlayerSessionSystem(
        horseSystem = horseSystem,
        progressSystem = progressSystem,
        presence = presence,
        catalog = catalog,
        currentClock = { clock },
        players = state.players,
        inventories = state.inventories,
        snapshot = ::snapshot,
        playerRepo = playerRepo,
        inventoryRepo = inventoryRepo,
        accounts = accounts,
        persistence = persistence,
        lock = lock,
        sites = sites,
    )

    private var lastPositionSaveAt: Long? = null

    private var lastTickAt: Long? = null
    // Время последней уборки лога движения по clock.nanoTime(); null — уборки ещё не было
    private var lastLogPruneAt: Long? = null

    /** Каталог лавки и сундук читаются до замка мира: снимок и вход не ждут базу внутри симуляции. */
    fun preloadPersistent() {
        val storedCreeps = if (!state.creepsLoaded) objectRepo.creeps().orEmpty() else emptyList()
        catalog.shopItems()
        weaponCatalogRef?.all()
        val storedChest = state.chest.open ?: objectRepo.isOpen(state.chest.location.id)
        synchronized(lock) {
            if (!state.creepsLoaded) {
                creepSystem.restore(storedCreeps, clock)
                state.creepsLoaded = true
            }
            if (state.chest.open == null) state.chest.open = storedChest
        }
    }

    /** Общий замок тика и HTTP-команд: мир не пишут два потока сразу. */
    fun <T> locked(block: () -> T): T = synchronized(lock) { block() }

    sealed interface JoinResult {
        data class Ok(val snapshot: WorldSnapshot, val token: String) : JoinResult
        data object Unknown : JoinResult
        data object Unauthorized : JoinResult
        data object Conflict : JoinResult
    }

    /** Исход сделки: новый снимок либо причина отказа — её текст увидит клиент. */
    sealed interface Outcome {
        data class Ok(val snapshot: WorldSnapshot) : Outcome
        data class Refused(val reason: String) : Outcome
    }

    fun refresh(playerId: Long): WorldSnapshot? = locked {
        presence.activePlayer(playerId) ?: return@locked null
        snapshot(playerId)
    }

    // Вызывается под [locked]: и с тика, и перед командой, чтобы догнать часы тестов.
    internal fun tickNanos(): Long = clock.nanoTime()

    internal fun updateWorld() = locked {
        val now = clock.nanoTime()
        sessions.dropExpired(now)
        vitals.respawnPlayers(now)
        markPositionCheckpoint(now)
        ranged.finishReloads(now)
        for (player in state.players.values) {
            vitals.updateStamina(player, now)
            vitals.updateWounds(player, now)
        }
        melee.resolvePendingSwordHits(now)
        updateCamp(now)
        markLogPrune(now)
    }

    private fun markPositionCheckpoint(now: Long) {
        val last = lastPositionSaveAt
        if (last != null && now - last < POSITION_SAVE_INTERVAL_NANOS) return
        persistence.checkpointPositions()
        lastPositionSaveAt = now
    }

    private fun updateCamp(now: Long) {
        val dt = lastTickAt?.let { ((now - it) / 1_000_000_000.0).toFloat().coerceIn(0f, MAX_DT) } ?: 0f
        lastTickAt = now
        state.townResidents.update(now, clock.epochMillis() / 1000.0, dt,
            state.players.values.filter { !it.isDead && presence.sessionIsActive(it,now) && it.weapon != Weapon.HOLSTERED }.map { it.feet() },
            state.players.values.filter { !it.isDead && presence.sessionIsActive(it,now) }.map { game.shared.CityPoint(it.x,it.z) })
        if (sites == game.shared.SiteProfile.LEGACY) {
            state.animals.update(dt)
        }
        watchSystem.updateWatch(now,dt)
        ranged.advanceShots(now, dt)
        creepSystem.updateCreeps(now, dt)
    }

    /** Старые строки лога движения удаляются не чаще раза в час, уже вне замка мира. */
    private fun markLogPrune(now: Long) {
        val last = lastLogPruneAt
        if (last != null && now - last < LOG_PRUNE_INTERVAL_NANOS) return
        persistence.pruneLogs(clock.instant().atZone(ZoneOffset.UTC).minus(LOG_RETENTION))
        lastLogPruneAt = now
    }

    internal fun setClockForTest(nanos: () -> Long, epochStart: Long = clock.epochMillis()) {
        val startNanos = nanos()
        accounts.setClockForTest(object : GameClock {
            override fun nanoTime(): Long = nanos()
            override fun epochMillis(): Long = epochStart + (nanos() - startNanos) / 1_000_000
        })
    }

    internal fun setFireRollForTest(roll: () -> Float) {
        rolls.fireRoll = roll
    }

    internal fun setWoundRollsForTest(
        chance: Float,
        kind: Float,
        bleed: Float = 1f,
        bleedKind: Float = 0.1f,
        worsen: Float = 1f,
    ) {
        rolls.woundChanceRoll = { chance }
        rolls.woundKindRoll = { kind }
        rolls.bleedChanceRoll = { bleed }
        rolls.bleedKindRoll = { bleedKind }
        rolls.worsenRoll = { worsen }
    }

    internal fun setSwordHitRollForTest(roll: Float) {
        rolls.swordHitRoll = { roll }
    }

    /** Только для тестов: поставить живого крипа в точку и задать ему направление взгляда. */
    internal fun placeCreepForTest(id: Long, x: Float, z: Float, yaw: Float) {
        val creep = state.creeps.firstOrNull { it.slot.id == id } ?: return
        creep.x = x
        creep.z = z
        creep.yaw = yaw
        creep.alertPlayer = 0L
        creep.alertUntil = 0L
        creep.navigation.reset()
        creep.strikeAt = null
    }

    internal fun inflictWoundForTest(playerId: Long, kind: WoundKind) {
        val player = state.players[playerId] ?: return
        player.wounds = WoundRules.apply(player.wounds, kind, player.progress)
        player.woundsAt = clock.nanoTime()
        progressSystem.saveProgress(player)
    }

    internal fun inflictBleedForTest(playerId: Long, kind: WoundKind, damage: Int = 12) {
        val player = state.players[playerId] ?: return
        player.wounds = WoundRules.applyBleed(player.wounds, kind, damage, player.progress)
        player.woundsAt = clock.nanoTime()
        progressSystem.saveProgress(player)
    }

    internal fun setGearDurabilityForTest(playerId: Long, sword: Int? = null, pistol: Int? = null) {
        val player = state.players[playerId] ?: return
        if (sword != null) {
            val item = inventory.equippedMeleeItem(playerId)
            player.swordDurability = Durability.clamp(sword)
            if (item != null) { item.durability = player.swordDurability; persistence.markInventoryUpdate(playerId, item) }
        }
        if (pistol != null) {
            val item = inventory.equippedPistolItem(playerId)
            player.pistolDurability = Durability.clamp(pistol)
            if (item != null) { item.durability = player.pistolDurability; persistence.markInventoryUpdate(playerId, item) }
        }
    }

    internal fun setItemDurabilityForTest(playerId: Long, invId: Long, durability: Int) {
        val item = state.inventories[playerId]?.find { it.id == invId } ?: return
        item.durability = Durability.clamp(durability)
        persistence.markInventoryUpdate(playerId, item)
    }

    /** Перечитывает сохранённых игроков и каталог, сохраняя состояние симуляции мира. */
    internal fun clearPlayersForTest() {
        awaitPersistence()
        flushPersistence()
        locked {
            state.chest.open = null
            persistence.clear()
            lastPositionSaveAt = null
            lastLogPruneAt = null
            state.players.clear()
            state.inventories.clear()
            presence.clear()
        }
        catalog.clear()
    }

    fun startPersistenceWriter() = persistence.start()
    fun stopPersistenceWriter() = persistence.stop()
    fun requestPersistence() = persistence.request()
    fun awaitPersistence(playerId: Long? = null) = persistence.await(playerId)
    fun flushPersistence() = persistence.flushPersistence()

    internal fun pendingDirtyProgressCountForTest(): Int = persistence.pendingDirtyProgressCountForTest()

    private fun currentWeaponDef(player: game.server.world.entities.SimPlayer): game.shared.WeaponDefinition {
        val defs = weaponCatalogRef?.peek() ?: game.server.world.WeaponCatalog.DEFAULT_WEAPONS
        return defs.firstOrNull { it.kind == player.meleeType } ?: defs.first { it.kind == "sword" }
    }

    internal fun snapshot(selfId: Long): WorldSnapshot = WorldSnapshotFactory.create(
        selfId, clock.nanoTime(), clock.epochMillis(), state.players, state.creeps, state.watch,
        if (sites == game.shared.SiteProfile.CITY) state.townResidents.snapshots(
            state.players[selfId]?.let { game.shared.CityPoint(it.x,it.z) })
        else state.townResidents.snapshots() + state.animals.snapshots(), state.chest.snapshot(), state.inventories,
        events.combatStream, state.bullets, state.horses.values,
        weapons = weaponCatalogRef?.peek() ?: game.server.world.WeaponCatalog.DEFAULT_WEAPONS,
        weaponsVersion = weaponCatalogRef?.version ?: game.server.world.WeaponCatalog.CATALOG_VERSION,
    ).let { frame ->
        if (sites != game.shared.SiteProfile.CITY) frame.copy(siteProfile = sites)
        else {
            val observer = state.players[selfId]
            frame.copy(siteProfile = sites, chests = emptyList(), entities = frame.entities.filter {
                observer != null && kotlin.math.hypot(it.x-observer.x,it.z-observer.z) <= game.shared.CityInterest.SNAPSHOT
            })
        }
    }

    internal fun cityOverview() = locked {
        if (sites == game.shared.SiteProfile.CITY) {
            (state.townResidents.snapshots().filter { it.type==game.shared.WorldRules.TOWN_RESIDENT_TYPE } +
                state.watch.map { guard ->
                    game.shared.EntitySnapshot(guard.id,guard.x,guard.ground(),guard.z,guard.yaw,
                        game.shared.WorldRules.CITY_GUARD_TYPE,0,0)
                }).map(game.shared.CityMapActor::from)
        } else emptyList()
    }

    fun isJoined(playerId: Long): Boolean = locked { presence.isJoined(playerId) }

    fun noteActivity(token: String?, playerId: Long?) = locked { presence.noteActivity(token, playerId) }

    fun authorize(token: String?, playerId: Long): Boolean = locked { presence.authorize(token, playerId) }

    fun heldByOther(token: String?, playerId: Long): Boolean = locked { presence.heldByOther(token, playerId) }

    fun evictSession(token: String) = sessions.evictSession(token)

    fun join(playerId: Long, token: String?): JoinResult {
        preloadPersistent()
        return sessions.join(playerId, token)
    }

    fun move(playerId: Long, forward: Int, strafe: Int, turn: Int): WorldSnapshot? =
        locked { movement.move(playerId, forward, strafe, turn) }

    fun setPose(
        playerId: Long, x: Float, y: Float, z: Float, yaw: Float, respawnCount: Int?,
        blocking: Boolean = false, sprinting: Boolean = false, crouching: Boolean = false,
        galloping: Boolean = false,
    ): WorldSnapshot? = locked { movement.setPose(playerId, x, y, z, yaw, respawnCount, blocking, sprinting, crouching, galloping) }

    fun ride(playerId: Long, horseId: Long): Outcome = locked { horseSystem.ride(playerId, horseId) }

    fun dodge(playerId: Long, respawnCount: Int, forward: Int, strafe: Int): WorldSnapshot? =
        locked { movement.dodge(playerId, respawnCount, forward, strafe) }

    fun setStance(playerId: Long, respawnCount: Int, stance: CombatStance): Outcome = locked { melee.setStance(playerId, respawnCount, stance) }

    fun attack(playerId: Long, targetId: Long?): Boolean = locked { melee.attack(playerId, targetId) }

    fun swordWindup(playerId: Long, respawnCount: Int, stage: Int, linked: Boolean): Boolean =
        locked { melee.swordWindup(playerId, respawnCount, stage, linked) }

    fun swordLink(playerId: Long, respawnCount: Int): Boolean = locked { melee.swordLink(playerId, respawnCount) }

    fun equip(id: Long, weapon: Weapon): Outcome {
        weaponCatalogRef?.all()
        return locked { equipmentSystem.equipHand(id, weapon) }
    }

    fun equipItem(id: Long, invId: Long): Outcome {
        weaponCatalogRef?.all()
        return locked { equipmentSystem.equipItem(id, invId) }
    }

    fun reload(id: Long): Outcome = locked { ranged.reload(id) }

    fun fire(id: Long, pitch: Float): Outcome = locked { ranged.fire(id, pitch) }

    fun dress(playerId: Long, wardrobe: Wardrobe): Outcome = locked { progressSystem.dress(playerId, wardrobe) }

    fun raiseAttribute(playerId: Long, attribute: Attribute, target: Int): Outcome =
        locked { progressSystem.raiseAttribute(playerId, attribute, target) }

    fun interact(playerId: Long, targetId: Long): Outcome = locked { interaction.interact(playerId, targetId) }

    fun buy(playerId: Long, itemId: Long, requestKey: String? = null): Outcome =
        locked { trade.buy(playerId, itemId, requestKey) }

    fun use(playerId: Long, invId: Long): Outcome = locked { inventory.use(playerId, invId) }

    fun sell(playerId: Long, invId: Long): Outcome = locked { trade.sell(playerId, invId) }

    fun drop(playerId: Long, invId: Long): Outcome = locked { inventory.drop(playerId, invId) }

    fun repair(playerId: Long, invId: Long): Outcome =
        locked { trade.repair(playerId, invId) }

    fun leave(playerId: Long): Boolean = locked { sessions.leave(playerId) }

    fun confirmDepartedLeave(playerId: Long, token: String?): Boolean =
        locked { sessions.confirmDepartedLeave(playerId, token) }

    fun awaitJoinPersistence(playerId: Long, token: String?): Long? =
        sessions.awaitJoinPersistence(playerId, token)

    internal fun recordInventoryTrade(playerId: Long, key: String) =
        persistence.queuePurchase(game.server.entities.PurchaseRequestKey(playerId, key), itemId = 0)

    internal fun <T> withPurchaseReplay(playerId: Long, requestKey: String, apply: (Boolean) -> T): T =
        trade.withPurchaseReplay(playerId, requestKey, apply)

    private companion object {
        const val MAX_DT = 0.1f
        const val POSITION_SAVE_INTERVAL_NANOS = 5_000_000_000L
        const val LOG_PRUNE_INTERVAL_NANOS = 3_600_000_000_000L
        val LOG_RETENTION: Duration = Duration.ofDays(1)
    }
}
