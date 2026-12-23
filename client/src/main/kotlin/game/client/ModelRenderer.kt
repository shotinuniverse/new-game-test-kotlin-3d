package game.client

import game.shared.WorldCollision
import org.joml.Vector3f

object ModelRenderer {

    const val BODY_WIDTH = WorldCollision.BODY_WIDTH
    const val BODY_HEIGHT = WorldCollision.BODY_HEIGHT
    const val BODY_DEPTH = WorldCollision.BODY_DEPTH

    fun totalHeight(): Float = BODY_HEIGHT

    /** Height of the re-proportioned skeletal figure, used for the eye-level follow camera. */
    fun visualHeight(): Float = 1.78f

    /**
     * Возвращает bounding box в локальных координатах модели.
     */
    fun getBoundingBox(): CollisionBox {
        val halfW = BODY_WIDTH / 2f
        val halfD = BODY_DEPTH / 2f
        return CollisionBox(-halfW, halfW, 0f, BODY_HEIGHT, -halfD, halfD)
    }
}
