package game.client

/** Blender-authored swept-hilt broadsword. Local origin is the centre of the closed fist. */
internal object SwordModel {
    fun elbowCap() = Unit
    fun draw() = HeritagePeople.drawWeapon("sword")
}
