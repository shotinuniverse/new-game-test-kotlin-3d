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
    val leftElbow = Bone("leftElbow", 0.155f)
    val leftKnee = Bone("leftKnee", 0.275f)
    val rightKnee = Bone("rightKnee", 0.275f)
    val leftFoot = Bone("leftFoot", 0.07f)
    val rightFoot = Bone("rightFoot", 0.07f)
    private val bones = listOf(leftElbow, leftKnee, rightKnee, leftFoot, rightFoot, root, spine, chest, head, leftArm, rightArm, elbow, wrist, blade, leftLeg, rightLeg)
    private val children = mutableMapOf<Bone, MutableList<Bone>>()
    var wardrobe = game.shared.Wardrobe()
    var rightArmFlush = 0f

    init {
        place(root, null, 0f, 0.54f)
        place(leftLeg, root, -0.077f, 0f)
        place(rightLeg, root, 0.077f, 0f)
        place(leftKnee, leftLeg, 0f, -0.26f)
        place(rightKnee, rightLeg, 0f, -0.26f)
        place(leftFoot, leftKnee, 0f, -0.195f)
        place(rightFoot, rightKnee, 0f, -0.195f)
        place(leftElbow, leftArm, 0f, -0.155f)
        place(spine, root, 0f, 0f)
        place(chest, spine, 0f, 0.24f)
        place(head, chest, 0f, 0.168f)
        // The character faces +Z, so the anatomical right shoulder is at -X.
        place(leftArm, chest, 0.17f, 0.038f)
        place(rightArm, chest, -0.17f, 0.038f)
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
        // Real human proportions: about 1.78 m tall, 46 cm shoulders, 15.5 cm head width.
        // The old 1.22 uniform stretch made a 1.4 m figurine with an oversized head.
        glTranslatef(0f, -0.047f, 0f)
        glScalef(0.93f, 1.58f, 0.94f)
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
        // Scale only the attached mesh, keeping joint pivots and weapon transforms intact.
        glPushMatrix()
        when (bone) {
            head -> glScalef(0.61f,0.61f,0.63f)
            spine -> glScalef(0.74f,1f,0.81f)
            else -> glScalef(0.72f,1f,0.77f)
        }
        when (bone) {
            head -> {
                Clothing.head(wardrobe)
            }
            spine -> Clothing.body(wardrobe)
            leftArm -> Clothing.shoulder(wardrobe)
            rightArm -> Clothing.shoulder(wardrobe, rightArmFlush)
            leftElbow -> Clothing.forearm(wardrobe)
            elbow -> Clothing.forearm(wardrobe, rightArmFlush)
            leftLeg, rightLeg -> Clothing.thigh(wardrobe)
            leftKnee, rightKnee -> {
                glTranslatef(0f,0.26f,0f)
                Clothing.shin(wardrobe)
            }
            leftFoot, rightFoot -> {
                glTranslatef(0f,0.455f,0f)
                Clothing.foot(wardrobe)
            }
        }
        glPopMatrix()
        if (bone === blade) drawRightHand?.invoke()
        children[bone]?.forEach { drawBone(it, drawRightHand) }
        glPopMatrix()
    }
}
