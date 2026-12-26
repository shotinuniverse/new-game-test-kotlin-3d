package game.shared

import java.util.Locale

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
)

data class ChestSnapshot(val id: Long, val x: Float, val y: Float, val z: Float, val isOpen: Boolean)

object WorldRules {
    const val CITY_GUARD_TYPE = "city_guard"
    const val TOWN_RESIDENT_TYPE = "town_resident"
    const val CREEP_TYPE = "creep"
    const val ATTACK_COOLDOWN = 0.5f
    /** Доли длительности взмаха: замах, момент попадания, начало связки и восстановление. */
    const val SWORD_WINDUP_FRACTION = 0.29f
    const val SWORD_CONTACT_FRACTION = 0.5f
    const val SWORD_LINK_FRACTION = 0.68f
    /** Пауза между взмахами, после которой серия начинается заново с первого удара. */
    const val SWORD_CHAIN_RESET_SECONDS = 0.95f
    const val SWORD_CONTACT_SECONDS = ATTACK_COOLDOWN * SWORD_CONTACT_FRACTION
    /** 120 degree forward arc. Round remaining damage up so a hit always costs at least one HP. */
    fun facingAttack(yaw: Float, dx: Float, dz: Float): Boolean {
        val forward = dx * kotlin.math.sin(yaw) - dz * kotlin.math.cos(yaw)
        return forward >= 0.5f * kotlin.math.sqrt(dx*dx + dz*dz)
    }

    fun blockedDamage(damage: Int, yaw: Float, dx: Float, dz: Float, stance: CombatStance = CombatStance.NEUTRAL): Int =
        if (facingAttack(yaw, dx, dz)) blockedDamage(damage, stance) else 0

    internal fun blockedDamage(damage: Int, stance: CombatStance = CombatStance.NEUTRAL) =
        StanceRules.blockedDamage(damage, stance)

    const val INTERACTION_RANGE = 3f

    fun distanceSquared(dx: Float, dy: Float, dz: Float) = dx * dx + dy * dy + dz * dz
}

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
)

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
    data class Reload(override val playerId: Long) : OfPlayer()
    data class Fire(override val playerId: Long, val pitch: Float) : OfPlayer()
    data class Interact(override val playerId: Long, val targetId: Long) : OfPlayer()
    data class RaiseAttribute(override val playerId: Long, val attribute: Attribute, val target: Int) : OfPlayer()
    data class Dress(override val playerId: Long, val wardrobe: Wardrobe) : OfPlayer()
    data class Leave(override val playerId: Long) : OfPlayer()
}

object GameProtocol {
    const val PATH = "/game"

    /**
     * Версия текстового протокола. Меняется вместе с раскладкой снимка или команд:
     * клиент и сервер с другой версией отказываются от обмена, а не разбирают чужой формат.
     */
    // Version 7: bleed timers and rates on the N snapshot line.
    // Version 8: crouch in POSE flags and the K player line.
    // Version 9: weapon durability on I and W snapshot lines, plus REPAIR commands.
    // Version 10: horses and riders (H/R snapshot lines, RIDE command, GALLOP flag).
    const val VERSION = 10

    /** Заголовок с версией протокола клиента. Сервер отвечает тем же заголовком. */
    const val VERSION_HEADER = "X-Game-Protocol"

    /** Заголовок с секретом сессии. Без него команда от имени игрока не выполняется. */
    const val SESSION_HEADER = "X-Game-Session"

    const val PROTOCOL_PATH = "/protocol"

    fun protocolBody(): String = VERSION.toString()

    fun protocolMatches(header: String?): Boolean = header?.toIntOrNull() == VERSION

    fun joinRequest(playerId: Long = 0): String =
        if (playerId == 0L) "JOIN" else "JOIN $playerId"

    fun registerRequest(username: String, password: String, displayName: String): String =
        "REGISTER $username $password $displayName"

    fun loginRequest(username: String, password: String): String =
        "LOGIN $username $password"

    fun moveRequest(playerId: Long, forward: Int, strafe: Int, turn: Int): String {
        require(forward in -1..1 && strafe in -1..1 && turn in -1..1) {
            "Move axes must be -1, 0, or 1"
        }
        return "MOVE $playerId $forward $strafe $turn"
    }

