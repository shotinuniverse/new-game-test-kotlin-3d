package game.client

import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.system.MemoryStack
import kotlin.math.cos
import kotlin.math.sin

class GameWindow(private val link: ServerLink?) {
    private val player = Player()
    private var input = PlayerInput()
    private val interactables = mutableListOf<InteractableObject>()
    private var displayMessage: String? = null
    private var messageTimer = 0f
    private var isCrouching = false

    fun run() {
        check(glfwInit()) { "Could not initialize GLFW" }
        var window = 0L
        try {
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 2)
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 1)
            val baseTitle = "Game - player ${link?.selfId ?: "offline"}"
            window = glfwCreateWindow(960, 640, baseTitle, 0, 0)
            check(window != 0L) { "Could not create an OpenGL window" }
            glfwMakeContextCurrent(window)
            glfwSwapInterval(1)
            GL.createCapabilities()
            glEnable(GL_DEPTH_TEST)
            glClearColor(0.08f, 0.11f, 0.16f, 1f)

            Chunk.createGround()

            interactables.add(
                InteractableObject(Vector3f(3f, 0f, -3f), 1.5f, 1.5f, 1.5f, "Тестовый куб")
            )
            interactables.add(
                InteractableObject(Vector3f(-4f, 1.5f, -5f), 1.0f, 1.0f, 1.0f, "Маленький куб")
            )
            interactables.add(
                InteractableObject(Vector3f(3f, 0.8f, 3f), 0.8f, 0.8f, 0.8f, "Платформа")
            )

