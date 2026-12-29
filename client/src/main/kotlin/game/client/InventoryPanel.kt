package game.client

import game.shared.*
import org.lwjgl.opengl.GL11.*
import java.awt.image.BufferedImage
import kotlin.math.*

internal class InventoryPanel(
    private val belt: QuickBelt = QuickBelt(),
    private val keyLabel: (Int) -> String = { ((it+1)%10).toString() },
) {
    private data class Drag(val type: String, val source: Int? = null)
    private var drag: Drag? = null
    private var choosing: Int? = null
    private var model = false
    private var scale = 1f
    private var ox = 0f
    private var oy = 0f
    private val red = 0x792016
    private val ink = 0x392316

    private fun pocket(mx: Float, my: Float): Int? {
        val x = (mx-ox)/scale
        if ((my-oy)/scale !in 436f..531f) return null
        return (0 until QuickBelt.SIZE).firstOrNull { x in 206f+it*80..286f+it*80 }
    }

    fun cancel(): Boolean {
        val active = choosing != null || drag != null || dragging
        choosing = null
        drag = null
        dragging = false
        return active
    }

    fun removeAt(mx: Float, my: Float): Boolean {
        val slot = pocket(mx,my)
        val active = cancel()
        if (slot != null) belt.clear(slot)
        return active || slot != null
    }

    fun release(mx: Float, my: Float) {
        dragging = false
        val held = drag ?: return
        drag = null
        val target = pocket(mx,my) ?: return
        if (held.source != null) belt.swap(held.source,target) else belt.assign(target,held.type)
    }

    fun bindKey(slot: Int, type: String?) {
        if (type != null && slot in QuickBelt.pockets && QuickBelt.assignable(type)) {
            cancel()
            belt.assign(slot,type)
        }
    }

    var angle = -16f
    var dragging = false
    private var first = 0
    private var category = BagCategory.ALL
    private var sort = BagSort.NAME
    fun scroll(delta: Int) { first = (first + delta).coerceAtLeast(0) }

    private fun text(value: String, x: Float, y: Float, size: Float, color: Int = ink, center: Boolean = false) {
        val left = if (center) x-Ui.textWidth(value,size)/2 else x
        Ui.text(value,left,y,size,(color shr 16)/255f,((color shr 8) and 255)/255f,(color and 255)/255f)
    }

    fun draw(w: Float, h: Float, mx: Float, my: Float, player: Player, snapshot: WorldSnapshot?,
             wear: (Wardrobe) -> Unit, close: () -> Unit,
             progress: CharacterProgress? = snapshot?.progress,
             navigate: (String) -> Unit = {},
             swordDurability: Int = snapshot?.let { s -> s.players.firstOrNull { it.id == s.selfId }?.swordDurability } ?: Durability.MAX,
             pistolDurability: Int = snapshot?.let { s -> s.players.firstOrNull { it.id == s.selfId }?.pistolDurability } ?: Durability.MAX,
             image: (String) -> BufferedImage? = { null },
             menuOpen: Boolean = false,
             hit: (Float,Float,Float,Float,Long?,()->Unit) -> Unit) {
        scale = min(w/1140f,h/752f)
        ox = (w-1100*scale)/2
        oy = (h-700*scale)/2
        val look = player.wardrobe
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
        val art = InventoryArt(image)
        fun line(x: Float,y: Float,width: Float,active: Boolean = false) =
            CharacterPanel.inkLine(x,y,width,y.toInt(),if (active) red else ink,if (active) .85f else .35f,1.3f)
        fun button(x: Float,y: Float,title: String,size: Float = 18f,active: Boolean = false,action: () -> Unit) {
            val width = Ui.textWidth(title,size)
            val hot = region(x-3,y-3,width+6,size+10,action=action)
            text(title,x,y,size,if (hot || active) red else ink)
            if (hot || active) line(x,y+size+4,width,true)
        }
        NotebookArt.draw("notebook-blank",0f,0f,1100f,700f)
        button(1030f,15f,"×",28f,action=close)
        var tabX = 38f
        for (set in Outfit.entries) {
            button(tabX,61f,set.title,18f,set == look.outfit) { wear(look.select(set)) }
            tabX += Ui.textWidth(set.title,18f)+23f
        }
        region(459f,54f,182f,327f) { dragging = true; model = true }
        if (!model && look.count == 9) art.portrait(look.outfit) else {
            glPushAttrib(GL_ENABLE_BIT or GL_DEPTH_BUFFER_BIT or GL_CURRENT_BIT)
            glClear(GL_DEPTH_BUFFER_BIT)
            glEnable(GL_DEPTH_TEST)
            glDisable(GL_BLEND)
            glPushMatrix()
            glTranslatef(550f,377f,0f)
            glScalef(209f,-209f,0.65f)
            glRotatef(angle,0f,1f,0f)
            player.preview()
            glPopMatrix()
            glPopAttrib()
        }
        for (slot in WearSlot.entries) {
            val x = if (slot.ordinal < 5) 35f else 689f
            val y = 91f + (slot.ordinal%5)*59f
            val equipped = look.wearing(slot)
            val hot = region(x,y,367f,58f) { wear(look.toggle(slot)) }
            art.clothing(look.outfit,slot,x,y,equipped)
            val name = slot.nameIn(look.outfit)
            text(name,x+89,y+16,minOf(21f,245f/Ui.textWidth(name,1f)),if (hot) red else if (equipped) ink else 0x937352)
            text(if (equipped) "–" else "+",x+349,y+15,22f,if (hot) red else 0x976845)
            line(x+7,y+58,359f,hot)
        }
        button(38f,19f,"Атрибуты",20f) { navigate("attributes") }
        button(166f,19f,"Навыки",20f) { navigate("skills") }
        button(276f,19f,"Журнал",20f) { navigate("journal") }
        text("Инвентарь",385f,19f,20f,red)
        line(385f,45f,110f,true)
        text("Уровень ${player.level}      Опыт ${player.xp}",586f,22f,17f)
        art.draw("gold",838f,14f,37f,37f)
        text("Золото  ${player.gold}",881f,20f,19f,red)
        if (look.count == 9) button(513f,382f,if (model) "Эскиз" else "Модель",16f) { model = !model }
        val bag = snapshot?.inventory.orEmpty()
        val bonus = GameItems.bonusOfInstances(bag.mapNotNull { row ->
            snapshot?.shop?.find { it.itemId == row.itemId }?.type?.let { it to row.durability }
        })
        val range = progress?.detectionRange(look.detectionRange) ?: look.detectionRange
        text("Защита  +${look.protection+bonus.defense}       Заметность  ${(range*10).roundToInt()/10.0} м",701f,61f,18f)
        text("Надето  ${look.count} / 9",705f,347f,18f)
        button(916f,347f,if (look.count == 9) "Снять всё" else "Надеть всё") { wear(look.all(look.count != 9)) }

        text("Под рукой",39f,387f,26f,red)
        art.strap(20f,418f,1060f,133f)
        val hover = pocket(mx,my)
        for (i in 0 until QuickBelt.SIZE) {
            val x = 214f+i*80
            val type = belt[i]
            if (i in QuickBelt.pockets) region(x-8,436f,80f,95f) {
                if (type == null) choosing = if (choosing == i) null else i
                else { choosing = null; drag = Drag(type,i) }
            }
            art.slot(belt,i,x,440f,64f,keyLabel(i),choosing == i || hover == i,swordDurability,pistolDurability,snapshot=snapshot)
        }
        val hint = when {
            drag != null -> "Отпустите над ячейкой пояса"
            choosing != null -> "Выберите предмет для клавиши ${keyLabel(choosing!!)}"
            hover == 0 -> "Сабля  •  Прочность $swordDurability/100"
            hover == 1 -> "Пистолет  •  Прочность $pistolDurability/100"
            hover != null && belt[hover] != null -> {
                val name = snapshot?.shop?.find { it.type == belt[hover] }?.name.orEmpty()
                "$name  •  ПКМ — снять"
            }
            hover != null -> "Нажмите и выберите предмет"
            else -> "Перетащите предмет на пояс"
        }
        val font = minOf(17f,435f/Ui.textWidth(hint,1f))
        text(hint,1057f-Ui.textWidth(hint,font),392f,font)
        text("Рюкзак  •  ${bag.size}",39f,550f,24f,red)
        var x = 235f
        for (choice in BagCategory.entries) {
            button(x,556f,choice.title,17f,category == choice) { category = choice; first = 0 }
            x += Ui.textWidth(choice.title,17f)+26f
        }
        button(875f,556f,sort.title+"  ›",17f) {
            sort = BagSort.entries[(sort.ordinal+1)%BagSort.entries.size]
            first = 0
        }
        line(37f,585f,1026f)
        val stacks = BagView.stacks(bag,snapshot?.shop.orEmpty(),category,sort)
        first = first.coerceIn(0,max(0,stacks.size-4))
        if (stacks.isEmpty()) text(if (bag.isEmpty()) "Рюкзак пуст" else "В этой категории пусто",40f,610f,19f)
        var tooltip: Pair<Float,List<String>>? = null
        stacks.drop(first).take(4).forEachIndexed { i,stack ->
            val row = stack.representative
            val item = stack.item
            val type = item?.type.orEmpty()
            val left = 37f+i*260
            val usable = QuickBelt.assignable(type)
            val hot = region(left,591f,251f,68f,row.invId) {
                if (usable) {
                    val target = choosing
                    if (target == null) drag = Drag(type) else bindKey(target,type)
                }
            }
            if (i > 0) Ui.rect(left-6,596f,1f,58f,.35f,.2f,.1f,.36f)
            art.socket(left,595f,60f)
            itemIconKey(type)?.let { art.draw(it,left+4,599f,52f,52f) }
            val name = item?.name ?: "Предмет"
            val lines = wrapDescription(name,177f,17f)
            lines.forEachIndexed { n,t -> text(t,left+69,594f+n*20,17f,if (hot) red else ink) }
            val bound = belt.slotOf(type)
            text("×${stack.rows.size}" + if (bound == null) "" else "   •   Пояс ${keyLabel(bound)}",left+69,635f,16f,red)
            if (hot || choosing != null && usable) line(left,658f,239f,true)
            if (hot && !menuOpen && drag == null) {
                val detail = when {
                    GameItems.isWeapon(type) -> "Прочность ${row.durability}/100 • Урон +${GameItems.statsOf(type,row.durability).damage}"
                    type == GameItems.BANDAGE -> "Перевязка и остановка крови"
                    else -> GameItems.descriptionOf(type)
                }
                val action = if (!usable) "Бонус действует в рюкзаке" else if (choosing != null) "Нажмите для назначения" else "На пояс — клавиша или перетаскивание"
                tooltip = left.coerceAtMost(666f) to (listOf(name)+wrapDescription(detail,365f,17f)+action)
            }
        }
        if (first > 0) button(40f,661f,"‹ Назад",16f) { first = (first-4).coerceAtLeast(0) }
        if (stacks.size > 4) text("${first+1}–${minOf(first+4,stacks.size)} / ${stacks.size}",550f,662f,16f,ink,true)
        if (first+4 < stacks.size) button(976f,661f,"Далее ›",16f) { first += 4 }
        tooltip?.let { (left,lines) ->
            val height = lines.size*23f+17
            val top = 382f-height
            Ui.rect(left,top,392f,height,.99f,.91f,.73f,.98f)
            Ui.frame(left,top,392f,height,.48f,.29f,.14f,.9f,1f)
            lines.forEachIndexed { i,t -> text(t,left+12,top+7+i*23,minOf(17f,365f/Ui.textWidth(t,1f)),if (i==0) red else ink) }
        }
        drag?.type?.let(::itemIconKey)?.let { art.draw(it,(mx-ox)/scale-24,(my-oy)/scale-24,48f,48f,opacity=.88f) }
        glPopMatrix()
    }

    private fun wrapDescription(value: String, width: Float, size: Float): List<String> {
        val lines = mutableListOf<String>()
        var current = ""
        for (word in value.split(' ')) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (current.isNotEmpty() && Ui.textWidth(candidate, size) > width) {
                lines += current
                current = word
            } else current = candidate
        }
        if (current.isNotEmpty()) lines += current
        if (lines.size <= 2) return lines
        val second = lines.drop(1).joinToString(" ")
        var tail = second
        while (tail.isNotEmpty() && Ui.textWidth("$tail…", size) > width) tail = tail.dropLast(1).trimEnd()
        return listOf(lines.first(), "$tail…")
    }

}
