package game.client

import org.lwjgl.opengl.GL11.*
import kotlin.math.PI

/**
 * Модель меча: лезвие, гарда, рукоять.
 * Рисуется в локальных координатах: рукоять внизу (y=0), лезвие направлено вверх (y+).
 * При атаке вращается вокруг пивота в месте крепления к руке.
 */
class SwordModel {

    companion object {
        // Размеры меча
        private const val BLADE_W = 0.04f
        private const val BLADE_H = 0.55f
        private const val BLADE_D = 0.015f
        private const val GUARD_W = 0.18f
        private const val GUARD_H = 0.025f
        private const val GUARD_D = 0.04f
        private const val HANDLE_W = 0.035f
        private const val HANDLE_H = 0.12f
        private const val HANDLE_D = 0.035f

        private val BLADE_COLOR = floatArrayOf(0.75f, 0.8f, 0.9f)      // серебристый
        private val BLADE_SHINE = floatArrayOf(0.9f, 0.95f, 1.0f)      // блик
        private val GUARD_COLOR = floatArrayOf(0.55f, 0.4f, 0.15f)     // темное дерево/бронза
        private val HANDLE_COLOR = floatArrayOf(0.35f, 0.22f, 0.1f)    // темное дерево
    }

    fun draw(attackProgress: Float = 0f) {
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDisable(GL_DEPTH_TEST)

        val bladeMidY = HANDLE_H + GUARD_H + BLADE_H / 2f
        val guardMidY = HANDLE_H + GUARD_H / 2f
        val handleMidY = HANDLE_H / 2f

        // Лезвие
        drawBox(
            0f, bladeMidY, 0f,
            BLADE_W, BLADE_H, BLADE_D,
            BLADE_COLOR, 1.0f
        )
        // Блик на лезвии (тонкая полоска по центру)
        drawBox(
            0f, bladeMidY, BLADE_D / 2f + 0.001f,
            BLADE_W * 0.25f, BLADE_H * 0.9f, 0.005f,
            BLADE_SHINE, 1.3f
        )

        // Гарда
        drawBox(
            0f, guardMidY, 0f,
            GUARD_W, GUARD_H, GUARD_D,
            GUARD_COLOR, 1.0f
        )

        // Рукоять
        drawBox(
            0f, handleMidY, 0f,
            HANDLE_W, HANDLE_H, HANDLE_D,
            HANDLE_COLOR, 1.0f
        )

        glDisable(GL_BLEND)
        glEnable(GL_DEPTH_TEST)
    }

    /** Цветной куб с простым шейдингом. */
    private fun drawBox(
        cx: Float, cy: Float, cz: Float,
        w: Float, h: Float, d: Float,
        c: FloatArray, shade: Float
    ) {
        val x1 = cx - w / 2
        val x2 = cx + w / 2
        val y1 = cy - h / 2
        val y2 = cy + h / 2
        val z1 = cz - d / 2
        val z2 = cz + d / 2

        glBegin(GL_QUADS)
        // Передняя грань
        face(x1, y1, z2, x2, y1, z2, x2, y2, z2, x1, y2, z2, c, shade)
        // Задняя грань
        face(x2, y1, z1, x1, y1, z1, x1, y2, z1, x2, y2, z1, c, shade * 0.7f)
        // Верхняя грань
        face(x1, y2, z2, x2, y2, z2, x2, y2, z1, x1, y2, z1, c, shade * 1.2f)
        // Нижняя грань
        face(x1, y1, z1, x2, y1, z1, x2, y1, z2, x1, y1, z2, c, shade * 0.5f)
        // Правая грань
        face(x2, y1, z2, x2, y1, z1, x2, y2, z1, x2, y2, z2, c, shade * 0.85f)
        // Левая грань
        face(x1, y1, z1, x1, y1, z2, x1, y2, z2, x1, y2, z1, c, shade * 0.65f)
        glEnd()
    }

    private fun face(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float,
        dx: Float, dy: Float, dz: Float,
        c: FloatArray, shade: Float
    ) {
        glColor4f(c[0] * shade, c[1] * shade, c[2] * shade, 1f)
        glVertex3f(ax, ay, az)
        glVertex3f(bx, by, bz)
        glVertex3f(cx, cy, cz)
        glVertex3f(dx, dy, dz)
    }
}
