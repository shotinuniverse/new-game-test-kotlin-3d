package game.client

import game.shared.*
import game.shared.WearSlot.*
import org.lwjgl.opengl.GL11.*
import kotlin.math.*

internal class InventoryPanel {
    var angle = -16f
    var dragging = false
    private var first = 0
    private var category = BagCategory.ALL
    private var sort = BagSort.NAME
    fun scroll(delta: Int) { first = (first + delta).coerceAtLeast(0) }

    private fun text(value: String, x: Float, y: Float, size: Float, color: Int = 0xF2EEE3, center: Boolean = false) {
        val left = if (center) x-Ui.textWidth(value,size)/2 else x
        val ink = if (color == 0xEDC487) 0x792016 else 0x392316
        Ui.text(value,left,y,size,(ink shr 16)/255f,((ink shr 8) and 255)/255f,(ink and 255)/255f)
    }

    fun draw(w: Float, h: Float, mx: Float, my: Float, player: Player, snapshot: WorldSnapshot?,
             wear: (Wardrobe) -> Unit, close: () -> Unit,
             progress: CharacterProgress? = snapshot?.progress,
             navigate: (String) -> Unit = {},
             swordDurability: Int = snapshot?.let { s -> s.players.firstOrNull { it.id == s.selfId }?.swordDurability } ?: Durability.MAX,
             pistolDurability: Int = snapshot?.let { s -> s.players.firstOrNull { it.id == s.selfId }?.pistolDurability } ?: Durability.MAX,
             hit: (Float,Float,Float,Float,Long?,()->Unit) -> Unit) {
        val scale = min(w/1140f,h/752f)
        val ox = (w-1100*scale)/2
        val oy = (h-700*scale)/2
        val look = player.wardrobe
        val gold = 0xEDC487
        val gray = 0xA1B5B9
        Ui.rect(0f,0f,w,h,0.018f,0.032f,0.04f,0.81f)
        glPushMatrix()
        glTranslatef(ox,oy,0f)
        glScalef(scale,scale,1f)
        fun region(x: Float,y: Float,width: Float,height: Float,id: Long? = null,action: () -> Unit): Boolean {
            val left = ox+x*scale
            val top = oy+y*scale
            hit(left,top,width*scale,height*scale,id,action)
            return mx in left..left+width*scale && my in top..top+height*scale
        }
        fun button(x: Float,y: Float,width: Float,title: String,selected: Boolean = false,action: () -> Unit) {
            val hot = region(x,y,width,42f,action = action)
            val v = if (hot) 0.08f else 0f
            if (selected) Ui.rect(x,y,width,42f,0.72f,0.39f+v,0.25f+v,0.35f)
            else Ui.rect(x,y,width,42f,0.72f,0.53f+v,0.35f+v,0.18f)
            text(title,x+width/2,y+9f,17f,if (selected) 0x162229 else 0xE3E9E7,true)
        }
        NotebookArt.draw("notebook-blank",0f,0f,1100f,700f)
        text("Атрибуты",30f,23f,20f)
        text("Навыки",166f,23f,20f)
        text("Журнал",276f,23f,20f)
        text("Инвентарь",385f,23f,20f,gold)
        Ui.rect(385f,52f,115f,2f,0.47f,0.12f,0.08f,0.9f)
        text("Уровень ${player.level}",586f,29f,16f,gray)
        text("Опыт   ${player.xp}",710f,29f,16f,gray)
        text("Золото   ${player.gold}",850f,28f,17f,gold)
        button(980f,19f,90f,"×",action = close)
        for (set in Outfit.entries) {
            button(30f+set.ordinal*349f,78f,342f,set.title,set == look.outfit) { wear(look.select(set)) }
        }
        // A separate depth pass uses the exact skeleton and equipment of the world player.
        glBegin(GL_TRIANGLE_FAN)
        glColor4f(0.56f,0.39f,0.23f,0.28f)
        glVertex2f(550f,344f)
        glColor4f(0.05f,0.09f,0.1f,0f)
        for (i in 0..64) {
            val t = i*PI/32
            glVertex2f(550f+cos(t).toFloat()*222,344f+sin(t).toFloat()*230)
        }
        glEnd()
        for (r in 0..2) {
            glBegin(GL_LINE_LOOP)
            glColor4f(0.9f,0.73f,0.45f,0.55f-r*0.16f)
            for (i in 0..95) {
                val t = i*PI/48
                glVertex2f(550f+cos(t).toFloat()*(100+9*r),497f+sin(t).toFloat()*(15+2*r))
            }
            glEnd()
        }
        region(366f,133f,368f,385f) { dragging = true }
        glPushAttrib(GL_ENABLE_BIT or GL_DEPTH_BUFFER_BIT or GL_CURRENT_BIT)
        glClear(GL_DEPTH_BUFFER_BIT)
        glEnable(GL_DEPTH_TEST)
        glDisable(GL_BLEND)
        glPushMatrix()
        glTranslatef(550f,497f,0f)
        glScalef(243f,-243f,0.65f)
        glRotatef(angle,0f,1f,0f)
        player.preview()
        glPopMatrix()
        glPopAttrib()

        for (slot in WearSlot.entries) {
            val x = if (slot.ordinal < 5) 30f else 750f
            val y = 144f + (slot.ordinal%5)*80f
            val equipped = look.wearing(slot)
            val hot = region(x,y,320f,72f) { wear(look.toggle(slot)) }
            val brightness = if (hot) 0.095f else if (equipped) 0.036f else 0f
            Ui.rect(x,y,320f,72f,0.67f+brightness,0.44f+brightness,0.26f+brightness,0.20f)
            Ui.rect(x,y,3f,72f,0.45f,0.16f,0.08f,if (equipped) 0.8f else 0.12f)
            icon(slot,x+39f,y+36f,equipped)
            text(slot.label.uppercase(),x+76f,y+10f,13f,if (equipped) gold else gray)
            text(slot.nameIn(look.outfit),x+76f,y+32f,17f,if (equipped) 0xF6F1E6 else 0x8AA0A6)
            text(if (equipped) "–" else "+",x+298f,y+19f,24f,if (hot) gold else gray,true)
        }
        val bag = snapshot?.inventory.orEmpty()
        val bonus = GameItems.bonusOfInstances(bag.mapNotNull { row ->
            snapshot?.shop?.find { it.itemId == row.itemId }?.type?.let { it to row.durability }
        })
        text(
            "Оружие героя: меч $swordDurability/100 (${Durability.condition(swordDurability).title}) · " +
                "пистолет $pistolDurability/100 (${Durability.condition(pistolDurability).title})",
            30f, 540f, 13f, gray,
        )
        text("Надето  ${look.count} / 9",750f,471f,17f,gold)
        text("Защита  +${look.protection+bonus.defense}",750f,502f,16f)
        val detectionRange = progress?.detectionRange(look.detectionRange) ?: look.detectionRange
        text("Заметность  ${(detectionRange*10).roundToInt()/10.0} м",886f,502f,16f,gray)
        button(906f,455f,164f,if (look.count == 9) "Снять всё" else "Надеть всё") { wear(look.all(look.count != 9)) }
        Ui.rect(30f,560f,1040f,1f,0.7f,0.78f,0.8f,0.23f)
        text("Рюкзак   •   ${bag.size}",30f,575f,20f,gold)
        for ((i,choice) in BagCategory.entries.withIndex()) {
            val x = 225f+i*100f
            val hot = region(x,568f,96f,31f) { category = choice; first = 0 }
            text(choice.title,x+48f,576f,15f,if (category == choice || hot) gold else gray,true)
            if (category == choice) Ui.rect(x+4f,597f,88f,1f,0.47f,0.12f,0.08f,0.9f)
        }
        region(790f,568f,210f,31f) {
            sort = BagSort.entries[(sort.ordinal+1)%BagSort.entries.size]
            first = 0
        }
        text(sort.title,895f,576f,16f,gold,true)
        val stacks = BagView.stacks(bag,snapshot?.shop.orEmpty(),category,sort)
        first = first.coerceIn(0,max(0,stacks.size-4))
        if (stacks.isEmpty()) {
            text(if (bag.isEmpty()) "Рюкзак пуст." else "В этой категории пока нет предметов.",30f,625f,17f,gray)
        } else {
            stacks.drop(first).take(4).forEachIndexed { i,stack ->
                val row = stack.representative
                val item = stack.item
                val x = 30f+i*262f
                val hot = region(x,610f,254f,66f,row.invId) {}
                Ui.rect(x,610f,254f,66f,0.66f,0.42f,0.25f,if (hot) 0.3f else 0.16f)
                val weapon = item?.type?.let(GameItems::isWeapon) == true
                val durability = if (weapon) Durability.clamp(row.durability) else null
                val name = (item?.name ?: "Предмет") +
                    (durability?.let { " · $it/100" } ?: "") +
                    if (stack.rows.size > 1) " ×${stack.rows.size}" else ""
                val fontSize = minOf(17f, 228f / Ui.textWidth(name, 1f).coerceAtLeast(1f))
                text(name, x+13f, 617f, fontSize)
                val description = if (item != null && durability != null) {
                    "${Durability.condition(durability).title} • урон +${GameItems.statsOf(item.type, durability).damage}"
                } else GameItems.descriptionOf(item?.type.orEmpty())
                val descriptionSize = minOf(15f,228f/Ui.textWidth(description,1f).coerceAtLeast(1f))
                text(description,x+13f,645f,descriptionSize,gray)
            }
            if (first > 0) {
                region(30f,677f,90f,20f) { first = (first-4).coerceAtLeast(0) }
                text("‹ Назад",30f,679f,14f,gold)
            }
            text("${first+1}–${minOf(first+4,stacks.size)} / ${stacks.size}",550f,679f,14f,gray,true)
            if (first+4 < stacks.size) {
                region(975f,677f,95f,20f) { first += 4 }
                text("Далее ›",1070f,679f,14f,gold,true)
            }
        }
        region(30f,18f,130f,40f) { navigate("attributes") }
        region(166f,18f,100f,40f) { navigate("skills") }
        region(276f,18f,100f,40f) { navigate("journal") }
        glPopMatrix()
    }

