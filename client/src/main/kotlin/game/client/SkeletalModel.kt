package game.client

import org.lwjgl.opengl.GL11.*

/** Rigid meshes attached to a hierarchy. The same arm transform carries the sword. */
class SkeletalModel {
    val root = Bone("root", 0f)
    val spine = Bone("spine", 0.26f)
    val chest = Bone("chest", 0.28f)
    val head = Bone("head", 0.26f)
    val leftArm = Bone("leftArm", 0.35f)
    val rightArm = Bone("rightArm", 0.35f)
    val elbow = Bone("elbow", 0.155f)
    val wrist = Bone("wrist", 0f)
    val blade = Bone("blade", 0f)
    val leftLeg = Bone("leftLeg", 0.53f)
    val rightLeg = Bone("rightLeg", 0.53f)
    private val bones = listOf(root, spine, chest, head, leftArm, rightArm, elbow, wrist, blade, leftLeg, rightLeg)
    private val children = mutableMapOf<Bone, MutableList<Bone>>()
    var wardrobe = game.shared.Wardrobe()

    init {
        place(root, null, 0f, 0.54f)
        place(leftLeg, root, -0.105f, 0f)
        place(rightLeg, root, 0.105f, 0f)
        place(spine, root, 0f, 0f)
        place(chest, spine, 0f, 0.24f)
        place(head, chest, 0f, 0.135f)
        // The character faces +Z, so the anatomical right shoulder is at -X.
        place(leftArm, chest, 0.235f, 0.019f)
        place(rightArm, chest, -0.235f, 0.019f)
        place(elbow, rightArm, 0f, -0.155f)
        place(wrist, elbow, 0f, -0.1555f)
        place(blade, wrist, 0f, 0f)
    }

    private fun place(bone: Bone, parent: Bone?, x: Float, y: Float) {
        bone.parent = parent
        if (parent != null) children.getOrPut(parent, ::mutableListOf).add(bone)
        bone.restPos.set(x, y, 0f)
    }

    fun reset() {
        for (bone in bones) {
            bone.animRot.zero()
            bone.animPos.zero()
        }
    }

    fun draw(drawRightHand: (() -> Unit)? = null) {
        glPushMatrix()
        glScalef(1f, 1.15f, 1f)
        drawBone(root, drawRightHand)
        glPopMatrix()
    }

    private fun drawBone(bone: Bone, drawRightHand: (() -> Unit)?) {
        glPushMatrix()
        glTranslatef(bone.restPos.x + bone.animPos.x, bone.restPos.y + bone.animPos.y, bone.restPos.z + bone.animPos.z)
        val r = bone.animRot
        if (bone === rightArm) glRotatef(Math.toDegrees(r.z.toDouble()).toFloat(), 0f, 0f, 1f)
        if (r.x != 0f) glRotatef(Math.toDegrees(r.x.toDouble()).toFloat(), 1f, 0f, 0f)
        if (r.y != 0f) glRotatef(Math.toDegrees(r.y.toDouble()).toFloat(), 0f, 1f, 0f)
        if (bone !== rightArm && r.z != 0f) glRotatef(Math.toDegrees(r.z.toDouble()).toFloat(), 0f, 0f, 1f)
        when (bone) {
            head -> {
                ObjModels.draw(ObjModels.Asset.HEAD)
                Clothing.head(wardrobe)
            }
            spine -> Clothing.body(wardrobe)
            leftArm, rightArm -> {
                Clothing.shoulder(wardrobe)
                if (bone === leftArm) {
                    glTranslatef(0f,elbow.restPos.y,0f)
                    Clothing.forearm(wardrobe)
                }
            }
            elbow -> Clothing.forearm(wardrobe)
            leftLeg, rightLeg -> Clothing.leg(wardrobe)
        }
        if (bone === blade) drawRightHand?.invoke()
        children[bone]?.forEach { drawBone(it, drawRightHand) }
        glPopMatrix()
    }
}
