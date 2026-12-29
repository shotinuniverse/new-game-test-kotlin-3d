package game.client

import game.shared.GameItems
import game.shared.Durability
import game.shared.Outfit
import game.shared.WearSlot
import game.shared.WorldSnapshot
import java.awt.image.BufferedImage

private val itemIcons = mapOf(
    GameItems.VEST to "item-vest",
    GameItems.SWORD to "item-sword",
    GameItems.KNIFE to "item-knife",
    GameItems.AXE to "item-axe",
    GameItems.DAGGER to "item-dagger",
    GameItems.PISTOL_AMMO to "item-pistol-ammo",
    GameItems.POTION to "item-potion",
    GameItems.RING to "item-ring",
    GameItems.BANDAGE to "item-bandage",
    "book_locks" to "item-book-locks",
    "book_horses" to "item-book-horses",
    "book_infusions" to "item-book-infusions",
)

internal fun itemIconKey(type: String): String? = itemIcons[type]

internal fun hotbarWeaponIcon(type: String, durability: Int): String? {
    val base = when (type) {
        GameItems.SWORD -> "hotbar-saber"
        GameItems.PISTOL -> "hotbar-pistol"
        GameItems.KNIFE -> "hotbar-knife"
        GameItems.AXE -> "hotbar-axe"
        GameItems.DAGGER -> "hotbar-dagger"
        else -> return null
    }
    return if (Durability.isBroken(durability)) "$base-broken" else base
}

internal data class BeltWeapon(val invId: Long, val type: String, val icon: String, val durability: Int)

/** Иконка и прочность слотов 0/1 одного снапшота: equipment -> invId -> экземпляр -> тип. */
internal fun beltWeapon(snapshot: WorldSnapshot?, index: Int, sword: Int, pistol: Int): BeltWeapon? {
    if (index !in 0..1) return null
    if (snapshot == null) {
        return if (index == 0) BeltWeapon(0L, GameItems.SWORD, hotbarWeaponIcon(GameItems.SWORD, sword)!!, sword)
        else BeltWeapon(0L, GameItems.PISTOL, hotbarWeaponIcon(GameItems.PISTOL, pistol)!!, pistol)
    }
    val invId = (if (index == 0) snapshot.equipment?.meleeId else snapshot.equipment?.pistolId) ?: return null
    val row = (snapshot.equippedInventory.orEmpty() + snapshot.inventory).firstOrNull { it.invId == invId } ?: return null
    val type = snapshot.shop.firstOrNull { it.itemId == row.itemId }?.type
        ?: snapshot.weapons.firstOrNull { it.itemId == row.itemId }?.kind ?: return null
    val icon = hotbarWeaponIcon(type, row.durability) ?: return null
    return BeltWeapon(row.invId, type, icon, row.durability)
}

/** All textures are drawn on the GL thread. Packaged art is also available before the first HTTP response. */
internal class InventoryArt(private val image: (String) -> BufferedImage?) {
    companion object {
        val keys = itemIcons.values + listOf("hud-leather-belt", "inventory-belt", "inventory-heroes",
            "inventory-daily", "inventory-stealth", "hotbar-saber-broken", "hotbar-pistol-broken",
            "hotbar-knife", "hotbar-axe", "hotbar-dagger",
            "hotbar-knife-broken", "hotbar-axe-broken", "hotbar-dagger-broken")
    }

    fun draw(key: String, x: Float, y: Float, w: Float, h: Float,
             u: Float = 0f, v: Float = 0f, right: Float = 1f, bottom: Float = 1f, opacity: Float = 1f) {
        val bitmap = image(key)
        if (bitmap != null) Ui.imageRegion(key, bitmap, x, y, w, h, u, v, right, bottom, opacity)
        else NotebookArt.draw(key, x, y, w, h, u, v, right, bottom, opacity)
    }

    fun clothing(outfit: Outfit, part: WearSlot, x: Float, y: Float, equipped: Boolean) {
        val column = part.ordinal % 3
        val row = part.ordinal / 3
        draw("inventory-" + outfit.name.lowercase(), x, y, 80f, 60f,
            column / 3f, row / 3f, (column + 1) / 3f, (row + 1) / 3f, if (equipped) 1f else 0.32f)
    }

    fun portrait(outfit: Outfit) {
        val column = if (outfit == Outfit.STEALTH) 2 else 0
        draw("inventory-heroes", 466f, 53f, 168f, 336f, column / 3f, 0f, (column + 1) / 3f, 1f)
    }

    // The upper strip of the texture is the strap. The bottom left contains a single empty brass socket.
    fun strap(x: Float, y: Float, w: Float, h: Float) =
        draw("inventory-belt", x, y, w, h, 0f, 0f, 1f, 212f / 416f)

    fun socket(x: Float, y: Float, size: Float) =
        draw("inventory-belt", x, y, size, size, 0f, 216f / 416f, 200f / 1536f, 1f)

    fun slot(belt: QuickBelt, index: Int, x: Float, y: Float, size: Float, key: String,
             selected: Boolean, sword: Int, pistol: Int, compact: Boolean = false,
             snapshot: WorldSnapshot? = null) {
        val type = belt[index]
        val count = if (type == null || index !in QuickBelt.pockets) null else belt.supply(type)?.rows?.size ?: 0
        val weapon = if (index < 2) beltWeapon(snapshot, index, sword, pistol) else null
        val icon = when (index) {
            0, 1 -> weapon?.icon
            else -> type?.let(::itemIconKey)
        }
        socket(x,y,size)
        val inset = size * 0.075f
        if (icon != null) {
            draw(icon, x + inset, y + inset, size - inset * 2, size - inset * 2,
                opacity = if (count == 0) 0.32f else 1f)
        }
        if (count != null) {
            val label = "×$count"
            val font = minOf(if (compact) 13f else 17f, (size - 12f) / Ui.textWidth(label, 1f).coerceAtLeast(1f))
            val width = Ui.textWidth(label, font)
            val left = x + size - inset - width - 3f
            val top = y + size - inset - Ui.textHeight(font) + 1f
            Ui.roundedRect(left - 3f, top, width + 6f, Ui.textHeight(font), 0.12f, 0.05f, 0.02f, 0.85f, 3f)
            Ui.text(label, left, top - 1f, font, 1f, 0.91f, 0.68f)
        }
        if (index < 2 && weapon != null) {
            if (compact) DurabilityHud.drawFrame(x + inset, y + inset, size - 2 * inset, weapon.durability, weapon.type, 2f)
            else if (weapon.durability < 100) {
                val color = DurabilityHud.color(weapon.durability)
                Ui.rect(x + inset, y + size - inset - 3f, (size - 2 * inset) * weapon.durability / 100f, 3f,
                    color[0], color[1], color[2], 1f)
            }
        }
        if (selected) {
            Ui.roundedFrame(x - 2f, y - 2f, size + 4f, size + 4f, 1f, 0.58f, 0.09f, 0.55f, 3f, 8f)
            Ui.roundedFrame(x, y, size, size, 1f, 0.87f, 0.48f, 1f, 2f, 7f)
        }
        val font = minOf(if (compact) 22f else 20f, size / Ui.textWidth(key, 1f).coerceAtLeast(1f))
        val keyWidth = Ui.textWidth(key, font)
        val keyX = x + (size - keyWidth) / 2f
        if (compact) Ui.roundedRect(keyX - 2f, y + size + 5f, keyWidth + 4f, 17f, 0.08f, 0.025f, 0.012f, 0.88f, 2f)
        Ui.text(key, keyX, y + size - 1f, font, 1f, 0.94f, 0.78f)
    }
}
