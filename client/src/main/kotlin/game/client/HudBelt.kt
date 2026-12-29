package game.client

import game.shared.Leveling
import game.shared.Weapon
import game.shared.WorldSnapshot
import org.lwjgl.opengl.GL11.*
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.math.min
import kotlin.math.sqrt

/** The layout is expressed in a fixed design space and scaled to the window width. */
internal object HudBelt {
    private const val DESIGN_WIDTH = 1600f
    private const val HEIGHT = 156f
    internal const val STATUS_COLUMNS = 6
    internal const val STATUS_COUNT = STATUS_COLUMNS * 2
    private const val ICON_SIZE = 49f
    private const val STATUS_ICON_SIZE = 55f
    private const val HOLE_SIZE = 9f
    private const val HOLE_Y = 76f
    fun scaleFor(w: Float): Float = min(.85f, (w - 20f).coerceAtLeast(1f) / DESIGN_WIDTH)
    internal fun statusPosition(index: Int): Pair<Float, Float> {
        require(index in 0 until STATUS_COUNT)
        return (80f + (index % STATUS_COLUMNS) * 60f) to
            (if (index < STATUS_COLUMNS) 25f else 86f)
    }
    private val localImages = mutableMapOf<String, BufferedImage>()
    private val squareImages = mutableMapOf<String, Pair<BufferedImage, BufferedImage>>()

    private fun localImage(key: String): BufferedImage? = localImages[key] ?: run {
        val stream = HudBelt::class.java.getResourceAsStream("/interface/$key.png") ?: return null
        stream.use { ImageIO.read(it) }?.also { localImages[key] = it }
    }

