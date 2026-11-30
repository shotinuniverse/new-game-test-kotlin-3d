package game.client

import org.joml.Matrix4f
import org.lwjgl.glfw.GLFW.GLFW_CONTEXT_VERSION_MAJOR
import org.lwjgl.glfw.GLFW.GLFW_CONTEXT_VERSION_MINOR
import org.lwjgl.glfw.GLFW.GLFW_KEY_A
import org.lwjgl.glfw.GLFW.GLFW_KEY_D
import org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE
import org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT
import org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT
import org.lwjgl.glfw.GLFW.GLFW_KEY_S
import org.lwjgl.glfw.GLFW.GLFW_KEY_W
import org.lwjgl.glfw.GLFW.GLFW_PRESS
import org.lwjgl.glfw.GLFW.glfwCreateWindow
import org.lwjgl.glfw.GLFW.glfwDestroyWindow
import org.lwjgl.glfw.GLFW.glfwGetFramebufferSize
import org.lwjgl.glfw.GLFW.glfwGetKey
import org.lwjgl.glfw.GLFW.glfwInit
import org.lwjgl.glfw.GLFW.glfwMakeContextCurrent
import org.lwjgl.glfw.GLFW.glfwPollEvents
import org.lwjgl.glfw.GLFW.glfwSetWindowShouldClose
import org.lwjgl.glfw.GLFW.glfwSwapBuffers
import org.lwjgl.glfw.GLFW.glfwSwapInterval
import org.lwjgl.glfw.GLFW.glfwTerminate
import org.lwjgl.glfw.GLFW.glfwWindowHint
import org.lwjgl.glfw.GLFW.glfwWindowShouldClose
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT
import org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT
import org.lwjgl.opengl.GL11.GL_DEPTH_TEST
import org.lwjgl.opengl.GL11.GL_MODELVIEW
import org.lwjgl.opengl.GL11.GL_PROJECTION
import org.lwjgl.opengl.GL11.GL_QUADS
import org.lwjgl.opengl.GL11.GL_TRIANGLES
import org.lwjgl.opengl.GL11.glBegin
import org.lwjgl.opengl.GL11.glClear
import org.lwjgl.opengl.GL11.glClearColor
import org.lwjgl.opengl.GL11.glColor3f
import org.lwjgl.opengl.GL11.glEnable
import org.lwjgl.opengl.GL11.glEnd
import org.lwjgl.opengl.GL11.glLoadMatrixf
import org.lwjgl.opengl.GL11.glMatrixMode
import org.lwjgl.opengl.GL11.glPopMatrix
import org.lwjgl.opengl.GL11.glPushMatrix
import org.lwjgl.opengl.GL11.glRotatef
import org.lwjgl.opengl.GL11.glTranslatef
import org.lwjgl.opengl.GL11.glVertex3f
import org.lwjgl.opengl.GL11.glViewport
import org.lwjgl.system.MemoryStack
import kotlin.math.cos
import kotlin.math.sin

/** Rendering loop. GLFW and OpenGL stay on this thread; player positions come from [ServerLink.snapshot]. */
class GameWindow(private val link: ServerLink) {
    fun run() {
        check(glfwInit()) { "Could not initialize GLFW" }
        var window = 0L
        try {
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 2)
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 1)
            window = glfwCreateWindow(960, 640, "Game - player ${link.selfId}", 0, 0)
            check(window != 0L) { "Could not create an OpenGL window" }
            glfwMakeContextCurrent(window)
            glfwSwapInterval(1)
            GL.createCapabilities()
            glEnable(GL_DEPTH_TEST)
            glClearColor(0.08f, 0.11f, 0.16f, 1f)