    /**
     * Желаемое положение. Сервер принимает только ту часть шага, которую игрок
     * успевает пройти без пересечения препятствий.
     */
    fun poseRequest(
        playerId: Long, x: Float, y: Float, z: Float, yaw: Float,
        respawnCount: Int? = null, blocking: Boolean = false, sprinting: Boolean = false,
        crouching: Boolean = false, galloping: Boolean = false,
    ): String {
        val head = "POSE $playerId ${format(x)} ${format(y)} ${format(z)} ${format(yaw)}"
        if (!blocking && !sprinting && !crouching && !galloping) {
            return head + (respawnCount?.let { " $it" } ?: "")
        }
        val flags = listOfNotNull(
            if (blocking) "BLOCK" else null,
            if (sprinting) "SPRINT" else null,
            if (crouching) "CROUCH" else null,
            if (galloping) "GALLOP" else null,
        ).joinToString("+")
        return "$head ${respawnCount ?: 0} $flags"
    }

    fun rideRequest(playerId: Long, horseId: Long): String = "RIDE $playerId $horseId"

    fun raiseAttributeRequest(playerId: Long, attribute: Attribute, target: Int): String =
        "ATTRIBUTE $playerId ${attribute.name} $target"

    fun leaveRequest(playerId: Long): String = "LEAVE $playerId"

    fun snapshotRequest(playerId: Long): String = "SNAPSHOT $playerId"

    fun swordWindupRequest(playerId: Long, respawnCount: Int, stage: Int = 1, linked: Boolean = false): String =
        "SWORD_WINDUP $playerId $respawnCount $stage ${if (linked) 1 else 0}"
    fun swordLinkRequest(playerId: Long, respawnCount: Int): String = "SWORD_LINK $playerId $respawnCount"

    fun dodgeRequest(playerId: Long, respawnCount: Int, forward: Int = 0, strafe: Int = 0): String {
        require(forward in -1..1 && strafe in -1..1) { "Dodge axes must be -1, 0, or 1" }
        return "DODGE $playerId $respawnCount $forward $strafe"
    }
    fun stanceRequest(playerId: Long, respawnCount: Int, stance: CombatStance): String =
        "STANCE $playerId $respawnCount ${stance.name}"

    fun buyRequest(playerId: Long, itemId: Long, requestKey: String? = null): String =
        if (requestKey == null) "BUY $playerId $itemId" else "BUY $playerId $itemId $requestKey"

    fun useRequest(playerId: Long, invId: Long): String = "USE $playerId $invId"

    fun sellRequest(playerId: Long, invId: Long): String = "SELL $playerId $invId"

    fun dropRequest(playerId: Long, invId: Long): String = "DROP $playerId $invId"

    fun repairRequest(playerId: Long, invId: Long): String = "REPAIR $playerId $invId"

    fun repairGearRequest(playerId: Long, weapon: Weapon): String =
        "REPAIR $playerId ${weapon.name}"

    fun equipRequest(id: Long, weapon: Weapon) = "EQUIP $id ${weapon.name}"
    fun reloadRequest(id: Long) = "RELOAD $id"
    fun fireRequest(id: Long, pitch: Float) = "FIRE $id ${format(pitch)}"

    fun attackRequest(playerId: Long, targetId: Long? = null): String =
        if (targetId != null) "ATTACK $playerId $targetId" else "ATTACK $playerId"

    fun interactRequest(playerId: Long, targetId: Long): String = "INTERACT $playerId $targetId"

