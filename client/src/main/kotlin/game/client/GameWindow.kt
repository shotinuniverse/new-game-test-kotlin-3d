package game.client

import org.joml.Matrix4f
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.system.MemoryStack
import kotlin.math.cos
import kotlin.math.sin

/** A small, independent rendering loop. All GLFW and OpenGL work stays on this thread. */
class GameWindow {
    fun run() {
        check(glfwInit()) { "Could not initialize GLFW" }
        var window = 0L
        try {
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 2)
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 1)
            window = glfwCreateWindow(960, 640, "Game - LWJGL", 0, 0)
            check(window != 0L) { "Could not create an OpenGL window" }
            glfwMakeContextCurrent(window)
            glfwSwapInterval(1)
            GL.createCapabilities()
            glEnable(GL_DEPTH_TEST)
            glClearColor(0.08f, 0.11f, 0.16f, 1f)

            var x = 0f
            var z = 5f
            var yaw = 0f
            var previous = glfwGetTime()
            while (!glfwWindowShouldClose(window)) {
                val now = glfwGetTime()
                val dt = (now - previous).toFloat().coerceAtMost(0.1f)
                previous = now
                if (glfwGetKey(window, GLFW_KEY_ESCAPE) == GLFW_PRESS) glfwSetWindowShouldClose(window, true)
                if (glfwGetKey(window, GLFW_KEY_LEFT) == GLFW_PRESS) yaw += 1.5f * dt
                if (glfwGetKey(window, GLFW_KEY_RIGHT) == GLFW_PRESS) yaw -= 1.5f * dt
                val forward = (if (glfwGetKey(window, GLFW_KEY_W) == GLFW_PRESS) 1 else 0) -
                    (if (glfwGetKey(window, GLFW_KEY_S) == GLFW_PRESS) 1 else 0)
                val sideways = (if (glfwGetKey(window, GLFW_KEY_D) == GLFW_PRESS) 1 else 0) -
                    (if (glfwGetKey(window, GLFW_KEY_A) == GLFW_PRESS) 1 else 0)
                x += (sin(yaw) * forward + cos(yaw) * sideways) * 3f * dt
                z += (-cos(yaw) * forward + sin(yaw) * sideways) * 3f * dt

                MemoryStack.stackPush().use { stack ->
                    val width = stack.mallocInt(1)
                    val height = stack.mallocInt(1)
                    glfwGetFramebufferSize(window, width, height)
                    if (width[0] > 0 && height[0] > 0) {
                        glViewport(0, 0, width[0], height[0])
                        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                        val matrix = stack.mallocFloat(16)
                        glMatrixMode(GL_PROJECTION)
                        glLoadMatrixf(Matrix4f().perspective(Math.toRadians(60.0).toFloat(),
                            width[0].toFloat() / height[0], 0.1f, 100f).get(matrix))
                        glMatrixMode(GL_MODELVIEW)
                        glLoadMatrixf(Matrix4f().rotateY(-yaw).translate(-x, -1.5f, -z).get(matrix))
                        drawScene()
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

    private fun drawScene() {
        // The floor provides a visual reference for the perspective and camera movement.
        glBegin(GL_QUADS)
        glColor3f(0.25f, 0.32f, 0.28f)
        glVertex3f(-8f, -1f, -8f); glVertex3f(-8f, -1f, 8f)
        glVertex3f(8f, -1f, 8f); glVertex3f(8f, -1f, -8f)
        glEnd()

        glBegin(GL_QUADS)
        face(0.9f, 0.3f, 0.25f, floatArrayOf(-1f,-1f,1f, 1f,-1f,1f, 1f,1f,1f, -1f,1f,1f))
        face(0.3f, 0.6f, 0.9f, floatArrayOf(1f,-1f,-1f, -1f,-1f,-1f, -1f,1f,-1f, 1f,1f,-1f))
        face(0.3f, 0.8f, 0.45f, floatArrayOf(-1f,-1f,-1f, -1f,-1f,1f, -1f,1f,1f, -1f,1f,-1f))
        face(0.9f, 0.7f, 0.25f, floatArrayOf(1f,-1f,1f, 1f,-1f,-1f, 1f,1f,-1f, 1f,1f,1f))
        face(0.7f, 0.4f, 0.9f, floatArrayOf(-1f,1f,1f, 1f,1f,1f, 1f,1f,-1f, -1f,1f,-1f))
        face(0.4f, 0.4f, 0.4f, floatArrayOf(-1f,-1f,-1f, 1f,-1f,-1f, 1f,-1f,1f, -1f,-1f,1f))
        glEnd()

        glBegin(GL_TRIANGLES)
        glColor3f(1f, 0.3f, 0.3f); glVertex3f(-3f, -0.8f, 0f)
        glColor3f(0.3f, 1f, 0.3f); glVertex3f(-1.5f, -0.8f, 0f)
        glColor3f(0.3f, 0.5f, 1f); glVertex3f(-2.25f, 0.8f, 0f)
        glEnd()
    }

    private fun face(r: Float, g: Float, b: Float, vertices: FloatArray) {
        glColor3f(r, g, b)
        for (i in vertices.indices step 3) glVertex3f(vertices[i], vertices[i + 1], vertices[i + 2])
    }
}
