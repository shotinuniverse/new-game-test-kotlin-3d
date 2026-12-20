package game.client

import game.shared.ChestSnapshot
import game.shared.GameItems
import game.shared.GameProtocol
import game.shared.Leveling
import game.shared.ShopEntry
import game.shared.AdventureSnapshot
import game.shared.AdventureState
import game.shared.CombatEvent
import game.shared.CombatKind
import game.shared.FirstQuest
import game.shared.BellQuest
import game.shared.Laboratory
import game.shared.QuestTarget
import game.shared.QuestType
import game.shared.Skill
import game.shared.Terrain
import game.shared.CreepCamp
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

internal fun drawActors(
    terrain: TerrainChunks, time: Float, camera: Vector3f, player: Player,
    remotes: Collection<Player>, localCreeps: Collection<CombatEntity>, serverCreeps: Collection<CombatEntity>
) {
    for (entity in localCreeps) entity.drawBody()
    for (entity in serverCreeps) entity.drawBody()
    player.drawBody()
    for (remote in remotes) remote.drawBody()

    // Depth-free labels must follow the transparent lake, which can overwrite them.
    terrain.drawWater(time, camera)
    for (entity in localCreeps) entity.drawOverhead(camera)
    for (entity in serverCreeps) entity.drawOverhead(camera)
    for (remote in remotes) remote.drawOverHeadBars(camera)
    player.drawOverHeadBars(camera)
}

