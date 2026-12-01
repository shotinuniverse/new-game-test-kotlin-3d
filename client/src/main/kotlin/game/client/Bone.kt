package game.client

import org.joml.Vector3f

class Bone(
    val name: String,
    var boneSize: Float,
) {
    var restPos = Vector3f(0f)
    var restRot = Vector3f(0f)
    var animPos = Vector3f(0f)
    var animRot = Vector3f(0f)
    var parent: Bone? = null
    var worldPos = Vector3f(0f)
    var worldRot = Vector3f(0f)
}