            while (!glfwWindowShouldClose(window)) {
                if (glfwGetKey(window, GLFW_KEY_ESCAPE) == GLFW_PRESS) glfwSetWindowShouldClose(window, true)
                val forward = key(window, GLFW_KEY_W) - key(window, GLFW_KEY_S)
                val strafe = key(window, GLFW_KEY_D) - key(window, GLFW_KEY_A)
                val turn = key(window, GLFW_KEY_LEFT) - key(window, GLFW_KEY_RIGHT)
                link.setIntent(forward, strafe, turn)

                val frame = link.snapshot
                val self = frame.players.find { it.id == frame.selfId }
                MemoryStack.stackPush().use { stack ->
                    val width = stack.mallocInt(1)
                    val height = stack.mallocInt(1)
                    glfwGetFramebufferSize(window, width, height)
                    if (width[0] > 0 && height[0] > 0 && self != null) {
                        glViewport(0, 0, width[0], height[0])
                        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                        val matrix = stack.mallocFloat(16)
                        glMatrixMode(GL_PROJECTION)
                        glLoadMatrixf(
                            Matrix4f().perspective(
                                Math.toRadians(60.0).toFloat(),
                                width[0].toFloat() / height[0],
                                0.1f,
                                100f,
                            ).get(matrix),
                        )
                        glMatrixMode(GL_MODELVIEW)
                        val camX = self.x - sin(self.yaw) * 6f
                        val camZ = self.z + cos(self.yaw) * 6f
                        glLoadMatrixf(
                            Matrix4f()
                                .rotateY(-self.yaw)
                                .translate(-camX, -2.2f, -camZ)
                                .get(matrix),
                        )
                        drawRoom()
                        drawPlayers(frame.players)
                        glfwSwapBuffers(window)
                    }
                }
                glfwPollEvents()
            }
        } finally {
            if (window != 0L) glfwDestroyWindow(window)
            glfwTerminate()
        }
    }

    private fun drawRoom() {
        glBegin(GL_QUADS)
        glColor3f(0.25f, 0.32f, 0.28f)
        glVertex3f(-8f, -1f, -8f)
        glVertex3f(-8f, -1f, 8f)
        glVertex3f(8f, -1f, 8f)
        glVertex3f(8f, -1f, -8f)
        glEnd()

        glBegin(GL_TRIANGLES)
        glColor3f(1f, 0.3f, 0.3f)
        glVertex3f(-3f, -0.8f, 0f)
        glColor3f(0.3f, 1f, 0.3f)
        glVertex3f(-1.5f, -0.8f, 0f)
        glColor3f(0.3f, 0.5f, 1f)
        glVertex3f(-2.25f, 0.8f, 0f)
        glEnd()
    }

    private fun drawPlayers(players: List<game.shared.PlayerSnapshot>) {
        for (player in players) {
            val color = PLAYER_COLORS[((player.id - 1).mod(PLAYER_COLORS.size))]
            glPushMatrix()
            glTranslatef(player.x, 0f, player.z)
            glRotatef(Math.toDegrees(player.yaw.toDouble()).toFloat(), 0f, 1f, 0f)
            drawCube(color[0], color[1], color[2])
            glPopMatrix()
        }
    }

    private fun drawCube(r: Float, g: Float, b: Float) {
        glBegin(GL_QUADS)
        face(r, g, b, 1f, floatArrayOf(-1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f, 1f, -1f, 1f, 1f))
        face(r, g, b, 0.55f, floatArrayOf(1f, -1f, -1f, -1f, -1f, -1f, -1f, 1f, -1f, 1f, 1f, -1f))
        face(r, g, b, 0.7f, floatArrayOf(-1f, -1f, -1f, -1f, -1f, 1f, -1f, 1f, 1f, -1f, 1f, -1f))
        face(r, g, b, 0.85f, floatArrayOf(1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f))
        face(r, g, b, 1.05f, floatArrayOf(-1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, -1f, -1f, 1f, -1f))
        face(r, g, b, 0.4f, floatArrayOf(-1f, -1f, -1f, 1f, -1f, -1f, 1f, -1f, 1f, -1f, -1f, 1f))
        glEnd()
    }

    private fun face(r: Float, g: Float, b: Float, shade: Float, vertices: FloatArray) {
        glColor3f((r * shade).coerceAtMost(1f), (g * shade).coerceAtMost(1f), (b * shade).coerceAtMost(1f))
        for (i in vertices.indices step 3) glVertex3f(vertices[i], vertices[i + 1], vertices[i + 2])
    }

    private fun key(window: Long, code: Int): Int = if (glfwGetKey(window, code) == GLFW_PRESS) 1 else 0

    private companion object {
        val PLAYER_COLORS = arrayOf(
            floatArrayOf(0.90f, 0.32f, 0.28f),
            floatArrayOf(0.30f, 0.58f, 0.90f),
            floatArrayOf(0.35f, 0.78f, 0.42f),
            floatArrayOf(0.92f, 0.72f, 0.28f),
            floatArrayOf(0.66f, 0.42f, 0.86f),
            floatArrayOf(0.85f, 0.45f, 0.55f),
        )
    }
}