            var previous = glfwGetTime()
            glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_DISABLED)

            glfwSetKeyCallback(window) { _, key, _, action, _ ->
                if (action == GLFW_PRESS || action == GLFW_REPEAT) {
                    when (key) {
                        GLFW_KEY_W -> input = input.copy(forward = true)
                        GLFW_KEY_S -> input = input.copy(backward = true)
                        GLFW_KEY_A -> input = input.copy(right = true)
                        GLFW_KEY_D -> input = input.copy(left = true)
                        GLFW_KEY_SPACE -> input = input.copy(jump = true)
                        GLFW_KEY_LEFT_SHIFT, GLFW_KEY_RIGHT_SHIFT -> input = input.copy(sprint = true)
                        GLFW_KEY_C -> {
                            isCrouching = true
                            player.isCrouching = true
                        }
                        GLFW_KEY_E -> {
                            val nearby = player.getNearbyInteractable(interactables)
                            if (nearby != null) {
                                nearby.interact()
                                displayMessage = "Взаимодействие с: ${nearby.name}"
                                messageTimer = 3f
                            }
                        }
                    }
                } else if (action == GLFW_RELEASE) {
                    when (key) {
                        GLFW_KEY_W -> input = input.copy(forward = false)
                        GLFW_KEY_S -> input = input.copy(backward = false)
                        GLFW_KEY_A -> input = input.copy(right = false)
                        GLFW_KEY_D -> input = input.copy(left = false)
                        GLFW_KEY_SPACE -> input = input.copy(jump = false)
                        GLFW_KEY_LEFT_SHIFT, GLFW_KEY_RIGHT_SHIFT -> input = input.copy(sprint = false)
                        GLFW_KEY_C -> {
                            isCrouching = false
                            player.isCrouching = false
                        }
                    }
                }
                if (key == GLFW_KEY_ESCAPE && action == GLFW_PRESS) {
                    glfwSetWindowShouldClose(window, true)
                }
                // Короткое нажатие прыжка запоминаем: если нажатие и отпускание пришли
                // между кадрами (низкий FPS), прыжок не теряется
                if (key == GLFW_KEY_SPACE && action == GLFW_PRESS) player.queueJump()
            }

            var prevMouseX: Float? = null
            glfwSetCursorPosCallback(window) { _, xpos, ypos ->
                val px = prevMouseX
                if (px != null) {
                    // Только горизонтальная мышь вращает камеру вокруг персонажа.
                    // Вертикальная игнорируется: это ММО-РПГ, наклона камеры мышью нет.
                    val dx = xpos.toFloat() - px
                    player.yaw += dx * 0.003f
                }
                prevMouseX = xpos.toFloat()
            }

            var cameraHeightOffset = 2.5f
            glfwSetScrollCallback(window) { _, _, yoffset ->
                cameraHeightOffset -= yoffset.toFloat() * 0.3f
                cameraHeightOffset = cameraHeightOffset.coerceIn(0.5f, 8f)
            }

            var fpsFrames = 0
            var fpsSeconds = 0f

            while (!glfwWindowShouldClose(window)) {
                val now = glfwGetTime()
                val frameSeconds = (now - previous).toFloat()
                val dt = frameSeconds.coerceAtMost(0.1f)
                previous = now

                // Положение своего персонажа считает локальная физика (коллизии, прыжок).
                // Раньше оно каждый кадр затиралось серверным снимком, а сервер про кубы
                // и высоту не знает — из-за этого проходили кубы и не работал прыжок.
                player.update(dt, input, interactables)
                link?.setPose(player.position.x, player.position.y, player.position.z, player.yaw)

                // FPS в заголовке: видно, тормозит сама игра или компьютер
                fpsFrames++
                fpsSeconds += frameSeconds
                if (fpsSeconds >= 0.5f) {
                    glfwSetWindowTitle(window, "$baseTitle | ${(fpsFrames / fpsSeconds).toInt()} FPS")
                    fpsFrames = 0
                    fpsSeconds = 0f
                }

                if (messageTimer > 0f) {
                    messageTimer -= dt
                    if (messageTimer <= 0f) displayMessage = null
                }

                // Камера как в ММО: вращение вокруг персонажа по yaw,
                // высота и положение — колёсиком мыши (cameraHeightOffset).
                val camX = player.position.x - sin(player.yaw) * 4f
                val camY = player.eyeHeight() + cameraHeightOffset
                val camZ = player.position.z + cos(player.yaw) * 4f

                MemoryStack.stackPush().use { stack ->
                    val width = stack.mallocInt(1)
                    val height = stack.mallocInt(1)
                    glfwGetFramebufferSize(window, width, height)
                    if (width[0] > 0 && height[0] > 0) {
                        glViewport(0, 0, width[0], height[0])
                        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)

                        val matrix = stack.mallocFloat(16)
                        glMatrixMode(GL_PROJECTION)
                        glLoadMatrixf(
                            Matrix4f().perspective(65f, width[0].toFloat() / height[0], 0.1f, 200f).get(matrix)
                        )

                        glMatrixMode(GL_MODELVIEW)
                        val viewMatrix = Matrix4f()
                        viewMatrix.lookAt(
                            Vector3f(camX, camY, camZ),
                            Vector3f(player.position.x, player.eyeHeight(), player.position.z),
                            Vector3f(0f, 1f, 0f)
                        )
                        glLoadMatrixf(viewMatrix.get(matrix))

                        drawScene()
                        glfwSwapBuffers(window)
                    }
                }

                val w = MemoryStack.stackPush().use { stack ->
                    val w = stack.mallocInt(1)
                    val h = stack.mallocInt(1)
                    glfwGetFramebufferSize(window, w, h)
                    if (w[0] > 0 && h[0] > 0) Triple(w[0], h[0], true) else null
                }
                if (w != null) drawUI(w.first, w.second)

                glfwPollEvents()
            }
        } finally {
            if (window != 0L) glfwDestroyWindow(window)
            glfwTerminate()
        }
    }

    private fun drawScene() {
        Chunk.drawAll()
        for (obj in interactables) obj.draw(player.position)
        player.draw()

        glBegin(GL_LINES)
        glColor3f(1f, 1f, 0f)
        val lookX = player.position.x + sin(player.yaw) * 2f
        val lookZ = player.position.z - cos(player.yaw) * 2f
        glVertex3f(player.position.x, player.eyeHeight(), player.position.z)
        glVertex3f(lookX, player.eyeHeight(), lookZ)
        glEnd()
    }

    private fun drawUI(windowWidth: Int, windowHeight: Int) {
        glMatrixMode(GL_PROJECTION)
        glPushMatrix(); glLoadIdentity()
        glMatrixMode(GL_MODELVIEW)
        glPushMatrix(); glLoadIdentity()
        glDisable(GL_DEPTH_TEST)

        if (displayMessage != null) {
            drawCenteredText(displayMessage!!, windowHeight / 2, 48, 1f, 1f, 0.2f)
        }

        val nearby = player.getNearbyInteractable(interactables)
        if (nearby != null && displayMessage == null) {
            val pulse = (kotlin.math.sin(glfwGetTime().toFloat() * 4f) * 0.3f + 0.7f)
            drawCenteredText("Нажмите E: ${nearby.name}", windowHeight - 80, 32, 1f, 1f, pulse)
        }

        val hudY = 30
        drawText(20, hudY, 20, "Позиция: ${player.position.x.toInt()}, ${player.position.y.toInt()}, ${player.position.z.toInt()}", 0.7f, 0.7f, 0.9f)
        drawText(20, hudY + 25, 20, "На земле: ${player.isOnGround()}", 0.7f, 0.7f, 0.9f)
        drawText(20, hudY + 50, 16, "WASD - движение | Shift - бег | Ctrl - присед | Пробел - прыжок | E - взаимодействие | Мышь - камера | Колёсико - высота", 0.5f, 0.5f, 0.7f)

        glEnable(GL_DEPTH_TEST)
        glMatrixMode(GL_PROJECTION); glPopMatrix()
        glMatrixMode(GL_MODELVIEW); glPopMatrix()
        glViewport(0, 0, windowWidth, windowHeight)
    }

    private fun drawText(x: Int, y: Int, fontSize: Int, text: String, r: Float, g: Float, b: Float) {}
    private fun drawCenteredText(text: String, y: Int, fontSize: Int, r: Float, g: Float, b: Float) {}
}
