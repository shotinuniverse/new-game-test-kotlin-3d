package game.client

import game.shared.ChestSnapshot
import game.shared.GameItems
import game.shared.GameProtocol
import game.shared.Leveling
import game.shared.ShopEntry
import game.shared.WorldCollision
import game.shared.WorldSnapshot
import game.shared.WorldRules
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.system.MemoryStack
import kotlin.math.cos
import kotlin.math.sin

class GameWindow(private val link: ServerLink?) {
    private companion object {
        const val OFFLINE_NOTICE = "Без сервера: прогресс не сохраняется"
        const val OFFLINE_NOTICE_SECONDS = 8f
    }

    private val player = Player()
    private var input = PlayerInput()
    private val interactables = mutableListOf<InteractableObject>()
    private val entities = mutableListOf<CombatEntity>()
    private var displayMessage: String? = null
    private var messageTimer = 0f
    private var isCrouching = false
    private var lastServerSnapshot: WorldSnapshot? = null
    private val remotePlayers = mutableMapOf<Long, Player>()
    private val serverCreeps = mutableMapOf<Long, CombatEntity>()
    private val serverChests = mutableMapOf<Long, ChestView>()

    private class ChestView(saved: ChestSnapshot) :
        InteractableObject(
            Vector3f(saved.x, saved.y, saved.z),
            WorldCollision.CHEST.width,
            WorldCollision.CHEST.height,
            WorldCollision.CHEST.depth,
            WorldCollision.CHEST.name,
        ) {
        val id = saved.id

        override fun draw(playerPos: Vector3f) {
            super.draw(playerPos)
            glPushMatrix()
            glTranslatef(position.x, position.y, position.z)
            glBegin(GL_QUADS)
            glColor3f(0.96f, 0.74f, 0.25f)
            val front = depth / 2f + 0.01f
            if (!interacted) {
                glVertex3f(-0.10f, height - 0.23f, front)
                glVertex3f(0.10f, height - 0.23f, front)
                glVertex3f(0.10f, height - 0.04f, front)
                glVertex3f(-0.10f, height - 0.04f, front)
            } else {
                // Поднятая крышка за корпусом сундука.
                glColor3f(0.52f, 0.26f, 0.09f)
                val back = -depth / 2f
                glVertex3f(-width / 2f, height, back)
                glVertex3f(width / 2f, height, back)
                glVertex3f(width / 2f, height + 0.55f, back - 0.18f)
                glVertex3f(-width / 2f, height + 0.55f, back - 0.18f)
            }
            glEnd()
            glPopMatrix()
        }
    }

    // Лавка и монеты в одиночной игре
    private val merchant = Merchant()
    private val goldDrops = mutableListOf<GoldDrop>()
    private var windowHandle = 0L
    private var isFullscreen = true
    private val overlayMenu = OverlayMenu(
        onClose = { isOverlayOpen = false },
        onSettings = { overlayMenuMode = OverlayMenu.Mode.SETTINGS },
        onExit = { glfwSetWindowShouldClose(windowHandle, true) },
        onToggleFullscreen = { toggleFullscreen() },
    )
    private var overlayMenuMode = OverlayMenu.Mode.MAIN
    private var isOverlayOpen = false

    // Интерфейс: открытая панель и контекстное меню по правой кнопке
    private enum class UiMode { NONE, SHOP, INVENTORY }
    private var uiMode = UiMode.NONE
    private var cursorX = 0f
    private var cursorY = 0f

    private class UiRect(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val action: () -> Unit) {
        fun contains(x: Float, y: Float) = x in x1..x2 && y in y1..y2
    }
    private val uiRects = mutableListOf<UiRect>()
    // Строки инвентаря, чтобы ПКМ нашёл предмет под курсором
    private val inventoryRows = mutableListOf<Pair<UiRect, Long>>()
    private class Menu(val invId: Long, val x: Float, val y: Float)
    private var menu: Menu? = null

