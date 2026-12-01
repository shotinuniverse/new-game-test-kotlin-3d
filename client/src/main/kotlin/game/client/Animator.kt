package game.client

import org.lwjgl.opengl.GL11.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object Animator {

    sealed class State {
        data object IDLE : State()
        data object JUMP : State()
        data object CROUCH : State()
        data object CROUCH_WALK : State()
        data object WALK : State()
        data object SPRINT : State()
    }

    data class AnimationParams(
        val state: State,
        val time: Float,
        val speed: Float,
        val isCrouching: Boolean,
        val isJumping: Boolean,
    )

    fun drawAnimated(params: AnimationParams) {
        val (state, time, speed, isCrouching, isJumping) = params
        val cycleTime = (time * speed) % (2f * PI.toFloat())

        when (state) {
            is State.IDLE -> drawIdlePlayer(cycleTime)
            is State.JUMP -> drawJumpPlayer()
            is State.CROUCH -> drawCrouchPlayer()
            is State.CROUCH_WALK -> drawCrouchWalkPlayer(cycleTime)
            is State.WALK -> drawWalkPlayer(cycleTime)
            is State.SPRINT -> drawSprintPlayer(cycleTime)
        }
    }

    private fun drawIdlePlayer(time: Float) {
        val breathe = sin(time * 2f) * 0.02f
        glPushMatrix()
        glTranslatef(0f, breathe, 0f)
        drawCylinderBody()
        glPopMatrix()
    }

    private fun drawJumpPlayer() {
        drawCylinderBody()
    }

    private fun drawCrouchPlayer() {
        glPushMatrix()
        glScalef(1f, 0.6f, 1f)
        drawCylinderBody()
        glPopMatrix()
    }

    private fun drawCrouchWalkPlayer(time: Float) {
        glPushMatrix()
        glScalef(1f, 0.6f, 1f)
        drawCylinderBody()
        glPopMatrix()
    }

    private fun drawWalkPlayer(time: Float) {
        val legSwing = sin(time * 4f) * 0.3f
        drawCylinderBody()
        glPushMatrix()
        glTranslatef(0f, -0.5f, 0f)
        glRotatef(legSwing * 180f / PI.toFloat(), 1f, 0f, 0f)
        drawLeg()
        glPopMatrix()
        glPushMatrix()
        glTranslatef(0f, -0.5f, 0f)
        glRotatef(-legSwing * 180f / PI.toFloat(), 1f, 0f, 0f)
        drawLeg()
        glPopMatrix()
    }

    private fun drawSprintPlayer(time: Float) {
        val legSwing = sin(time * 8f) * 0.5f
        glPushMatrix()
        glRotatef(-20f, 1f, 0f, 0f)
        drawCylinderBody()
        glPopMatrix()
        glPushMatrix()
        glTranslatef(0f, -0.5f, 0f)
        glRotatef(legSwing * 180f / PI.toFloat(), 1f, 0f, 0f)
        drawLeg()
        glPopMatrix()
        glPushMatrix()
        glTranslatef(0f, -0.5f, 0f)
        glRotatef(-legSwing * 180f / PI.toFloat(), 1f, 0f, 0f)
        drawLeg()
        glPopMatrix()
    }

    private fun drawCylinderBody() {
        val slices = 12
        val height = 1.0f
        val radius = 0.4f

        // Body
        glBegin(GL_TRIANGLE_STRIP)
        for (i in 0..slices) {
            val angle = (i / slices.toFloat()) * 2f * PI.toFloat()
            val x = cos(angle) * radius
            val z = sin(angle) * radius
            glVertex3f(x, 0f, z)
            glVertex3f(x, height, z)
        }
        glEnd()

        // Bottom cap
        glBegin(GL_TRIANGLE_FAN)
        glVertex3f(0f, 0f, 0f)
        for (i in slices downTo 0) {
            val angle = (i / slices.toFloat()) * 2f * PI.toFloat()
            val x = cos(angle) * radius
            val z = sin(angle) * radius
            glVertex3f(x, 0f, z)
        }
        glEnd()

        // Top cap (head)
        glBegin(GL_TRIANGLE_FAN)
        glVertex3f(0f, height, 0f)
        for (i in 0..slices) {
            val angle = (i / slices.toFloat()) * 2f * PI.toFloat()
            val x = cos(angle) * radius
            val z = sin(angle) * radius
            glVertex3f(x, height, z)
        }
        glEnd()

        // Face
        glPushMatrix()
        glTranslatef(0f, height * 0.6f, -(radius + 0.01f))
        glColor3f(1f, 1f, 1f)
        glBegin(GL_QUADS)
        glVertex3f(-0.08f, -0.06f, 0f)
        glVertex3f(0.08f, -0.06f, 0f)
        glVertex3f(0.08f, 0.06f, 0f)
        glVertex3f(-0.08f, 0.06f, 0f)
        glEnd()

        glColor3f(0f, 0f, 0f)
        glBegin(GL_QUADS)
        glVertex3f(-0.04f, -0.02f, 0.001f)
        glVertex3f(0f, -0.02f, 0.001f)
        glVertex3f(0f, 0.02f, 0.001f)
        glVertex3f(-0.04f, 0.02f, 0.001f)
        glVertex3f(0.02f, -0.02f, 0.001f)
        glVertex3f(0.06f, -0.02f, 0.001f)
        glVertex3f(0.06f, 0.02f, 0.001f)
        glVertex3f(0.02f, 0.02f, 0.001f)
        glEnd()
        glPopMatrix()
    }

    private fun drawLeg() {
        val slices = 8
        val height = 0.5f
        val radius = 0.15f

        glBegin(GL_TRIANGLE_STRIP)
        for (i in 0..slices) {
            val angle = (i / slices.toFloat()) * 2f * PI.toFloat()
            val x = cos(angle) * radius
            val z = sin(angle) * radius
            glVertex3f(x, 0f, z)
            glVertex3f(x, height, z)
        }
        glEnd()
    }
}
