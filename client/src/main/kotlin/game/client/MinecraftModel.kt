package game.client

import org.lwjgl.opengl.GL11.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Модель персонажа в стиле Minecraft: голова, торс, 2 руки, 2 ноги.
 * Всё симметрично относительно X=0, ступни на y=0, макушка на y=1.4.
 * Конечности вращаются вокруг плеча/бедра (пивот сверху), поэтому при
 * анимации не отрываются от тела и не проваливаются в землю.
 */
class MinecraftModel {

    companion object {
        // === ГОЛОВА === куб
        const val HEAD_SIZE = 0.4f

        // === ТОРС ===
        const val TORSO_W = 0.5f
        const val TORSO_H = 0.5f
        const val TORSO_D = 0.25f

        // === РУКИ И НОГИ ===
        const val LIMB_W = 0.2f
        const val LIMB_H = 0.5f
        const val LIMB_D = 0.2f

        // Ключевые высоты модели
        const val HIP_Y = LIMB_H                    // 0.5 — уровень бедра
        const val SHOULDER_Y = HIP_Y + TORSO_H      // 1.0 — уровень плеч
        const val TOTAL_H = SHOULDER_Y + HEAD_SIZE  // 1.4 — макушка

        // Цвета частей (в стиле Steve)
        private val SKIN = floatArrayOf(0.85f, 0.7f, 0.55f)   // голова и руки
        private val SHIRT = floatArrayOf(0.15f, 0.55f, 0.6f)  // торс
        private val PANTS = floatArrayOf(0.25f, 0.3f, 0.6f)   // ноги
        private val SCLERA = floatArrayOf(0.95f, 0.95f, 0.95f)
        private val EYE = floatArrayOf(0.25f, 0.35f, 0.75f)
        private val MOUTH = floatArrayOf(0.55f, 0.42f, 0.32f)

        // Зазор между ногами, чтобы они не сливались в один блок
        private const val LEG_GAP = 0.02f
    }

    // Кости для анимации рук и ног (радианы)
    var leftArmRotX = 0f
    var rightArmRotX = 0f
    var leftLegRotX = 0f
    var rightLegRotX = 0f

    fun reset() {
        leftArmRotX = 0f
        rightArmRotX = 0f
        leftLegRotX = 0f
        rightLegRotX = 0f
    }

    fun draw() {
        drawTorso()
        drawHead()
        drawLeftArm()
        drawRightArm()
        drawLeftLeg()
        drawRightLeg()
    }

    // === ТОРС === — Y: HIP_Y..SHOULDER_Y (0.5..1.0)
    private fun drawTorso() {
        glPushMatrix()
        glTranslatef(0f, HIP_Y + TORSO_H / 2f, 0f)
        drawBox(0f, 0f, 0f, TORSO_W, TORSO_H, TORSO_D, SHIRT)
        glPopMatrix()
    }

    // === ГОЛОВА === — Y: SHOULDER_Y..TOTAL_H (1.0..1.4) + лицо
    private fun drawHead() {
        glPushMatrix()
        glTranslatef(0f, SHOULDER_Y + HEAD_SIZE / 2f, 0f)
        drawBox(0f, 0f, 0f, HEAD_SIZE, HEAD_SIZE, HEAD_SIZE, SKIN)

        // Лицо на передней грани (z+), чуть впереди поверхности
        val eps = 0.002f
        val fz = HEAD_SIZE / 2f + eps
        // Глаза: белки + зрачки
        drawQuad(-0.14f, 0.02f, fz, 0.09f, 0.08f, SCLERA)
        drawQuad(0.05f, 0.02f, fz, 0.09f, 0.08f, SCLERA)
        drawQuad(-0.125f, 0.03f, fz + eps, 0.05f, 0.06f, EYE)
        drawQuad(0.075f, 0.03f, fz + eps, 0.05f, 0.06f, EYE)
        // Рот
        drawQuad(-0.06f, -0.11f, fz, 0.12f, 0.035f, MOUTH)
        glPopMatrix()
    }

