package game.shared

sealed class ClientCommand {
    /**
     * Вход в мир. Без id мир открывается владельцу секрета сессии из [GameProtocol.SESSION_HEADER]
     * (а тот без секрета получает нового гостя); с id — тем же игроком после обрыва связи.
     */
    data class Join(val playerId: Long = 0) : ClientCommand()

    /** Регистрация нового аккаунта. */
    data class Register(val username: String, val password: String, val displayName: String) : ClientCommand()

    /** Вход в существующий аккаунт. */
    data class Login(val username: String, val password: String) : ClientCommand()

    /** Команда от имени игрока [playerId] — им может быть только владелец токена сессии. */
    sealed class OfPlayer : ClientCommand() {
        abstract val playerId: Long
    }

    data class Move(override val playerId: Long, val forward: Int, val strafe: Int, val turn: Int) : OfPlayer()
    data class Pose(
        override val playerId: Long, val x: Float, val y: Float, val z: Float, val yaw: Float,
        val respawnCount: Int? = null, val blocking: Boolean = false, val sprinting: Boolean = false,
        val crouching: Boolean = false, val galloping: Boolean = false,
    ) : OfPlayer()
    /** Сесть на свободную лошадь рядом или спешиться (horseId = 0). */
    data class Ride(override val playerId: Long, val horseId: Long) : OfPlayer()
    data class Snapshot(override val playerId: Long) : OfPlayer()
    data class SwordWindup(override val playerId: Long, val respawnCount: Int,
                           val stage: Int = 1, val linked: Boolean = false) : OfPlayer()
    data class SwordLink(override val playerId: Long, val respawnCount: Int) : OfPlayer()
    /**
     * Просьба исполнить короткое уклонение в направлении [forward]/[strafe]
     * (те же оси, что у POSE: -1, 0, 1). Доступность и стоимость проверяет сервер.
     */
    data class Dodge(
        override val playerId: Long, val respawnCount: Int, val forward: Int = 0, val strafe: Int = 0,
    ) : OfPlayer()
    /** Сменить боевую стойку. Цену, откат и допустимость проверяет сервер. */
    data class Stance(
        override val playerId: Long, val respawnCount: Int, val stance: CombatStance,
    ) : OfPlayer()
    /**
     * Купить товар у торговца.
     * [requestKey] делает повтор того же запроса бесплатным: ответ мог потеряться.
     */
    data class Buy(override val playerId: Long, val itemId: Long, val requestKey: String? = null) : OfPlayer()
    /** Использовать предмет из инвентаря. */
    data class Use(override val playerId: Long, val invId: Long) : OfPlayer()
    /** Продать предмет торговцу за половину цены. */
    data class Sell(override val playerId: Long, val invId: Long) : OfPlayer()
    /** Выбросить предмет без возврата золота. */
    data class Drop(override val playerId: Long, val invId: Long) : OfPlayer()
    /** Починить оружие у мастера: конкретный предмет инвентаря или собственное оружие героя. */
    data class Repair(
        override val playerId: Long,
        val invId: Long? = null,
        val weapon: Weapon? = null,
    ) : OfPlayer()
    data class Attack(override val playerId: Long, val targetId: Long? = null) : OfPlayer()
    data class Equip(override val playerId: Long, val weapon: Weapon) : OfPlayer()
    /** Взять конкретный экземпляр предмета из рюкзака (invId > 0) или убрать оружие ближнего боя (invId = 0). */
    data class EquipItem(override val playerId: Long, val invId: Long) : OfPlayer()
    data class Reload(override val playerId: Long) : OfPlayer()
    data class Fire(override val playerId: Long, val pitch: Float) : OfPlayer()
    data class Interact(override val playerId: Long, val targetId: Long) : OfPlayer()
    data class RaiseAttribute(override val playerId: Long, val attribute: Attribute, val target: Int) : OfPlayer()
    data class Dress(override val playerId: Long, val wardrobe: Wardrobe) : OfPlayer()
    data class Leave(override val playerId: Long) : OfPlayer()
}
