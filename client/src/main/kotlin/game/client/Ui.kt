package game.client

import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL14.GL_GENERATE_MIPMAP
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Примитивы интерфейса: текст и прямоугольники в экранных пикселях, y растёт вниз (как у мыши).
 *
 * Текст — атлас глифов: системный шрифт один раз рисуется через Java2D (кириллица, латиница,
 * цифры) и заливается в текстуру с мип-картами, поэтому читается в любом размере. В текстуре
 * хранится только покрытие глифа: цвет задаёт glColor, включено смешивание.
 */
object Ui {
    private const val FONT_PX = 32f
    private const val TEXTURE_W = 1024
    private const val TEXTURE_H = 512

    private val charset = buildString {
        (32..126).forEach { append(it.toChar()) }
        append("АБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ")
        append("абвгдеёжзийклмнопрстуфхцчшщъыьэюя")
        append("—–…«»№±×•→‹›")
    }
    private val MAX_CODE = charset.maxOf { it.code } + 1

    private var texture = 0
    private data class ImageTexture(val image: BufferedImage, val texture: Int)
    private val imageTextures = mutableMapOf<String, ImageTexture>()
    private var cellW = 0
    private var cellH = 0
    private var cols = 0
    // Код символа → клетка атласа (-1, если глифа нет) и ширина символа в пикселях шрифта
    private val cellOf = IntArray(MAX_CODE) { -1 }
    private val advance = IntArray(MAX_CODE)

    /** Создаёт атлас. Вызывается на потоке OpenGL после создания контекста. */
    fun dispose() {
        NotebookArt.dispose()
        if (texture != 0) glDeleteTextures(texture)
        imageTextures.values.forEach { glDeleteTextures(it.texture) }
        texture = 0
        imageTextures.clear()
    }

    fun icon(key: String, image: BufferedImage?, fallback: String, x: Float, y: Float, size: Float) {
        if (image == null) {
            text(fallback, x, y + 3f, 13f, 1f, 1f, 1f)
            return
        }
        imageRegion(key, image, x, y, size, size, 0f, 0f, 1f, 1f)
    }

    fun imageRegion(key: String, image: BufferedImage?, x: Float, y: Float, width: Float, height: Float,
                    u0: Float, v0: Float, u1: Float, v1: Float, opacity: Float = 1f) {
        if (image == null) {
            return
        }
        var entry = imageTextures[key]
        if (entry?.image !== image) {
            if (entry != null) glDeleteTextures(entry.texture)
            val pixels = BufferUtils.createByteBuffer(image.width * image.height * 4)
            for (row in 0 until image.height) for (column in 0 until image.width) {
                val pixel = image.getRGB(column, row)
                pixels.put((pixel shr 16).toByte()).put((pixel shr 8).toByte()).put(pixel.toByte()).put((pixel ushr 24).toByte())
            }
            pixels.flip()
            val imageTexture = glGenTextures()
            glBindTexture(GL_TEXTURE_2D, imageTexture)
            val mipmap = key.startsWith("inventory-") || key.startsWith("item-") || key.startsWith("hotbar-") ||
                key in setOf("gold", "wound-arm", "wound-leg", "bleeding-arm", "bleeding-leg")
            if (mipmap) glTexParameteri(GL_TEXTURE_2D, GL_GENERATE_MIPMAP, GL_TRUE)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, if (mipmap) GL_LINEAR_MIPMAP_LINEAR else GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, image.width, image.height, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
            entry = ImageTexture(image, imageTexture)
            imageTextures[key] = entry
        }
        glEnable(GL_TEXTURE_2D)
        glBindTexture(GL_TEXTURE_2D, entry.texture)
        glColor4f(1f, 1f, 1f, opacity)
        glBegin(GL_QUADS)
        glTexCoord2f(u0, v0); glVertex2f(x, y)
        glTexCoord2f(u1, v0); glVertex2f(x + width, y)
        glTexCoord2f(u1, v1); glVertex2f(x + width, y + height)
        glTexCoord2f(u0, v1); glVertex2f(x, y + height)
        glEnd()
        glDisable(GL_TEXTURE_2D)
    }

    fun init() {
        if (texture != 0) return

        val probe = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)
        val probeGraphics = probe.createGraphics()
        val font = Font("Serif", Font.ITALIC, FONT_PX.toInt())
        probeGraphics.font = font
        val metrics = probeGraphics.fontMetrics
        probeGraphics.dispose()

