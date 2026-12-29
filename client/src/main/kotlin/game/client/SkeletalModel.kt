package game.client

import org.lwjgl.opengl.GL11.*
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f

/** Rigid meshes attached to a hierarchy. The same arm transform carries the sword. */
class SkeletalModel {
    companion object {
        private const val JUMP_CLIP_DURATION = 20f / 24f
        private const val NATIVE_BLEND_SEC = 0.24f
        private var clothingContext: org.lwjgl.opengl.GLCapabilities? = null
        private val clothingLists = mutableMapOf<Pair<Int,String>,Int>()
        internal fun disposeClothing() {
            clothingLists.values.forEach { glDeleteLists(it,1) }
            clothingLists.clear()
            clothingContext = null
        }
        private fun cachedClothing(wardrobe: game.shared.Wardrobe, part: String, draw: () -> Unit) {
            val current = org.lwjgl.opengl.GL.getCapabilities()
            if (clothingContext !== current) { clothingLists.clear(); clothingContext=current }
            val key = wardrobe.code to part
            val cached = clothingLists[key]
            if (cached != null) { glCallList(cached); return }
            // Initialise the texture before recording calls which bind it.
            Weathering.begin()
            Weathering.end()
            val list=glGenLists(1)
            if (list == 0) { draw(); return }
            glNewList(list,GL_COMPILE_AND_EXECUTE)
            try { draw() } finally { glEndList() }
            clothingLists[key]=list
        }
    }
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
    /** Enables the in-development GLB for local visual testing. */
    var meshPreview = false
    /** Opt-in preview of the separately authored investigator study. */
    var drapePreview = java.lang.Boolean.getBoolean("game.hero.drape")
    var investigatorEnabled = true
    /** Keep skinned hip joints at the pelvis when previewing a continuous body. */
    internal var pinSkinnedHipJoints = false
    private var lastNativeClip: String? = null
    private var lastNativePhaseNorm = 0f
    private var jumpElapsedSec = 0f
    private var nativeBlendElapsedSec = 1f
    private var nativeBlendFromClip: String? = null
    private var nativeBlendFromPhase = 0f
    private var lastNativeDrawNs = 0L
    internal var nativeLocomotionClip: String? = null
    internal var nativeLocomotionPhase: Float = 0f
    internal var investigatorResource = when {
        java.lang.Boolean.getBoolean("game.hero.investigator") -> "/meshes/hero_investigator.glb"
        java.lang.Boolean.getBoolean("game.hero.nobleman") -> "/meshes/hero-nobleman-preview.glb"
        else -> "/meshes/hero-nobleman-underwear-preview.glb"
    }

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
        nativeLocomotionClip = null
        for (bone in bones) {
            bone.animRot.zero()
            bone.animPos.zero()
        }
    }

    fun draw(drawRightHand: (() -> Unit)? = null) = draw(false, false, drawRightHand)

    fun draw(swordGrip: Boolean, pistolGrip: Boolean = false, drawRightHand: (() -> Unit)?) {
        if (drapePreview && wardrobe.outfit == game.shared.Outfit.DAILY && wardrobe.count == 9) {
            drawInvestigator(drawRightHand, "/meshes/hero_drape.glb", -.218f, .899f, .084f)
            return
        }
        if (investigatorEnabled && wardrobe.outfit == game.shared.Outfit.DAILY && wardrobe.count == 9 && !meshPreview) {
            drawInvestigator(drawRightHand, investigatorResource, -.238f, .914f, .084f, swordGrip, pistolGrip)
            return
        }
        if (meshPreview && wardrobe.outfit == game.shared.Outfit.DAILY && wardrobe.count == 9) {
            val byName = bones.associateBy { it.name }
            glPushMatrix()
            try {
                glScalef(.756f,.756f,.756f)
                GlbModels.poseHierarchy("/meshes/hero_rebuilt.glb", afterPose = { world, bind, indices ->
                    if (drawRightHand != null) {
                        val joint = checkNotNull(indices["elbow"])
                        val transform = org.joml.Matrix4f(world[joint]).mul(org.joml.Matrix4f(bind[joint]).invert())
                        glPushMatrix()
                        try {
                            glMultMatrixf(transform.get(FloatArray(16)))
                            glTranslatef(-.22f,.72f,.02f)
                            glScalef(1f/.756f,1f/.756f,1f/.756f)
                            for (jointBone in listOf(wrist,blade)) {
                                val pos=jointBone.animPos
                                val rotation=jointBone.animRot
                                glTranslatef(pos.x,pos.y,pos.z)
                                glRotatef(Math.toDegrees(rotation.x.toDouble()).toFloat(),1f,0f,0f)
                                glRotatef(Math.toDegrees(rotation.y.toDouble()).toFloat(),0f,1f,0f)
                                glRotatef(Math.toDegrees(rotation.z.toDouble()).toFloat(),0f,0f,1f)
                            }
                            drawRightHand()
                        } finally { glPopMatrix() }
                    }
                }) { name, local ->
                    val bone = byName[name]
                    if (bone != null) {
                        val p=bone.animPos
                        val r=bone.animRot
                        // The original rigid model separates the thighs when riding.
                        // A skinned body needs those joints to remain at the pelvis.
                        if (bone !== leftLeg && bone !== rightLeg) {
                            local.translate(p.x*1.58f,p.y*1.58f,p.z*1.58f)
                        }
                        if (bone === rightArm) local.rotateZ(r.z)
                        local.rotateX(r.x).rotateY(r.y)
                        if (bone !== rightArm) local.rotateZ(r.z)
                    }
                }
            } finally { glPopMatrix() }
            return
        }
        glPushMatrix()
        glScalef(1f, 1.22f, 1f)
        drawBone(root, drawRightHand)
        glPopMatrix()
    }

    private fun drawInvestigator(drawRightHand: (() -> Unit)?, resource: String,
                                 gripX: Float, gripY: Float, gripZ: Float, swordGrip: Boolean = false,
                                 pistolGrip: Boolean = false) {
        // In bind space the hilt runs from the little finger towards the index.
        val gripFrame = Quaternionf().rotateY(-.419f).rotateX(1.5707963f)
        val byName = bones.associateBy { it.name }
        val scale = .716f
        val nativeClip = nativeLocomotionClip
        if (resource == "/meshes/hero-nobleman-underwear-preview.glb" && nativeClip != null &&
            drawRightHand == null && !swordGrip && !pistolGrip) {
            val nowNs = System.nanoTime()
            val dt = if (lastNativeDrawNs == 0L) 0.016f else ((nowNs - lastNativeDrawNs) / 1e9).toFloat().coerceIn(0.005f, 0.1f)
            lastNativeDrawNs = nowNs
            if (nativeClip != lastNativeClip) {
                val from = lastNativeClip
                if (from != null && from != nativeClip) {
                    nativeBlendFromClip = from
                    nativeBlendFromPhase = lastNativePhaseNorm
                    nativeBlendElapsedSec = 0f
                } else {
                    nativeBlendFromClip = null
                    nativeBlendElapsedSec = NATIVE_BLEND_SEC
                }
                if (nativeClip == "Jump") jumpElapsedSec = 0f
                lastNativeClip = nativeClip
            }
            nativeBlendElapsedSec += dt
            val phaseNorm = if (nativeClip == "Jump") {
                jumpElapsedSec += dt
                (jumpElapsedSec / JUMP_CLIP_DURATION).coerceIn(0f, 1f)
            } else {
                ((nativeLocomotionPhase / (2f * Math.PI.toFloat())) % 1f + 1f) % 1f
            }
            lastNativePhaseNorm = phaseNorm
            glPushMatrix()
            try {
                glScalef(scale, scale, scale)
                val from = nativeBlendFromClip
                if (from != null && nativeBlendElapsedSec < NATIVE_BLEND_SEC) {
                    val w = (1f - nativeBlendElapsedSec / NATIVE_BLEND_SEC).coerceIn(0f, 1f)
                    GlbModels.drawCycle(resource, nativeClip, phaseNorm, "root", from, nativeBlendFromPhase, w) { _, _ -> }
                } else {
                    GlbModels.drawCycle(resource, nativeClip, phaseNorm, "root", null, 0f, 0f) { _, _ -> }
                }
            } finally {
                glPopMatrix()
            }
            return
        }
        lastNativeDrawNs = 0L
        glPushMatrix()
        try {
            glScalef(scale,scale,scale)
            GlbModels.poseHierarchy(resource, armFlush = rightArmFlush, afterPose = { world, bind, indices ->
                if (drawRightHand != null) {
                    val joint = checkNotNull(indices["wrist"])
                    val delta = Matrix4f(world[joint]).mul(Matrix4f(bind[joint]).invert())
                    glPushMatrix()
                    try {
                        glMultMatrixf(delta.get(FloatArray(16)))
                        if (swordGrip || pistolGrip) {
                            val origin = bind[joint].getTranslation(Vector3f())
                            glTranslatef(origin.x + .022f, origin.y - .077f, origin.z + .010f)
                            if (swordGrip) {
                                glMultMatrixf(Matrix4f().rotation(gripFrame).rotateY(blade.animRot.y).get(FloatArray(16)))
                            } else {
                                // PistolModel's grip is below and behind its origin.
                                glScalef(1f/scale,1f/scale,1f/scale)
                                glTranslatef(0f,.15f,.04f)
                                drawRightHand()
                            }
                        } else {
                        glTranslatef(gripX,gripY,gripZ)
                        val gripRotation = Quaternionf().rotationTo(
                            Vector3f(0f,1f,0f),Vector3f(-.407f,0f,.914f).normalize())
                        glMultMatrixf(Matrix4f().rotation(gripRotation).get(FloatArray(16)))
                        }
                        if (!pistolGrip) {
                            glScalef(1f/scale,1f/scale,1f/scale)
                            drawRightHand()
                        }
                    } finally { glPopMatrix() }
                }
            }, bindMotion = { name, local, bind ->
                val bone = byName[name]
                if (bone != null) {
                    // The study's bone rolls differ from the rigid game's axes.
                    val orientation = bind.getUnnormalizedRotation(Quaternionf())
                    val inverse = Quaternionf(orientation).invert()
                    val p = inverse.transform(Vector3f(bone.animPos.x,bone.animPos.y,bone.animPos.z))
                    if (!pinSkinnedHipJoints || (bone !== leftLeg && bone !== rightLeg)) {
                        local.translate(p.x/scale,p.y/scale,p.z/scale)
                    }
                    val r = bone.animRot
                    val rotation = Quaternionf()
                    if (bone === rightArm) rotation.rotateZ(r.z)
                    rotation.rotateX(r.x).rotateY(r.y)
                    if (bone !== rightArm) rotation.rotateZ(r.z)
                    if (swordGrip && bone === wrist) {
                        // Keep the blade pitch and bank on the fist. Roll only spins the guard.
                        rotation.rotateX(blade.animRot.x).rotateZ(blade.animRot.z)
                            .mul(Quaternionf(gripFrame).invert())
                    }
                    local.rotate(Quaternionf(inverse).mul(rotation).mul(orientation))
                } else if (drawRightHand != null &&
                    listOf("rightIndex","rightMiddle","rightRing","rightLittle","rightThumb").any { name.startsWith(it) }) {
                    val orientation = bind.getUnnormalizedRotation(Quaternionf())
                    val thumb = name.startsWith("rightThumb")
                    val direction = when {
                        !swordGrip && !pistolGrip -> Vector3f(.407f,0f,-.914f)
                        thumb -> Vector3f(.407f,.45f,.914f)
                        else -> Vector3f(-.407f,0f,.914f)
                    }
                    val axis = Quaternionf(orientation).invert().transform(direction.normalize())
                    val bend = when {
                        !swordGrip && !pistolGrip -> if (thumb) .20f else .55f
                        pistolGrip && name.startsWith("rightIndex") -> .45f
                        thumb -> when (name.last()) { '1' -> .39f; '2' -> .45f; else -> .32f }
                        else -> when (name.last()) { '1' -> .91f; '2' -> 1.31f; else -> .87f }
                    }
                    local.rotate(Quaternionf().rotationAxis(bend,axis))
                }
            }) { _, _ -> }
        } finally { glPopMatrix() }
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
            head -> glScalef(0.73f,0.70f,0.66f)
            spine -> glScalef(0.76f,1f,0.84f)
            chest -> glScalef(0.84f,1f,0.86f)
            leftArm, rightArm -> glScalef(0.79f,1f,0.82f)
            leftLeg, rightLeg -> glScalef(0.81f,1f,0.83f)
            else -> glScalef(0.72f,1f,0.77f)
        }
        val part = when (bone) {
            head -> "head"
            spine -> "body"
            leftArm, rightArm -> "shoulder"
            leftElbow -> "leftForearm"
            elbow -> "rightForearm"
            leftLeg, rightLeg -> "thigh"
            leftKnee, rightKnee -> "shin"
            leftFoot, rightFoot -> "foot"
            else -> null
        }
        fun drawPart() { when (bone) {
            head -> {
                Clothing.head(wardrobe)
            }
            spine -> Clothing.body(wardrobe)
            leftArm -> Clothing.shoulder(wardrobe)
            rightArm -> Clothing.shoulder(wardrobe, rightArmFlush)
            leftElbow -> Clothing.forearm(wardrobe,side=-1f)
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
        } }
        if (part != null && !(rightArmFlush > 0f && (bone === rightArm || bone === elbow)))
            cachedClothing(wardrobe,part,::drawPart)
        else drawPart()
        glPopMatrix()
        if (bone === blade) drawRightHand?.invoke()
        children[bone]?.forEach { drawBone(it, drawRightHand) }
        glPopMatrix()
    }
}