    // === РУКИ === — пивот в плече (SHOULDER_Y), свисают вниз вдоль торса
    private fun drawArm(sideSign: Float, rotX: Float) {
        glPushMatrix()
        glTranslatef(sideSign * (TORSO_W / 2f + LIMB_W / 2f), SHOULDER_Y, 0f)
        glRotatef(rotX * 180f / PI.toFloat(), 1f, 0f, 0f)
        drawBox(0f, -LIMB_H / 2f, 0f, LIMB_W, LIMB_H, LIMB_D, SKIN)
        glPopMatrix()
    }

    private fun drawLeftArm() = drawArm(-1f, leftArmRotX)
    private fun drawRightArm() = drawArm(1f, rightArmRotX)

    // === НОГИ === — пивот в бедре (HIP_Y), свисают вниз до земли
    private fun drawLeg(sideSign: Float, rotX: Float) {
        glPushMatrix()
        glTranslatef(sideSign * (LIMB_W / 2f + LEG_GAP / 2f), HIP_Y, 0f)
        glRotatef(rotX * 180f / PI.toFloat(), 1f, 0f, 0f)
        drawBox(0f, -LIMB_H / 2f, 0f, LIMB_W, LIMB_H, LIMB_D, PANTS)
        glPopMatrix()
    }

    private fun drawLeftLeg() = drawLeg(-1f, leftLegRotX)
    private fun drawRightLeg() = drawLeg(1f, rightLegRotX)

    /** Прямоугольник на вертикальной грани лица: (x, y) — левый нижний угол. */
    private fun drawQuad(x: Float, y: Float, z: Float, w: Float, h: Float, c: FloatArray) {
        glColor3f(c[0], c[1], c[2])
        glBegin(GL_QUADS)
        glVertex3f(x, y, z)
        glVertex3f(x + w, y, z)
        glVertex3f(x + w, y + h, z)
        glVertex3f(x, y + h, z)
        glEnd()
    }

    /**
     * Куб с простым шейдингом граней: верх светлее, низ темнее,
     * бока разной яркости — части модели читаются без освещения.
     */
    private fun drawBox(cx: Float, cy: Float, cz: Float, w: Float, h: Float, d: Float, c: FloatArray) {
        val x1 = cx - w / 2
        val x2 = cx + w / 2
        val y1 = cy - h / 2
        val y2 = cy + h / 2
        val z1 = cz - d / 2
        val z2 = cz + d / 2

        glBegin(GL_QUADS)
        // Передняя грань (z+)
        face(x1, y1, z2, x2, y1, z2, x2, y2, z2, x1, y2, z2, c, 1.0f)
        // Задняя грань (z-)
        face(x2, y1, z1, x1, y1, z1, x1, y2, z1, x2, y2, z1, c, 0.7f)
        // Верхняя грань (y+)
        face(x1, y2, z2, x2, y2, z2, x2, y2, z1, x1, y2, z1, c, 1.2f)
        // Нижняя грань (y-)
        face(x1, y1, z1, x2, y1, z1, x2, y1, z2, x1, y1, z2, c, 0.5f)
        // Правая грань (x+)
        face(x2, y1, z2, x2, y1, z1, x2, y2, z1, x2, y2, z2, c, 0.85f)
        // Левая грань (x-)
        face(x1, y1, z1, x1, y1, z2, x1, y2, z2, x1, y2, z1, c, 0.65f)
        glEnd()
    }

    private fun face(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float,
        dx: Float, dy: Float, dz: Float,
        c: FloatArray, shade: Float
    ) {
        glColor3f(c[0] * shade, c[1] * shade, c[2] * shade)
        glVertex3f(ax, ay, az)
        glVertex3f(bx, by, bz)
        glVertex3f(cx, cy, cz)
        glVertex3f(dx, dy, dz)
    }
}
