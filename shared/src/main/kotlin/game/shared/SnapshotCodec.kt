package game.shared

import com.google.gson.GsonBuilder
import com.google.gson.JsonParseException
import com.google.gson.Strictness

internal object SnapshotCodec {
    private val json = GsonBuilder().setStrictness(Strictness.STRICT).create()
    private data class Envelope(val version: Int, val snapshot: WorldSnapshot?)

    fun encode(snapshot: WorldSnapshot): String = json.toJson(Envelope(GameProtocol.VERSION, snapshot))

    fun decode(message: String): WorldSnapshot {
        val envelope = try {
            json.fromJson(message, Envelope::class.java)
        } catch (error: JsonParseException) {
            throw IllegalArgumentException("Invalid world snapshot", error)
        }
        require(envelope?.version == GameProtocol.VERSION) { "Unsupported world snapshot version" }
        val snapshot = requireNotNull(envelope.snapshot) { "Missing world snapshot" }
        validate(snapshot)
        return snapshot
    }

    // Gson can populate nulls in Kotlin non-null fields when a peer sends an incomplete object.
    @Suppress("SENSELESS_COMPARISON")
    private fun validate(snapshot: WorldSnapshot) {
        require(snapshot.siteProfile != null) { "Missing world profile" }
        require(snapshot.selfId > 0 && snapshot.players != null && snapshot.players.none {
            it == null || it.id <= 0 || it.weapon == null || it.stance == null ||
                !Wardrobe.valid(it.wardrobe.code) || it.ridingHorseId < 0 ||
                !finite(it.x, it.y, it.z, it.yaw, it.stamina, it.dodgeAge, it.dodgeDirX, it.dodgeDirZ,
                    it.respawnTimer, it.reloadSeconds, it.swordSwingAge, it.legWound, it.armWound,
                    it.legBleed, it.armBleed, it.legBleedRate, it.armBleedRate)
        }) { "Invalid player snapshot" }
        require(snapshot.players.any { it.id == snapshot.selfId }) { "Missing own player in snapshot" }
        require(snapshot.players.map { it.id }.toSet().size == snapshot.players.size) { "Duplicate player id" }
        require(snapshot.entities != null && snapshot.entities.none { it == null || it.type == null || it.weapon == null || !finite(it.x, it.y, it.z, it.yaw, it.attackProgress) })
        require(snapshot.cityOverview?.none { it == null || it.type == null || !finite(it.x,it.z) } != false)
        require(snapshot.cityOverview == null || snapshot.cityOverview.map { it.id }.toSet().size == snapshot.cityOverview.size)
        require(snapshot.entities.none { e -> e.vehicle?.let { v ->
            v.body == null || v.horse == null ||
                !finite(v.body.x,v.body.z,v.body.yaw,v.horse.x,v.horse.z,v.horse.yaw,v.wheelAngle,v.speed,v.cargo)
        } ?: false })
        require(snapshot.shop != null && snapshot.shop.none { it == null || it.type == null || it.name == null })
        require(snapshot.inventory != null && snapshot.inventory.none { it == null })
        require(snapshot.equippedInventory?.none { it == null } != false)
        require(snapshot.chests != null && snapshot.chests.none { it == null || !finite(it.x, it.y, it.z) })
        require(snapshot.combat != null && snapshot.combat.none { it == null || it.kind == null })
        require(snapshot.projectiles != null && snapshot.projectiles.none {
            it == null || it.previous == null || it.point == null ||
                !finite(it.previous.x, it.previous.y, it.previous.z, it.point.x, it.point.y, it.point.z)
        })
        require(snapshot.horses != null && snapshot.horses.none { it == null || it.id <= 0 || it.riderId < 0 || !finite(it.x, it.y, it.z, it.yaw) })
        require(snapshot.progress?.isValidSnapshot() != false) { "Invalid character progress" }
        require(snapshot.weapons != null && snapshot.weapons.none { it == null || it.modelKey.isBlank() || it.weightG <= 0 })
        require(snapshot.equipment?.let { eq ->
            listOfNotNull(eq.meleeId, eq.pistolId, eq.headId, eq.shouldersId, eq.paddingId, eq.chestId, eq.wristsId, eq.handsId, eq.legsId, eq.shinsId, eq.feetId).any { id -> id <= 0L }
        } != true)
    }

    private fun finite(vararg values: Float): Boolean = values.all { it.isFinite() }
}
