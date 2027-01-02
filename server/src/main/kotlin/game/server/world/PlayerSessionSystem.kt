package game.server.world

import game.server.GameClock
import game.server.GameWorld.JoinResult
import game.server.WorldPersistence
import game.server.auth.Accounts
import game.server.auth.hasLiveSession
import game.server.entities.Player
import game.server.entities.toProgress
import game.server.repositories.InventoryRepository
import game.server.repositories.PlayerRepository
import game.server.world.entities.SimItem
import game.server.world.entities.SimPlayer
import game.shared.AdventureState
import game.shared.Durability
import game.shared.Leveling
import game.shared.ShopEntry
import game.shared.Terrain
import game.shared.Wardrobe
import game.shared.WorldCollision
import game.shared.WorldSnapshot
import game.shared.SiteProfile
import game.shared.CitySites
import game.shared.CityTerrain
import game.shared.CityBuildings
import game.shared.CityMovement
import game.shared.Wounds
import java.time.Instant

internal class PlayerSessionSystem(
    private val horseSystem: HorseSystem,
    private val progressSystem: PlayerProgressSystem,
    private val presence: PlayerPresence,
    private val catalog: ShopCatalog,
    private val currentClock: () -> GameClock,
    private val players: MutableMap<Long, SimPlayer>,
    private val inventories: MutableMap<Long, MutableList<SimItem>>,
    private val snapshot: (Long) -> WorldSnapshot,
    private val playerRepo: PlayerRepository,
    private val inventoryRepo: InventoryRepository,
    private val accounts: Accounts,
    private val persistence: WorldPersistence,
    private val lock: Any,
    private val sites: SiteProfile = SiteProfile.LEGACY,
) {
    private val clock get() = currentClock()
    private var nextId = 1L

    fun evictSession(token: String) {
        val removed = synchronized(lock) {
            val owner = presence.ownerOf(token)
            owner != null && leave(owner)
        }
        if (removed) persistence.request()
    }

    fun join(playerId: Long, token: String?): JoinResult {
        val loaded = loadJoiningPlayer(playerId, token)
        if (loaded !is JoinLoad.Ready) {
            return if (loaded is JoinLoad.Unknown) JoinResult.Unknown else JoinResult.Unauthorized
        }
        val dbPlayer = loaded.player
        val session = dbPlayer.sessionToken ?: return JoinResult.Unauthorized

        // Инвентарь игрока из базы; бонусы к характеристикам выводятся из его предметов
        val itemsForSale = catalog.shopItems()
        val items = inventoryRepo.findByPlayerId(dbPlayer.id).map { row ->
            val type = row.itemType ?: itemsForSale.firstOrNull { it.id == row.itemId }?.type
                ?: throw IllegalStateException("Missing item type for inventory row ${row.id} item ${row.itemId}")
            SimItem(row.id, row.itemId, type, Durability.clamp(row.durability), row.loaded ?: true)
        }.toMutableList()
        return accounts.withCurrentSession(dbPlayer.id, session) { expiresAt ->
            if (expiresAt == null) JoinResult.Unauthorized
            else synchronized(lock) { attachJoined(dbPlayer, session, expiresAt, items) }
        }
    }

    private sealed interface JoinLoad {
        data class Ready(val player: Player) : JoinLoad
        data object Unknown : JoinLoad
        data object Unauthorized : JoinLoad
    }

    private fun loadJoiningPlayer(playerId: Long, token: String?): JoinLoad = when {
        playerId != 0L -> {
            val stored = playerRepo.findById(playerId).orElse(null) ?: return JoinLoad.Unknown
            if (!stored.hasLiveSession(clock.instant()) || !presence.sameSecret(stored.sessionToken, token)) JoinLoad.Unauthorized else JoinLoad.Ready(stored)
        }
        // Токен однозначно указывает на строку игрока: так в мир входит аккаунт из
        // лаунчера и гость, чей секрет клиент сохранил. Неизвестный токен — отказ,
        // иначе чужой или отозванный секрет молча открывал бы нового гостя.
        token != null -> accounts.playerByToken(token)?.let { JoinLoad.Ready(it) } ?: JoinLoad.Unauthorized
        // Быстрый вход без аккаунта. Username уникален всегда (в т.ч. после
        // рестарта на постоянной БД), поэтому строится из времени, а nextId
        // остаётся видимым номером displayName. Секрет сессии — единственное
        // доказательство, что следующее окно — то же самое.
        else -> {
            val displayName = synchronized(lock) { "Player ${nextId++}" }
            JoinLoad.Ready(accounts.createGuest(displayName))
        }
    }

    private fun attachJoined(dbPlayer: Player, session: String, expiresAt: Instant, items: MutableList<SimItem>): JoinResult {
        if (presence.isJoined(dbPlayer.id)) return JoinResult.Conflict
        // Сохраняем последнюю позу, если предыдущее окно закрылось без LEAVE.
        if (dbPlayer.id in players) leave(dbPlayer.id)
        val eq = dbPlayer.equipment
        val equippedMelee = items.firstOrNull { it.id == eq.meleeId }
        val equippedPistol = items.firstOrNull { it.id == eq.pistolId }
        val maxHp = progressSystem.maxHpFor(dbPlayer.level, items)
        val hp = dbPlayer.hp.coerceIn(0, maxHp)
        val now = clock.nanoTime()
        // Characters saved before the town was built may now be inside a house.
        val savedX = stored(dbPlayer.x)
        val savedZ = stored(dbPlayer.z)
        val insideTown = kotlin.math.abs(savedX) < 18f && savedZ in 21f..54f
        val relocate = insideTown && WorldCollision.blocked(savedX,stored(dbPlayer.y),savedZ)
        val citySpawn = if (sites == SiteProfile.CITY) CitySites.spawn() else null
        val citySaved = sites == SiteProfile.CITY && dbPlayer.cityX != null && dbPlayer.cityZ != null &&
            dbPlayer.cityY != null && dbPlayer.cityYaw != null &&
            listOf(dbPlayer.cityX,dbPlayer.cityY,dbPlayer.cityZ,dbPlayer.cityYaw).all { it!!.isFinite() } &&
            kotlin.math.abs(dbPlayer.cityX) <= CityMovement.LIMIT && kotlin.math.abs(dbPlayer.cityZ) <= CityMovement.LIMIT &&
            CityBuildings.canStand(dbPlayer.cityX,dbPlayer.cityZ)
        val spawnX = if (citySpawn != null) { if (citySaved) dbPlayer.cityX!! else citySpawn.x }
            else if (relocate) 0f else savedX
        val spawnZ = if (citySpawn != null) { if (citySaved) dbPlayer.cityZ!! else citySpawn.z }
            else if (relocate) 36f else savedZ
        val spawnY = if (citySpawn != null)
            maxOf(if (citySaved) dbPlayer.cityY!! else 0f,CityTerrain.walkingHeight(spawnX,spawnZ))
            else if (relocate) 0f else maxOf(stored(dbPlayer.y), Terrain.walkingHeight(spawnX,spawnZ))
        val player = SimPlayer(
            id = dbPlayer.id,
            // Вход там, где игрок вышел; первый вход начинается в начале координат.
            x = spawnX,
            y = spawnY,
            z = spawnZ,
            yaw = if (citySpawn != null) (if (citySaved) dbPlayer.cityYaw!! else 0f)
                else dbPlayer.yaw.takeIf { it.isFinite() } ?: 0f,
            updatedAt = now,
            lastSeenAt = now,
            hp = hp,
            maxHp = maxHp,
            gold = dbPlayer.gold,
            xp = dbPlayer.xp,
            level = dbPlayer.level,
            weapon = if (equippedMelee != null) game.shared.Weapon.SWORD else game.shared.Weapon.HOLSTERED,
            isDead = hp == 0,
            respawnTimer = if (hp == 0) Leveling.RESPAWN_SECONDS else 0f,
            diedAt = now,
            laboratory = dbPlayer.laboratory,
            bellQuest = dbPlayer.bellQuest,
            adventure = AdventureState(dbPlayer.questStep, dbPlayer.questCount),
            progress = dbPlayer.toProgress(),
            wardrobe = Wardrobe(dbPlayer.wardrobe),
            equipment = eq,
            meleeType = equippedMelee?.type ?: game.shared.GameItems.SWORD,
            pistolLoaded = equippedPistol?.loaded ?: dbPlayer.pistolLoaded,
            staminaAt = now,
            lastMovedAt = now - IDLE_AFTER_NANOS,
            wounds = if (hp == 0) Wounds.NONE else Wounds(
                dbPlayer.legWound.coerceAtLeast(0f),
                dbPlayer.armWound.coerceAtLeast(0f),
                dbPlayer.legBleed.coerceAtLeast(0f),
                dbPlayer.armBleed.coerceAtLeast(0f),
                dbPlayer.legBleedRate.coerceAtLeast(0f),
                dbPlayer.armBleedRate.coerceAtLeast(0f),
            ),
            woundsAt = now,
            swordDurability = Durability.clamp(equippedMelee?.durability ?: dbPlayer.swordDurability),
            pistolDurability = Durability.clamp(equippedPistol?.durability ?: dbPlayer.pistolDurability),
        )
        players[player.id] = player
        persistence.trackLoaded(dbPlayer)
        inventories[player.id] = items
        presence.attach(player.id, session, expiresAt)
        if (hp == 0) progressSystem.saveProgress(player)
        return JoinResult.Ok(snapshot(player.id).copy(shop = catalog.shopItems().map { ShopEntry(it.id, it.type, it.name, it.price) }), session)
    }

    /** Молчащий игрок выходит из мира. Прогресс и секрет сессии в базе остаются. */
    fun dropExpired(now: Long) {
        val stale = players.values.filter { now - it.lastSeenAt >= SESSION_TIMEOUT_NANOS }.map { it.id }
        for (id in stale) leave(id)
    }

    fun leave(playerId: Long): Boolean {
        val player = players.remove(playerId) ?: return false
        horseSystem.releaseHorse(player)
        persistence.markDeparted(player)
        inventories.remove(playerId)
        presence.depart(playerId)
        return true
    }

    fun confirmDepartedLeave(playerId: Long, token: String?): Boolean =
        players[playerId] == null && presence.authorizeDeparted(token, playerId)

    /** Сохранённая координата, если она конечна и в пределах карты; иначе начало координат. */
    private fun stored(value: Float, fallback: Float = 0f) =
        value.takeIf { it.isFinite() }?.coerceIn(-LIMIT, LIMIT) ?: fallback

    /** Для JOIN по токену: узнать id аккаунта до ожидания его записи. */
    fun awaitJoinPersistence(playerId: Long, token: String?): Long? {
        val target = when {
            playerId != 0L -> playerId
            token != null -> accounts.playerByToken(token)?.id
            else -> null
        }
        if (target != null) persistence.await(target)
        return target
    }
}
