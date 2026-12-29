package game.shared

import java.util.Locale

internal object CommandCodec {
    fun parseRequest(message: String): ClientCommand? {
        if (message.length > 4096) return null
        val verb = message.substringBefore('\n').removeSuffix("\r")
        if (verb == "REGISTER" || verb == "LOGIN") {
            val values = KeyValues.decodeCredentials(message.substringAfter('\n', ""), verb == "REGISTER")
                ?: return null
            val username = values["username"] ?: return null
            val password = values["password"] ?: return null
            return if (verb == "REGISTER") ClientCommand.Register(username, password, values["displayName"] ?: username)
                else ClientCommand.Login(username, password)
        }
        val parts = message.trim().split(' ')
        return when (parts.firstOrNull()) {
            "JOIN" -> when (parts.size) {
                1 -> ClientCommand.Join()
                2 -> parts[1].toLongOrNull()?.takeIf { it > 0 }?.let(ClientCommand::Join)
                else -> null
            }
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
            "EQUIP_ITEM" -> {
                if (parts.size != 3) return null
                val id = parts[1].toLongOrNull()?.takeIf { it > 0 } ?: return null
                val invId = parts[2].toLongOrNull()?.takeIf { it >= 0 } ?: return null
                ClientCommand.EquipItem(id, invId)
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

    fun format(value: Float): String = String.format(Locale.US, "%.4f", value)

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