        cellW = charset.maxOf { metrics.charWidth(it) } + 4
        cellH = metrics.height + 6
        cols = TEXTURE_W / cellW
        val rows = (charset.length + cols - 1) / cols
        check(rows * cellH <= TEXTURE_H) { "Font atlas does not fit" }

        val atlas = BufferedImage(TEXTURE_W, TEXTURE_H, BufferedImage.TYPE_INT_ARGB)
        val graphics = atlas.createGraphics()
        graphics.setRenderingHint(
            java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
            java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON,
        )
        graphics.font = font
        graphics.color = Color.WHITE
        charset.forEachIndexed { index, ch ->
            if (ch.code < MAX_CODE) {
                cellOf[ch.code] = index
                advance[ch.code] = metrics.charWidth(ch)
            }
            val col = index % cols
            val row = index / cols
            graphics.drawString(ch.toString(), col * cellW + 2, row * cellH + 3 + metrics.ascent)
        }
        graphics.dispose()

        upload(atlas)
    }

    /** Заливает атлас и мип-карты: каждый пиксель — белый с альфой покрытия глифа. */
    private fun upload(atlas: BufferedImage) {
        val argb = atlas.getRGB(0, 0, TEXTURE_W, TEXTURE_H, null, 0, TEXTURE_W)
        var alpha = ByteArray(TEXTURE_W * TEXTURE_H) { ((argb[it] ushr 24) and 0xFF).toByte() }
        var width = TEXTURE_W
        var height = TEXTURE_H
        var level = 0

        texture = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, texture)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP)
        while (true) {
            val pixels = BufferUtils.createByteBuffer(width * height * 4)
            for (i in 0 until width * height) {
                pixels.put(255.toByte()).put(255.toByte()).put(255.toByte()).put(alpha[i])
            }
            pixels.flip()
            glTexImage2D(GL_TEXTURE_2D, level, GL_RGBA, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
            if (width == 1 && height == 1) break

            // Следующий уровень — среднее по блокам 2×2
            val nextW = width / 2
            val nextH = height / 2
            val next = ByteArray(maxOf(1, nextW) * maxOf(1, nextH))
            for (y in 0 until maxOf(1, nextH)) {
                for (x in 0 until maxOf(1, nextW)) {
                    var sum = 0
                    var count = 0
                    for (dy in 0 until 2) {
                        for (dx in 0 until 2) {
                            val sx = x * 2 + dx
                            val sy = y * 2 + dy
                            if (sx < width && sy < height) {
                                sum += alpha[sy * width + sx].toInt() and 0xFF
                                count++
                            }
                        }
                    }
                    next[y * maxOf(1, nextW) + x] = (sum / count).toByte()
                }
            }
            alpha = next
            width = maxOf(1, nextW)
            height = maxOf(1, nextH)
            level++
        }
    }

    /** Ширина строки при размере шрифта [px]. */
    fun textWidth(text: String, px: Float): Float =
        text.sumOf { if (it.code < MAX_CODE) advance[it.code] else 0 } * px / FONT_PX

    /** Высота строки при размере шрифта [px] (строчная клетка, в ней сидит глиф). */
    fun textHeight(px: Float): Float = cellH * px / FONT_PX

    /** Рисует строку от левого верхнего угла текущим цветом; нужны включённые GL_BLEND и текстура. */
    fun text(value: String, x: Float, y: Float, px: Float, r: Float, g: Float, b: Float, alpha: Float = 1f) {
        if (value.isEmpty() || texture == 0) return
        val scale = px / FONT_PX
        val cellW = cellW
        val cellH = cellH
        glEnable(GL_TEXTURE_2D)
        glBindTexture(GL_TEXTURE_2D, texture)
        glColor4f(r, g, b, alpha)
        glBegin(GL_QUADS)
        var penX = x
        for (ch in value) {
            val code = ch.code
            val cell = if (code < MAX_CODE) cellOf[code] else -1
            if (cell >= 0) {
                val u0 = (cell % cols) * cellW.toFloat() / TEXTURE_W
                val v0 = (cell / cols) * cellH.toFloat() / TEXTURE_H
                val u1 = u0 + cellW.toFloat() / TEXTURE_W
                val v1 = v0 + cellH.toFloat() / TEXTURE_H
                val left = penX
                val right = penX + cellW * scale
                val bottom = y + cellH * scale
                glTexCoord2f(u0, v0); glVertex2f(left, y)
                glTexCoord2f(u1, v0); glVertex2f(right, y)
                glTexCoord2f(u1, v1); glVertex2f(right, bottom)
                glTexCoord2f(u0, v1); glVertex2f(left, bottom)
            }
            penX += (if (code < MAX_CODE) advance[code] else 0) * scale
        }
        glEnd()
        glDisable(GL_TEXTURE_2D)
    }

    /** Прямоугольник текущего цвета; нужны включённые GL_BLEND. */
    fun rect(x: Float, y: Float, width: Float, height: Float, r: Float, g: Float, b: Float, alpha: Float) {
        glColor4f(r, g, b, alpha)
        glBegin(GL_QUADS)
        glVertex2f(x, y)
        glVertex2f(x + width, y)
        glVertex2f(x + width, y + height)
        glVertex2f(x, y + height)
        glEnd()
    }

    /** Рамка толщиной [line] текущего цвета. */
    fun frame(x: Float, y: Float, width: Float, height: Float, r: Float, g: Float, b: Float, alpha: Float, line: Float = 2f) {
        rect(x, y, width, line, r, g, b, alpha)
        rect(x, y + height - line, width, line, r, g, b, alpha)
        rect(x, y, line, height, r, g, b, alpha)
        rect(x + width - line, y, line, height, r, g, b, alpha)
    }

    /** Заливка со скруглёнными углами радиуса [radius]. */
    fun roundedRect(
        x: Float, y: Float, width: Float, height: Float,
        r: Float, g: Float, b: Float, alpha: Float, radius: Float,
    ) {
        if (radius <= 0f) {
            rect(x, y, width, height, r, g, b, alpha)
            return
        }
        val points = roundedPoints(x, y, width, height, radius)
        glColor4f(r, g, b, alpha)
        glBegin(GL_TRIANGLE_FAN)
        glVertex2f(x + width / 2f, y + height / 2f)
        for ((px, py) in points) glVertex2f(px, py)
        val first = points.first()
        glVertex2f(first.first, first.second)
        glEnd()
    }

    /** Рамка толщиной [line] со скруглёнными углами радиуса [radius]. */
    fun roundedFrame(
        x: Float, y: Float, width: Float, height: Float,
        r: Float, g: Float, b: Float, alpha: Float,
        line: Float = 2f, radius: Float = 8f,
    ) {
        val innerWidth = width - line * 2f
        val innerHeight = height - line * 2f
        if (radius <= 0f || innerWidth <= 0f || innerHeight <= 0f) {
            frame(x, y, width, height, r, g, b, alpha, line)
            return
        }
        val outer = roundedPoints(x, y, width, height, radius)
        val inner = roundedPoints(
            x + line, y + line, innerWidth, innerHeight, (radius - line).coerceAtLeast(0f),
        )
        glColor4f(r, g, b, alpha)
        glBegin(GL_QUAD_STRIP)
        for (i in outer.indices) {
            glVertex2f(outer[i].first, outer[i].second)
            glVertex2f(inner[i].first, inner[i].second)
        }
        glVertex2f(outer[0].first, outer[0].second)
        glVertex2f(inner[0].first, inner[0].second)
        glEnd()
    }

    internal fun roundedPoints(x: Float, y: Float, width: Float, height: Float, radius: Float): List<Pair<Float, Float>> {
        val rad = radius.coerceIn(0f, minOf(width, height) / 2f)
        val steps = 8
        val points = ArrayList<Pair<Float, Float>>((steps + 1) * 4)
        fun arc(cx: Float, cy: Float, startDeg: Float) {
            for (i in 0..steps) {
                val angle = (startDeg + 90f * i / steps) * PI.toFloat() / 180f
                points += (cx + cos(angle) * rad) to (cy + sin(angle) * rad)
            }
        }
        arc(x + width - rad, y + rad, -90f)
        arc(x + width - rad, y + height - rad, 0f)
        arc(x + rad, y + height - rad, 90f)
        arc(x + rad, y + rad, 180f)
        return points
    }
}
