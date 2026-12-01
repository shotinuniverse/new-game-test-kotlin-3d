package game.client

import org.joml.Vector3f

object ModelRenderer {

    private const val BODY_WIDTH = 0.8f
    private const val BODY_HEIGHT = 1.0f
    private const val BODY_DEPTH = 0.4f

    fun totalHeight(): Float = BODY_HEIGHT

    fun getBoundingBox(): CollisionBox {
        val halfW = BODY_WIDTH / 2f
        val halfD = BODY_DEPTH / 2f
        return CollisionBox(-halfW, 0f, -halfD, halfW, BODY_HEIGHT, halfD)
    }
}
