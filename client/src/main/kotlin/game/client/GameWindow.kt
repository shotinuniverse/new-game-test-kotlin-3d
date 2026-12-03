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
    private val entities = mutableListOf<CombatEntity>()
    private var displayMessage: String? = null
    private var messageTimer = 0f
    private var isCrouching = false
    private var lastServerSnapshot: game.shared.WorldSnapshot? = null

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

            // Спавн тестовых крипов
            spawnCreeps()

            var previous = glfwGetTime()
            glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_DISABLED)

            // Флаг атаки — устанавливается callback'ами, проверяется в main loop
            var attackPressed = false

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
                        GLFW_KEY_Q -> {
                            attackPressed = true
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

            glfwSetMouseButtonCallback(window) { _, button, action, _ ->
                if (button == GLFW_MOUSE_BUTTON_RIGHT && action == GLFW_PRESS) {
                    attackPressed = true
                }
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

                // Обновление состояния смерти/возрождения
                player.updateRespawn(dt)

                // Атака
                if (attackPressed && !player.isDead) {
                    attackPressed = false
                    val hits = player.attack(entities)
                    hits.forEach { (entity, damage) ->
                        entity.addDamageNumber(damage)
                    }
                    link?.attack()
                }

                // Если игрок жив — обычная физика
                if (!player.isDead) {
                    player.update(dt, input, interactables)
                    link?.setPose(player.position.x, player.position.y, player.position.z, player.yaw)
                } else {
                    // Таймер возрождения — позиция не обновляется
                    messageTimer = player.respawnTimer
                    displayMessage = "Возрождение через ${player.respawnTimer.toInt()} сек..."
                }

                // Обновление крипов
                for (entity in entities) {
                    entity.update(dt, player.position)

                    // Крипы атакуют игрока
                    if (!player.isDead) {
                        val damage = entity.tryAttack(player)
                        if (damage > 0) {
                            player.hp -= damage
                            if (player.hp <= 0) {
                                player.hp = 0
                                player.isDead = true
                                player.respawnTimer = Player.RESPAWN_TIME
                            }
                        }
                    }
                }

                // Синхронизация состояния игрока с сервером
                if (link != null) {
                    val snap = link.snapshot
                    val self = snap.players.find { it.id == link.selfId }
                    if (self != null) {
                        player.hp = self.hp
                        player.maxHp = self.maxHp
                        player.gold = self.gold
                        player.xp = self.xp
                        player.level = self.level
                        player.isDead = self.isDead
                        player.respawnTimer = self.respawnTimer
                    }
                }

                // FPS в заголовке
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
                val cameraPos = Vector3f(camX, camY, camZ)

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
                            cameraPos,
                            Vector3f(player.position.x, player.eyeHeight(), player.position.z),
                            Vector3f(0f, 1f, 0f)
                        )
                        glLoadMatrixf(viewMatrix.get(matrix))

                        drawScene(cameraPos)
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

    private fun drawScene(cameraPos: Vector3f) {
        Chunk.drawAll()
        for (obj in interactables) obj.draw(player.position)
        for (entity in entities) entity.draw(cameraPos)
        player.draw(cameraPos)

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

        // === HP БАР (левый нижний угол) ===
        drawHealthBar(windowWidth.toFloat(), windowHeight.toFloat())

        // === Золото и опыт (правый верхний угол) ===
        if (!player.isDead) {
            drawText(windowWidth - 200, windowHeight - 40, 20, "Золото: ${player.gold}", 1f, 0.84f, 0f)
            drawText(windowWidth - 200, windowHeight - 65, 20, "Уровень: ${player.level}  Опыт: ${player.xp}", 0.5f, 0.8f, 1f)
        }

        // === HP текст над полоской ===
        if (!player.isDead) {
            val hpPercent = player.hp.toFloat() / player.maxHp
            val hpColor = when {
                hpPercent > 0.6f -> floatArrayOf(0.2f, 0.9f, 0.2f)
                hpPercent > 0.3f -> floatArrayOf(0.9f, 0.8f, 0.1f)
                else -> floatArrayOf(0.9f, 0.2f, 0.2f)
            }
            drawText(25, 75, 18, "${player.hp} / ${player.maxHp}", hpColor[0], hpColor[1], hpColor[2])
        }

        // === Сообщение о возрождении (по центру экрана) ===
        if (player.isDead) {
            drawCenteredText("ВЫ МЕРТВЫ", windowHeight / 2 - 40, 48, 0.8f, 0.1f, 0.1f)
            drawCenteredText("Возрождение через ${player.respawnTimer.toInt()} сек...", windowHeight / 2 + 10, 32, 1f, 0.3f, 0.3f)

            // Красная виньетка
            drawDeathOverlay()
        }

        if (displayMessage != null && !player.isDead) {
            drawCenteredText(displayMessage!!, windowHeight / 2, 48, 1f, 1f, 0.2f)
        }

        val nearby = player.getNearbyInteractable(interactables)
        if (nearby != null && displayMessage == null && !player.isDead) {
            val pulse = (kotlin.math.sin(glfwGetTime().toFloat() * 4f) * 0.3f + 0.7f)
            drawCenteredText("Нажмите E: ${nearby.name}", windowHeight - 80, 32, 1f, 1f, pulse)
        }

        // Индикатор атаки (круг вверху по центру)
        if (!player.isDead) {
            val cdY = windowHeight.toFloat() - 50f
            val cdX = windowWidth.toFloat() / 2f
            val cdRadius = 15f

            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
            glDisable(GL_DEPTH_TEST)

            // Фон круга (серый)
            glColor4f(0.3f, 0.3f, 0.3f, 0.7f)
            glBegin(GL_TRIANGLE_FAN)
            glVertex2f(cdX, cdY)
            for (i in 0..16) {
                val angle = i.toFloat() * 2f * kotlin.math.PI.toFloat() / 16f
                glVertex2f(cdX + kotlin.math.cos(angle) * cdRadius, cdY + kotlin.math.sin(angle) * cdRadius)
            }
            glEnd()

            // Перезарядка (жёлтый сектор)
            if (player.attackCooldown > 0f) {
                val cdPercent = player.attackCooldown / Player.ATTACK_COOLDOWN
                glColor4f(0.9f, 0.7f, 0.1f, 0.7f)
                glBegin(GL_TRIANGLE_FAN)
                glVertex2f(cdX, cdY)
                for (i in 0..16) {
                    val angle = -kotlin.math.PI.toFloat() / 2f + i.toFloat() * 2f * kotlin.math.PI.toFloat() / 16f * cdPercent
                    if (i.toFloat() * cdPercent <= 1f) {
                        glVertex2f(cdX + kotlin.math.cos(angle) * cdRadius, cdY + kotlin.math.sin(angle) * cdRadius)
                    }
                }
                glEnd()
            } else {
                // Готов к атаке — зелёный
                glColor4f(0.2f, 0.9f, 0.2f, 0.5f)
                glBegin(GL_TRIANGLE_FAN)
                glVertex2f(cdX, cdY)
                for (i in 0..16) {
                    val angle = i.toFloat() * 2f * kotlin.math.PI.toFloat() / 16f
                    glVertex2f(cdX + kotlin.math.cos(angle) * cdRadius, cdY + kotlin.math.sin(angle) * cdRadius)
                }
                glEnd()
            }

            // Анимация атаки (белая вспышка)
            val attackProgress = player.getAttackAnimProgress()
            if (attackProgress > 0f) {
                glColor4f(1f, 1f, 1f, 0.5f * (1f - attackProgress))
                glBegin(GL_TRIANGLE_FAN)
                glVertex2f(cdX, cdY)
                for (i in 0..16) {
                    val angle = i.toFloat() * 2f * kotlin.math.PI.toFloat() / 16f
                    glVertex2f(cdX + kotlin.math.cos(angle) * cdRadius, cdY + kotlin.math.sin(angle) * cdRadius)
                }
                glEnd()
            }

            // Текст
            glColor4f(1f, 1f, 1f, 0.9f)
            drawText((cdX - 50).toInt(), (cdY - 30).toInt(), 14, "Q или ПКМ — атака", 0.9f, 0.9f, 0.9f)

            glDisable(GL_BLEND)
            glEnable(GL_DEPTH_TEST)
        }

        val hudY = 100
        drawText(20, hudY, 20, "Позиция: ${player.position.x.toInt()}, ${player.position.y.toInt()}, ${player.position.z.toInt()}", 0.7f, 0.7f, 0.9f)
        drawText(20, hudY + 25, 20, "На земле: ${player.isOnGround()}", 0.7f, 0.7f, 0.9f)
        drawText(20, hudY + 50, 16, "WASD - движение | Shift - бег | Q/ПКМ - атака | C - присед | Пробел - прыжок | E - взаимодействие | Мышь - камера | Колёсико - высота", 0.5f, 0.5f, 0.7f)

        glEnable(GL_DEPTH_TEST)
        glMatrixMode(GL_PROJECTION); glPopMatrix()
        glMatrixMode(GL_MODELVIEW); glPopMatrix()
        glViewport(0, 0, windowWidth, windowHeight)
    }

    /** Отрисовка полоски здоровья в левом нижнем углу. */
    private fun drawHealthBar(windowWidth: Float, windowHeight: Float) {
        val barX = 20f
        val barY = windowHeight - 140f
        val barWidth = 250f
        val barHeight = 25f

        // Фон полоски
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDisable(GL_DEPTH_TEST)

        // Тёмная рамка
        glColor4f(0f, 0f, 0f, 0.7f)
        glBegin(GL_QUADS)
        glVertex2f(barX - 2, barY - 2)
        glVertex2f(barX + barWidth + 2, barY - 2)
        glVertex2f(barX + barWidth + 2, barY + barHeight + 2)
        glVertex2f(barX - 2, barY + barHeight + 2)
        glEnd()

        // Фон HP (красный)
        glColor4f(0.5f, 0.1f, 0.1f, 0.85f)
        glBegin(GL_QUADS)
        glVertex2f(barX, barY)
        glVertex2f(barX + barWidth, barY)
        glVertex2f(barX + barWidth, barY + barHeight)
        glVertex2f(barX, barY + barHeight)
        glEnd()

        // HP (зелёный/жёлтый/красный)
        val hpPercent = player.hp.toFloat() / player.maxHp
        val hpColor = when {
            hpPercent > 0.6f -> floatArrayOf(0.15f, 0.75f, 0.15f)
            hpPercent > 0.3f -> floatArrayOf(0.85f, 0.75f, 0.1f)
            else -> floatArrayOf(0.8f, 0.15f, 0.15f)
        }
        glColor4f(hpColor[0], hpColor[1], hpColor[2], 0.9f)
        glBegin(GL_QUADS)
        glVertex2f(barX, barY)
        glVertex2f(barX + barWidth * hpPercent, barY)
        glVertex2f(barX + barWidth * hpPercent, barY + barHeight)
        glVertex2f(barX, barY + barHeight)
        glEnd()

        // Блик сверху
        glColor4f(1f, 1f, 1f, 0.15f)
        glBegin(GL_QUADS)
        glVertex2f(barX, barY)
        glVertex2f(barX + barWidth, barY)
        glVertex2f(barX + barWidth, barY + barHeight * 0.3f)
        glVertex2f(barX, barY + barHeight * 0.3f)
        glEnd()

        // Текст "HP"
        glColor4f(1f, 1f, 1f, 1f)
        drawText((barX + 8).toInt(), (barY + 6).toInt(), 16, "HP", 1f, 1f, 1f)

        glDisable(GL_BLEND)
        glEnable(GL_DEPTH_TEST)
    }

    /** Красная виньетка при смерти. */
    private fun drawDeathOverlay() {
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDisable(GL_DEPTH_TEST)

        // Полупрозрачный красный слой
        val pulse = kotlin.math.sin(glfwGetTime().toFloat() * 2f) * 0.05f + 0.15f
        glColor4f(0.6f, 0.05f, 0.05f, pulse)
        glBegin(GL_QUADS)
        glVertex2f(0f, 0f)
        glVertex2f(960f, 0f)
        glVertex2f(960f, 640f)
        glVertex2f(0f, 640f)
        glEnd()

        glDisable(GL_BLEND)
        glEnable(GL_DEPTH_TEST)
    }

    private fun drawText(x: Int, y: Int, fontSize: Int, text: String, r: Float, g: Float, b: Float) {
        // Рисуем текст как прямоугольник-заглушку с цветом
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glColor4f(r, g, b, 0.9f)
        val w = text.length * fontSize * 0.55f
        val h = fontSize.toFloat()
        glBegin(GL_QUADS)
        glVertex2f(x.toFloat(), y.toFloat())
        glVertex2f(x.toFloat() + w, y.toFloat())
        glVertex2f(x.toFloat() + w, y.toFloat() + h)
        glVertex2f(x.toFloat(), y.toFloat() + h)
        glEnd()
        glDisable(GL_BLEND)
    }

    private fun drawCenteredText(text: String, y: Int, fontSize: Int, r: Float, g: Float, b: Float) {
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glColor4f(r, g, b, 0.9f)
        val w = text.length * fontSize * 0.55f
        val h = fontSize.toFloat()
        val x = (960 - w) / 2
        glBegin(GL_QUADS)
        glVertex2f(x, y.toFloat())
        glVertex2f(x + w, y.toFloat())
        glVertex2f(x + w, y.toFloat() + h)
        glVertex2f(x, y.toFloat() + h)
        glEnd()
        glDisable(GL_BLEND)
    }

    private fun spawnCreeps() {
        val creepPositions = listOf(
            Pair(5f, 0f), Pair(-5f, 0f),
        )
        for ((cx, cz) in creepPositions) {
            val entity = CombatEntity().apply {
                position.set(cx, 0f, cz)
                hp = 80
                maxHp = 80
            }
            entities.add(entity)
        }
    }
}