    private fun icon(slot: WearSlot, x: Float, y: Float, active: Boolean) {
        glPushMatrix()
        glTranslatef(x,y,0f)
        glColor4f(0.31f,0.18f,0.10f,if (active) 1f else 0.38f)
        glLineWidth(2f)
        fun outline(vararg points: Int) {
            glBegin(GL_LINE_LOOP)
            for (i in points.indices step 2) glVertex2i(points[i],points[i+1])
            glEnd()
        }
        when (slot) {
            HEAD -> { outline(-15,9,-15,-6,-9,-14,0,-18,9,-14,15,-6,15,9,5,16,5,1,12,-4,-12,-4,-5,1,-5,16) }
            SHOULDERS -> { outline(-20,5,-14,-9,-6,-13,6,-13,14,-9,20,5,11,13,6,1,-6,1,-11,13); outline(-11,-5,11,-5,8,0,-8,0) }
            PADDING -> outline(-9,-15,-4,-11,4,-11,9,-15,20,-5,13,2,10,0,10,16,-10,16,-10,0,-13,2,-20,-5)
            CHEST -> { outline(-13,-16,0,-11,13,-16,16,0,11,12,0,18,-11,12,-16,0); outline(0,-6,6,0,0,9,-6,0) }
            WRISTS -> { outline(-14,-11,8,-17,13,10,-3,16); outline(-11,-5,9,-10,10,-5,-9,0) }
            HANDS -> outline(-10,16,-10,5,-18,-5,-14,-9,-9,-4,-9,-16,9,-16,12,-5,9,6,9,16)
            LEGS -> outline(-14,-16,14,-16,12,16,3,16,0,-3,-3,16,-12,16)
            SHINS -> { outline(-12,-12,0,-18,12,-12,7,14,0,18,-7,14); outline(-11,-8,0,-2,11,-8,0,3) }
            FEET -> outline(-13,-15,5,-15,4,4,15,9,16,15,-14,15)
        }
        glLineWidth(1f)
        glPopMatrix()
    }
}