    fun parseRequest(message: String): ClientCommand? {
        val parts = message.trim().split(' ')
        return when (parts.firstOrNull()) {
            "JOIN" -> when (parts.size) {
                1 -> ClientCommand.Join()
                2 -> parts[1].toLongOrNull()?.takeIf { it > 0 }?.let(ClientCommand::Join)
                else -> null
            }
            "REGISTER" -> parseRegister(parts)
            "LOGIN" -> parseLogin(parts)
            "MOVE" -> parseMove(parts)
            "POSE" -> parsePose(parts)
            "SNAPSHOT" -> {
                if (parts.size != 2) return null
                ClientCommand.Snapshot(parts[1].toLongOrNull() ?: return null)
            }
            "RIDE" -> {
                if (parts.size != 3) return null
                val id = parts[1].toLongOrNull()?.takeIf { it > 0 } ?: return null
                val horse = parts[2].toLongOrNull()?.takeIf { it >= 0 } ?: return null
                ClientCommand.Ride(id, horse)
            }
            "SWORD_WINDUP" -> {
                if (parts.size != 3 && parts.size != 5) return null
                val id = parts[1].toLongOrNull()?.takeIf { it > 0 } ?: return null
                val life = parts[2].toIntOrNull()?.takeIf { it >= 0 } ?: return null
                val stage = if (parts.size == 5) parts[3].toIntOrNull()?.takeIf { it in 1..3 } ?: return null else 1
                val linked = if (parts.size == 5) when (parts[4]) { "0" -> false; "1" -> true; else -> return null } else false
                if (linked && stage != 3) return null
                ClientCommand.SwordWindup(id, life, stage, linked)
            }
            "SWORD_LINK" -> {
                if (parts.size != 3) return null
                val id = parts[1].toLongOrNull()?.takeIf { it > 0 } ?: return null
                val life = parts[2].toIntOrNull()?.takeIf { it >= 0 } ?: return null
                ClientCommand.SwordLink(id, life)
            }
            "DODGE" -> {
                if (parts.size != 5) return null
                val id = parts[1].toLongOrNull()?.takeIf { it > 0 } ?: return null
                val life = parts[2].toIntOrNull()?.takeIf { it >= 0 } ?: return null
                val forward = axis(parts[3]) ?: return null
                val strafe = axis(parts[4]) ?: return null
                ClientCommand.Dodge(id, life, forward, strafe)
            }
            "STANCE" -> {
                if (parts.size != 4) return null
                val id = parts[1].toLongOrNull()?.takeIf { it > 0 } ?: return null
                val life = parts[2].toIntOrNull()?.takeIf { it >= 0 } ?: return null
                val stance = CombatStance.entries.firstOrNull { it.name == parts[3] } ?: return null
                ClientCommand.Stance(id, life, stance)
            }
            "BUY" -> parseBuy(parts)
            "USE" -> twoIds(parts) { id, arg -> ClientCommand.Use(id, arg) }
            "SELL" -> twoIds(parts) { id, arg -> ClientCommand.Sell(id, arg) }
            "DROP" -> twoIds(parts) { id, arg -> ClientCommand.Drop(id, arg) }
            "REPAIR" -> {
                if (parts.size != 3) return null
                val id = parts[1].toLongOrNull()?.takeIf { it > 0 } ?: return null
                val weapon = Weapon.entries.firstOrNull { it.name == parts[2] && it != Weapon.HOLSTERED }
                if (weapon != null) ClientCommand.Repair(id, weapon = weapon)
                else parts[2].toLongOrNull()?.takeIf { it != 0L }?.let { ClientCommand.Repair(id, invId = it) }
            }
            "DRESS" -> {
                if (parts.size != 3) return null
                val code = parts[2].toIntOrNull()?.takeIf { Wardrobe.valid(it) } ?: return null
                ClientCommand.Dress(parts[1].toLongOrNull() ?: return null, Wardrobe(code))
            }
            "ATTRIBUTE" -> {
                if (parts.size != 4) return null
                val id = parts[1].toLongOrNull()?.takeIf { it > 0 } ?: return null
                val attribute = Attribute.entries.firstOrNull { it.name == parts[2] } ?: return null
                val target = parts[3].toIntOrNull()?.takeIf { it in 2..CharacterProgress.MAX_ATTRIBUTE } ?: return null
                ClientCommand.RaiseAttribute(id, attribute, target)
            }
            "ATTACK" -> parseAttack(parts)
            "EQUIP" -> {
                if (parts.size != 3) return null
                val id = parts[1].toLongOrNull() ?: return null
                val weapon = Weapon.entries.firstOrNull { it.name == parts[2] } ?: return null
                ClientCommand.Equip(id, weapon)
            }
            "RELOAD" -> {
                if (parts.size != 2) return null
                ClientCommand.Reload(parts[1].toLongOrNull() ?: return null)
            }
            "FIRE" -> {
                if (parts.size != 3) return null
                val id = parts[1].toLongOrNull() ?: return null
                val pitch = parts[2].toFloatOrNull()?.takeIf { it.isFinite() && it in -Flintlock.MAX_PITCH..Flintlock.MAX_PITCH }
                    ?: return null
                ClientCommand.Fire(id, pitch)
            }
            "INTERACT" -> twoIds(parts) { id, arg -> ClientCommand.Interact(id, arg) }
            "LEAVE" -> {
                if (parts.size != 2) return null
                ClientCommand.Leave(parts[1].toLongOrNull() ?: return null)
            }
            else -> null
        }
    }

    private fun parseRegister(parts: List<String>): ClientCommand.Register? {
        if (parts.size < 4) return null
        return ClientCommand.Register(parts[1], parts[2], parts.drop(3).joinToString(" "))
    }

    private fun parseLogin(parts: List<String>): ClientCommand.Login? {
        if (parts.size != 3) return null
        return ClientCommand.Login(parts[1], parts[2])
    }

