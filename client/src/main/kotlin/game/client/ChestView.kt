package game.client

import game.shared.ChestSnapshot
import game.shared.WorldCollision
import org.joml.Vector3f
import org.lwjgl.opengl.GL11.glPopMatrix
import org.lwjgl.opengl.GL11.glPushMatrix
import org.lwjgl.opengl.GL11.glRotatef
import org.lwjgl.opengl.GL11.glTranslatef

internal class ChestView(saved: ChestSnapshot) :
    InteractableObject(
        Vector3f(saved.x, saved.y, saved.z),
        WorldCollision.CHEST.width,
        WorldCollision.CHEST.height,
        WorldCollision.CHEST.depth,
        WorldCollision.CHEST.name,
    ) {
    val id = saved.id

    override fun draw(playerPos: Vector3f) {
        glPushMatrix()
        glTranslatef(position.x, position.y, position.z)
        ObjModels.draw(ObjModels.Asset.CHEST)
        glTranslatef(0f, 0.44f, -0.38f)
        if (interacted) glRotatef(-66f, 1f, 0f, 0f)
        ObjModels.draw(ObjModels.Asset.CHEST_LID)
        glPopMatrix()
    }
}
