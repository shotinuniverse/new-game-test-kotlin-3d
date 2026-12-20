package game.client

import org.lwjgl.opengl.GL11.*

/** Walnut stock, dark barrel and brass furniture for the character's hand. */
internal object PistolModel {
    fun draw() {
        SceneGeometry.box(0f, -0.042f, 0.05f, 0.078f, 0.075f, 0.31f, 0x633923)
        glPushMatrix()
        glTranslatef(0f, -0.041f, -0.047f)
        glRotatef(-28f, 1f, 0f, 0f)
        SceneGeometry.box(0f, -0.145f, 0f, 0.08f, 0.15f, 0.077f, 0x754B32)
        SceneGeometry.box(0f, -0.15f, 0f, 0.088f, 0.018f, 0.083f, 0xB58951)
        glPopMatrix()
        SceneGeometry.box(0f, 0.021f, 0.12f, 0.056f, 0.044f, 0.32f, 0x676B70)
        SceneGeometry.box(0f, 0.034f, 0.281f, 0.026f, 0.018f, 0.002f, 0x181513)
        SceneGeometry.box(0.042f, -0.02f, 0f, 0.012f, 0.052f, 0.13f, 0xA97A46)
        SceneGeometry.box(0.047f, 0.025f, -0.047f, 0.025f, 0.068f, 0.032f, 0x646970)
        SceneGeometry.box(0f, -0.094f, 0.058f, 0.042f, 0.018f, 0.07f, 0xA1794A)
        glColor3f(1f, 1f, 1f)
    }
}