    fun encodeSnapshot(snapshot: WorldSnapshot): String = buildString {
        append("V ")
        append(VERSION)
        append('\n')
        append(snapshot.selfId)
        for (player in snapshot.players) {
            append('\n')
            append(player.id)
            append(' ')
            append(format(player.x))
            append(' ')
            append(format(player.y))
            append(' ')
            append(format(player.z))
            append(' ')
            append(format(player.yaw))
            append(' ')
            append(player.hp)
            append(' ')
            append(player.maxHp)
            append(' ')
            append(player.gold)
            append(' ')
            append(player.xp)
            append(' ')
            append(if (player.isDead) "1" else "0")
            if (player.isDead) {
                append(' ')
                append(format(player.respawnTimer))
            }
            append(' ')
            append(player.level)
            val swordInfo = player.swordSkill != 0 || player.swordSwing != 0L
            if (player.respawnCount != 0 || player.wardrobe.code != 0 || player.blocking || player.laboratory != 0 || player.bellQuest != 0 || swordInfo) append(" ${player.respawnCount}")
            if (player.wardrobe.code != 0 || player.blocking || player.laboratory != 0 || player.bellQuest != 0 || swordInfo) append(" ${player.wardrobe.code}")
            if (player.blocking || player.laboratory != 0 || player.bellQuest != 0 || swordInfo) append(if (player.blocking) " BLOCK" else " -")
            if (player.laboratory != 0 || player.bellQuest != 0 || swordInfo) append(" ${player.laboratory}")
            if (player.bellQuest != 0 || swordInfo) append(" ${player.bellQuest}")
            if (swordInfo) append(" ${player.swordSkill} ${player.swordSwing} ${format(player.swordSwingAge)} ${if (player.swordSwingStartsAtWindup) 1 else 0} ${player.swordSwingStage} ${if (player.swordSwingLinked) 1 else 0} ${if (player.swordSwingLinking) 1 else 0}")
        }
        for (actor in snapshot.players) {
            append("\nM ${actor.id} ${format(actor.stamina)} ${if (actor.exhausted) 1 else 0} " +
                "${actor.dodgeSerial} ${format(actor.dodgeAge)} ${format(actor.dodgeDirX)} ${format(actor.dodgeDirZ)}")
        }
        for (actor in snapshot.players) append("\nG ${actor.id} ${actor.stance.name}")
        for (actor in snapshot.players) append("\nK ${actor.id} ${if (actor.crouching) 1 else 0}")
        for (actor in snapshot.players) {
            append("\nR ${actor.id} ${actor.ridingHorseId} ${if (actor.galloping) 1 else 0}")
        }
        for (horse in snapshot.horses) {
            append("\nH ${horse.id} ${format(horse.x)} ${format(horse.y)} ${format(horse.z)} " +
                "${format(horse.yaw)} ${horse.riderId} ${if (horse.galloping) 1 else 0}")
        }
        for (actor in snapshot.players) {
            append(
                "\nN ${actor.id} ${format(actor.legWound)} ${format(actor.armWound)} " +
                    "${format(actor.legBleed)} ${format(actor.armBleed)} " +
                    "${format(actor.legBleedRate)} ${format(actor.armBleedRate)}",
            )
        }
        for (entity in snapshot.entities) {
            append('\n')
            append("E")
            append(' ')
            append(entity.id)
            append(' ')
            append(format(entity.x))
            append(' ')
            append(format(entity.y))
            append(' ')
            append(format(entity.z))
            append(' ')
            append(format(entity.yaw))
            append(' ')
            append(entity.type)
            append(' ')
            append(entity.hp)
            append(' ')
            append(entity.maxHp)
            append(' ')
            append(if (entity.isDead) "1" else "0")
            if (entity.windup || entity.weapon != Weapon.SWORD || entity.attackProgress >= 0f) append(if (entity.windup) " 1" else " 0")
            if (entity.weapon != Weapon.SWORD || entity.attackProgress >= 0f) append(" ${entity.weapon.name}")
            if (entity.attackProgress >= 0f) append(" ${format(entity.attackProgress)}")
        }
        for (chest in snapshot.chests) {
            val open = if (chest.isOpen) 1 else 0
            append("\nC ${chest.id} ${format(chest.x)} ${format(chest.y)} ${format(chest.z)} $open")
        }
        // Каталог лавки и инвентарь этого игрока
        for (item in snapshot.shop) {
            append('\n')
            // Имя — последнее поле: в нём могут быть пробелы
            append("S ")
            append(item.itemId)
            append(' ')
            append(item.price)
            append(' ')
            append(item.type)
            append(' ')
            append(item.name)
        }
        for (entry in snapshot.inventory) {
            append('\n')
            append("I ")
            append(entry.invId)
            append(' ')
            append(entry.itemId)
            append(' ')
            append(Durability.clamp(entry.durability))
        }
        for (actor in snapshot.players) {
            append("\nW ${actor.id} ${actor.weapon.name} ${if (actor.pistolLoaded) 1 else 0} " +
                "${format(actor.reloadSeconds)} ${Durability.clamp(actor.swordDurability)} " +
                "${Durability.clamp(actor.pistolDurability)}")
        }
        for ((previous, point) in snapshot.projectiles) {
            append("\nT")
            for (position in listOf(previous, point)) {
                append(" ${format(position.x)} ${format(position.y)} ${format(position.z)}")
            }
        }
        snapshot.adventure?.let { state ->
            // The original quest record has reserved slots for the retired abilities.
            append("\nA 0 0 0 0 ${state.questStep} ${state.questCount} 0 0 0 0 0 0 0 0")
        }
        snapshot.worldTimeMillis?.let { append("\nD $it") }
        snapshot.progress?.let { append("\nP ${it.encode()}") }
        for (event in snapshot.combat) with(event) {
            // Older clients ignore unknown event tags and still parse the ten-column row.
            val tag = when {
                defenderId != null && attackerId != null -> "$kind:$defenderId:$attackerId"
                // A shooter-only event such as MISFIRE keeps its actor for the animation.
                attackerId != null -> "$kind::$attackerId"
                else -> kind.name
            }
            append("\nB $id $tag $amount")
            for (coordinate in listOf(x, y, z, fromX, fromY, fromZ)) append(" ${format(coordinate)}")
        }
    }

