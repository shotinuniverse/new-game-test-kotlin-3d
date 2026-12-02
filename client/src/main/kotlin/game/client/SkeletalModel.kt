package game.client

import org.lwjgl.opengl.GL11.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class SkeletalModel {

    companion object {
        // Пропорции Minecraft Steve (8:8:8 : 8:8:4 : 4:8:4 : 4:8:4)
        // Голова: 1:1:1, Торс: 2:2:1, Руки: 1:2:1, Ноги: 1:2:1
        const val HEAD_W = 0.25f
        const val HEAD_H = 0.25f
        const val HEAD_D = 0.25f
        const val TORSO_W = 0.5f
        const val TORSO_H = 0.5f
        const val TORSO_D = 0.25f
        const val ARM_W = 0.2f
        const val ARM_H = 0.4f
        const val ARM_D = 0.2f
        const val LEG_W = 0.2f
        const val LEG_H = 0.4f
        const val LEG_D = 0.2f
    }

    val root = Bone("root", 0f)
    val spine = Bone("spine", TORSO_H)
    val chest = Bone("chest", TORSO_H)
    val head = Bone("head", HEAD_H)
    val leftArm = Bone("leftArm", ARM_H)
    val rightArm = Bone("rightArm", ARM_H)
    val leftLeg = Bone("leftLeg", LEG_H)
    val rightLeg = Bone("rightLeg", LEG_H)

    init {
        spine.parent = root
        chest.parent = spine
        head.parent = chest
        leftArm.parent = chest
        rightArm.parent = chest
        leftLeg.parent = spine
        rightLeg.parent = spine

        // Позиции центров костей
        spine.restPos.set(0f, TORSO_H / 2f, 0f)
        chest.restPos.set(0f, TORSO_H, 0f)
        head.restPos.set(0f, TORSO_H / 2f + HEAD_H, 0f)
        leftArm.restPos.set(-(TORSO_W / 2f + ARM_W / 2f), -ARM_H * 0.1f, 0f)
        rightArm.restPos.set((TORSO_W / 2f + ARM_W / 2f), -ARM_H * 0.1f, 0f)
        leftLeg.restPos.set(-LEG_W / 2f, -TORSO_H / 2f - LEG_H / 2f, 0f)
        rightLeg.restPos.set(LEG_W / 2f, -TORSO_H / 2f - LEG_H / 2f, 0f)
    }

    fun reset() {
        root.animRot.set(0f); spine.animRot.set(0f); chest.animRot.set(0f)
        head.animRot.set(0f); leftArm.animRot.set(0f); rightArm.animRot.set(0f)
        leftLeg.animRot.set(0f); rightLeg.animRot.set(0f)

        root.worldPos.set(0f); root.worldRot.set(0f)

        spine.worldPos.set(spine.restPos); spine.worldRot.set(spine.animRot)

        chest.worldPos.set(spine.worldPos.x + chest.restPos.x, spine.worldPos.y + chest.restPos.y, spine.worldPos.z + chest.restPos.z)
        chest.worldRot.set(spine.worldRot); chest.worldRot.add(chest.animRot)

        head.worldPos.set(chest.worldPos.x + head.restPos.x, chest.worldPos.y + head.restPos.y, chest.worldPos.z + head.restPos.z)
        head.worldRot.set(chest.worldRot); head.worldRot.add(head.animRot)

        leftArm.worldPos.set(chest.worldPos.x + leftArm.restPos.x, chest.worldPos.y + leftArm.restPos.y, chest.worldPos.z + leftArm.restPos.z)
        leftArm.worldRot.set(chest.worldRot); leftArm.worldRot.add(leftArm.animRot)

        rightArm.worldPos.set(chest.worldPos.x + rightArm.restPos.x, chest.worldPos.y + rightArm.restPos.y, chest.worldPos.z + rightArm.restPos.z)
        rightArm.worldRot.set(chest.worldRot); rightArm.worldRot.add(rightArm.animRot)

        leftLeg.worldPos.set(spine.worldPos.x + leftLeg.restPos.x, spine.worldPos.y + leftLeg.restPos.y, spine.worldPos.z + leftLeg.restPos.z)
        leftLeg.worldRot.set(spine.worldRot); leftLeg.worldRot.add(leftLeg.animRot)

        rightLeg.worldPos.set(spine.worldPos.x + rightLeg.restPos.x, spine.worldPos.y + rightLeg.restPos.y, spine.worldPos.z + rightLeg.restPos.z)
        rightLeg.worldRot.set(spine.worldRot); rightLeg.worldRot.add(rightLeg.animRot)
    }

    fun draw() {
        drawBone(root)
        drawBone(spine)
        drawBone(chest)
        drawBone(head)
        drawBone(leftArm)
        drawBone(rightArm)
        drawBone(leftLeg)
        drawBone(rightLeg)
    }

    private fun drawBone(bone: Bone) {
        if (bone.boneSize <= 0f) return

        glPushMatrix()
        glTranslatef(bone.worldPos.x, bone.worldPos.y, bone.worldPos.z)
        if (bone.worldRot.x != 0f) glRotatef(bone.worldRot.x * 180f / PI.toFloat(), 1f, 0f, 0f)
        if (bone.worldRot.y != 0f) glRotatef(bone.worldRot.y * 180f / PI.toFloat(), 0f, 1f, 0f)
        if (bone.worldRot.z != 0f) glRotatef(bone.worldRot.z * 180f / PI.toFloat(), 0f, 0f, 1f)

        when (bone.name) {
            "head" -> {
                glColor3f(0.85f, 0.7f, 0.55f)
                drawBox(-HEAD_W/2, -HEAD_H/2, -HEAD_D/2, HEAD_W, HEAD_H, HEAD_D)
            }
            "spine" -> {
                glColor3f(0.2f, 0.3f, 0.7f)
                drawBox(-TORSO_W/2, -TORSO_H/2, -TORSO_D/2, TORSO_W, TORSO_H, TORSO_D)
            }
            "chest" -> {
                glColor3f(0.3f, 0.4f, 0.8f)
                drawBox(-TORSO_W/2, -TORSO_H/2, -TORSO_D/2, TORSO_W, TORSO_H, TORSO_D)
            }
            "leftArm", "rightArm" -> {
                glColor3f(0.2f, 0.3f, 0.7f)
                drawBox(-ARM_W/2, -ARM_H/2, -ARM_D/2, ARM_W, ARM_H, ARM_D)
            }
            "leftLeg", "rightLeg" -> {
                glColor3f(0.15f, 0.15f, 0.5f)
                drawBox(-LEG_W/2, -LEG_H/2, -LEG_D/2, LEG_W, LEG_H, LEG_D)
            }
        }
        glPopMatrix()
    }

    private fun drawBox(cx: Float, cy: Float, cz: Float, w: Float, h: Float, d: Float) {
        val x1 = cx - w/2; val x2 = cx + w/2
        val y1 = cy - h/2; val y2 = cy + h/2
        val z1 = cz - d/2; val z2 = cz + d/2

        glBegin(GL_QUADS)
        glVertex3f(x1, y1, z2); glVertex3f(x2, y1, z2); glVertex3f(x2, y2, z2); glVertex3f(x1, y2, z2)
        glVertex3f(x2, y1, z1); glVertex3f(x1, y1, z1); glVertex3f(x1, y2, z1); glVertex3f(x2, y2, z1)
        glVertex3f(x1, y2, z2); glVertex3f(x2, y2, z2); glVertex3f(x2, y2, z1); glVertex3f(x1, y2, z1)
        glVertex3f(x1, y1, z1); glVertex3f(x2, y1, z1); glVertex3f(x2, y1, z2); glVertex3f(x1, y1, z2)
        glVertex3f(x2, y1, z2); glVertex3f(x2, y1, z1); glVertex3f(x2, y2, z1); glVertex3f(x2, y2, z2)
        glVertex3f(x1, y1, z1); glVertex3f(x1, y1, z2); glVertex3f(x1, y2, z2); glVertex3f(x1, y2, z1)
        glEnd()
    }
}
