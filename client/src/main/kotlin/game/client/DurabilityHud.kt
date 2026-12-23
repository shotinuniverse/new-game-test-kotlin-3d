package game.client

import game.shared.Durability
import game.shared.GameItems

/** Цветная рамка прочности на ячейке оружия в статус-баре. */
internal object DurabilityHud {
    val GREEN = floatArrayOf(0.20f, 0.72f, 0.25f)
    val LIME = floatArrayOf(0.55f, 0.90f, 0.25f)
    val YELLOW_LIME = floatArrayOf(0.85f, 0.90f, 0.20f)
    val YELLOW = floatArrayOf(0.95f, 0.84f, 0.15f)
    val ORANGE = floatArrayOf(0.95f, 0.55f, 0.12f)
    val RED = floatArrayOf(0.85f, 0.15f, 0.12f)

    /** Процент прочности: 100 — полное состояние, 0 — сломано. */
    fun percent(durability: Int): Int = Durability.clamp(durability)

    fun color(durability: Int): FloatArray {
        val value = percent(durability)
        return when {
            value > 90 -> GREEN
            value >= 75 -> LIME
            value >= 60 -> YELLOW_LIME
            value >= 45 -> YELLOW
            value >= 30 -> ORANGE
            else -> RED
        }
    }

    /** Плотная рамка внутри ячейки; расходникам и пустым слотам не рисуется. */
    fun drawFrame(x: Float, y: Float, size: Float, durability: Int, itemType: String?, thickness: Float = 4f) {
        if (itemType == null || !GameItems.isWeapon(itemType)) return
        val color = color(durability)
        val t = thickness.coerceAtMost(size / 2f)
        Ui.rect(x, y, size, t, color[0], color[1], color[2], 1f)
        Ui.rect(x, y + size - t, size, t, color[0], color[1], color[2], 1f)
        Ui.rect(x, y + t, t, size - t * 2f, color[0], color[1], color[2], 1f)
        Ui.rect(x + size - t, y + t, t, size - t * 2f, color[0], color[1], color[2], 1f)
    }
}