    fun parseSnapshot(message: String): WorldSnapshot {
        val lines = message.trim().lines().filter { it.isNotBlank() }
        require(lines.isNotEmpty()) { "Empty snapshot" }
        val version = snapshotVersion(lines[0])
        require(version == VERSION) { "Snapshot protocol $version is not $VERSION" }
        val selfId = lines.getOrNull(1)?.toLongOrNull() ?: error("Snapshot id is not a number")
        val players = mutableListOf<PlayerSnapshot>()
        val entities = mutableListOf<EntitySnapshot>()
        val chests = mutableListOf<ChestSnapshot>()
        val shop = mutableListOf<ShopEntry>()
        val inventory = mutableListOf<InventoryEntry>()
        var adventure: AdventureSnapshot? = null
        val gear = mutableMapOf<Long, Gear>()
        val projectiles = mutableListOf<ProjectileView>()
        var progress: CharacterProgress? = null
        var worldTimeMillis: Long? = null
        val horses = mutableListOf<HorseSnapshot>()
        val combat = mutableListOf<CombatEvent>()
        val maneuvers = mutableMapOf<Long, Maneuver>()
        val stances = mutableMapOf<Long, CombatStance>()
        val wounds = mutableMapOf<Long, Wounds>()
        val crouching = mutableMapOf<Long, Boolean>()
        val riders = mutableMapOf<Long, Pair<Long, Boolean>>()
        for (line in lines.drop(2)) {
            val parts = line.split(' ')
            if (parts.firstOrNull() == "D") {
                require(parts.size == 2) { "Bad world time" }
                worldTimeMillis = parts[1].toLong()
            } else if (parts.firstOrNull() == "A") {
                require(parts.size == 15) { "Bad adventure line" }
                adventure = AdventureSnapshot(parts[5].toInt(), parts[6].toInt())
            } else if (parts.firstOrNull() == "P") {
                require(parts.size == 2) { "Bad character progress line" }
                progress = CharacterProgress.decode(parts[1])
            } else if (parts.firstOrNull() == "B") {
                require(parts.size == 10) { "Bad combat line" }
                val tag = parts[2].split(':')
                val kind = CombatKind.entries.firstOrNull { it.name == tag.first() } ?: continue
                combat += CombatEvent(parts[1].toLong(), kind, parts[3].toInt(),
                    parts[4].toFloat(), parts[5].toFloat(), parts[6].toFloat(),
                    parts[7].toFloat(), parts[8].toFloat(), parts[9].toFloat(),
                    tag.getOrNull(1)?.toLongOrNull(), tag.getOrNull(2)?.toLongOrNull())
            } else if (parts.firstOrNull() == "W") {
                require(parts.size in 5..7) { "Bad weapon state" }
                val sword = parts.getOrNull(5)?.toIntOrNull() ?: Durability.MAX
                val pistol = parts.getOrNull(6)?.toIntOrNull() ?: Durability.MAX
                gear[parts[1].toLong()] = Gear(
                    Weapon.valueOf(parts[2]), parts[3] == "1", parts[4].toFloat(),
                    Durability.clamp(sword), Durability.clamp(pistol),
                )
            } else if (parts.firstOrNull() == "T") {
                require(parts.size == 7) { "Bad projectile line" }
                projectiles += ProjectileView(
                    ShotPoint(parts[1].toFloat(), parts[2].toFloat(), parts[3].toFloat()),
                    ShotPoint(parts[4].toFloat(), parts[5].toFloat(), parts[6].toFloat()),
                )
            } else if (parts.firstOrNull() == "E") {
                // Entity line: E id x y z yaw type hp maxHp dead
                require(parts.size >= 9) { "Bad entity line: $line" }
                entities.add(
                    EntitySnapshot(
                        id = parts[1].toLong(),
                        x = parts[2].toFloat(),
                        y = parts[3].toFloat(),
                        z = parts[4].toFloat(),
                        yaw = parts[5].toFloat(),
                        type = parts[6],
                        hp = parts[7].toInt(),
                        maxHp = parts[8].toInt(),
                        isDead = parts.getOrNull(9) == "1",
                        windup = parts.getOrNull(10) == "1",
                        weapon = parts.getOrNull(11)?.let(Weapon::valueOf) ?: Weapon.SWORD,
                        attackProgress = parts.getOrNull(12)?.toFloat() ?: -1f,
                    )
                )
            } else if (parts.firstOrNull() == "C") {
                require(parts.size == 6 && parts[5] in listOf("0", "1")) { "Bad chest line: $line" }
                chests.add(ChestSnapshot(
                    parts[1].toLong(), parts[2].toFloat(), parts[3].toFloat(), parts[4].toFloat(), parts[5] == "1",
                ))
            } else if (parts.firstOrNull() == "S") {
                // Лавка: S itemId цена тип имя (имя может содержать пробелы)
                require(parts.size >= 5) { "Bad shop line: $line" }
                shop.add(
                    ShopEntry(
                        itemId = parts[1].toLong(),
                        type = parts[3],
                        name = parts.drop(4).joinToString(" "),
                        price = parts[2].toInt(),
                    )
                )
            } else if (parts.firstOrNull() == "I") {
                // Инвентарь: I строкаИнвентаря itemId [прочность]
                require(parts.size in 3..4) { "Bad inventory line: $line" }
                val durability = if (parts.size == 4) {
                    parts[3].toIntOrNull()?.let(Durability::clamp) ?: error("Bad inventory durability: $line")
                } else Durability.MAX
                inventory.add(InventoryEntry(parts[1].toLong(), parts[2].toLong(), durability))
            } else if (parts.firstOrNull() == "M") {
                // Состояние манёвра: M id выносливость одышка серия возраст dx dz
                require(parts.size == 8) { "Bad maneuver line: $line" }
                val stamina = coordinate(parts[2])?.coerceIn(0f, StaminaRules.MAX)
                    ?: error("Bad maneuver stamina: $line")
                val exhausted = when (parts[3]) {
                    "0" -> false
                    "1" -> true
                    else -> error("Bad maneuver exhaustion: $line")
                }
                maneuvers[parts[1].toLong()] = Maneuver(
                    stamina = stamina,
                    exhausted = exhausted,
                    serial = parts[4].toLongOrNull() ?: error("Bad dodge serial: $line"),
                    age = coordinate(parts[5]) ?: error("Bad dodge age: $line"),
                    dirX = coordinate(parts[6]) ?: error("Bad dodge direction: $line"),
                    dirZ = coordinate(parts[7]) ?: error("Bad dodge direction: $line"),
                )
            } else if (parts.firstOrNull() == "G") {
                // Стойка: G id название. Старый снимок без строки читается как нейтральная.
                require(parts.size == 3) { "Bad stance line: $line" }
                val stance = CombatStance.entries.firstOrNull { it.name == parts[2] }
                    ?: error("Unknown combat stance: $line")
                stances[parts[1].toLong()] = stance
            } else if (parts.firstOrNull() == "N") {
                require(parts.size == 8) { "Bad wound line: $line" }
                val leg = coordinate(parts[2])?.coerceAtLeast(0f) ?: error("Bad leg wound: $line")
                val arm = coordinate(parts[3])?.coerceAtLeast(0f) ?: error("Bad arm wound: $line")
                val legBleed = coordinate(parts[4])?.coerceAtLeast(0f) ?: error("Bad leg bleed: $line")
                val armBleed = coordinate(parts[5])?.coerceAtLeast(0f) ?: error("Bad arm bleed: $line")
                val legBleedRate = coordinate(parts[6])?.coerceAtLeast(0f) ?: error("Bad leg bleed rate: $line")
                val armBleedRate = coordinate(parts[7])?.coerceAtLeast(0f) ?: error("Bad arm bleed rate: $line")
                wounds[parts[1].toLong()] = Wounds(leg, arm, legBleed, armBleed, legBleedRate, armBleedRate)
            } else if (parts.firstOrNull() == "K") {
                require(parts.size == 3) { "Bad crouch line: $line" }
                crouching[parts[1].toLong()] = when (parts[2]) {
                    "0" -> false
                    "1" -> true
                    else -> error("Bad crouch flag: $line")
                }
            } else if (parts.firstOrNull() == "R") {
                // Всадник: R id лошадь галоп.
                require(parts.size == 4) { "Bad rider line: $line" }
                val id = parts[1].toLongOrNull() ?: error("Bad rider id: $line")
                val horse = parts[2].toLongOrNull()?.takeIf { it >= 0 } ?: error("Bad horse id: $line")
                val gallop = when (parts[3]) {
                    "0" -> false
                    "1" -> true
                    else -> error("Bad gallop flag: $line")
                }
                riders[id] = horse to gallop
            } else if (parts.firstOrNull() == "H") {
                // Лошадь: H id x y z yaw riderId галоп.
                require(parts.size == 8) { "Bad horse line: $line" }
                val id = parts[1].toLongOrNull() ?: error("Bad horse id: $line")
                val coordinates = parts.subList(2, 5).map {
                    coordinate(it) ?: error("Bad horse coordinate: $line")
                }
                val yaw = coordinate(parts[5]) ?: error("Bad horse yaw: $line")
                val rider = parts[6].toLongOrNull()?.takeIf { it >= 0 } ?: error("Bad horse rider: $line")
                val gallop = when (parts[7]) {
                    "0" -> false
                    "1" -> true
                    else -> error("Bad horse gallop flag: $line")
                }
                horses += HorseSnapshot(id, coordinates[0], coordinates[1], coordinates[2], yaw, rider, gallop)
            } else {
                // Player line: id x y z yaw [hp maxHp gold xp dead [respawnTimer] [level [respawnCount [wardrobe]]]]
                require(parts.size >= 5) { "Bad player line: $line" }
                val isDead = parts.getOrNull(9) == "1"
                players.add(
                    PlayerSnapshot(
                        id = parts[0].toLong(),
                        x = parts[1].toFloat(),
                        y = parts[2].toFloat(),
                        z = parts[3].toFloat(),
                        yaw = parts[4].toFloat(),
                        hp = parts.getOrNull(5)?.toInt() ?: 100,
                        maxHp = parts.getOrNull(6)?.toInt() ?: 100,
                        gold = parts.getOrNull(7)?.toInt() ?: 0,
                        xp = parts.getOrNull(8)?.toInt() ?: 0,
                        isDead = isDead,
                        respawnTimer = if (isDead) parts.getOrNull(10)?.toFloat() ?: 0f else 0f,
                        // У мёртвого игрока перед уровнем стоит таймер возрождения
                        level = parts.getOrNull(if (isDead) 11 else 10)?.toIntOrNull() ?: 1,
                        respawnCount = parts.getOrNull(if (isDead) 12 else 11)?.toIntOrNull() ?: 0,
                        blocking = parts.getOrNull(if (isDead) 14 else 13) == "BLOCK",
                        bellQuest = parts.getOrNull(if (isDead) 16 else 15)?.toIntOrNull() ?: 0,
                        laboratory = parts.getOrNull(if (isDead) 15 else 14)?.toIntOrNull() ?: 0,
                        wardrobe = Wardrobe(parts.getOrNull(if (isDead) 13 else 12)?.toIntOrNull() ?: 0),
                        swordSkill = (parts.getOrNull(if (isDead) 17 else 16)?.toIntOrNull() ?: 0).coerceIn(0, 100),
                        swordSwing = parts.getOrNull(if (isDead) 18 else 17)?.toLongOrNull() ?: 0,
                        swordSwingAge = (parts.getOrNull(if (isDead) 19 else 18)?.toFloatOrNull() ?: 0f).coerceIn(0f, 1f),
                        swordSwingStartsAtWindup = parts.getOrNull(if (isDead) 20 else 19) == "1",
                        swordSwingStage = parts.getOrNull(if (isDead) 21 else 20)?.toIntOrNull()?.takeIf { it in 1..3 } ?: 1,
                        swordSwingLinked = parts.getOrNull(if (isDead) 22 else 21) == "1",
                        swordSwingLinking = parts.getOrNull(if (isDead) 23 else 22) == "1",
                    )
                )
            }
        }
        val armed = players.map { actor ->
            var updated = actor
            gear[actor.id]?.let {
                updated = updated.copy(
                    weapon = it.weapon, pistolLoaded = it.loaded, reloadSeconds = it.reload,
                    swordDurability = it.swordDurability, pistolDurability = it.pistolDurability,
                )
            }
            maneuvers[actor.id]?.let { maneuver ->
                updated = updated.copy(
                    stamina = maneuver.stamina,
                    exhausted = maneuver.exhausted,
                    dodgeSerial = maneuver.serial,
                    dodgeAge = maneuver.age,
                    dodgeDirX = maneuver.dirX,
                    dodgeDirZ = maneuver.dirZ,
                )
            }
            stances[actor.id]?.let { stance -> updated = updated.copy(stance = stance) }
            wounds[actor.id]?.let { state ->
                updated = updated.copy(
                    legWound = state.legSeconds,
                    armWound = state.armSeconds,
                    legBleed = state.legBleedSeconds,
                    armBleed = state.armBleedSeconds,
                    legBleedRate = state.legBleedRate,
                    armBleedRate = state.armBleedRate,
                )
            }
            crouching[actor.id]?.let { value -> updated = updated.copy(crouching = value) }
            riders[actor.id]?.let { (horse, gallop) ->
                updated = updated.copy(ridingHorseId = horse, galloping = gallop)
            }
            updated
        }
        return WorldSnapshot(selfId, armed, entities, shop, inventory, chests, adventure, combat, progress, projectiles,
            supportsWeapons = selfId in gear || players.none { it.id == selfId },
            worldTimeMillis = worldTimeMillis, horses = horses)
    }

