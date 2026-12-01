package game.client

import org.lwjgl.opengl.GL11.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Модель персонажа: 6 блоков — голова, торс, 2 руки, 2 ноги.
 * Всё симметрично относительно X=0.
 */
class MinecraftModel {

    companion object {
        // === ГОЛОВА === куб
        const val HEAD_SIZE = 0.3f

        // === ТОРС === параллелепипед
        const val TORSO_W = 0.5f
        const val TORSO_H = 0.6f
        const val TORSO_D = 0.3f

        // === РУКИ И НОГИ === параллелепипеды
        const val LIMB_W = 0.2f
        const val LIMB_H = 0.5f
        const val LIMB_D = 0.2f
    }

    // Кости для анимации рук и ног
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
        // === ТОРС === — центр (0, 0.8, 0)
        // X: -0.25..0.25, Y: 0.5..1.1, Z: -0.15..0.15
        glPushMatrix()
        glTranslatef(0f, 0.8f, 0f)
        glColor3f(0.3f, 0.4f, 0.8f)
        drawBox(-TORSO_W / 2, -TORSO_H / 2, -TORSO_D / 2, TORSO_W, TORSO_H, TORSO_D)
        glPopMatrix()

        // === ГОЛОВА === — по центру на торсе
        // X: -0.15..0.15, Y: 1.1..1.4, Z: -0.15..0.15
        glPushMatrix()
        glTranslatef(0f, 0.8f + TORSO_H / 2f + HEAD_SIZE / 2f, 0f)
        glColor3f(0.85f, 0.7f, 0.55f)
        drawBox(-HEAD_SIZE / 2, -HEAD_SIZE / 2, -HEAD_SIZE / 2, HEAD_SIZE, HEAD_SIZE, HEAD_SIZE)
        glPopMatrix()

        // === ЛЕВАЯ РУКА === — слева от торса, прижата
        // X: -0.45..-0.25, Y: 0.5..1.1, Z: -0.1..0.1
        glPushMatrix()
        glTranslatef(-TORSO_W / 2 - LIMB_W / 2, 0.8f, 0f)
        glRotatef(leftArmRotX * 180f / PI.toFloat(), 1f, 0f, 0f)
        glColor3f(0.3f, 0.4f, 0.8f)
        drawBox(-LIMB_W / 2, -LIMB_H / 2, -LIMB_D / 2, LIMB_W, LIMB_H, LIMB_D)
        glPopMatrix()

        // === ПРАВАЯ РУКА === — справа от торса, прижата
        // X: 0.25..0.45, Y: 0.5..1.1, Z: -0.1..0.1
        glPushMatrix()
        glTranslatef(TORSO_W / 2 + LIMB_W / 2, 0.8f, 0f)
        glRotatef(rightArmRotX * 180f / PI.toFloat(), 1f, 0f, 0f)
        glColor3f(0.3f, 0.4f, 0.8f)
        drawBox(-LIMB_W / 2, -LIMB_H / 2, -LIMB_D / 2, LIMB_W, LIMB_H, LIMB_D)
        glPopMatrix()

        // === ЛЕВАЯ НОГА === — внутри торса, левая половина
        // X: -0.2..0.0, Y: 0..0.5, Z: -0.1..0.1
        glPushMatrix()
        glTranslatef(-LIMB_W / 2, LIMB_H / 2, 0f)
        glRotatef(leftLegRotX * 180f / PI.toFloat(), 1f, 0f, 0f)
        glColor3f(0.15f, 0.15f, 0.5f)
        drawBox(-LIMB_W / 2, -LIMB_H / 2, -LIMB_D / 2, LIMB_W, LIMB_H, LIMB_D)
        glPopMatrix()

        // === ПРАВАЯ НОГА === — внутри торса, правая половина
        // X: 0.0..0.2, Y: 0..0.5, Z: -0.1..0.1
        glPushMatrix()
        glTranslatef(LIMB_W / 2, LIMB_H / 2, 0f)
        glRotatef(rightLegRotX * 180f / PI.toFloat(), 1f, 0f, 0f)
        glColor3f(0.15f, 0.15f, 0.5f)
        drawBox(-LIMB_W / 2, -LIMB_H / 2, -LIMB_D / 2, LIMB_W, LIMB_H, LIMB_D)
        glPopMatrix()
    }

    private fun drawBox(cx: Float, cy: Float, cz: Float, w: Float, h: Float, d: Float) {
        val x1 = cx - w / 2
        val x2 = cx + w / 2
        val y1 = cy - h / 2
        val y2 = cy + h / 2
        val z1 = cz - d / 2
        val z2 = cz + d / 2

        glBegin(GL_QUADS)
        // Передняя грань (z+)
        glVertex3f(x1, y1, z2); glVertex3f(x2, y1, z2); glVertex3f(x2, y2, z2); glVertex3f(x1, y2, z2)
        // Задняя грань (z-)
        glVertex3f(x2, y1, z1); glVertex3f(x1, y1, z1); glVertex3f(x1, y2, z1); glVertex3f(x2, y2, z1)
        // Верхняя грань (y+)
        glVertex3f(x1, y2, z2); glVertex3f(x2, y2, z2); glVertex3f(x2, y2, z1); glVertex3f(x1, y2, z1)
        // Нижняя грань (y-)
        glVertex3f(x1, y1, z1); glVertex3f(x2, y1, z1); glVertex3f(x2, y1, z2); glVertex3f(x1, y1, z2)
        // Правая грань (x+)
        glVertex3f(x2, y1, z2); glVertex3f(x2, y1, z1); glVertex3f(x2, y2, z1); glVertex3f(x2, y2, z2)
        // Левая грань (x-)
        glVertex3f(x1, y1, z1); glVertex3f(x1, y1, z2); glVertex3f(x1, y2, z2); glVertex3f(x1, y2, z1)
        glEnd()
    }
}
