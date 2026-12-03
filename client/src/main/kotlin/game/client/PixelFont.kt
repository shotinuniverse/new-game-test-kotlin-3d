package game.client

import org.lwjgl.opengl.GL11.*

/**
 * Пиксельный шрифт 3×5 (цифры и знак «-»): каждый «пиксель» — залитый квадрат.
 * Рисуется в текущей системе координат, размер задаётся в её единицах.
 */
object PixelFont {
    private const val GLYPH_W = 3
    private const val GLYPH_H = 5

    /** Высота глифа в «пикселях» шрифта. */
    const val HEIGHT = GLYPH_H

    // Строка — битовая маска столбцов, старший бит — левый
    private val GLYPHS = mapOf(
        '-' to intArrayOf(0b000, 0b000, 0b111, 0b000, 0b000),
        '0' to intArrayOf(0b111, 0b101, 0b101, 0b101, 0b111),
        '1' to intArrayOf(0b010, 0b110, 0b010, 0b010, 0b111),
        '2' to intArrayOf(0b111, 0b001, 0b111, 0b100, 0b111),
        '3' to intArrayOf(0b111, 0b001, 0b111, 0b001, 0b111),
        '4' to intArrayOf(0b101, 0b101, 0b111, 0b001, 0b001),
        '5' to intArrayOf(0b111, 0b100, 0b111, 0b001, 0b111),
        '6' to intArrayOf(0b111, 0b100, 0b111, 0b101, 0b111),
        '7' to intArrayOf(0b111, 0b001, 0b001, 0b010, 0b010),
        '8' to intArrayOf(0b111, 0b101, 0b111, 0b101, 0b111),
        '9' to intArrayOf(0b111, 0b101, 0b111, 0b001, 0b111),
    )

    /** Ширина строки: по 3 пикселя на символ и 1 на промежуток между ними. */
    fun width(text: String, pixel: Float): Float =
        if (text.isEmpty()) 0f else (text.length * (GLYPH_W + 1) - 1) * pixel

    /** Рисует строку от левого нижнего угла (x, y) текущим цветом; неизвестные символы пропускаются. */
    fun draw(text: String, x: Float, y: Float, pixel: Float) {
        glBegin(GL_QUADS)
        var cursorX = x
        for (ch in text) {
            val rows = GLYPHS[ch] ?: continue
            for ((row, bits) in rows.withIndex()) {
                for (col in 0 until GLYPH_W) {
                    if (bits and (1 shl (GLYPH_W - 1 - col)) == 0) continue
                    val px = cursorX + col * pixel
                    val py = y + (GLYPH_H - 1 - row) * pixel
                    glVertex2f(px, py)
                    glVertex2f(px + pixel, py)
                    glVertex2f(px + pixel, py + pixel)
                    glVertex2f(px, py + pixel)
                }
            }
            cursorX += (GLYPH_W + 1) * pixel
        }
        glEnd()
    }
}