    private fun snapshotVersion(line: String): Int {
        val parts = line.split(' ')
        require(parts.size == 2 && parts[0] == "V") { "Snapshot has no protocol version" }
        return parts[1].toIntOrNull() ?: error("Snapshot protocol is not a number")
    }

    private fun parseMove(parts: List<String>): ClientCommand.Move? {
        if (parts.size != 5) return null
        return ClientCommand.Move(
            playerId = parts[1].toLongOrNull() ?: return null,
            forward = axis(parts[2]) ?: return null,
            strafe = axis(parts[3]) ?: return null,
            turn = axis(parts[4]) ?: return null,
        )
    }

    private fun parsePose(parts: List<String>): ClientCommand.Pose? {
        if (parts.size !in 6..8) return null
        val flags = if (parts.size == 8) parts[7].split('+') else emptyList()
        if (flags.any { it != "BLOCK" && it != "SPRINT" && it != "CROUCH" && it != "GALLOP" } ||
            flags.size != flags.toSet().size) return null
        return ClientCommand.Pose(
            playerId = parts[1].toLongOrNull() ?: return null,
            x = coordinate(parts[2]) ?: return null,
            y = coordinate(parts[3]) ?: return null,
            z = coordinate(parts[4]) ?: return null,
            yaw = coordinate(parts[5]) ?: return null,
            blocking = "BLOCK" in flags,
            sprinting = "SPRINT" in flags,
            crouching = "CROUCH" in flags,
            galloping = "GALLOP" in flags,
            respawnCount = if (parts.size >= 7) parts[6].toIntOrNull()?.takeIf { it >= 0 } ?: return null else null,
        )
    }