    /** Map the circular inner artwork onto a square while preserving the entire limb. */
    private fun squareArtwork(key: String, original: BufferedImage): BufferedImage {
        squareImages[key]?.let { if (it.first === original) return it.second }
        val size = 192
        val square = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until size) for (x in 0 until size) {
            val px = 2f * x / (size - 1) - 1f
            val py = 2f * y / (size - 1) - 1f
            val u = .5f + .405f * px * sqrt(1f - py * py / 2f)
            val v = .5f + .405f * py * sqrt(1f - px * px / 2f)
            square.setRGB(x,y,original.getRGB(
                (u * (original.width - 1)).toInt(), (v * (original.height - 1)).toInt()))
        }
        squareImages[key] = original to square
        return square
    }

    fun draw(w: Float, h: Float, player: Player, belt: QuickBelt, art: InventoryArt,
             labels: (Int) -> String, sword: Int, pistol: Int,
             image: (String) -> java.awt.image.BufferedImage?,
             snapshot: WorldSnapshot? = null) {
        val scale = scaleFor(w)
        val left = 0f
        val top = h - (HEIGHT + 18f) * scale
        glPushMatrix()
        glTranslatef(left, top, 0f)
        glScalef(scale, scale, 1f)

        // Keep the brass join between the vitals and the quick slots.
        art.draw("hud-leather-belt", 0f, 0f, 810f, HEIGHT, 0f, .25f, .548f, .71f)
        art.draw("hud-leather-belt", 810f, 0f, 790f, HEIGHT, .548f, .25f, 1f, .71f)

        val statuses = if (player.isDead) emptyList() else listOfNotNull(
            WoundHud.armIcon(player.wounds), WoundHud.legIcon(player.wounds))
        // Keep both rows clear of the rounded left edge and the vital icons.
        statuses.take(STATUS_COUNT).forEachIndexed { index, key ->
            val (x, y) = statusPosition(index)
            tile(x, y, STATUS_ICON_SIZE)
            val bitmap = image(key) ?: localImage(key)
            if (bitmap != null) {
                val square = squareArtwork(key, bitmap)
                Ui.imageRegion("hud-square-$key", square, x + 4f, y + 4f,
                    STATUS_ICON_SIZE - 8f, STATUS_ICON_SIZE - 8f, 0f, 0f, 1f, 1f)
            }
        }

        val vx = 470f
        val hp = (player.hp.toFloat() / player.maxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
        val hpColor = when {
            hp > .6f -> Triple(.34f,.48f,.19f)
            hp > .3f -> Triple(.66f,.48f,.16f)
            else -> Triple(.62f,.20f,.13f)
        }
        vital(vx, 25f, "lung-stamina", if (player.exhausted) "Одышка" else "Выносливость",
            "${player.stamina.toInt()}/100", (player.stamina/100f).coerceIn(0f,1f),
            if (player.exhausted) Triple(.65f,.24f,.12f) else Triple(.72f,.48f,.16f), image)
        vital(vx, 86f, "heart-hp", "Здоровье", "${player.hp}/${player.maxHp}", hp, hpColor, image)

        // Belt holes form a separator between the two vitals, away from status icons.
        for (i in 0..7) {
            val x = vx + 64f + i * 28f
            hole(x, HOLE_Y, HOLE_SIZE)
        }

        val slotX = 828f
        val slotSize = 60f
        val gap = 12f
        val level = "Уровень ${player.level}"
        val labelWidth = Ui.textWidth(level, 24f)
        val levelX = slotX + 150f - labelWidth/2f
        Ui.roundedRect(levelX - 4f, 21f, labelWidth + 8f, 20f, .08f,.025f,.012f,.88f, 3f)
        Ui.text(level, levelX, 15f, 24f, 1f,.94f,.78f)
        meter(slotX + 320f, 22f, 365f, 14f, Leveling.progressToNext(player.xp).coerceIn(0f,1f),
            Triple(.82f,.65f,.28f))
        for (i in 0 until QuickBelt.SIZE) {
            val selected = (i == 0 && player.weapon == Weapon.SWORD) ||
                (i == 1 && player.weapon == Weapon.PISTOL)
            art.slot(belt,i,slotX+i*(slotSize+gap),56f,slotSize,labels(i),selected,sword,pistol,compact=true,snapshot=snapshot)
            if (i < QuickBelt.SIZE - 1) {
                hole(slotX + i * (slotSize + gap) + slotSize + (gap - HOLE_SIZE) / 2f, HOLE_Y, HOLE_SIZE)
            }
        }
        glPopMatrix()
    }

    private fun tile(x: Float, y: Float, size: Float) {
        Ui.roundedRect(x, y, size, size, .70f,.48f,.24f,1f, 5f)
        Ui.roundedRect(x+2f, y+2f, size-4f, size-4f, .91f,.79f,.59f,1f, 4f)
        Ui.roundedFrame(x, y, size, size, .39f,.24f,.10f,1f, 1.5f, 5f)
    }

    private fun vital(x: Float, y: Float, key: String, label: String, value: String,
                      fraction: Float, color: Triple<Float,Float,Float>,
                      image: (String) -> java.awt.image.BufferedImage?) {
        tile(x,y,ICON_SIZE)
        val bitmap = image(key)
        if (bitmap != null) Ui.imageRegion(key,bitmap,x+4f,y+4f,41f,41f,0f,0f,1f,1f)
        else NotebookArt.draw(key,x+4f,y+4f,41f,41f)
        val bx = x + 61f
        val width = 240f
        val font = min(23f, (width - 12f) / (Ui.textWidth(label, 1f) + Ui.textWidth(value, 1f)))
        Ui.roundedRect(bx - 2f, y + 4f, width + 4f, 21f, .08f,.025f,.012f,.88f, 3f)
        Ui.text(label,bx,y-2f,font,1f,.94f,.78f)
        Ui.text(value,bx+width-Ui.textWidth(value,font),y-2f,font,1f,.94f,.78f)
        meter(bx,y+29f,width,14f,fraction,color)
    }

    private fun hole(x: Float, y: Float, size: Float) {
        Ui.roundedRect(x,y,size,size,.08f,.025f,.012f,.95f,size/2f)
        Ui.roundedFrame(x,y,size,size,.58f,.30f,.12f,.8f,1f,size/2f)
    }

    private fun meter(x: Float, y: Float, width: Float, height: Float, fraction: Float,
                      color: Triple<Float,Float,Float>) {
        Ui.roundedRect(x,y,width,height,.06f,.035f,.02f,1f,height/2)
        val fill = (width-4f)*fraction.coerceIn(0f,1f)
        if (fill > 0f) Ui.roundedRect(x+2f,y+2f,fill,height-4f,color.first,color.second,color.third,1f,
            min((height-4f)/2f,fill/2f))
        Ui.roundedFrame(x,y,width,height,.76f,.56f,.29f,1f,1.4f,height/2)
    }
}
