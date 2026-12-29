package game.server.world

import game.shared.WeaponDefinition
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.stereotype.Component

/** Серверный кэш справочника weapons. Читается из БД лениво один раз и вне боевого цикла. */
@Component
class WeaponCatalog(private val jdbc: JdbcTemplate) {
    @Volatile private var cached: List<WeaponDefinition>? = null

    val version: Int get() = CATALOG_VERSION

    fun all(): List<WeaponDefinition> = cached ?: synchronized(this) {
        cached ?: load().also { cached = it }
    }

    /** Уже загруженный список без обращения к БД — безопасно вызывать под замком мира. */
    fun peek(): List<WeaponDefinition>? = cached

    fun byItemId(itemId: Long): WeaponDefinition? = all().firstOrNull { it.itemId == itemId }

    fun byKind(kind: String): WeaponDefinition = all().firstOrNull { it.kind == kind }
        ?: DEFAULT_WEAPONS.first { it.kind == kind }

    private fun load(): List<WeaponDefinition> = jdbc.query(
        """
        SELECT item_id, kind, weight_g, length_mm, damage, can_block, model_key,
               part_b_x_mm, part_b_y_mm, part_c_x_mm, part_c_y_mm, zone_radius_mm
        FROM weapons ORDER BY item_id
        """.trimIndent(),
        RowMapper { r, _ ->
            WeaponDefinition(
                itemId = r.getLong("item_id"),
                kind = r.getString("kind"),
                weightG = r.getInt("weight_g"),
                lengthMm = r.getInt("length_mm"),
                damage = r.getInt("damage"),
                canBlock = r.getBoolean("can_block"),
                modelKey = r.getString("model_key"),
                partBxMm = r.getInt("part_b_x_mm"),
                partByMm = r.getInt("part_b_y_mm"),
                partCxMm = r.getInt("part_c_x_mm"),
                partCyMm = r.getInt("part_c_y_mm"),
                zoneRadiusMm = r.getInt("zone_radius_mm"),
            )
        },
    )

    @Synchronized
    fun clear() {
        cached = null
    }

    companion object {
        const val CATALOG_VERSION = 1

        val DEFAULT_WEAPONS = listOf(
            WeaponDefinition(0, "sword", 1200, 895, 25, true, "builtin:sword", 0, 120, 0, 895, 100),
            WeaponDefinition(0, "knife", 200, 310, 8, false, "H2", 0, 54, 0, 251, 40),
            WeaponDefinition(0, "axe", 900, 350, 28, true, "T1", 85, 175, 120, 295, 45),
            WeaponDefinition(0, "dagger", 400, 344, 15, true, "K3", 0, 63, 0, 276, 50),
        )
    }
}