class GameWindow(
    private val link: ServerLink?,
    private val mainMenu: Boolean = false,
    private val graphics: GraphicsOptions = GraphicsOptions(),
) {
    enum class Destination { EXIT, MAIN_MENU, PLAY }

    private var destination = Destination.EXIT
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
            glPushMatrix()
            glTranslatef(position.x, position.y, position.z)
            ObjModels.draw(ObjModels.Asset.CHEST)
            glTranslatef(0f, 0.44f, -0.38f)
            if (interacted) glRotatef(-66f, 1f, 0f, 0f)
            ObjModels.draw(ObjModels.Asset.CHEST_LID)
            glPopMatrix()
        }
    }

    // Лавка и монеты в одиночной игре
    private val merchant = Merchant()
    private val goldDrops = mutableListOf<GoldDrop>()
    private var windowHandle = 0L
    private val terrain = TerrainChunks()
    private val worldMap = WorldMap()
    private val offlineAdventure = AdventureState()
    private val battleFeedback = BattleFeedback()
    private var latestCombat = 0L
    private var offlineRespawn = 0
    private var focusHits = 0
    private val adventure: AdventureSnapshot?
        get() = if (link == null) offlineAdventure.snapshot(player.level) else lastServerSnapshot?.adventure
    private val churchDoors = ChurchDoors()
    private var localBell = 0
    private val bellStage get() = lastServerSnapshot?.players
        ?.firstOrNull { it.id == lastServerSnapshot?.selfId }?.bellQuest ?: localBell

    private fun bellTarget() = BellQuest.Target.entries.firstOrNull {
        (it == BellQuest.Target.PRIEST || bellStage == BellQuest.SEARCH) &&
            it.near(player.position.x,player.position.y,player.position.z)
    }

    private fun interactBell(target: BellQuest.Target) {
        val next = BellQuest.next(bellStage,target)
        if (next == bellStage) {
            showNotice(if (next == BellQuest.DONE) "Матвей — Не всякий звон зовёт к молитве."
                else BellQuest.message(next))
        } else if (link != null) link.interact(target.id,player.respawnCount)
        else {
            localBell = next
            if (next == BellQuest.DONE) player.gainXp(BellQuest.XP)
            showNotice(BellQuest.message(next))
        }
    }

    private var localLaboratory = 0
    private val labStage get() = lastServerSnapshot?.players
        ?.firstOrNull { it.id == lastServerSnapshot?.selfId }?.laboratory ?: localLaboratory

    private val residents = Residents()
    private fun nearbyCitizen() = if (nearbyStation() == null &&
        !GameItems.isNearMerchant(player.position.x,player.position.z))
        residents.nearest(player.position) else null

    private fun nearbyStation() = Laboratory.Station.entries.firstOrNull {
        it.near(player.position.x,player.position.y,player.position.z)
    }

    private fun interactLaboratory(station: Laboratory.Station) {
        if (link != null) link.interact(station.id,player.respawnCount)
        else {
            val next = Laboratory.next(localLaboratory,station,entities.any { it.guardian && it.isDead })
            if (next != localLaboratory) {
                if (next == Laboratory.SOLD) player.gold += 45
                if (next == Laboratory.CONNECTED) player.gainXp(35)
                localLaboratory = next
            }
        }
        showNotice(if (station == Laboratory.Station.SAMPLE && labStage == Laboratory.BRIEFED)
            "Шкаф заперт. Одолей сторожа с оранжевым кольцом." else Laboratory.journal(labStage))
    }

    private var mapOpen = false
    private var mapDragging = false
    private val camera = FollowCamera()
    private var previousMouseX: Float? = null
    private var isOverlayOpen = mainMenu
    private val overlayMenu = OverlayMenu(
        mainMenu = mainMenu,
        onContinue = { if (mainMenu) finish(Destination.PLAY) else setPaused(false) },
        onReturnToMenu = { finish(Destination.MAIN_MENU) },
        onExit = { finish(Destination.EXIT) },
        graphics = graphics,
        onChangeResolution = ::cycleResolution,
        onToggleFullscreen = { toggleFullscreen() },
    )

    // Интерфейс: открытая панель и контекстное меню по правой кнопке
    private enum class UiMode { NONE, SHOP, INVENTORY, SKILLS, QUESTS }
    private var uiMode = UiMode.NONE
    private var cursorX = 0f
    private var cursorY = 0f

    private class UiRect(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val action: () -> Unit) {
        fun contains(x: Float, y: Float) = x in x1..x2 && y in y1..y2
    }
    private val uiRects = mutableListOf<UiRect>()
    // Строки инвентаря, чтобы ПКМ нашёл предмет под курсором
    private val inventoryRows = mutableListOf<Pair<UiRect, Long>>()
    private val dressing = InventoryPanel()
    private class Menu(val invId: Long, val x: Float, val y: Float)
    private var menu: Menu? = null

    fun run(): Destination {
        check(glfwInit()) { "Could not initialize GLFW" }
        var window = 0L
        try {
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 2)
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 1)
            glfwWindowHint(GLFW_SAMPLES, 4)
            val baseTitle = if (mainMenu) "Game - Главное меню" else "Game - player ${link?.selfId ?: "offline"}"
            val monitor = if (graphics.fullscreen) glfwGetPrimaryMonitor() else 0L
            val size = targetResolution(monitor)
            window = glfwCreateWindow(size.width, size.height, baseTitle, monitor, 0L)
            check(window != 0L) { "Could not create an OpenGL window" }
            windowHandle = window
            glfwMakeContextCurrent(window)
            glfwSwapInterval(1)
            GL.createCapabilities()
            Ui.init()
            glEnable(GL_DEPTH_TEST)
            glClearColor(0.34f, 0.42f, 0.43f, 1f)
            MemoryStack.stackPush().use { stack ->
                glFogfv(GL_FOG_COLOR, stack.floats(0.34f, 0.42f, 0.43f, 1f))
            }
            glFogi(GL_FOG_MODE, GL_LINEAR)
            glFogf(GL_FOG_START, 12f)
            glFogf(GL_FOG_END, 39f)

            interactables.add(
                InteractableObject(Vector3f(3f, 0f, -3f), 1.5f, 1.5f, 1.5f, "Ящик Академии")
            )
            interactables.add(
                InteractableObject(Vector3f(-4f, 1.5f, -5f), 1.0f, 1.0f, 1.0f, "Ящик с реагентами")
            )
            interactables.add(
                InteractableObject(Vector3f(3f, 0.8f, 3f), 0.8f, 0.8f, 0.8f, "Груз лаборатории")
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
            setPaused(mainMenu)

            // Флаг атаки — устанавливается callback'ами, проверяется в main loop
            var attackPressed = false
            var attacking = false

            glfwSetKeyCallback(window) { _, key, _, action, _ ->
                if (key == GLFW_KEY_F11 && action == GLFW_PRESS) {
                    toggleFullscreen()
                    return@glfwSetKeyCallback
                }
                if (key == GLFW_KEY_ESCAPE && action == GLFW_PRESS) {
                    when {
                        isOverlayOpen -> overlayMenu.escape()
                        mapOpen -> setMapOpen(false)
                        uiMode != UiMode.NONE -> closeUi()
                        else -> {
                            attackPressed = false
                            setPaused(true)
                        }
                    }
                    return@glfwSetKeyCallback
                }
                if (isOverlayOpen) return@glfwSetKeyCallback
                if (key == GLFW_KEY_M && action == GLFW_PRESS && uiMode == UiMode.NONE) {
                    attackPressed = false
                    setMapOpen(!mapOpen)
                    return@glfwSetKeyCallback
                }
                if (mapOpen) return@glfwSetKeyCallback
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
                            bellTarget() != null -> bellTarget()?.let(::interactBell)
                            nearbyStation() != null -> nearbyStation()?.let(::interactLaboratory)
                            GameItems.isNearMerchant(player.position.x, player.position.z) -> {
                                talkToMerchant()
                                openUi(UiMode.SHOP)
                            }
                            nearbyCitizen() != null -> nearbyCitizen()?.let { showNotice(it.reply()) }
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
                            action != GLFW_PRESS || player.isDead -> Unit
                            uiMode == UiMode.INVENTORY -> closeUi()
                            uiMode == UiMode.NONE -> openUi(UiMode.INVENTORY)
                        }

                        GLFW_KEY_K -> if (action == GLFW_PRESS) togglePanel(UiMode.SKILLS)
                        GLFW_KEY_J -> if (action == GLFW_PRESS) togglePanel(UiMode.QUESTS)
                        in GLFW_KEY_1..GLFW_KEY_8 -> if (action == GLFW_PRESS) {
                            val slot = key - GLFW_KEY_1
                            if (uiMode == UiMode.NONE) castSkill(Skill.entries[slot])
                            else if (uiMode == UiMode.SHOP && slot < 4) buyByIndex(slot)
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
                // Короткое нажатие прыжка запоминаем: если нажатие и отпускание пришли
                // между кадрами (низкий FPS), прыжок не теряется
                if (key == GLFW_KEY_SPACE && action == GLFW_PRESS) player.queueJump()
            }

            glfwSetCursorPosCallback(window) { _, xpos, ypos ->
                val x = xpos.toFloat()
                val y = ypos.toFloat()
                if (uiMode == UiMode.INVENTORY && dressing.dragging) dressing.angle += (x-cursorX)*0.65f
                if (mapOpen && mapDragging) withWindowSize { w, h ->
                    worldMap.pan(x - cursorX, y - cursorY, w, h)
                }
                cursorX = x
                val dy = y - cursorY
                cursorY = y
                val px = previousMouseX
                if (px != null && !mapOpen && !isOverlayOpen && uiMode == UiMode.NONE) {
                    // Мышь вращает камеру только без панели: в интерфейсе курсор свободный.
                    camera.rotate(player, x - px, dy, graphics.sensitivity)
                }
                previousMouseX = x
            }

            glfwSetMouseButtonCallback(window) { _, button, action, _ ->
                if (button == GLFW_MOUSE_BUTTON_LEFT && action == GLFW_RELEASE) {
                    dressing.dragging = false
                    attacking = false
                }
                if (mapOpen) {
                    if (button == GLFW_MOUSE_BUTTON_LEFT) mapDragging = action == GLFW_PRESS
                    return@glfwSetMouseButtonCallback
                }
                if (action == GLFW_PRESS) {
                    when {
                        isOverlayOpen -> if (button == GLFW_MOUSE_BUTTON_LEFT) {
                            MemoryStack.stackPush().use { stack ->
                                val width = stack.mallocInt(1)
                                val height = stack.mallocInt(1)
                                glfwGetWindowSize(window, width, height)
                                overlayMenu.click(width[0].toFloat(), height[0].toFloat(), cursorX, cursorY)
                            }
                        } else Unit
                        uiMode != UiMode.NONE && button == GLFW_MOUSE_BUTTON_LEFT -> handleUiClick()
                        uiMode == UiMode.INVENTORY && button == GLFW_MOUSE_BUTTON_RIGHT -> openMenuAtCursor()
                        uiMode == UiMode.NONE && button == GLFW_MOUSE_BUTTON_LEFT -> {
                            attackPressed = true
                            attacking = true
                        }
                    }
                }
            }

            glfwSetScrollCallback(window) { _, _, yoffset ->
                if (isOverlayOpen) return@glfwSetScrollCallback
                if (mapOpen) {
                    withWindowSize { w, h -> worldMap.zoom(yoffset.toFloat(), w, h, cursorX, cursorY) }
                    return@glfwSetScrollCallback
                }
                if (uiMode == UiMode.INVENTORY) {
                    dressing.scroll(-yoffset.toInt())
                    return@glfwSetScrollCallback
                }
                if (uiMode == UiMode.NONE) camera.zoom(yoffset.toFloat())
            }

            var fpsFrames = 0
            var fpsSeconds = 0f

            while (!glfwWindowShouldClose(window)) {
                val now = glfwGetTime()
                val frameSeconds = (now - previous).toFloat()
                val dt = frameSeconds.coerceAtMost(0.1f)
                previous = now

                if (link == null) {
                    if (!isOverlayOpen) player.updateRespawn(dt)
                } else {
                    applySnapshot(link.snapshot)
                    link.pollNotice()?.let { note ->
                        displayMessage = note
                        messageTimer = 2f
                    }
                    player.updateAnimations(dt)
                    serverCreeps.values.forEach { it.updateVisuals(dt) }
                    remotePlayers.values.forEach { it.updateAnimations(dt) }
                }

                val canFight = !mapOpen && !isOverlayOpen && !player.isDead && uiMode == UiMode.NONE
                val wasBlocking = player.blocking
                player.blocking = canFight && glfwGetMouseButton(window, GLFW_MOUSE_BUTTON_RIGHT) == GLFW_PRESS
                if (!canFight) attacking = false
                if (player.isDead) player.combo.reset()
                else if (!canFight || player.blocking) {
                    player.combo.cancel()
                    player.combo.advance(dt)
                } else {
                    val held = attacking
                    if (player.combo.advance(dt, held)) {
                        if (link == null) attackOffline() else link.attack(player.respawnCount)
                    }
                    if (attackPressed || (held && player.attackCooldown == 0f)) player.combo.press()
                }
                attackPressed = false
                churchDoors.update(dt,churchDoors.near(player.position) ||
                    remotePlayers.values.any { churchDoors.near(it.position) })

                if (!mapOpen && !isOverlayOpen && !player.isDead && uiMode == UiMode.NONE) {
                    val solids = interactables + merchant + serverChests.values
                    player.update(dt, input, solids, churchDoors.passable)
                }
                if (canFight || wasBlocking) {
                    link?.setPose(
                        player.position.x, player.position.y, player.position.z, player.yaw, player.respawnCount, player.blocking,
                    )
                }

                if (link == null && !isOverlayOpen) {
                    offlineAdventure.tick(dt)
                    if (offlineRespawn != player.respawnCount) {
                        offlineAdventure.resetOnRespawn()
                        offlineRespawn = player.respawnCount
                    }
                    updateOfflineCombat(dt)
                }
                if (!isOverlayOpen) battleFeedback.update(dt)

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

                val target = if (mainMenu) Vector3f(-6f,0.9f,-16f) else
                    Vector3f(player.position.x, player.eyeHeight() - 0.27f * player.crouchAmount, player.position.z)
                val cameraPos = if (mainMenu) Vector3f(0.32f*sin(now.toFloat()*0.16f),1.75f,-7f)
                    else camera.eye(target, player.yaw)

                MemoryStack.stackPush().use { stack ->
                    val width = stack.mallocInt(1)
                    val height = stack.mallocInt(1)
                    glfwGetFramebufferSize(window, width, height)
                    if (width[0] > 0 && height[0] > 0) {
                        glViewport(0, 0, width[0], height[0])
                        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)

                        val matrix = stack.mallocFloat(16)
                        glMatrixMode(GL_PROJECTION)
                        val projection = Matrix4f().perspective(Math.toRadians(65.0).toFloat(),
                            width[0].toFloat() / height[0], 0.1f, 200f)
                        glLoadMatrixf(projection.get(matrix))

                        glMatrixMode(GL_MODELVIEW)
                        val viewMatrix = Matrix4f()
                        viewMatrix.lookAt(
                            cameraPos,
                            target,
                            Vector3f(0f, 1f, 0f)
                        )
                        glLoadMatrixf(viewMatrix.get(matrix))

                        if (!mapOpen) drawScene(cameraPos, projection.mul(viewMatrix))
                        // Интерфейс рисуется до обмена буферов: после него кадр уже показан,
                        // и нарисованным там управлять нечем
                        glfwGetWindowSize(window, width, height)
                        if (width[0] > 0 && height[0] > 0) drawUI(width[0], height[0])
                        glfwSwapBuffers(window)
                    }
                }

                glfwPollEvents()
            }
        } finally {
            if (window != 0L) {
                terrain.dispose()
                worldMap.dispose()
                ObjModels.dispose()
                Ui.dispose()
                glfwDestroyWindow(window)
            }
            glfwTerminate()
        }
        return destination
    }

    private fun togglePanel(mode: UiMode) {
        when {
            uiMode == mode -> closeUi()
            adventure == null -> {
                if (uiMode != UiMode.NONE) closeUi()
                showNotice("Для навыков и заданий обнови игровой сервер")
            }
            !player.isDead -> openUi(mode)
        }
    }

    private fun learnSkill(skill: Skill) {
        if (link != null) {
            link.offer("LEARN ${link.selfId} ${skill.ordinal}", "Изучено: ${skill.title}", "Навык недоступен")
        } else if (offlineAdventure.learn(skill, player.level)) showNotice("Изучено: ${skill.title}")
    }

    private fun talkToMerchant() {
        if (link != null) {
            link.interact(GameItems.MERCHANT_ID, player.respawnCount)
            return
        }
        val before = offlineAdventure.questStep
        if (offlineAdventure.progress(QuestType.TALK, QuestTarget.MERCHANT)) {
            player.gold += FirstQuest.GOLD
            player.gainXp(FirstQuest.XP)
            showNotice("Задание выполнено: ${FirstQuest.title}")
        } else if (offlineAdventure.questStep != before) showNotice("Получено задание: ${FirstQuest.title}")
    }

    private fun castSkill(skill: Skill) {
        if (player.isDead || skill.kind == game.shared.SkillType.PASSIVE) return
        if (link != null) {
            link.cast(skill, player.respawnCount)
            return
        }
        if (!offlineAdventure.canCast(skill)) {
            showNotice("Навык не готов")
            return
        }
        if (skill == Skill.HEAL && player.hp >= player.maxHp) {
            showNotice("Здоровье уже полное")
            return
        }
        val target = if (skill.range > 0f) entities.asSequence().filter { !it.isDead }
            .filter { it.position.distanceSquared(player.position) <= skill.range * skill.range }
            .minByOrNull { it.position.distanceSquared(player.position) } else null
        if (skill.range > 0f && target == null) {
            showNotice("Нет цели в радиусе")
            return
        }
        offlineAdventure.cast(skill)
        when (skill) {
            Skill.HEAL -> recordLocal(CombatKind.HEAL, player.heal(skill.power))
            Skill.SHIELD -> recordLocal(CombatKind.SHIELD, skill.power)
            Skill.SURGE -> recordLocal(CombatKind.MANA, skill.power)
            Skill.FIREBALL, Skill.ICE, Skill.METEOR -> {
                val enemy = checkNotNull(target)
                val kind = when (skill) {
                    Skill.ICE -> CombatKind.ICE
                    Skill.METEOR -> CombatKind.METEOR
                    else -> CombatKind.FIRE
                }
                val dealt = minOf(enemy.hp, skill.power)
                enemy.hp -= dealt
                recordLocal(kind, dealt, enemy.position.x, enemy.position.y + 0.85f, enemy.position.z)
                if (enemy.hp == 0) {
                    enemy.isDead = true
                    enemy.deathTime = 0f
                    player.gainXp(CombatEntity.XP_REWARD)
                    onOfflineKill(enemy)
                }
            }
            Skill.FOCUS, Skill.GUARD -> Unit
        }
    }

    private fun onOfflineKill(entity: CombatEntity) {
        if (entity.guardian && localLaboratory in Laboratory.UNSTARTED..Laboratory.BRIEFED) {
            localLaboratory = Laboratory.CABINET_UNLOCKED
            showNotice(Laboratory.journal(localLaboratory))
        }
        goldDrops += GoldDrop(entity.position, CombatEntity.GOLD_REWARD)
        offlineAdventure.progress(QuestType.KILL, QuestTarget.CREEP)
    }

    private fun recordLocal(
        kind: CombatKind, amount: Int, x: Float = player.position.x, y: Float = player.position.y + 1.5f,
        z: Float = player.position.z,
    ) {
        battleFeedback.record(CombatEvent(++latestCombat, kind, amount, x, y, z,
            player.position.x, player.position.y + 0.95f, player.position.z))
    }

    private fun showNotice(text: String) {
        displayMessage = text
        messageTimer = 3f
    }

    private fun attackOffline() {
        val critical = offlineAdventure.knows(Skill.FOCUS) && (focusHits + 1) % 4 == 0
        val hits = player.attack(entities, critical)
        if (hits.isNotEmpty()) focusHits++
        for ((entity, damage) in hits) {
            val target = entity.position
            recordLocal(if (critical) CombatKind.CRITICAL else CombatKind.HIT, damage, target.x, target.y + 0.85f, target.z)
            if (entity.isDead) onOfflineKill(entity)
        }
    }

    private fun updateOfflineCombat(dt: Float) {
        for (entity in entities) {
            entity.update(dt, player.position, player.wardrobe.detectionRange)
            entity.position.x = entity.position.x.coerceIn(-WorldCollision.MAP_LIMIT, WorldCollision.MAP_LIMIT)
            entity.position.z = entity.position.z.coerceIn(-WorldCollision.MAP_LIMIT, WorldCollision.MAP_LIMIT)
            entity.position.y = Terrain.height(entity.position.x, entity.position.z)
            if (player.isDead) continue
            val damage = entity.tryAttack(player)
            if (damage > 0) {
                val taken = player.takeDamage(damage, offlineAdventure.passive(Skill.GUARD)) { reduced ->
                    val blocked = if (player.blocking && !entity.guardian) WorldRules.blockedDamage(reduced, player.yaw,
                        entity.position.x-player.position.x, entity.position.z-player.position.z) else 0
                    (blocked + offlineAdventure.absorb(reduced - blocked)).also {
                        if (it > 0) recordLocal(CombatKind.ABSORBED, it, y = player.position.y + 1.75f)
                    }
                }
                if (taken > 0) recordLocal(CombatKind.HURT, taken)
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
        if (lastServerSnapshot == null) latestCombat = frame.combat.lastOrNull()?.id ?: 0L
        val previousStep = lastServerSnapshot?.adventure?.questStep
        val nextStep = frame.adventure?.questStep
        if (previousStep != null && nextStep != null && nextStep > previousStep) {
            when (nextStep) {
                1 -> showNotice("Получено задание: ${FirstQuest.title}")
                2 -> showNotice("Вернись к торговцу")
                3 -> showNotice("Задание выполнено: ${FirstQuest.title}")
            }
        }
        for (event in frame.combat) {
            if (event.id > latestCombat) {
                battleFeedback.record(event)
                latestCombat = event.id
            }
        }
        for (saved in frame.players) {
            if (saved.id == frame.selfId) {
                if (lastServerSnapshot == null) player.initializeLocal(saved) else player.applyServerState(saved)
                link?.pendingWardrobe?.let { player.wardrobe = it }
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
        val beforeLab = labStage
        val beforeBell = bellStage
        val joined = lastServerSnapshot != null
        lastServerSnapshot = frame
        if (joined && beforeBell != bellStage) showNotice(BellQuest.message(bellStage))
        if (beforeLab != labStage) showNotice(Laboratory.journal(labStage))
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

    private fun drawScene(cameraPos: Vector3f, viewProjection: Matrix4f) {
        val time = glfwGetTime().toFloat()
        terrain.draw(cameraPos, time, viewProjection)
        if (mainMenu) {
            terrain.drawWater(time, cameraPos)
            return
        }
        glEnable(GL_FOG)
        CampRenderer.draw(time)
        LaboratoryRenderer.draw(labStage)
        TownRenderer.draw(churchDoors.angle)
        if (bellStage == BellQuest.SEARCH) TownRenderer.clapper(time)
        residents.update(System.currentTimeMillis()/1000.0)
        if (player.position.z > -5f) residents.draw(time)
        glDisable(GL_FOG)
        for (obj in interactables) obj.draw(player.position)
        for (chest in serverChests.values) chest.draw(player.position)
        merchant.draw(player.position)
        for (drop in goldDrops) drop.draw(time)
        drawActors(terrain, time, cameraPos, player, remotePlayers.values, entities, serverCreeps.values)
        battleFeedback.draw(cameraPos)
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

        if (!mainMenu && !isOverlayOpen) {
            val markers = mapMarkers()
            if (mapOpen) worldMap.drawFull(w, h, markers)
            else if (uiMode == UiMode.INVENTORY) {
                dressing.draw(w,h,cursorX,cursorY,player,lastServerSnapshot, {
                    player.wardrobe = it
                    link?.dress(it)
                }, ::closeUi) { x,y,width,height,item,action ->
                    val rect = UiRect(x,y,x+width,y+height,action)
                    uiRects += rect
                    if (item != null) inventoryRows += rect to item
                }
                drawContextMenu(w,h)
                if (messageTimer > 0 && displayMessage != OFFLINE_NOTICE) {
                    displayMessage?.let { uiCentered(w,it,h-26f,15f,1f,0.82f,0.55f) }
                }
            } else {
                drawGameHud(w, h)
                worldMap.drawMini(player.position.x, player.position.z, markers)
            }
        }
        if (isOverlayOpen) overlayMenu.draw(w, h, cursorX, cursorY)

        glEnable(GL_DEPTH_TEST)
        glMatrixMode(GL_PROJECTION); glPopMatrix()
        glMatrixMode(GL_MODELVIEW); glPopMatrix()
    }

    private fun drawGameHud(w: Float, h: Float) {
        val progression = adventure
        val showHotbar = progression != null && uiMode != UiMode.SHOP
        val vitalsBottom = if (showHotbar && w < 1080f) h - 52f else h
        drawHealthBar(vitalsBottom)
        val staminaY = vitalsBottom - 84f
        Ui.rect(18f,staminaY,254f,16f,0.12f,0.08f,0.04f,0.94f)
        Ui.rect(20f,staminaY+2f,2.5f*player.stamina,12f,0.85f,if (player.exhausted) 0.22f else 0.58f,0.12f,1f)
        val staminaLabel = if (player.exhausted) "Одышка" else "Выносливость"
        Ui.text("$staminaLabel ${player.stamina.toInt()}/100",28f,staminaY+1f,13f,1f,1f,1f)
        if (!player.isDead && uiMode == UiMode.NONE) {
            val target = bellTarget()
            if (target != null) {
                val action = when {
                    target == BellQuest.Target.CLAPPER -> "Поднять язык колокола"
                    bellStage == BellQuest.FOUND -> "Вернуть язык колокола"
                    bellStage == 0 -> "Взять задание у отца Матвея"
                    else -> "Поговорить с отцом Матвеем"
                }
                uiCentered(w,"E — $action",h-142f,18f,1f,0.86f,0.53f)
            } else nearbyCitizen()?.let { uiCentered(w,"E — говорить · "+it.name,h-142f,18f,1f,0.86f,0.53f) }
            residents.people.firstOrNull { it.speaking != null && it.pos.distanceSquared(player.position)<49f }
                ?.let { uiCentered(w,it.name+" — "+it.speaking,h-168f,16f,0.91f,0.83f,0.68f) }
        }
        nearbyStation()?.let { station ->
            val prompt = when (station) {
                Laboratory.Station.KEEPER -> "E — поговорить с лаборантом"
                Laboratory.Station.SAMPLE -> when (labStage) {
                    Laboratory.CABINET_UNLOCKED -> "E — открыть шкаф и взять образцы"
                    Laboratory.SAMPLED, Laboratory.CONNECTED, Laboratory.SOLD -> "Шкаф открыт · образцы забраны"
                    else -> "E — осмотреть шкаф с образцами"
                }
                Laboratory.Station.RETORT -> "E — нагреть образец"
                Laboratory.Station.BUYER -> "E — продать образцы"
            }
            uiCentered(w,prompt,h-142f,18f,1f,0.86f,0.53f)
        }
        if (player.blocking && !player.isDead) Ui.text("БЛОК", 22f, vitalsBottom-102f, 17f, 1f, 0.82f, 0.43f)
        if (progression != null) {
            AdventureHud.mana(progression, vitalsBottom)
            if (showHotbar) AdventureHud.hotbar(progression, w, h)
            if (!player.isDead && uiMode == UiMode.NONE) AdventureHud.tracker(progression, w)
        }
        if (uiMode == UiMode.NONE) battleFeedback.drawLog(w, h)

        // Золото, уровень и опыт (правый верхний угол)
        if (!player.isDead && uiMode != UiMode.SHOP) {
            Ui.text("Золото: ${player.gold}", w - 210f, 20f, 20f, 1f, 0.84f, 0f)
            Ui.text("Уровень: ${player.level}  Опыт: ${player.xp}", w - 210f, 50f, 15f, 0.6f, 0.8f, 1f)
        }

        // Сообщение о возрождении (по центру экрана)
        if (player.isDead) {
            drawDeathOverlay(w, h)
            uiCentered(w, "ВЫ МЕРТВЫ", h / 2f - 60f, 44f, 0.85f, 0.12f, 0.12f)
            uiCentered(w, "Возрождение через ${player.respawnTimer.toInt()} сек...", h / 2f + 4f, 22f, 1f, 0.45f, 0.45f)
        }

        if (!player.isDead && uiMode == UiMode.NONE) {
            displayMessage?.let { uiCentered(w, it, h / 2f + 60f, 22f, 1f, 1f, 0.3f) }
        }

        // Подсказки о том, что можно сделать рядом
        val pulse = kotlin.math.sin(glfwGetTime().toFloat() * 4f) * 0.3f + 0.7f
        if (uiMode == UiMode.NONE && !player.isDead) {
            if (GameItems.isNearMerchant(player.position.x, player.position.z)) {
                val label = when (progression?.questStep) {
                    0 -> "E — поговорить с торговцем и взять задание"
                    2 -> "E — сдать задание торговцу"
                    else -> "E — торговать"
                }
                uiCentered(w, label, h - if (w < 1080f) 153f else 110f, 18f, 1f, 0.9f, 0.2f, pulse)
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
            "ЛКМ атака   |   ПКМ блок   |   E действие   |   I инвентарь   |   M карта   |   K навыки   |   J задания",
            12f, h - 24f, 14f, 0.7f, 0.7f, 0.85f,
        )

        // Панели интерфейса поверх подсказок
        when (uiMode) {
            UiMode.SHOP -> drawShop(w, h)
            UiMode.INVENTORY -> Unit
            UiMode.SKILLS -> progression?.let { state ->
                AdventureHud.skills(state, player.level, w, h) { x1, y1, x2, y2, skill ->
                    uiRects += UiRect(x1, y1, x2, y2) { learnSkill(skill) }
                }
            }
            UiMode.QUESTS -> progression?.let { AdventureHud.quest(it, w, h, bellStage) }
            UiMode.NONE -> {}
        }
    }

    /** Полоска здоровья в левом нижнем углу. */
    private fun drawHealthBar(windowHeight: Float) {
        val barX = 20f
        val barY = windowHeight - 65f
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
        uiRects.clear()
        inventoryRows.clear()
        menu = null
        glfwSetInputMode(windowHandle, GLFW_CURSOR, GLFW_CURSOR_NORMAL)
    }

    private inline fun withWindowSize(action: (Float, Float) -> Unit) {
        MemoryStack.stackPush().use { stack ->
            val width = stack.mallocInt(1)
            val height = stack.mallocInt(1)
            glfwGetWindowSize(windowHandle, width, height)
            if (width[0] > 0 && height[0] > 0) action(width[0].toFloat(), height[0].toFloat())
        }
    }

    private fun setMapOpen(open: Boolean) {
        mapOpen = open
        mapDragging = false
        previousMouseX = null
        input = PlayerInput()
        isCrouching = false
        player.isCrouching = false
        if (open) worldMap.reset()
        glfwSetInputMode(windowHandle, GLFW_CURSOR, if (open) GLFW_CURSOR_NORMAL else GLFW_CURSOR_DISABLED)
    }

    private fun mapMarkers(): List<WorldMap.Point> = buildList {
        fun mark(position: Vector3f, marker: WorldMap.Marker) {
            add(WorldMap.Point(position.x, position.z, marker))
        }
        mark(merchant.position, WorldMap.Marker.NPC)
        add(WorldMap.Point(CreepCamp.X, CreepCamp.Z, WorldMap.Marker.CAMP))
        for (enemy in entities + serverCreeps.values) {
            if (!enemy.isDead) mark(enemy.position, WorldMap.Marker.ENEMY)
        }
        for (remote in remotePlayers.values) mark(remote.position, WorldMap.Marker.PLAYER)
        mark(player.position, WorldMap.Marker.SELF)
    }

    private fun setPaused(paused: Boolean) {
        previousMouseX = null
        isOverlayOpen = paused
        input = PlayerInput()
        isCrouching = false
        player.isCrouching = false
        glfwSetInputMode(windowHandle, GLFW_CURSOR, if (paused) GLFW_CURSOR_NORMAL else GLFW_CURSOR_DISABLED)
    }

    private fun finish(next: Destination) {
        destination = next
        glfwSetWindowShouldClose(windowHandle, true)
    }

    private fun closeUi() {
        previousMouseX = null
        dressing.dragging = false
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
        val queued = server.offerBuy(entry.itemId, "Куплено: ${entry.name}", "Покупка не удалась")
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
        if (menu != null) {
            val option = uiRects.drop(menuStart).lastOrNull { it.contains(cursorX, cursorY) }
            if (option != null) option.action() else menu = null
            return
        }
        val hit = uiRects.lastOrNull { it.contains(cursorX, cursorY) }
        if (hit != null) hit.action() else menu = null
    }

    /** Правый клик по предмету инвентаря открывает меню действий у курсора. */
    private fun openMenuAtCursor() {
        menuStart = uiRects.size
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
    private var menuStart = 0
    private fun drawContextMenu(w: Float, h: Float) {
        menuStart = uiRects.size
        val open = menu ?: return
        val options = menuOptions(open.invId)
        if (options.isEmpty()) {
            menu = null
            return
        }
        val width = 210f
        val height = options.size * 34f + 6f
        val x = open.x.coerceIn(0f, (w - width).coerceAtLeast(0f))
        val y = open.y.coerceIn(0f, (h - height).coerceAtLeast(0f))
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
    private fun drawShop(w: Float, h: Float) {
        val width = 350f
        val height = 558f
        val x = w - width - 20f
        val y = ((h - height) / 2f).coerceAtLeast(0f)
        displayMessage?.let { text ->
            val size = minOf(20f, (x - 24f) / Ui.textWidth(text, 1f).coerceAtLeast(1f))
            if (size >= 12f) uiCentered(x, text, h / 2f, size, 1f, 1f, 0.3f)
        }
        Ui.rect(x, y, width, height, 0.05f, 0.07f, 0.1f, 0.93f)
        Ui.frame(x, y, width, height, 1f, 0.84f, 0f, 0.9f)
        Ui.text("Лавка торговца", x + 16f, y + 12f, 24f, 1f, 0.84f, 0f)
        Ui.text("Золото: ${player.gold}", x + 16f, y + 48f, 17f, 1f, 0.84f, 0f)

        val progress = adventure
        if (progress != null) {
            Ui.text("J  Задания     K  Навыки", x + 16f, y + height - 68f, 15f, 0.78f, 0.85f, 1f)
            Ui.text(AdventureHud.objectiveText(progress), x + 16f, y + height - 41f, 16f, 1f, 0.84f, 0.45f)
        }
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



    private fun spawnCreeps() {
        for (slot in CreepCamp.slots) entities.add(CombatEntity().apply { spawn(slot) })
    }

    private fun targetResolution(monitor: Long): GraphicsOptions.Resolution {
        val desktop = if (monitor != 0L) glfwGetVideoMode(monitor) else null
        return graphics.resolution ?: if (desktop == null) GraphicsOptions.Resolution(960, 640)
        else GraphicsOptions.Resolution(desktop.width(), desktop.height())
    }

    private fun cycleResolution() {
        val monitor = glfwGetPrimaryMonitor().takeIf { it != 0L } ?: return
        val modes = glfwGetVideoModes(monitor) ?: return
        val supported = buildSet {
            for (i in 0 until modes.limit()) {
                val mode = modes[i]
                if (mode.width() >= 800 && mode.height() >= 600) {
                    add(GraphicsOptions.Resolution(mode.width(), mode.height()))
                }
            }
        }.sortedWith(compareBy({ it.width }, { it.height }))
        graphics.nextResolution(supported)
        applyDisplayMode()
    }

    private fun toggleFullscreen() {
        graphics.fullscreen = !graphics.fullscreen
        applyDisplayMode()
    }

    private fun applyDisplayMode() {
        previousMouseX = null
        val monitor = if (graphics.fullscreen) glfwGetPrimaryMonitor() else 0L
        val size = targetResolution(monitor)
        glfwSetWindowMonitor(windowHandle, monitor, 100, 100, size.width, size.height, GLFW_DONT_CARE)
    }
}
