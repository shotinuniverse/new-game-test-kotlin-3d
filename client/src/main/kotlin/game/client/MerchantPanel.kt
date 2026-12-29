package game.client

import game.shared.Durability
import game.shared.GameItems
import game.shared.InventoryEntry
import game.shared.ShopEntry
import game.shared.Weapon
import org.lwjgl.opengl.GL11.*
import java.awt.image.BufferedImage
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Merchant pages share the same notebook and existing server actions. */
internal object MerchantPanel {
    private data class RepairChoice(val name: String, val durability: Int, val price: Int, val art: String, val action: () -> Unit)

    private fun weaponHotbarIcon(type: String, durability: Int): String {
        val base = when (type) {
            GameItems.SWORD -> "hotbar-saber"
            GameItems.PISTOL -> "hotbar-pistol"
            GameItems.KNIFE -> "hotbar-knife"
            GameItems.AXE -> "hotbar-axe"
            GameItems.DAGGER -> "hotbar-dagger"
            else -> return "item-sword"
        }
        return if (Durability.isBroken(durability)) "$base-broken" else base
    }

    fun draw(w: Float, h: Float, gold: Int, pageIndex: Int, selection: Int, offset: Int, bagOffset: Int,
             catalog: List<ShopEntry>, inventory: List<InventoryEntry>, sword: Int, pistol: Int, objective: String?,
             control: (Float, Float, Float, Float, () -> Unit) -> Unit,
             page: (Int) -> Unit, select: (Int) -> Unit, offsetChange: (Int) -> Unit,
             bagOffsetChange: (Int) -> Unit, buy: (Int) -> Unit, sell: (Long) -> Unit,
             repairItem: (Long) -> Unit, repairGear: (Weapon) -> Unit, close: () -> Unit,
             cursorX: Float = -1f, cursorY: Float = -1f,
             image: (String) -> BufferedImage? = { null }) {
        if (w < 100f || h < 100f) return
        val scale = minOf((w - 24f) / 1100f, (h - 24f) / 700f, 1.35f)
        val ox = (w - 1100f * scale) / 2f
        val oy = (h - 700f * scale) / 2f
        val mx = (cursorX - ox) / scale
        val my = (cursorY - oy) / scale
        Ui.rect(0f, 0f, w, h, 0.04f, 0.03f, 0.02f, 0.78f)
        glPushMatrix()
        glTranslatef(ox, oy, 0f)
        glScalef(scale, scale, 1f)
        NotebookArt.draw("notebook-blank", 0f, 0f, 1100f, 700f)
        fun ink(value: String, x: Float, y: Float, size: Float = 20f, red: Boolean = false) {
            Ui.text(value, x, y, size, if (red) 0.48f else 0.22f, if (red) 0.12f else 0.14f, 0.08f)
        }
        fun button(label: String, x: Float, y: Float, width: Float, selected: Boolean = false,
                   iconKey: String? = null, action: () -> Unit) {
            val labelX = x + if (iconKey == null) 9f else 48f
            val textWidth = (width - (labelX - x) - 9f).coerceAtLeast(1f)
            val size = minOf(18f, textWidth / Ui.textWidth(label, 1f).coerceAtLeast(1f))
            val hot = mx in x..x + width && my in y..y + 38f
            if (iconKey != null) Ui.icon(iconKey, image(iconKey), "", x + 3f, y + 1f, 36f)
            ink(label, labelX, y + 9f, size, selected || hot)
            if (selected || hot) {
                glPushAttrib(GL_LINE_BIT or GL_CURRENT_BIT or GL_ENABLE_BIT)
                glDisable(GL_TEXTURE_2D)
                glEnable(GL_LINE_SMOOTH)
                glLineWidth(1.6f)
                glBegin(GL_LINE_STRIP)
                val length = Ui.textWidth(label, size)
                for (i in 0..32) {
                    val t = i / 32f
                    val wave = sin(t * 8.3f) * 0.65f + sin(t * 17.1f) * 0.24f
                    val fade = (minOf(t, 1f - t) * 9f).coerceIn(0.18f, 1f)
                    glColor4f(0.48f, 0.12f, 0.08f, 0.85f * fade)
                    glVertex2f(labelX + length * t, y + 34f + wave)
                }
                glEnd()
                glPopAttrib()
            }
            control(ox + x * scale, oy + y * scale, ox + (x + width) * scale, oy + (y + 38f) * scale, action)
        }
        fun pages(start: Int, count: Int, change: (Int) -> Unit, x: Float) {
            if (start > 0) button("Назад", x, 555f, 100f) { change((start - 7).coerceAtLeast(0)) }
            if (start + 7 < count) button("Далее", x + 110f, 555f, 100f) { change(start + 7) }
            if (count > 7) ink("${start + 1}–${minOf(start + 7, count)} / $count", x + 235f, 564f, 16f)
        }
        fun firstVisible(start: Int, count: Int) =
            start.coerceIn(0, ((count - 1).coerceAtLeast(0) / 7) * 7)
        Ui.icon("gold", image("gold"), "", 745f, 24f, 46f)
        ink("Золото: $gold", 800f, 35f, 20f, true)
        button("Уйти", 970f, 27f, 85f, action = close)
        when (pageIndex) {
            0 -> {
                ink("Лавка у старого моста", 58f, 90f, 20f, true)
                ink("Торговец", 58f, 150f, 36f)
                ink("Порох нынче дорог,", 58f, 215f, 24f)
                ink("а совесть — дёшево.", 58f, 250f, 24f)
                NotebookArt.drawContained("merchant-portrait", 120f, 300f, 310f, 240f)
                objective?.let { ink(it, 58f, 575f, minOf(18f, 450f / Ui.textWidth(it, 1f).coerceAtLeast(1f))) }
                ink("Что угодно?", 605f, 115f, 32f, true)
                button("Покажи товар", 605f, 190f, 400f) { page(1) }
                button("Осмотреть и починить оружие", 605f, 245f, 400f) { page(2) }
                button("Уйти", 605f, 300f, 400f, action = close)
            }
            1 -> {
                ink("Купить", 58f, 78f, 32f, true)
                ink("Продать", 605f, 78f, 32f, true)
                ink("Нажми на товар, чтобы купить", 58f, 120f, 15f)
                ink("Нажми на вещь, чтобы продать", 605f, 120f, 15f)
                val bag = inventory.mapNotNull { item -> catalog.find { it.itemId == item.itemId }?.let { item to it } }
                val visibleBag = firstVisible(bagOffset, bag.size)
                if (catalog.isEmpty()) ink("Каталог загружается...", 58f, 150f)
                if (bag.isEmpty()) ink("Нет товаров для продажи", 605f, 150f, 18f)
                var tooltip: (() -> Unit)? = null
                fun tradeRow(entry: ShopEntry, label: String, y: Float, owned: InventoryEntry?, action: () -> Unit) {
                    val buying = owned == null
                    val x = if (buying) 58f else 605f
                    val weapon = GameItems.isWeapon(entry.type)
                    val durability = if (weapon && owned != null) owned.durability else Durability.MAX
                    val price = if (buying) entry.price else Durability.sellPrice(entry.price, durability)
                    val shortfall = if (buying) price - gold else 0
                    button(label, x, y, 348f, iconKey = itemIconKey(entry.type), action = action)
                    val amount = "$price зол."
                    val priceX = x + 356f
                    if (shortfall > 0) Ui.text(amount, priceX, y + 9f, 18f, 0.78f, 0.04f, 0.03f)
                    else ink(amount, priceX, y + 9f, 18f)
                    if (mx !in x..x + 440f || my !in y..y + 38f) return
                    val lines = buildList {
                        add(entry.name)
                        if (weapon) {
                            add("Прочность $durability/100 • ${Durability.condition(durability).title}")
                            val damage = GameItems.statsOf(entry.type, durability).damage
                            if (damage > 0) add("Урон +$damage")
                        } else if (entry.type == GameItems.BANDAGE) {
                            add("Снимает рану. При кровотечении")
                            add("останавливает кровь и оставляет повязку.")
                        } else if (entry.type == GameItems.RING) {
                            val stats = GameItems.statsOf(entry.type)
                            add("Защита +${stats.defense} • Урон +${stats.damage} • Здоровье +${stats.hp}")
                        } else add(GameItems.descriptionOf(entry.type))
                        if (shortfall > 0) add("Не хватает $shortfall зол.")
                    }
                    tooltip = {
                        val height = 24f + lines.size * 25f
                        val top = when {
                            buying -> minOf(y, 550f - height)
                            y + height + 46f <= 550f -> y + 46f
                            else -> y - height - 8f
                        }
                        Ui.rect(570f, top, 500f, height, 0.97f, 0.90f, 0.74f, 0.97f)
                        Ui.frame(570f, top, 500f, height, 0.43f, 0.25f, 0.12f, 0.7f, 1f)
                        lines.forEachIndexed { index, line ->
                            ink(line, 585f, top + 10f + index * 25f, if (index == 0) 20f else 18f,
                                index == 0 || (shortfall > 0 && index == lines.lastIndex))
                        }
                    }
                }
                catalog.drop(offset).take(7).forEachIndexed { i, entry ->
                    val y = 145f + i * 57f
                    tradeRow(entry, "${i + 1}. ${entry.name}", y, null) { buy(offset + i) }
                }
                bag.drop(visibleBag).take(7).forEachIndexed { i, (item, entry) ->
                    val y = 145f + i * 57f
                    tradeRow(entry, entry.name, y, item) { sell(item.invId) }
                }
                pages(offset, catalog.size, offsetChange, 58f)
                pages(visibleBag, bag.size, bagOffsetChange, 605f)
                button("Разговор", 58f, 615f, 145f) { page(0) }
                button("Починка", 605f, 615f, 145f) { page(2) }
                tooltip?.invoke()
            }
            2 -> {
                val choices = mutableListOf(
                    RepairChoice("Свой меч", sword, Durability.BASE_SWORD_PRICE, weaponHotbarIcon(GameItems.SWORD, sword)) { repairGear(Weapon.SWORD) },
                    RepairChoice("Свой пистолет", pistol, Durability.BASE_PISTOL_PRICE, weaponHotbarIcon(GameItems.PISTOL, pistol)) { repairGear(Weapon.PISTOL) },
                )
                inventory.forEach { item ->
                    val entry = catalog.find { it.itemId == item.itemId }
                    if (entry != null && GameItems.isWeapon(entry.type)) choices +=
                        RepairChoice("${entry.name} из рюкзака", item.durability, entry.price,
                            weaponHotbarIcon(entry.type, item.durability)) { repairItem(item.invId) }
                }
                val selectedIndex = selection.coerceIn(0, choices.lastIndex)
                val selected = choices[selectedIndex]
                val visibleChoices = firstVisible(offset, choices.size)
                ink("Осмотр оружия", 58f, 88f, 32f, true)
                ink("Что чинить", 58f, 140f, 21f)
                choices.drop(visibleChoices).take(7).forEachIndexed { i, choice ->
                    val index = visibleChoices + i
                    val y = 177f + i * 49f
                    button(choice.name, 58f, y, 360f, index == selectedIndex) { select(index) }
                    ink("${choice.durability}/100", 425f, y + 8f, 17f)
                }
                pages(visibleChoices, choices.size, offsetChange, 58f)
                ink(selected.name, 605f, 150f,
                    minOf(23f, 410f / Ui.textWidth(selected.name, 1f).coerceAtLeast(1f)), true)
                glColor4f(0.39f, 0.24f, 0.13f, 0.35f)
                glLineWidth(1f)
                glBegin(GL_LINE_LOOP)
                for (i in 0 until 80) {
                    val angle = 2.0 * PI * i / 80
                    glVertex2f(907f + 102f * cos(angle).toFloat(), 238f + 75f * sin(angle).toFloat())
                }
                glEnd()
                NotebookArt.drawContained(selected.art, 840f, 175f, 135f, 125f)
                ink("Состояние: ${selected.durability}/100", 605f, 208f, 21f)
                ink(Durability.condition(selected.durability).title, 605f, 242f, 19f)
                Ui.rect(605f, 282f, 205f, 10f, 0.38f, 0.24f, 0.14f, 0.35f)
                Ui.rect(605f, 282f, 205f * selected.durability.coerceIn(0, 100) / 100f, 10f, 0.48f, 0.12f, 0.08f, 0.9f)
                val cost = Durability.repairCost(selected.durability, selected.price)
                ink("К оплате: $cost золота", 605f, 340f, 23f, true)
                ink(if (selected.durability >= Durability.MAX) "Оружие исправно" else if (cost <= 0) "Ремонт недоступен" else if (gold < cost) "Не хватает золота" else "После ремонта: 100/100", 605f, 380f, 19f)
                if (selected.durability < Durability.MAX && cost > 0 && gold >= cost)
                    button("Оплатить починку", 605f, 430f, 300f, action = selected.action)
                button("Разговор", 58f, 615f, 145f) { page(0) }
                button("Торговля", 605f, 615f, 145f) { page(1) }
            }
        }
        glPopMatrix()
    }

}
