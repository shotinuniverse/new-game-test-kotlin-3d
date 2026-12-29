package game.shared

data class PlayerSnapshot(
    val id: Long,
    val x: Float,
    val y: Float,
    val z: Float,
    val yaw: Float,
    val hp: Int = 100,
    val maxHp: Int = 100,
    val gold: Int = 0,
    val xp: Int = 0,
    val isDead: Boolean = false,
    val respawnTimer: Float = 0f,
    val level: Int = 1,
    val respawnCount: Int = 0,
    val wardrobe: Wardrobe = Wardrobe(),
    val blocking: Boolean = false,
    val laboratory: Int = 0,
    val bellQuest: Int = 0,
    val weapon: Weapon = Weapon.SWORD,
    val meleeModelKey: String = "builtin:sword",
    val pistolLoaded: Boolean = true,
    val reloadSeconds: Float = 0f,
    val swordSkill: Int = 0,
    val swordSwing: Long = 0,
    val swordSwingAge: Float = 0f,
    val swordSwingStartsAtWindup: Boolean = false,
    val swordSwingStage: Int = 1,
    val swordSwingLinked: Boolean = false,
    val swordSwingLinking: Boolean = false,
    /** Выносливость и состояние последнего уклонения. Считает сервер, клиент предсказывает. */
    val stamina: Float = StaminaRules.MAX,
    val exhausted: Boolean = false,
    val dodgeSerial: Long = 0,
    /** Секунд с начала текущего уклонения; -1 — манёвр не активен. */
    val dodgeAge: Float = -1f,
    val dodgeDirX: Float = 0f,
    val dodgeDirZ: Float = 0f,
    /** Боевая стойка героя. Сервер — источник истины, клиент только отображает её. */
    val stance: CombatStance = CombatStance.NEUTRAL,
    /** Оставшиеся секунды ранения ноги и руки. Считает и хранит сервер. */
    val legWound: Float = 0f,
    val armWound: Float = 0f,
    /** Оставшиеся секунды и сила кровотечения ноги и руки. */
    val legBleed: Float = 0f,
    val armBleed: Float = 0f,
    val legBleedRate: Float = 0f,
    val armBleedRate: Float = 0f,
    /** Прочность собственных клинка и пистолета героя. */
    val swordDurability: Int = Durability.MAX,
    val pistolDurability: Int = Durability.MAX,
    /** Герой идёт на приседе: враг замечает его позже, особенно со спины. */
    val crouching: Boolean = false,
    /** id лошади под всадником; 0 — герой идёт своими ногами. */
    val ridingHorseId: Long = 0L,
    /** Всадник поднял лошадь в галоп. */
    val galloping: Boolean = false,
) {
    val wounds: Wounds get() = Wounds(legWound, armWound, legBleed, armBleed, legBleedRate, armBleedRate)
}

data class EntitySnapshot(
    val id: Long,
    val x: Float,
    val y: Float,
    val z: Float,
    val yaw: Float,
    val type: String,
    val hp: Int,
    val maxHp: Int,
    val isDead: Boolean = false,
    val windup: Boolean = false,
    val weapon: Weapon = Weapon.SWORD,
    val attackProgress: Float = -1f,
    val animalState: AnimalState? = null,
    val vehicle: CityCarriages.VehiclePose? = null,
)

/** Compact map markers, sent only while the overview is open. */
data class CityMapActor(val id: Long,val x: Float,val z: Float,val type: String) {
    companion object {
        fun from(entity: EntitySnapshot) = CityMapActor(entity.id,entity.x,entity.z,entity.type)
    }
}

data class ChestSnapshot(val id: Long, val x: Float, val y: Float, val z: Float, val isOpen: Boolean)

/**
 * Товар в лавке: строка каталога из базы. Эффекты клиент и сервер выводят из типа —
 * см. game.shared.GameItems. Торговец покупает обратно за половину цены.
 */
data class ShopEntry(val itemId: Long, val type: String, val name: String, val price: Int) {
    val sellPrice: Int get() = GameItems.sellPrice(price)
}

/** Предмет в инвентаре игрока: строка инвентаря в базе, id товара и прочность экземпляра. */
data class InventoryEntry(
    val invId: Long,
    val itemId: Long,
    val durability: Int = Durability.MAX,
)

data class WorldSnapshot(
    val selfId: Long,
    val players: List<PlayerSnapshot>,
    val entities: List<EntitySnapshot> = emptyList(),
    val shop: List<ShopEntry> = emptyList(),
    val inventory: List<InventoryEntry> = emptyList(),
    val chests: List<ChestSnapshot> = emptyList(),
    val adventure: AdventureSnapshot? = null,
    val combat: List<CombatEvent> = emptyList(),
    val progress: CharacterProgress? = null,
    val projectiles: List<ProjectileView> = emptyList(),
    val supportsWeapons: Boolean = true,
    val worldTimeMillis: Long? = null,
    val horses: List<HorseSnapshot> = emptyList(),
    val combatStream: String? = null,
    val weapons: List<WeaponDefinition> = emptyList(),
    val weaponsVersion: Int = 1,
    /** Слоты экипировки и ссылки на inventory.id — только владельцу, как и список inventory. */
    val equipment: PlayerEquipment? = null,
    /** Надетые экземпляры оружия для владельца: они не входят в рюкзак inventory, но доступны по invId. */
    val equippedInventory: List<InventoryEntry>? = emptyList(),
    val siteProfile: SiteProfile = SiteProfile.LEGACY,
    val cityOverview: List<CityMapActor>? = null,
)