    fun run() {
        check(glfwInit()) { "Could not initialize GLFW" }
        var window = 0L
        try {
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 2)
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 1)
            val baseTitle = "Game - player ${link?.selfId ?: "offline"}"
            val monitor = if (isFullscreen) glfwGetPrimaryMonitor() else 0L
            val windowWidth = if (monitor != 0L) {
                val vidMode = glfwGetVideoMode(monitor)
                check(vidMode != null) { "Could not get video mode" }
                vidMode.width()
            } else 960
            val windowHeight = if (monitor != 0L) {
                val vidMode = glfwGetVideoMode(monitor)
                check(vidMode != null) { "Could not get video mode" }
                vidMode.height()
            } else 640
            window = if (monitor != 0L) {
                glfwCreateWindow(windowWidth, windowHeight, baseTitle, monitor, 0)
            } else {
                glfwCreateWindow(windowWidth, windowHeight, baseTitle, 0, 0)
            }
            check(window != 0L) { "Could not create an OpenGL window" }
            windowHandle = window
            glfwMakeContextCurrent(window)
            glfwSwapInterval(1)
            GL.createCapabilities()
            Ui.init()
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

            if (link == null) {
                spawnCreeps()
                // Без сервера прогресс не сохраняется — игрок должен узнать это сразу, а не по заголовку
                displayMessage = OFFLINE_NOTICE
                messageTimer = OFFLINE_NOTICE_SECONDS
            } else {
                applySnapshot(link.snapshot)
            }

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
                        GLFW_KEY_E -> when {
                            action != GLFW_PRESS -> Unit
                            // Открытая панель закрывается той же клавишей, что и открывалась
                            uiMode != UiMode.NONE -> closeUi()
                            player.isDead -> Unit
                            GameItems.isNearMerchant(player.position.x, player.position.z) -> openUi(UiMode.SHOP)
                            link != null -> nearbyChest()?.let { link.interact(it.id, player.respawnCount) }
                            else -> {
                                val nearby = player.getNearbyInteractable(interactables)
                                if (nearby != null) {
                                    nearby.interact()
                                    displayMessage = "Взаимодействие с: ${nearby.name}"
                                    messageTimer = 3f
                                }
                            }
                        }
                        GLFW_KEY_I -> when {
                            uiMode == UiMode.INVENTORY -> closeUi()
                            uiMode == UiMode.NONE -> openUi(UiMode.INVENTORY)
                        }
                        GLFW_KEY_Q -> if (uiMode == UiMode.NONE) attackPressed = true
                        in GLFW_KEY_1..GLFW_KEY_4 -> if (uiMode == UiMode.SHOP) buyByIndex(key - GLFW_KEY_1)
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
                    if (uiMode != UiMode.NONE) {
                        // Esc сначала закрывает панель и только при повторном нажатии — игру
                        closeUi()
                    } else {
                        glfwSetWindowShouldClose(window, true)
                    }
                }
                // Короткое нажатие прыжка запоминаем: если нажатие и отпускание пришли
                // между кадрами (низкий FPS), прыжок не теряется
                if (key == GLFW_KEY_SPACE && action == GLFW_PRESS) player.queueJump()
            }

            var prevMouseX: Float? = null
            glfwSetCursorPosCallback(window) { _, xpos, ypos ->
                cursorX = xpos.toFloat()
                cursorY = ypos.toFloat()
                val px = prevMouseX
                if (px != null && uiMode == UiMode.NONE) {
                    // Мышь вращает камеру только без панели: в интерфейсе курсор свободный.
                    // Вертикальная игнорируется: это ММО-РПГ, наклона камеры мышью нет.
                    val dx = xpos.toFloat() - px
                    player.yaw += dx * 0.003f
                }
                prevMouseX = xpos.toFloat()
            }

            glfwSetMouseButtonCallback(window) { _, button, action, _ ->
                if (action == GLFW_PRESS) {
                    when {
                        uiMode != UiMode.NONE && button == GLFW_MOUSE_BUTTON_LEFT -> handleUiClick()
                        uiMode == UiMode.INVENTORY && button == GLFW_MOUSE_BUTTON_RIGHT -> openMenuAtCursor()
                        uiMode == UiMode.NONE && button == GLFW_MOUSE_BUTTON_RIGHT -> attackPressed = true
                    }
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

                if (link == null) {
                    player.updateRespawn(dt)
                } else {
                    applySnapshot(link.snapshot)
                    link.pollNotice()?.let { note ->
                        displayMessage = note
                        messageTimer = 2f
                    }
                    player.updateAnimations(dt)
                    serverCreeps.values.forEach { it.updateVisuals(dt) }
                }

                if (attackPressed) {
                    attackPressed = false
                    if (!player.isDead && uiMode == UiMode.NONE) {
                        if (link == null) attackOffline()
                        else if (player.swingSword()) link.attack(player.respawnCount)
                    }
                }

                if (!player.isDead && uiMode == UiMode.NONE) {
                    val solids = interactables + merchant + serverChests.values
                    player.update(dt, input, solids)
                    link?.setPose(
                        player.position.x, player.position.y, player.position.z, player.yaw, player.respawnCount,
                    )
                }

                if (link == null) updateOfflineCombat(dt)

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
                        // Интерфейс рисуется до обмена буферов: после него кадр уже показан,
                        // и нарисованным там управлять нечем
                        drawUI(width[0], height[0])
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

    private fun attackOffline() {
        for ((entity, damage) in player.attack(entities)) {
            entity.addDamageNumber(damage)
            if (entity.isDead) goldDrops += GoldDrop(entity.position, CombatEntity.GOLD_REWARD)
        }
    }

    private fun updateOfflineCombat(dt: Float) {
        for (entity in entities) {
            entity.update(dt, player.position)
            if (player.isDead) continue
            val damage = entity.tryAttack(player)
            if (damage > 0) {
                player.takeDamage(damage)
                if (player.hp == 0) {
                    player.isDead = true
                    player.respawnTimer = Player.RESPAWN_TIME
                }
            }
        }
        player.pickUpGold(goldDrops)
    }

    private fun applySnapshot(frame: WorldSnapshot) {
        if (frame === lastServerSnapshot) return
        for (saved in frame.players) {
            if (saved.id == frame.selfId) {
                if (lastServerSnapshot == null) player.adopt(saved) else player.applyServerState(saved)
                if (player.isDead && uiMode != UiMode.NONE) closeUi()
            } else {
                remotePlayers.getOrPut(saved.id, ::Player).adopt(saved)
            }
        }
        remotePlayers.keys.retainAll(frame.players.map { it.id }.toSet())

        val creeps = frame.entities.filter { it.type == WorldRules.CREEP_TYPE }
        for (saved in creeps) serverCreeps.getOrPut(saved.id, ::CombatEntity).applyServerState(saved)
        serverCreeps.keys.retainAll(creeps.map { it.id }.toSet())

        for (saved in frame.chests) {
            val chest = serverChests.getOrPut(saved.id) { ChestView(saved) }
            if (saved.isOpen && !chest.interacted) chest.interact()
        }
        serverChests.keys.retainAll(frame.chests.map { it.id }.toSet())
        lastServerSnapshot = frame
    }

    private fun nearbyChest(): ChestView? {
        val range = WorldRules.INTERACTION_RANGE
        return serverChests.values.firstOrNull { chest ->
            WorldRules.distanceSquared(
                player.position.x - chest.position.x,
                player.position.y - chest.position.y,
                player.position.z - chest.position.z,
            ) <= range * range
        }
    }

    private fun drawScene(cameraPos: Vector3f) {
        Chunk.drawAll()
        for (obj in interactables) obj.draw(player.position)
        for (chest in serverChests.values) chest.draw(player.position)
        merchant.draw(player.position)
        val time = glfwGetTime().toFloat()
        for (drop in goldDrops) drop.draw(time)
        for (entity in entities) entity.draw(cameraPos)
        for (entity in serverCreeps.values) entity.draw(cameraPos)
        player.draw(cameraPos)
        for (remote in remotePlayers.values) remote.draw(cameraPos)

        glBegin(GL_LINES)
        glColor3f(1f, 1f, 0f)
        val lookX = player.position.x + sin(player.yaw) * 2f
        val lookZ = player.position.z - cos(player.yaw) * 2f
        glVertex3f(player.position.x, player.eyeHeight(), player.position.z)
        glVertex3f(lookX, player.eyeHeight(), lookZ)
        glEnd()
    }

    private fun drawUI(windowWidth: Int, windowHeight: Int) {
        // Пункты интерфейса собираются заново каждый кадр; между кадрами по ним ловятся клики
        uiRects.clear()
        inventoryRows.clear()

        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDisable(GL_DEPTH_TEST)
        // Ортопроекция в экранных пикселях, y растёт вниз — как у мыши
        glMatrixMode(GL_PROJECTION)
        glPushMatrix(); glLoadIdentity()
        glOrtho(0.0, windowWidth.toDouble(), windowHeight.toDouble(), 0.0, -1.0, 1.0)
        glMatrixMode(GL_MODELVIEW)
        glPushMatrix(); glLoadIdentity()

        val w = windowWidth.toFloat()
        val h = windowHeight.toFloat()

        drawHealthBar(h)

        // Золото, уровень и опыт (правый верхний угол)
        if (!player.isDead) {
            Ui.text("Золото: ${player.gold}", w - 210f, 20f, 20f, 1f, 0.84f, 0f)
            Ui.text("Уровень: ${player.level}  Опыт: ${player.xp}", w - 210f, 50f, 15f, 0.6f, 0.8f, 1f)
        }

        // Сообщение о возрождении (по центру экрана)
        if (player.isDead) {
            drawDeathOverlay(w, h)
            uiCentered(w, "ВЫ МЕРТВЫ", h / 2f - 60f, 44f, 0.85f, 0.12f, 0.12f)
            uiCentered(w, "Возрождение через ${player.respawnTimer.toInt()} сек...", h / 2f + 4f, 22f, 1f, 0.45f, 0.45f)
        }

        if (displayMessage != null && !player.isDead) {
            uiCentered(w, displayMessage!!, h / 2f + 60f, 22f, 1f, 1f, 0.3f)
        }

        // Подсказки о том, что можно сделать рядом
        val pulse = kotlin.math.sin(glfwGetTime().toFloat() * 4f) * 0.3f + 0.7f
        if (uiMode == UiMode.NONE && !player.isDead) {
            if (GameItems.isNearMerchant(player.position.x, player.position.z)) {
                uiCentered(w, "E: торговать", h - 110f, 20f, 1f, 0.9f, 0.2f, pulse)
            } else if (link != null) {
                nearbyChest()?.let { chest ->
                    val label = if (chest.interacted) "Сундук открыт" else "E: открыть сундук"
                    uiCentered(w, label, h - 110f, 18f, 1f, 1f, 0.3f, pulse)
                }
            } else {
                val nearby = player.getNearbyInteractable(interactables)
                if (nearby != null && displayMessage == null) {
                    uiCentered(w, "Нажмите E: ${nearby.name}", h - 110f, 18f, 1f, 1f, pulse)
                }
            }
        }

        // Индикатор атаки (круг вверху по центру)
        if (!player.isDead) {
            val cdY = 50f
            val cdX = w / 2f
            val cdRadius = 15f

            // Фон круга (серый)
            Ui.rect(cdX - cdRadius, cdY - cdRadius, cdRadius * 2f, cdRadius * 2f, 0.3f, 0.3f, 0.3f, 0.7f)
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
        }

        // Подсказка управления
        Ui.text(
            "WASD: движение   Мышь: камера   Пробел: прыжок   Shift: бег   Q/ПКМ: атака   E: взаимодействие   I: инвентарь",
            12f, h - 24f, 14f, 0.7f, 0.7f, 0.85f,
        )

        // Панели интерфейса поверх подсказок
        when (uiMode) {
            UiMode.SHOP -> drawShop()
            UiMode.INVENTORY -> drawInventory()
            UiMode.NONE -> {}
        }
        drawContextMenu()

        glEnable(GL_DEPTH_TEST)
        glMatrixMode(GL_PROJECTION); glPopMatrix()
        glMatrixMode(GL_MODELVIEW); glPopMatrix()
    }

    /** Полоска здоровья в левом нижнем углу. */
    private fun drawHealthBar(windowHeight: Float) {
        val barX = 20f
        val barY = windowHeight - 60f
        val barWidth = 250f
        val barHeight = 22f

        // Тёмная рамка
        Ui.rect(barX - 2, barY - 2, barWidth + 4, barHeight + 4, 0f, 0f, 0f, 0.7f)

        // Фон HP (красный)
        Ui.rect(barX, barY, barWidth, barHeight, 0.5f, 0.1f, 0.1f, 0.85f)

        // HP (зелёный/жёлтый/красный)
        val hpPercent = player.hp.toFloat() / player.maxHp
        val (hpR, hpG, hpB) = when {
            hpPercent > 0.6f -> Triple(0.15f, 0.75f, 0.15f)
            hpPercent > 0.3f -> Triple(0.85f, 0.75f, 0.1f)
            else -> Triple(0.8f, 0.15f, 0.15f)
        }
        Ui.rect(barX, barY, barWidth * hpPercent, barHeight, hpR, hpG, hpB, 0.9f)

        // Значение здоровья прямо на полоске
        Ui.text("${player.hp} / ${player.maxHp}", barX + 10, barY + 4, 15f, 1f, 1f, 1f)
    }

    /** Красная виньетка при смерти. */
    private fun drawDeathOverlay(w: Float, h: Float) {
        // Полупрозрачный красный слой
        val pulse = kotlin.math.sin(glfwGetTime().toFloat() * 2f) * 0.05f + 0.15f
        Ui.rect(0f, 0f, w, h, 0.6f, 0.05f, 0.05f, pulse)
    }

    /** Строка по центру экрана. */
    private fun uiCentered(w: Float, text: String, y: Float, px: Float, r: Float, g: Float, b: Float, alpha: Float = 1f) {
        Ui.text(text, w / 2f - Ui.textWidth(text, px) / 2f, y, px, r, g, b, alpha)
    }

    // === Лавка и инвентарь ===

    /** Показывает панель: курсор становится обычным, камера и физика замирают. */
    private fun openUi(mode: UiMode) {
        uiMode = mode
        menu = null
        glfwSetInputMode(windowHandle, GLFW_CURSOR, GLFW_CURSOR_NORMAL)
    }

    private fun closeUi() {
        uiMode = UiMode.NONE
        menu = null
        glfwSetInputMode(windowHandle, GLFW_CURSOR, GLFW_CURSOR_DISABLED)
    }

    /** Тип предмета из инвентаря по строке инвентаря; null, если не найден. */
    private fun itemTypeOf(invId: Long): String? {
        val link = link ?: return null
        val entry = link.snapshot.inventory.find { it.invId == invId } ?: return null
        return link.snapshot.shop.find { it.itemId == entry.itemId }?.type
    }

    private fun shopEntryOf(invId: Long): game.shared.ShopEntry? {
        val link = link ?: return null
        val entry = link.snapshot.inventory.find { it.invId == invId } ?: return null
        return link.snapshot.shop.find { it.itemId == entry.itemId }
    }

    private fun buyByIndex(index: Int) {
        val server = link ?: return
        val entry = server.snapshot.shop.getOrNull(index) ?: return
        if (player.gold < entry.price) {
            displayMessage = "Не хватает золота"
            messageTimer = 2f
            return
        }
        val queued = server.offer(
            GameProtocol.buyRequest(server.selfId, entry.itemId),
            "Куплено: ${entry.name}",
            "Покупка не удалась",
        )
        if (!queued) {
            displayMessage = "Покупка не удалась"
            messageTimer = 2f
        }
    }

    private fun useItem(invId: Long) {
        val server = link ?: return
        val queued = server.offer(
            GameProtocol.useRequest(server.selfId, invId),
            "Зелье использовано",
            "Не удалось использовать предмет",
        )
        if (!queued) {
            displayMessage = "Не удалось использовать предмет"
            messageTimer = 2f
        }
        menu = null
    }

    private fun sellItem(invId: Long) {
        val server = link ?: return
        val entry = shopEntryOf(invId) ?: return
        val queued = server.offer(
            GameProtocol.sellRequest(server.selfId, invId),
            "Продано: +${entry.sellPrice} золота",
            "Не удалось продать предмет",
        )
        if (!queued) {
            displayMessage = "Не удалось продать предмет"
            messageTimer = 2f
        }
        menu = null
    }

    private fun dropItem(invId: Long) {
        val server = link ?: return
        server.offer(
            GameProtocol.dropRequest(server.selfId, invId),
            "Предмет выброшен",
            "Не удалось выбросить предмет",
        )
        menu = null
    }

    /** Левый клик: пункт меню или панель; клик мимо меню закрывает его. */
    private fun handleUiClick() {
        val hit = uiRects.lastOrNull { it.contains(cursorX, cursorY) }
        if (hit != null) hit.action() else menu = null
    }

    /** Правый клик по предмету инвентаря открывает меню действий у курсора. */
    private fun openMenuAtCursor() {
        val row = inventoryRows.lastOrNull { it.first.contains(cursorX, cursorY) } ?: return
        menu = Menu(row.second, cursorX, cursorY)
    }

    private class MenuOption(val label: String, val action: () -> Unit)

    private fun menuOptions(invId: Long): List<MenuOption> {
        val type = itemTypeOf(invId) ?: return emptyList()
        val options = mutableListOf<MenuOption>()
        if (game.shared.GameItems.isConsumable(type)) {
            options += MenuOption("Использовать") { useItem(invId) }
        }
        val sellPrice = shopEntryOf(invId)?.sellPrice ?: 0
        options += MenuOption("Продать (+$sellPrice золота)") { sellItem(invId) }
        options += MenuOption("Удалить") { dropItem(invId) }
        options += MenuOption("Выйти") { menu = null }
        return options
    }

    /** Меню действий над предметом: использовать, продать, удалить, выйти. */
    private fun drawContextMenu() {
        val open = menu ?: return
        val options = menuOptions(open.invId)
        if (options.isEmpty()) {
            menu = null
            return
        }
        val width = 210f
        val height = options.size * 34f + 6f
        val x = open.x.coerceIn(0f, 960f - width)
        val y = open.y.coerceIn(0f, 640f - height)
        Ui.rect(x, y, width, height, 0.06f, 0.08f, 0.12f, 0.97f)
        Ui.frame(x, y, width, height, 1f, 0.84f, 0f, 0.8f)
        options.forEachIndexed { index, option ->
            val oy = y + 4f + index * 34f
            Ui.rect(x + 4f, oy, width - 8f, 30f, 0.14f, 0.19f, 0.27f, 0.95f)
            Ui.text(option.label, x + 14f, oy + 7f, 16f, 1f, 1f, 1f)
            uiRects += UiRect(x + 4f, oy, x + width - 4f, oy + 30f, option.action)
        }
    }

    /** Панель лавки: каталог с ценами; покупка — кликом или клавишами 1-4. */
    private fun drawShop() {
        val x = 580f
        val y = 30f
        val width = 350f
        val height = 580f
        Ui.rect(x, y, width, height, 0.05f, 0.07f, 0.1f, 0.93f)
        Ui.frame(x, y, width, height, 1f, 0.84f, 0f, 0.9f)
        Ui.text("Лавка торговца", x + 16f, y + 12f, 24f, 1f, 0.84f, 0f)
        Ui.text("Золото: ${player.gold}", x + 16f, y + 48f, 17f, 1f, 0.84f, 0f)

        val shop = link?.snapshot?.shop ?: emptyList()
        if (shop.isEmpty()) {
            Ui.text("Каталог загружается...", x + 16f, y + 84f, 16f, 0.7f, 0.7f, 0.8f)
            return
        }
        shop.forEachIndexed { index, entry ->
            val rowY = y + 80f + index * 82f
            Ui.rect(x + 10f, rowY, width - 20f, 74f, 0.12f, 0.16f, 0.23f, 0.95f)
            Ui.frame(x + 10f, rowY, width - 20f, 74f, 0.35f, 0.3f, 0.15f, 0.9f)
            Ui.text("${index + 1}. ${entry.name}", x + 22f, rowY + 8f, 18f, 1f, 1f, 1f)
            Ui.text(game.shared.GameItems.descriptionOf(entry.type), x + 22f, rowY + 34f, 13f, 0.65f, 0.78f, 0.95f)
            val affordable = player.gold >= entry.price
            Ui.text(
                "${entry.price} золота", x + 22f, rowY + 52f, 15f,
                if (affordable) 1f else 0.9f, if (affordable) 0.84f else 0.35f, if (affordable) 0.1f else 0.3f,
            )
            uiRects += UiRect(x + 10f, rowY, x + width - 10f, rowY + 74f) { buyByIndex(index) }
        }

        val hintsY = y + 80f + shop.size * 82f + 12f
        Ui.text("1-4 или клик: купить", x + 16f, hintsY, 15f, 0.8f, 0.8f, 0.9f)
        Ui.text("Esc/E: выйти", x + 16f, hintsY + 24f, 15f, 0.6f, 0.6f, 0.7f)
    }

    /** Панель инвентаря: предметы игрока и его баланс. */
    private fun drawInventory() {
        val x = 30f
        val y = 30f
        val width = 350f
        val height = 580f
        Ui.rect(x, y, width, height, 0.05f, 0.07f, 0.1f, 0.93f)
        Ui.frame(x, y, width, height, 0.6f, 0.8f, 1f, 0.9f)
        Ui.text("Инвентарь", x + 16f, y + 12f, 24f, 0.6f, 0.8f, 1f)
        Ui.text("Золото: ${player.gold}", x + 16f, y + 48f, 17f, 1f, 0.84f, 0f)

        val link = link
        val inventory = link?.snapshot?.inventory ?: emptyList()
        val shop = link?.snapshot?.shop ?: emptyList()
        if (inventory.isEmpty()) {
            Ui.text("Пусто", x + 16f, y + 84f, 16f, 0.6f, 0.6f, 0.7f)
        }
        inventory.forEachIndexed { index, entry ->
            val shopItem = shop.find { it.itemId == entry.itemId }
            val rowY = y + 80f + index * 72f
            Ui.rect(x + 10f, rowY, width - 20f, 64f, 0.12f, 0.16f, 0.23f, 0.95f)
            Ui.frame(x + 10f, rowY, width - 20f, 64f, 0.2f, 0.3f, 0.4f, 0.9f)
            Ui.text("${index + 1}. ${shopItem?.name ?: "?"}", x + 22f, rowY + 8f, 17f, 1f, 1f, 1f)
            val description = buildString {
                append(shopItem?.let { game.shared.GameItems.descriptionOf(it.type) } ?: "")
                if (shopItem != null && game.shared.GameItems.isConsumable(shopItem.type)) append("  [ПКМ: использовать]")
            }
            Ui.text(description, x + 22f, rowY + 34f, 13f, 0.65f, 0.78f, 0.95f)
            val rect = UiRect(x + 10f, rowY, x + width - 10f, rowY + 64f) {}
            uiRects += rect
            inventoryRows += rect to entry.invId
        }

        val hintsY = y + 80f + inventory.size * 72f + 12f
        Ui.text("ПКМ по предмету: меню", x + 16f, hintsY, 15f, 0.8f, 0.8f, 0.9f)
        Ui.text("Esc/I: выйти", x + 16f, hintsY + 24f, 15f, 0.6f, 0.6f, 0.7f)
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

    /** Переключение между оконным и полноэкранным режимом. */
    private fun toggleFullscreen() {
        isFullscreen = !isFullscreen
        val monitor = if (isFullscreen) glfwGetPrimaryMonitor() else 0L
        if (monitor != 0L) {
            val vidMode = glfwGetVideoMode(monitor)
            if (vidMode != null) {
                glfwSetWindowMonitor(windowHandle, monitor, 0, 0, vidMode.width(), vidMode.height(), vidMode.refreshRate())
            }
        } else {
            glfwSetWindowMonitor(windowHandle, 0, 100, 100, 960, 640, 0)
        }
    }
}
