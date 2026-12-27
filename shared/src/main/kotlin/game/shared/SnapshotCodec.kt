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
        require(snapshot.selfId > 0 && snapshot.players != null && snapshot.players.none {
            it == null || it.id <= 0 || it.weapon == null || it.stance == null ||
                !Wardrobe.valid(it.wardrobe.code) || it.ridingHorseId < 0
        }) { "Invalid player snapshot" }
        require(snapshot.entities != null && snapshot.entities.none { it == null || it.type == null || it.weapon == null })
        require(snapshot.shop != null && snapshot.shop.none { it == null || it.type == null || it.name == null })
        require(snapshot.inventory != null && snapshot.inventory.none { it == null })
        require(snapshot.chests != null && snapshot.chests.none { it == null })
        require(snapshot.combat != null && snapshot.combat.none { it == null || it.kind == null })
        require(snapshot.projectiles != null && snapshot.projectiles.none {
            it == null || it.previous == null || it.point == null
        })
        require(snapshot.horses != null && snapshot.horses.none { it == null || it.id <= 0 || it.riderId < 0 })
        require(snapshot.progress?.isValidSnapshot() != false) { "Invalid character progress" }
    }
}
