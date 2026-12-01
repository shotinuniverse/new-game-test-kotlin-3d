package game.client

import org.joml.Vector3f

object ModelRenderer {

    const val BODY_WIDTH = 0.5f
    const val BODY_HEIGHT = 1.4f
    const val BODY_DEPTH = 0.3f

    fun totalHeight(): Float = BODY_HEIGHT

    /**
     * Возвращает bounding box в локальных координатах модели.
     */
    fun getBoundingBox(): CollisionBox {
        val halfW = BODY_WIDTH / 2f
        val halfD = BODY_DEPTH / 2f
        return CollisionBox(-halfW, halfW, 0f, BODY_HEIGHT, -halfD, halfD)
    }
}