    private fun parseBuy(parts: List<String>): ClientCommand.Buy? {
        if (parts.size !in 3..4) return null
        val playerId = parts[1].toLongOrNull() ?: return null
        val itemId = parts[2].toLongOrNull() ?: return null
        val requestKey = if (parts.size == 4) parts[3] else null
        if (requestKey != null && !REQUEST_KEY.matches(requestKey)) return null
        return ClientCommand.Buy(playerId, itemId, requestKey)
    }

    /** Команда вида `VERB <playerId> <id>`: идентификаторы должны быть числами. */
    private inline fun twoIds(parts: List<String>, build: (Long, Long) -> ClientCommand): ClientCommand? {
        if (parts.size != 3) return null
        val playerId = parts[1].toLongOrNull() ?: return null
        val arg = parts[2].toLongOrNull() ?: return null
        return build(playerId, arg)
    }

    private fun parseAttack(parts: List<String>): ClientCommand.Attack? {
        if (parts.size !in 2..3) return null
        return ClientCommand.Attack(
            playerId = parts[1].toLongOrNull() ?: return null,
            targetId = if (parts.size == 3) parts[2].toLongOrNull() ?: return null else null,
        )
    }

    private fun axis(token: String): Int? = token.toIntOrNull()?.takeIf { it in -1..1 }

    // NaN и Infinity строкой парсятся, но позицией быть не могут
    private fun coordinate(token: String): Float? = token.toFloatOrNull()?.takeIf { it.isFinite() }

    private fun format(value: Float): String = String.format(Locale.US, "%.4f", value)

    private val REQUEST_KEY = Regex("^[A-Za-z0-9_-]{8,64}$")

    private data class Maneuver(
        val stamina: Float, val exhausted: Boolean, val serial: Long, val age: Float, val dirX: Float, val dirZ: Float,
    )

    private data class Gear(
        val weapon: Weapon,
        val loaded: Boolean,
        val reload: Float,
        val swordDurability: Int,
        val pistolDurability: Int,
    )
}
