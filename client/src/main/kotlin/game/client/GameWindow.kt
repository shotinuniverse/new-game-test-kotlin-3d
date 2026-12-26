package game.client

import game.shared.ChestSnapshot
import game.shared.HorseRules
import game.shared.HorseSpawn
import game.shared.GameItems
import game.shared.GameProtocol
import game.shared.Leveling
import game.shared.Weapon
import game.shared.Flintlock
import game.shared.ShotPoint
import game.shared.ShotTarget
import game.shared.BanditArms
import game.shared.ShopEntry
import game.shared.AdventureSnapshot
import game.shared.AdventureState
import game.shared.CombatEvent
import game.shared.CombatKind
import game.shared.FirstQuest
import game.shared.BellQuest
import game.shared.QuestInteraction
import game.shared.Laboratory
import game.shared.Attribute
import game.shared.CharacterProgress
import game.shared.SkillBook
import game.shared.SwordGuard
import game.shared.Skill
import game.shared.Terrain
import game.shared.Stable
import game.shared.CreepCamp
import game.shared.WorldCollision
import game.shared.WorldSnapshot
import game.shared.WorldRules
import game.shared.CombatRules
import game.shared.CombatStance
import game.shared.StanceRules
import game.shared.WoundRules
import game.shared.Wounds
import game.shared.Durability
import game.shared.StealthRules
import game.shared.AdventureRules
import game.shared.SkyCycle
import game.shared.SkyState
import game.shared.WeatherCycle
import game.shared.WeatherState
import game.shared.WindCycle
import game.shared.WindState
import game.shared.WetnessCycle
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.system.MemoryStack
import java.net.URI
import kotlin.math.cos
import kotlin.math.sin

internal fun drawActors(
    terrain: TerrainChunks, time: Float, camera: Vector3f, player: Player,
    remotes: Collection<Player>, localCreeps: Collection<CombatEntity>, serverCreeps: Collection<CombatEntity>,
    sky: SkyState = defaultSkyState(), weather: WeatherState = defaultWeatherState(),
    wind: WindState = defaultWindState(),
) {
    for (entity in localCreeps) entity.drawBody()
    for (entity in serverCreeps) entity.drawBody()
    player.drawBody()
    for (remote in remotes) remote.drawBody()

    // Depth-free labels must follow the transparent lake, which can overwrite them.
    terrain.drawWater(time, camera, sky, weather, wind)
    for (entity in localCreeps) entity.drawOverhead(camera)
    for (entity in serverCreeps) entity.drawOverhead(camera)
    for (remote in remotes) remote.drawOverHeadBars(camera)
}

class GameWindow(
    private val link: ServerLink?,
    private val mainMenu: Boolean = false,
    private val graphics: GraphicsOptions = GraphicsOptions(),
    private val imageServer: URI = URI.create("http://127.0.0.1:8080/game"),
) {
    enum class Destination { EXIT, MAIN_MENU, PLAY, NETWORK }

    private var destination = Destination.EXIT
    private companion object {
        const val OFFLINE_NOTICE = "Без сервера: прогресс не сохраняется"
        const val OFFLINE_NOTICE_SECONDS = 8f
        const val MISFIRE_NOTICE = "Осечка! Пистолет разряжен — нажми R, чтобы перезарядить."
        val FIELD_OF_VIEW = Math.toRadians(65.0).toFloat()
        init { AtmosphereDebug.configureFromProperties() }
    }

    private val player = Player()
    private val staticImages = StaticImageCache(imageServer)
    private var input = PlayerInput()
    private val interactables = mutableListOf<InteractableObject>()
    private val horses = StableHorses()
    private val entities = mutableListOf<CombatEntity>()
    private var displayMessage: String? = null
    private var messageTimer = 0f
    private var detentionFade = 0f
    private var detentionFine = 0
    private var surrenderGold: Int? = null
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
    private val scenePass = ScenePass()
    private val terrain = TerrainChunks()
    private val worldMap = WorldMap()
    private val offlineAdventure = AdventureState()
    private val battleFeedback = BattleFeedback()
    private val stepCadence = StepCadence()
    private var latestCombat = 0L
    private var offlineRespawn = 0
    private val offlineGuard = SwordGuard()
    private var combatNanos = 0L
    private var counterTime = 0f
    private data class LocalShot(
        val projectile: Flintlock.Projectile, val hostile: Boolean, val damageFactor: Float = 1f,
    )
    private val localShots = mutableListOf<LocalShot>()
    private var localLoaded = true
    private var localAmmo = 0
    private var localReload = 0f
    private var offlineSwordDurability = Durability.MAX
    private var offlinePistolDurability = Durability.MAX
    private val offlineShop = listOf(ShopEntry(0, GameItems.PISTOL_AMMO, "Пуля для пистолета", Flintlock.AMMO_PRICE))
    private val shopCatalog get() = link?.snapshot?.shop ?: offlineShop
    private val loaded get() = selfSnapshot?.pistolLoaded ?: localLoaded
    private val reloadLeft get() = selfSnapshot?.reloadSeconds ?: localReload
    private val spareRounds: Int
        get() {
            val frame = lastServerSnapshot ?: return localAmmo
            val ammoId = frame.shop.firstOrNull { it.type == GameItems.PISTOL_AMMO }?.itemId
            return frame.inventory.count { it.itemId == ammoId }
        }
    private var offlineProgress = CharacterProgress.START
    private var offlineWounds = Wounds.NONE
    private var offlineBleedCarry = 0f
    private var awaitingBandage = false
    private val characterProgress
        get() = if (link == null) offlineProgress else lastServerSnapshot?.progress
    private val progressSounds = ProgressSoundTracker()
    private val adventure: AdventureSnapshot?
        get() = if (link == null) offlineAdventure.snapshot() else lastServerSnapshot?.adventure
    private val churchDoors = ChurchDoors()
    private var localBell = 0
    private var localLaboratory = Laboratory.UNSTARTED
    private val selfSnapshot get() = lastServerSnapshot?.let { frame ->
        frame.players.firstOrNull { it.id == frame.selfId }
    }
    private val swordDurability get() = selfSnapshot?.swordDurability ?: offlineSwordDurability
    private val pistolDurability get() = selfSnapshot?.pistolDurability ?: offlinePistolDurability
    private val bellStage get() = selfSnapshot?.bellQuest ?: localBell
    private val labStage get() = selfSnapshot?.laboratory ?: localLaboratory

    private fun QuestInteraction.inReach() = near(player.position.x, player.position.y, player.position.z)

    private fun bellTarget() = BellQuest.Target.entries.firstOrNull {
        (it == BellQuest.Target.PRIEST || bellStage == BellQuest.SEARCH) && it.inReach()
    }

    private fun nearbyStation() = Laboratory.Station.entries.firstOrNull { it.inReach() }

    private fun interactWithNearbyQuest(): Boolean {
        val target = bellTarget() ?: nearbyStation() ?: return false
        interactQuest(target)
        return true
    }

    private fun interactQuest(target: QuestInteraction) {
        val stage = when (target) {
            is BellQuest.Target -> bellStage
            is Laboratory.Station -> labStage
        }
        val guardianDefeated = target == Laboratory.Station.SAMPLE && entities.any { it.guardian && it.isDead }
        val change = target.advance(stage, guardianDefeated)
        if (link != null) {
            if (target is Laboratory.Station || change != null) link.interact(target.id, player.respawnCount)
            if (target is BellQuest.Target && change != null) return
        } else if (change != null) {
            player.gold += if (target is Laboratory.Station) target.payout(change, offlineProgress) else change.gold
            when (target) {
                is BellQuest.Target -> localBell = change.stage
                is Laboratory.Station -> {
                    localLaboratory = change.stage
                    offlineProgress = target.practice(offlineProgress, change.stage)
                }
            }
            if (change.xp > 0) player.gainXp(change.xp)
        }
        val message = when (target) {
            is BellQuest.Target -> if (stage == BellQuest.DONE) "Матвей — Не всякий звон зовёт к молитве."
                else BellQuest.message(bellStage)
            is Laboratory.Station -> if (target == Laboratory.Station.SAMPLE && labStage == Laboratory.BRIEFED)
                "Шкаф заперт. Одолей сторожа с оранжевым кольцом." else Laboratory.journal(labStage)
        }
        val observation = if (target is Laboratory.Station) characterProgress?.let { target.observation(it, stage) } else null
        showNotice(observation ?: message)
    }

    private val residents = Residents()
    private fun nearbyCitizen() = if (nearbyStation() == null &&
        !GameItems.isNearMerchant(player.position.x,player.position.z))
        residents.nearest(player.position) else null

    private var mapOpen = false
    private var mapDragging = false
    private val camera = FollowCamera()
    private var previousMouseX: Float? = null
    private var isOverlayOpen = mainMenu
    private val overlayMenu = OverlayMenu(
        mainMenu = mainMenu,
        onContinue = { if (mainMenu) finish(Destination.PLAY) else setPaused(false) },
        onNetwork = { finish(Destination.NETWORK) },
        onReturnToMenu = { finish(Destination.MAIN_MENU) },
        onExit = { finish(Destination.EXIT) },
        graphics = graphics,
        onChangeResolution = ::cycleResolution,
        onToggleFullscreen = { toggleFullscreen() },
    )

    // Интерфейс: открытая панель и контекстное меню по правой кнопке
    private enum class UiMode { NONE, SHOP, INVENTORY, ATTRIBUTES, QUESTS }
    private var uiMode = UiMode.NONE
    private var cursorX = 0f
    private var cursorY = 0f
    private var displayedFps = 0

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
            if (!mainMenu) {
                staticImages.load("heart-hp")
                staticImages.load("lung-stamina")
                staticImages.load("wound-arm")
                staticImages.load("wound-leg")
                staticImages.load("bleeding-arm")
                staticImages.load("bleeding-leg")
                staticImages.load("hotbar-saber")
                staticImages.load("hotbar-pistol")
                staticImages.load("skills-atlas")
                staticImages.load("skills-revised-atlas")
            }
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

            val controls = overlayMenu.controls
            val bindings = controls.bindings
            fun attack(action: Int) {
                if (action == GLFW_RELEASE) attacking = false
                if (action == GLFW_PRESS && !isOverlayOpen && !mapOpen && uiMode == UiMode.NONE) {
                    attackPressed = true
                    attacking = true
                }
            }

            glfwSetKeyCallback(window) { _, physical, _, action, _ ->
                if (detentionFade > 0f && action != GLFW_RELEASE) return@glfwSetKeyCallback
                if (controls.open && physical != GLFW_KEY_ESCAPE) {
                    if (action == GLFW_PRESS) controls.capture(physical)
                    return@glfwSetKeyCallback
                }
                val key = if (physical == GLFW_KEY_ESCAPE) physical else bindings.action(physical)
                    ?: return@glfwSetKeyCallback
                if (key == ATTACK) {
                    attack(action)
                    return@glfwSetKeyCallback
                }
                if (key == GLFW_KEY_F6 && action == GLFW_PRESS) {
                    RenderQuality.cycle()
                    return@glfwSetKeyCallback
                }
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
                            player.ridingHorseId != 0L -> dismountRider()
                            nearbyMountableHorse() != null -> mountRider(nearbyMountableHorse()!!)
                            surrenderToGuard() -> Unit
                            lootNearbyCorpse() -> Unit
                            interactWithNearbyQuest() -> Unit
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

                        GLFW_KEY_K -> if (action == GLFW_PRESS) togglePanel(UiMode.ATTRIBUTES)
                        GLFW_KEY_J -> if (action == GLFW_PRESS) togglePanel(UiMode.QUESTS)
                        GLFW_KEY_R -> if (action == GLFW_PRESS && uiMode == UiMode.NONE) reloadPistol()
                        GLFW_KEY_X -> if (action == GLFW_PRESS && uiMode == UiMode.NONE && !player.isDead) selectWeapon(Weapon.HOLSTERED)
                        GLFW_KEY_Q -> if (action == GLFW_PRESS && uiMode == UiMode.NONE) requestDodge()
                        GLFW_KEY_F1 -> if (action == GLFW_PRESS && uiMode == UiMode.NONE) selectStance(CombatStance.AGGRESSIVE)
                        GLFW_KEY_F2 -> if (action == GLFW_PRESS && uiMode == UiMode.NONE) selectStance(CombatStance.DEFENSIVE)
                        GLFW_KEY_F3 -> if (action == GLFW_PRESS && uiMode == UiMode.NONE) selectStance(CombatStance.NEUTRAL)
                        in GLFW_KEY_1..GLFW_KEY_8 -> if (action == GLFW_PRESS) {
                            val slot = key - GLFW_KEY_1
                            if (uiMode == UiMode.SHOP) {
                                if (slot in 0..7) buyByIndex(slot)
                            } else if (uiMode == UiMode.NONE && !player.isDead) {
                                when (slot) {
                                    0 -> selectWeapon(Weapon.SWORD)
                                    1 -> selectWeapon(Weapon.PISTOL)
                                }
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
                val physical = -2 - button
                if (controls.open && action == GLFW_PRESS && controls.capture(physical)) return@glfwSetMouseButtonCallback
                if (button == GLFW_MOUSE_BUTTON_LEFT && action == GLFW_RELEASE) dressing.dragging = false
                if (bindings.action(physical) == ATTACK) attack(action)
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
                        else -> Unit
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
                        if (note == "Не удалось использовать предмет") awaitingBandage = false
                        if (note == "Вы сдались стражнику") {
                            val remainingGold = link.snapshot.players.firstOrNull { it.id == link.selfId }?.gold ?: 0
                            detentionFine = ((surrenderGold ?: 0) - remainingGold).coerceAtLeast(0)
                            surrenderGold = null
                            detentionFade = 4f
                            input = PlayerInput()
                            attacking = false
                            attackPressed = false
                        } else {
                            if (note == "Не удалось сдаться стражнику") surrenderGold = null
                            displayMessage = note
                            messageTimer = 2f
                        }
                    }
                    player.updateAnimations(dt)
                    serverCreeps.values.forEach { it.updateVisuals(dt) }
                    remotePlayers.values.forEach { it.updateAnimations(dt) }
                    for (remote in remotePlayers.values) {
                        if (remote.consumeSwingSound()) {
                            val gain = (0.55f * (1f - player.position.distance(remote.position) / 28f))
                                .coerceIn(0f, 0.55f)
                            if (gain > 0f) GameAudio.play("swing_sword.wav", gain)
                        }
                    }
                }
                horses.update(dt)

                val canFight = detentionFade <= 0f && !mapOpen && !isOverlayOpen && !player.isDead &&
                    !player.dodging && uiMode == UiMode.NONE && player.ridingHorseId == 0L
                player.swordSkill = characterProgress?.skillLevel(Skill.ONE_HANDED) ?: 0
                val wasBlocking = player.blocking
                player.blocking = canFight && player.weapon == Weapon.SWORD && player.weaponReady &&
                    !Durability.isBroken(swordDurability) &&
                    characterProgress?.let(CombatRules::canBlock) == true && bindings.blockHeld(window)
                if (!canFight) attacking = false
                if (player.isDead) player.combo.reset()
                else if (!canFight || player.blocking || !player.weaponReady || player.weapon != Weapon.SWORD ||
                    Durability.isBroken(swordDurability)) {
                    player.combo.cancel()
                    player.combo.advance(dt)
                } else {
                    val previousSwing = player.combo.swingSerial
                    val wasLinking = player.combo.linking
                    val held = attacking
                    val paySwing = {
                        player.spendAttackStamina(characterProgress?.skillLevel(Skill.ONE_HANDED) ?: 0)
                    }
                    if (player.combo.advance(dt, held, paySwing)) {
                        if (link == null) attackOffline() else link.attack(player.respawnCount)
                    }
                    if (player.combo.consumeSwingSound()) GameAudio.play("swing_sword.wav", 0.55f)
                    if (attackPressed || (held && player.attackCooldown == 0f)) player.combo.press(paySwing)
                    if (!wasLinking && player.combo.linking) link?.swordLink(player.respawnCount)
                    if (player.combo.swingSerial != previousSwing) {
                        link?.swordWindup(player.respawnCount, player.combo.stage, player.combo.linkedFromPrevious)
                    }
                }
                if (canFight && attackPressed && player.weapon == Weapon.PISTOL) firePistol()
                attackPressed = false
                churchDoors.update(dt,churchDoors.near(player.position) ||
                    remotePlayers.values.any { churchDoors.near(it.position) })

                var recordedWalking: String? = null
                var swimming = false
                if (detentionFade <= 0f && !mapOpen && !isOverlayOpen && !player.isDead && uiMode == UiMode.NONE) {
                    val solids = interactables + merchant + serverChests.values
                    val wasOnGround = player.onGround
                    val wasInWater = WaterAudio.inWater(player.position.x, player.position.y, player.position.z)
                    val beforeStepX = player.position.x
                    val beforeStepZ = player.position.z
                    player.update(dt, input, solids, churchDoors.passable)
                    val moved = kotlin.math.hypot(player.position.x-beforeStepX,player.position.z-beforeStepZ)
                    val inWater = WaterAudio.inWater(player.position.x, player.position.y, player.position.z)
                    if (wasOnGround && !player.onGround && player.velocity.y > 0f && !inWater)
                        GameAudio.play("jump_in_grass.wav",0.55f)
                    if (!wasInWater && inWater && !player.onGround && player.velocity.y < -1f)
                        GameAudio.play("jump_in_water.wav", 0.8f)
                    if (player.ridingHorseId != 0L) {
                        // Копыта не шуршат человеческими шагами: верховая езда идёт своим ходом.
                        stepCadence.advance(0f, false, false)
                    } else if (inWater) {
                        // The hero is wading/swimming rather than walking on the bank: no grass steps on the lake bed.
                        stepCadence.advance(0f, false, false)
                        swimming = moved > 0.003f
                    } else {
                        val surface = Footsteps.surface(player.position.x,player.position.z)
                        if (player.onGround && moved > 0.003f) {
                            val running = moved/dt.coerceAtLeast(0.001f) > Player.MOVE_SPEED*1.25f
                            if (surface != StepSurface.WOOD) recordedWalking =
                                (if (running) "run" else "step") + (if (surface == StepSurface.STONE) "_on_concrete.wav" else "_on_grass.wav")
                        }
                        if (stepCadence.advance(moved,player.onGround,player.isCrouching) && surface == StepSurface.WOOD)
                            Footsteps.play(surface,player.isCrouching)
                    }
                }
                horses.syncOwnRider(player.ridingHorseId, player)
                val nearTrees = WorldCollision.trees.any {
                    val dx = it.x-player.position.x
                    val dz = it.z-player.position.z
                    dx*dx+dz*dz < 64f
                }
                val soundActive = !mainMenu && !isOverlayOpen && !player.isDead
                if (player.consumeLevelUpSound() && soundActive) GameAudio.play("levelup.wav", 0.85f)
                if (!mainMenu) {
                    val cues = progressSounds.advance(characterProgress)
                    if (soundActive) {
                        for (attribute in cues.attributes)
                            GameAudio.play(SynthSfx.attributeSound(attribute), 0.75f)
                        for (skill in cues.skills)
                            GameAudio.play(SynthSfx.skillSound(skill), 0.55f)
                    }
                }
                if (!mainMenu) {
                    val armed = (remotePlayers.values + player)
                        .filter { !it.isDead && it.weapon != Weapon.HOLSTERED }
                        .map { it.position }
                    residents.update(System.currentTimeMillis()/1000.0, player.position.takeIf { soundActive }, armed)
                }
                if (soundActive && link == null) residents.reactToWeapon(System.currentTimeMillis()/1000.0,player.position,player.weapon != Weapon.HOLSTERED)
                GameAudio.setMix(GameAudio.Mix(active = soundActive,
                    walking = recordedWalking, quiet = player.isCrouching, exhausted = player.exhausted,
                    night = 1f-daylight(), leaves = if (nearTrees) 1f else 0f,
                    swimming = swimming && WaterAudio.inWater(player.position.x, player.position.y, player.position.z),
                    lake = WaterAudio.lakeProximity(player.position.x, player.position.z),
                    npcSteps = residents.people.mapIndexedNotNull { index,npc ->
                        val distance = player.position.distance(npc.pos)
                        if (!npc.walking || distance >= 10f) null
                        else index to (0.7f*(1f-distance/10f)*(1f-distance/10f))
                    }.toMap()))
                if ((!mapOpen && !isOverlayOpen && !player.isDead && uiMode == UiMode.NONE) || wasBlocking) {
                    link?.setPose(
                        player.position.x, player.position.y, player.position.z, player.yaw, player.respawnCount,
                        player.blocking, player.sprintingNow, player.isCrouching,
                        player.gallopingNow && player.ridingHorseId != 0L,
                    )
                }

                if (link == null && !isOverlayOpen) {
                    if (offlineRespawn != player.respawnCount) {
                        counterTime = 0f
                        localReload = 0f
                        player.pistolReloading = false
                        player.equip(Weapon.SWORD)
                        player.resetStance()
                        offlineRespawn = player.respawnCount
                    }
                    player.wounds = offlineWounds
                    updateOfflineCombat(dt)
                    if (player.isDead && player.ridingHorseId != 0L)
                        horses.dismountLocal(player, placeAtSide = false)
                    val bleedingBefore = offlineWounds
                    offlineWounds = WoundRules.tick(offlineWounds, dt, offlineProgress)
                    player.wounds = offlineWounds
                    if (!player.isDead) {
                        WoundRules.notice(bleedingBefore, offlineWounds)?.let { showNotice(it, 4f) }
                    }
                    if (!player.isDead && bleedingBefore.bleeding) {
                        val drained = WoundRules.drain(bleedingBefore, dt, offlineBleedCarry)
                        offlineBleedCarry = drained.second
                        if (drained.first > 0) {
                            player.hp = maxOf(0, player.hp - drained.first)
                            hurtOfflinePlayer(0)
                        }
                    }
                }
                if (!isOverlayOpen) battleFeedback.update(dt)

                // FPS в заголовке
                fpsFrames++
                fpsSeconds += frameSeconds
                if (fpsSeconds >= 0.5f) {
                    displayedFps = (fpsFrames / fpsSeconds).toInt()
                    glfwSetWindowTitle(window, "$baseTitle | $displayedFps FPS | ${bindings.label(GLFW_KEY_F6)} ${RenderQuality.current.label}")
                    fpsFrames = 0
                    fpsSeconds = 0f
                }

                if (messageTimer > 0f) {
                    messageTimer -= dt
                    if (messageTimer <= 0f) displayMessage = null
                }
                if (detentionFade > 0f) {
                    val before = detentionFade
                    detentionFade = (detentionFade - dt).coerceAtLeast(0f)
                    if (before > 1f && detentionFade <= 1f)
                        showNotice("Вы провели время в тюрьме. Штраф: $detentionFine золота", 5f)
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
                        if (!mapOpen) scenePass.begin(width[0], height[0], skyState().daylight, AtmosphereDebug.weather(worldMillis()).rainAmount)
                        glViewport(0, 0, width[0], height[0])
                        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)

                        val matrix = stack.mallocFloat(16)
                        glMatrixMode(GL_PROJECTION)
                        val projection = Matrix4f().perspective(FIELD_OF_VIEW,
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

                        if (!mapOpen) try {
                            drawScene(cameraPos, projection.mul(viewMatrix))
                        } finally { scenePass.finish() }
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
            GameAudio.stop()
            if (window != 0L) {
                scenePass.dispose()
                terrain.dispose()
                battleFeedback.dispose()
                worldMap.dispose()
                Materials.dispose()
                GlbModels.dispose()
                ObjModels.dispose()
                Ui.dispose()
                glfwDestroyWindow(window)
            }
            glfwTerminate()
        }
        return destination
    }

    private fun togglePanel(mode: UiMode) {
        val available = if (mode == UiMode.ATTRIBUTES) characterProgress != null else adventure != null
        when {
            uiMode == mode -> closeUi()
            !available -> {
                if (uiMode != UiMode.NONE) closeUi()
                showNotice("Для этой панели обнови игровой сервер")
            }
            !player.isDead -> openUi(mode)
        }
    }

    private fun navigateNotebook(tab: String) {
        val mode = when (tab) {
            "attributes", "skills" -> UiMode.ATTRIBUTES
            "journal" -> UiMode.QUESTS
            "inventory" -> UiMode.INVENTORY
            else -> return
        }
        if ((mode == UiMode.ATTRIBUTES && characterProgress == null) ||
            (mode == UiMode.QUESTS && adventure == null)) {
            showNotice("Для этой панели обнови игровой сервер")
            return
        }
        if (mode == UiMode.ATTRIBUTES) CharacterPanel.showSkills(tab == "skills")
        openUi(mode)
    }

    private fun raiseAttribute(attribute: Attribute, target: Int) {
        if (player.isDead) return
        if (link != null) {
            val queued = link.offer(GameProtocol.raiseAttributeRequest(link.selfId, attribute, target),
                "${attribute.title} • $target / ${CharacterProgress.MAX_ATTRIBUTE}",
                "Повышение атрибута недоступно", retryable = true)
            if (!queued) showNotice("Не удалось отправить запрос")
        } else {
            offlineProgress.raise(attribute, player.level, target)?.let { offlineProgress = it }
        }
    }

    private fun talkToMerchant() {
        if (link != null) {
            link.interact(GameItems.MERCHANT_ID, player.respawnCount)
            return
        }
        val talk = AdventureRules.talkToMerchant(offlineAdventure, offlineProgress)
        offlineProgress = talk.progress
        if (talk.completed) {
            player.gold += talk.gold
            player.gainXp(talk.xp)
            showNotice("Задание выполнено: ${FirstQuest.title}")
            GameAudio.play(SynthSfx.QUEST_COMPLETED, 0.7f)
        } else if (talk.accepted) {
            showNotice("Получено задание: ${FirstQuest.title}")
            GameAudio.play(SynthSfx.QUEST_ACCEPTED, 0.65f)
        }
    }

    private fun onOfflineKill(entity: CombatEntity, skill: Skill = Skill.ONE_HANDED) {
        val kill = AdventureRules.afterCreepKill(
            offlineAdventure, offlineProgress, localLaboratory, entity.bandit, entity.guardian, skill,
        )
        offlineProgress = kill.progress
        localLaboratory = kill.laboratory
        if (kill.unlockedCabinet) showNotice(Laboratory.journal(localLaboratory))
        entity.lootGold = kill.gold
        entity.looted = false
    }

    private fun recordLocal(
        kind: CombatKind, amount: Int, x: Float = player.position.x, y: Float = player.position.y + 1.5f,
        z: Float = player.position.z,
    ) {
        battleFeedback.record(CombatEvent(++latestCombat, kind, amount, x, y, z,
            player.position.x, player.position.y + 0.95f, player.position.z), player.position)
    }

    private fun surrenderToGuard(): Boolean {
        val server = link ?: return false
        val guard = server.snapshot.entities.firstOrNull {
            it.type == WorldRules.CITY_GUARD_TYPE && it.windup && it.hp >= 3 &&
                player.position.distanceSquared(it.x,it.y,it.z) <= 9f
        } ?: return false
        surrenderGold = selfSnapshot?.gold ?: 0
        if (!server.offer(GameProtocol.interactRequest(server.selfId,guard.id),
                "Вы сдались стражнику", "Не удалось сдаться стражнику")) {
            surrenderGold = null
            showNotice("Не удалось отправить запрос")
        }
        return true
    }

    private fun lootNearbyCorpse(): Boolean {
        val range = WorldRules.INTERACTION_RANGE
        if (link != null) {
            val corpse = link.snapshot.entities.filter { it.isDead &&
                it.type in listOf(WorldRules.CREEP_TYPE, Flintlock.BANDIT_TYPE) }
                .minByOrNull { player.position.distanceSquared(it.x,it.y,it.z) } ?: return false
            if (player.position.distanceSquared(corpse.x,corpse.y,corpse.z) > range*range) return false
            link.interact(corpse.id,player.respawnCount)
        } else {
            val corpse = entities.filter { it.isDead && !it.looted }
                .minByOrNull { player.position.distanceSquared(it.position) } ?: return false
            if (player.position.distanceSquared(corpse.position) > range*range) return false
            player.gold += corpse.lootGold
            if (corpse.bandit) localAmmo++
            corpse.looted = true
            showNotice("Найдено золото — ${corpse.lootGold}" + if (corpse.bandit) " · пуля" else "")
        }
        return true
    }

    private fun showNotice(text: String, duration: Float = 3f) {
        displayMessage = text
        messageTimer = duration
    }

    private fun nearbyMountableHorse(): StableHorses.View? =
        if (player.isDead || player.ridingHorseId != 0L) null else horses.nearestMountable(player.position)

    private fun mountRider(horse: StableHorses.View) {
        if (link != null) {
            link.ride(horse.id)
            return
        }
        horses.mountLocal(horse, player)
        isCrouching = false
        player.isCrouching = false
        showNotice("Вы в седле: ${horse.name}. W — вперёд, A/D — поворот, Shift — галоп, Пробел — прыжок.", 4.5f)
    }

    private fun dismountRider() {
        if (link != null) {
            link.ride(0L)
            return
        }
        val horse = horses.dismountLocal(player)
        if (horse != null) showNotice("Вы спешились: ${horse.name}", 2f)
    }

    /**
     * Множитель скрытой атаки для цели в одиночной игре или null, если удар
     * не скрытый. Условия те же, что на сервере: враг ещё не заметил героя,
     * герой за его спиной, смотрит на него и между ними нет стены.
     */
    private fun offlineBackstabMultiplier(entity: CombatEntity): Float? {
        if (entity.isDead || !entity.isUnaware()) return null
        val dx = player.position.x - entity.position.x
        val dz = player.position.z - entity.position.z
        // Логическое направление взгляда крипа в одиночной игре — (sin yaw, cos yaw).
        if (!StealthRules.inBackArc(sin(entity.yaw), cos(entity.yaw), dx, dz)) return null
        if (!WorldRules.facingAttack(player.yaw, -dx, -dz)) return null
        if (!Flintlock.bladeClear(player.feet(), entity.feet())) return null
        return StealthRules.backstabMultiplier(
            offlineProgress.attribute(Attribute.DEXTERITY), offlineProgress.skillLevel(Skill.STEALTH),
        )
    }

    private fun attackOffline() {
        if (Durability.isBroken(offlineSwordDurability)) {
            showNotice("Клинок сломан — нужен ремонт у мастера")
            return
        }
        if (!WoundRules.swordHits(player.wounds, kotlin.random.Random.nextFloat())) {
            // Замах рядом с врагом выдаёт героя, даже если раненый клинок сорвался.
            for (entity in entities) {
                if (entity.isDead) continue
                val dx = entity.position.x - player.position.x
                val dz = entity.position.z - player.position.z
                if (dx * dx + dz * dz <= Player.ATTACK_RANGE * Player.ATTACK_RANGE) entity.alert(player.position)
            }
            player.pulseWoundedArm()
            showNotice("Удар сорвался: раненая рука не слушается")
            return
        }
        val kind = CombatRules.swordHit(offlineProgress, counterTime > 0f)
        val surprised = entities.filter { !it.isDead && offlineBackstabMultiplier(it) != null }.toSet()
        val hits = player.attack(
            entities, kind, offlineProgress.meleeDamageBonus(),
            backstab = ::offlineBackstabMultiplier,
            weaponFactor = Durability.factor(offlineSwordDurability),
        )
        if (hits.isNotEmpty()) {
            counterTime = 0f
            offlineSwordDurability = Durability.wear(offlineSwordDurability, Durability.SWORD_HIT_WEAR)
        }
        for ((entity, damage) in hits) {
            val hitKind = if (entity in surprised) CombatKind.BACKSTAB else kind
            val target = entity.position
            recordLocal(hitKind, damage, target.x, target.y + 0.85f, target.z)
            // Жертва реагирует сразу: разворачивается к обидчику и запоминает его.
            entity.alert(player.position)
            if (entity.isDead) onOfflineKill(entity)
        }
    }

    private fun selectWeapon(weapon: Weapon) {
        if (player.ridingHorseId != 0L) {
            showNotice("В седле оружие остаётся в ножнах", 1.8f)
            return
        }
        if (link != null && !link.snapshot.supportsWeapons) {
            showNotice("Сервер не поддерживает смену оружия. Обновите сервер.")
            return
        }
        if (player.weapon == weapon) showNotice(if (weapon == Weapon.SWORD) "Меч уже в руке" else "Пистолет уже в руке")
        if (link != null) link.equipWeapon(weapon)
        else if (player.weapon != weapon) {
            GameAudio.weaponChange(player.weapon,weapon)
            player.equip(weapon)
            localReload = 0f
            player.pistolReloading = false
            counterTime = 0f
        }
    }

    /**
     * Смена стойки. В сети цену и откат проверяет сервер, а клиент покажет её
     * после подтверждения снимком; в одиночной игре действуют те же общие правила.
     */
    private fun selectStance(stance: CombatStance) {
        if (player.isDead) return
        if (player.ridingHorseId != 0L) {
            showNotice("В седле не до боевых стоек", 1.5f)
            return
        }
        if (player.stance == stance) {
            showNotice("Стойка уже: ${stance.title}", 1.5f)
            return
        }
        if (link != null) {
            link.stance(player.respawnCount, stance)
            return
        }
        if (player.switchStance(stance)) showNotice("Стойка: ${stance.title}", 1.8f)
        else showNotice("На смену стойки пока не хватает сил", 1.8f)
    }

    /**
     * Уклонение отзывчивое, но не самовольное: локальный прогноз запускает рывок,
     * а сервер получает ту же команду с осями ввода и yaw из ближайшего POSE.
     * Если сервер откажет, снимок без новой серии откатит прогноз в [Player].
     */
    private fun requestDodge() {
        if (!player.dodge(input)) return
        val connection = link ?: return
        val forward = input.forward.compareTo(input.backward)
        val strafe = input.right.compareTo(input.left)
        connection.dodge(player.respawnCount, forward, strafe)
        player.awaitDodgeAck()
    }

    private fun reloadPistol() {
        if (player.isDead || player.weapon != Weapon.PISTOL || !player.weaponReady || loaded || reloadLeft > 0f) return
        if (spareRounds == 0) {
            showNotice("Нет пуль. Их можно купить у торговца.")
            return
        }
        GameAudio.play("reload_pistol.wav", 0.8f)
        if (link != null) link.reloadPistol()
        else {
            localReload = Flintlock.reloadSeconds(offlineProgress.skillLevel(Skill.PISTOLS))
            player.pistolReloading = true
        }
    }

    private fun firePistol() {
        if (!player.weaponReady || reloadLeft > 0f) return
        if (Durability.isBroken(pistolDurability)) {
            showNotice("Пистолет сломан — нужен ремонт у мастера")
            return
        }
        if (!loaded) {
            showNotice("Пистолет пуст")
            return
        }
        val target = Vector3f(player.position.x, player.eyeHeight() - 0.27f * player.crouchAmount, player.position.z)
        val pitch = camera.pistolPitch(player.feet(), target, player.yaw)
        if (link != null) link.firePistol(pitch)
        else {
            localLoaded = false
            val factor = Durability.factor(offlinePistolDurability)
            val spreadFactor = Durability.spreadMultiplier(offlinePistolDurability)
            offlinePistolDurability = Durability.wear(offlinePistolDurability, Durability.PISTOL_SHOT_WEAR)
            val skill = offlineProgress.skillLevel(Skill.PISTOLS)
            if (Flintlock.misfires(skill, kotlin.random.Random.nextFloat())) {
                val origin = Flintlock.muzzle(player.feet())
                recordLocal(CombatKind.MISFIRE, 0, origin.x, origin.y, origin.z)
                player.misfireAnimation()
                showNotice(MISFIRE_NOTICE, 3.5f)
            } else {
                val spread = WoundRules.pistolSpread(
                    Flintlock.spread(offlineProgress.attribute(Attribute.DEXTERITY), skill),
                    player.wounds,
                ) * spreadFactor
                makeLocalShot(player.feet(), player.yaw, pitch, spread, hostile = false, damageFactor = factor)
                player.shotAnimation()
            }
        }
    }

    private fun makeLocalShot(
        feet: ShotPoint, yaw: Float, pitch: Float, spread: Float, hostile: Boolean, damageFactor: Float = 1f,
    ) {
        val origin = Flintlock.muzzle(feet)
        localShots += LocalShot(Flintlock.fire(origin, yaw, pitch, spread), hostile, damageFactor)
        recordLocal(CombatKind.SHOT, 0, origin.x, origin.y, origin.z)
        residents.reactToShot(System.currentTimeMillis()/1000.0,origin.x,origin.y,origin.z)
    }

    private fun advanceLocalShots(dt: Float) {
        if (localShots.isEmpty()) return
        val targets = entities.mapIndexedNotNull { index, entity ->
            if (entity.isDead) null else ShotTarget(index.toLong(), entity.feet(),
                if (entity.bandit) 0.31f else 0.35f, if (entity.bandit) 1.55f else 1.4f)
        }
        val playerTarget = if (player.isDead) emptyList() else listOf(ShotTarget(0, player.feet(), 0.31f, 1.5f))
        val shots = localShots.iterator()
        while (shots.hasNext()) {
            val shot = shots.next()
            val impact = shot.projectile.advance(dt, if (shot.hostile) playerTarget else targets) ?: continue
            shots.remove()
            val id = impact.targetId ?: continue
            val damage = maxOf(1, (Flintlock.damage(impact.elapsed, shot.hostile) * shot.damageFactor).toInt())
            if (shot.hostile) {
                if (!player.isDead) hurtOfflinePlayer(player.takeDamage(damage))
            } else {
                val target = entities[id.toInt()]
                if (target.isDead) continue
                val dealt = minOf(StanceRules.outgoingDamage(damage, player.stance), target.hp)
                target.hp -= dealt
                recordLocal(CombatKind.SHOT_HIT, dealt, impact.point.x, impact.point.y, impact.point.z)
                if (target.hp == 0) {
                    target.isDead = true
                    target.deathTime = 0f
                    player.gainXp(CombatRules.CREEP_XP_REWARD)
                    onOfflineKill(target, Skill.PISTOLS)
                }
            }
        }
    }

    private fun hurtOfflinePlayer(taken: Int) {
        if (taken > 0) recordLocal(CombatKind.HURT, taken)
        if (taken > 0) {
            val before = offlineWounds
            offlineWounds = WoundRules.consider(
                taken, offlineWounds, offlineProgress,
                kotlin.random.Random.nextFloat(), kotlin.random.Random.nextFloat(),
                kotlin.random.Random.nextFloat(), kotlin.random.Random.nextFloat(),
                kotlin.random.Random.nextFloat(),
            )
            player.wounds = offlineWounds
            WoundRules.notice(before, offlineWounds)?.let { showNotice(it, 4f) }
        }
        if (player.hp != 0) return
        player.isDead = true
        offlineWounds = Wounds.NONE
        offlineBleedCarry = 0f
        player.wounds = Wounds.NONE
        counterTime = 0f
        player.respawnTimer = Player.RESPAWN_TIME
        localReload = 0f
        player.pistolReloading = false
    }

    private fun updateOfflineCombat(dt: Float) {
        combatNanos += (dt * 1e9).toLong()
        val now = combatNanos
        offlineGuard.update(player.blocking, now)
        advanceLocalShots(dt)
        if (localReload > 0f) {
            localReload = (localReload - dt).coerceAtLeast(0f)
            if (localReload == 0f) {
                localAmmo--
                localLoaded = true
                player.pistolReloading = false
            }
        }
        counterTime = (counterTime - dt).coerceAtLeast(0f)
        for (entity in entities) {
            entity.update(dt, player.position,
                offlineProgress.detectionRange(player.wardrobe.detectionRange), player.isCrouching)
            entity.position.x = entity.position.x.coerceIn(-WorldCollision.MAP_LIMIT, WorldCollision.MAP_LIMIT)
            entity.position.z = entity.position.z.coerceIn(-WorldCollision.MAP_LIMIT, WorldCollision.MAP_LIMIT)
            entity.position.y = Terrain.height(entity.position.x, entity.position.z)
            if (entity.isDead) continue
            val damage = if (entity.bandit) {
                val action = entity.actArmed(
                    dt, player, offlineProgress.detectionRange(player.wardrobe.detectionRange + CombatRules.BANDIT_DETECTION_BONUS), now,
                    player.isCrouching,
                )
                if (action == BanditArms.Action.FIRE) {
                    val origin = Flintlock.muzzle(entity.feet())
                    val target = player.feet().let { it.copy(y = it.y + 1.05f) }
                    makeLocalShot(
                        entity.feet(), entity.yaw, Flintlock.pitch(origin, target), CombatRules.BANDIT_SHOT_SPREAD, hostile = true,
                    )
                }
                if (action == BanditArms.Action.SWING) entity.tryAttack(player, now) else 0
            } else if (!player.isDead) entity.tryAttack(player, now) else 0
            if (damage > 0) {
                val taken = player.takeDamage(damage) { reduced ->
                    val blocked = if (player.blocking && !entity.guardian) offlineGuard.absorb(reduced, player.yaw,
                        entity.position.x-player.position.x, entity.position.z-player.position.z, now, entity.windupAt,
                        offlineProgress, player.stance) else 0
                    if (blocked > 0) {
                        offlineSwordDurability = Durability.wear(offlineSwordDurability, Durability.PARRY_WEAR)
                        if (blocked == reduced) {
                            if (CombatRules.canCounter(offlineProgress)) counterTime = CombatRules.COUNTER_SECONDS
                            player.parryAnimation()
                            entity.stagger()
                            recordLocal(CombatKind.PARRY, reduced, y = player.position.y + 1.75f)
                            return@takeDamage reduced
                        }
                        recordLocal(CombatKind.ABSORBED, blocked, y = player.position.y + 1.75f)
                    }
                    blocked
                }
                hurtOfflinePlayer(taken)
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
                1 -> {
                    showNotice("Получено задание: ${FirstQuest.title}")
                    GameAudio.play(SynthSfx.QUEST_ACCEPTED, 0.65f)
                }
                2 -> showNotice("Вернись к торговцу")
                3 -> {
                    showNotice("Задание выполнено: ${FirstQuest.title}")
                    GameAudio.play(SynthSfx.QUEST_COMPLETED, 0.7f)
                }
            }
        }
        for (saved in frame.players) {
            if (saved.id == frame.selfId) {
                val previous = lastServerSnapshot?.players?.firstOrNull { it.id == frame.selfId }
                if (previous != null && !previous.isDead && saved.isDead && saved.gold < previous.gold)
                    showNotice("Штраф стражи: ${previous.gold - saved.gold} золота", 5f)
                if (lastServerSnapshot != null) GameAudio.weaponChange(player.weapon,saved.weapon)
                if (lastServerSnapshot == null) player.initializeLocal(saved) else player.applyServerState(saved)
                if (previous != null && previous.ridingHorseId != saved.ridingHorseId) {
                    if (saved.ridingHorseId != 0L) {
                        val horseName = HorseRules.spawn(saved.ridingHorseId)?.name ?: "лошадь"
                        isCrouching = false
                        player.isCrouching = false
                        showNotice("Вы в седле: $horseName. W — вперёд, A/D — поворот, Shift — галоп, Пробел — прыжок.", 4.5f)
                    } else {
                        showNotice("Вы спешились", 2f)
                    }
                }
                if (previous != null && !saved.isDead) {
                    val treated = awaitingBandage && previous.wounds != saved.wounds
                    if (treated) awaitingBandage = false
                    WoundRules.notice(previous.wounds, saved.wounds, treated)?.let { showNotice(it, 4f) }
                } else if (saved.isDead) {
                    awaitingBandage = false
                }
                link?.pendingWardrobe?.let { player.wardrobe = it }
                if (player.isDead && uiMode != UiMode.NONE) closeUi()
            } else {
                remotePlayers.getOrPut(saved.id, ::Player).adopt(saved)
            }
        }
        remotePlayers.keys.retainAll(frame.players.map { it.id }.toSet())
        residents.applyGuards(frame.entities.filter { it.type == WorldRules.CITY_GUARD_TYPE })
        residents.applyCivilians(frame.entities.filter { it.type == WorldRules.TOWN_RESIDENT_TYPE })

        val creeps = frame.entities.filter { it.type == WorldRules.CREEP_TYPE || it.type == Flintlock.BANDIT_TYPE }
        for (saved in creeps) serverCreeps.getOrPut(saved.id, ::CombatEntity).applyServerState(saved)
        serverCreeps.keys.retainAll(creeps.map { it.id }.toSet())

        for (event in frame.combat) {
            if (event.id > latestCombat) {
                val soundKind = combatSoundKind(event, frame.players)
                val heard = if (soundKind == event.kind) event else event.copy(kind = soundKind)
                battleFeedback.record(heard, player.position)
                if (event.kind == CombatKind.PARRY) {
                    val defender = if (event.defenderId == frame.selfId) player else remotePlayers[event.defenderId]
                    defender?.parryAnimation()
                    serverCreeps[event.attackerId]?.stagger()
                }
                if (event.kind == CombatKind.SHOT) {
                    residents.reactToShot(System.currentTimeMillis()/1000.0,event.x,event.y,event.z)
                    val at = ShotPoint(event.x, event.y, event.z)
                    (remotePlayers.values + player).minByOrNull { Flintlock.muzzle(it.feet()).distanceSquared(at) }
                        ?.takeIf { it.weapon == Weapon.PISTOL && Flintlock.muzzle(it.feet()).distanceSquared(at) < 0.35f * 0.35f }
                        ?.shotAnimation()
                }
                if (event.kind == CombatKind.MISFIRE) {
                    val shooter = event.attackerId?.let { id ->
                        if (id == frame.selfId) player else remotePlayers[id]
                    } ?: run {
                        val at = ShotPoint(event.x, event.y, event.z)
                        (remotePlayers.values + player).minByOrNull { Flintlock.muzzle(it.feet()).distanceSquared(at) }
                            ?.takeIf { it.weapon == Weapon.PISTOL &&
                                Flintlock.muzzle(it.feet()).distanceSquared(at) < 0.35f * 0.35f }
                    }
                    shooter?.misfireAnimation()
                    if (shooter === player) showNotice(MISFIRE_NOTICE, 3.5f)
                }
                if (event.kind == CombatKind.MISS) {
                    val swordsman = if (event.defenderId == frame.selfId) player else remotePlayers[event.defenderId]
                    swordsman?.pulseWoundedArm()
                    if (event.defenderId == frame.selfId) showNotice("Удар сорвался: раненая рука не слушается")
                }
                latestCombat = event.id
            }
        }
        for (saved in frame.chests) {
            val chest = serverChests.getOrPut(saved.id) { ChestView(saved) }
            if (saved.isOpen && !chest.interacted) chest.interact()
        }
        serverChests.keys.retainAll(frame.chests.map { it.id }.toSet())
        val beforeLab = labStage
        val beforeBell = bellStage
        val joined = lastServerSnapshot != null
        frame.worldTimeMillis?.let { worldTime = it; worldTimeReceived = System.nanoTime() }
        horses.applySnapshot(frame.horses, frame.selfId)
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

    private var worldTime = System.currentTimeMillis()
    private var worldTimeReceived = System.nanoTime()
    private fun worldMillis(): Long = AtmosphereDebug.time(
        worldTime + (System.nanoTime() - worldTimeReceived) / 1_000_000)
    private fun skyState(): SkyState = SkyCycle.state(worldMillis())
    private fun daylight(): Float = skyState().daylight

    private fun drawScene(cameraPos: Vector3f, viewProjection: Matrix4f) {
        val time = glfwGetTime().toFloat()
        val sky = skyState()
        val weather = AtmosphereDebug.weather(worldMillis())
        val wind = WindCycle.state(worldMillis(), weather)
        val wetness = WetnessCycle.state(worldMillis())
        val shadowCharacters = ArrayList<DynamicShadows.Character>()
        fun addShadow(x: Float, y: Float, z: Float, radius: Float, height: Float) {
            shadowCharacters += DynamicShadows.Character(x, y, z, radius, height)
        }
        if (!player.isDead) {
            if (player.ridingHorseId != 0L)
                addShadow(player.position.x, player.position.y, player.position.z, 0.84f, 2.55f)
            else addShadow(player.position.x, player.position.y, player.position.z, 0.34f, 1.78f)
        }
        for (remote in remotePlayers.values) if (!remote.isDead) {
            if (remote.ridingHorseId != 0L)
                addShadow(remote.position.x, remote.position.y, remote.position.z, 0.84f, 2.55f)
            else addShadow(remote.position.x, remote.position.y, remote.position.z, 0.34f, 1.78f)
        }
        for (horse in horses.all()) if (horse.riderId == 0L)
            addShadow(horse.x, horse.y, horse.z, 0.82f, 2.0f)
        for (entity in entities) if (!entity.isDead)
            addShadow(entity.position.x, entity.position.y, entity.position.z, 0.42f, 1.55f)
        for (entity in serverCreeps.values) if (!entity.isDead)
            addShadow(entity.position.x, entity.position.y, entity.position.z, 0.42f, 1.55f)
        for (person in residents.people)
            addShadow(person.pos.x, person.pos.y, person.pos.z, 0.33f, 1.62f)
        SunMap.render(cameraPos, sky, weather, shadowCharacters)
        terrain.draw(cameraPos, time, viewProjection, sky = sky, weather = weather, wind = wind, wetness = wetness)
        if (mainMenu) {
            terrain.drawWater(time, cameraPos, sky, weather, wind)
            return
        }
        Materials.frame(cameraPos, sky, weather, wetness.wetness)
        DynamicShadows.draw(cameraPos, sky, weather, shadowCharacters)
        glEnable(GL_FOG)
        CampRenderer.draw(time)
        LaboratoryRenderer.draw(labStage)
        TownRenderer.draw(churchDoors.angle)
        StableRenderer.draw(time)
        if (bellStage == BellQuest.SEARCH) TownRenderer.clapper(time)
        residents.draw(time, drawCivilians = player.position.z > -5f, view = viewProjection)
        glDisable(GL_FOG)
        for (obj in interactables) obj.draw(player.position)
        for (chest in serverChests.values) chest.draw(player.position)
        merchant.draw(player.position)
        for (drop in goldDrops) drop.draw(time)
        horses.drawFree(viewProjection)
        drawActors(terrain, time, cameraPos, player, remotePlayers.values, entities, serverCreeps.values,
            sky = sky, weather = weather, wind = wind)
        val shots = lastServerSnapshot?.projectiles ?: localShots.map { it.projectile.view() }
        glColor3f(0.91f, 0.72f, 0.39f)
        glBegin(GL_LINES)
        for ((previous, point) in shots) {
            glVertex3f(previous.x, previous.y, previous.z)
            glVertex3f(point.x, point.y, point.z)
        }
        glEnd()
        val daylight = sky.daylight
        battleFeedback.draw(cameraPos, daylight)
        StreetLighting.draw(cameraPos, daylight, time)
        battleFeedback.drawVeil(cameraPos, daylight)
        RainRenderer.draw(cameraPos, time, weather.rainAmount, wind)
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
        if (!mainMenu) {
            val night = 1f - daylight()
            Ui.rect(0f, 0f, w, h, 0.025f, 0.035f, 0.085f, night * 0.60f)
        }
        if (detentionFade > 0f) {
            val alpha = minOf((4f - detentionFade) / 0.6f, detentionFade / 0.8f, 1f).coerceIn(0f, 1f)
            Ui.rect(0f, 0f, w, h, 0f, 0f, 0f, alpha)
        }

        if (!mainMenu && !isOverlayOpen) {
            if (mapOpen) worldMap.drawFull(w, h, mapMarkers())
            else if (uiMode == UiMode.INVENTORY) {
                dressing.draw(w,h,cursorX,cursorY,player,lastServerSnapshot, {
                    player.wardrobe = it
                    link?.dress(it)
                }, ::closeUi, characterProgress, navigate = ::navigateNotebook,
                    swordDurability = swordDurability, pistolDurability = pistolDurability) { x,y,width,height,item,action ->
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
            }
        }
        if (isOverlayOpen) overlayMenu.draw(w, h, cursorX, cursorY)
        drawFpsCounter(w)

        glEnable(GL_DEPTH_TEST)
        glMatrixMode(GL_PROJECTION); glPopMatrix()
        glMatrixMode(GL_MODELVIEW); glPopMatrix()
    }

    private fun drawGameHud(w: Float, h: Float) {
        val progression = adventure
        val vitalsBottom = h
        drawHotbar(w, vitalsBottom)
        if (!player.isDead && uiMode == UiMode.NONE) {
            val target = bellTarget()
            if (target != null) {
                val action = when {
                    target == BellQuest.Target.CLAPPER -> "Поднять язык колокола"
                    bellStage == BellQuest.FOUND -> "Вернуть язык колокола"
                    bellStage == 0 -> "Взять задание у отца Матвея"
                    else -> "Поговорить с отцом Матвеем"
                }
                uiCentered(w,action,h-162f,18f,1f,0.86f,0.53f)
            } else nearbyCitizen()?.let { uiCentered(w,it.name,h-162f,18f,1f,0.86f,0.53f) }
            residents.people.firstOrNull { it.speaking != null && it.pos.distanceSquared(player.position)<49f }
                ?.let { uiCentered(w,it.name+" — "+it.speaking,h-186f,16f,0.91f,0.83f,0.68f) }
        }
        nearbyStation()?.let { station ->
            val prompt = when (station) {
                Laboratory.Station.KEEPER -> "Поговорить с лаборантом"
                Laboratory.Station.SAMPLE -> when (labStage) {
                    Laboratory.CABINET_UNLOCKED -> "Открыть шкаф и взять образцы"
                    Laboratory.SAMPLED, Laboratory.CONNECTED, Laboratory.SOLD -> "Шкаф открыт · образцы забраны"
                    else -> "Осмотреть шкаф с образцами"
                }
                Laboratory.Station.RETORT -> "Нагреть образец"
                Laboratory.Station.BUYER -> "Продать образцы"
            }
            uiCentered(w,prompt,h-162f,18f,1f,0.86f,0.53f)
        }
        if (player.blocking && !player.isDead) Ui.text("БЛОК", 22f, vitalsBottom-162f, 17f, 1f, 0.82f, 0.43f)
        if (!player.isDead && uiMode == UiMode.NONE && player.ridingHorseId != 0L) {
            val horseName = HorseRules.spawn(player.ridingHorseId)?.name ?: "Лошадь"
            val gait = when {
                player.gallopingNow -> "галоп"
                player.riddenSpeed() > 0.15f -> "рысь"
                else -> "шаг"
            }
            Ui.text("$horseName · $gait", 22f, vitalsBottom - 162f, 18f, 0.95f, 0.82f, 0.54f)
        }
        if (!player.isDead && uiMode == UiMode.NONE && player.ridingHorseId == 0L &&
            player.weapon != Weapon.HOLSTERED) {
            val tone = when (player.stance) {
                CombatStance.AGGRESSIVE -> floatArrayOf(0.95f, 0.55f, 0.32f)
                CombatStance.DEFENSIVE -> floatArrayOf(0.55f, 0.76f, 0.86f)
                CombatStance.NEUTRAL -> floatArrayOf(0.88f, 0.82f, 0.66f)
            }
            Ui.text("Стойка: ${player.stance.title}", 22f, vitalsBottom - 186f, 17f, tone[0], tone[1], tone[2])
        }
        if (!player.isDead && uiMode == UiMode.NONE && player.wounds.afflicted) {
            val woundText = WoundRules.notebookLines(player.wounds).joinToString(" · ")
            Ui.text(woundText, 22f, vitalsBottom - 210f, 16f, 0.86f, 0.32f, 0.24f)
        }
        if (progression != null) {
            if (!player.isDead && uiMode == UiMode.NONE) {
                AdventureHud.tracker(progression, w, characterProgress?.attributePoints(player.level))
            }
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
            val mountable = nearbyMountableHorse()
            if (player.ridingHorseId != 0L) {
                uiCentered(w, "E — спешиться · Shift — галоп · Пробел — прыжок", h - 162f, 18f, 1f, 0.88f, 0.55f, pulse)
            } else if (mountable != null) {
                uiCentered(w, "Сесть в седло: ${mountable.name}", h - 162f, 18f, 1f, 0.9f, 0.3f, pulse)
            } else if (GameItems.isNearMerchant(player.position.x, player.position.z)) {
                val label = when (progression?.questStep) {
                    0 -> "Поговорить с торговцем и взять задание"
                    2 -> "Сдать задание торговцу"
                    else -> "Торговать"
                }
                uiCentered(w, label, h - if (w < 1080f) 176f else 162f, 18f, 1f, 0.9f, 0.2f, pulse)
            } else if (link != null) {
                nearbyChest()?.let { chest ->
                    val label = if (chest.interacted) "Сундук открыт" else "Открыть сундук"
                    uiCentered(w, label, h - 162f, 18f, 1f, 1f, 0.3f, pulse)
                }
            } else {
                val nearby = player.getNearbyInteractable(interactables)
                if (nearby != null && displayMessage == null) {
                    uiCentered(w, "${nearby.name}", h - 162f, 18f, 1f, 1f, pulse)
                }
            }
        }

        if (!player.isDead && uiMode == UiMode.NONE && player.ridingHorseId == 0L) drawPistolSight(w, h)

        when (uiMode) {
            UiMode.SHOP -> drawShop(w, h)
            UiMode.INVENTORY -> Unit
            UiMode.ATTRIBUTES -> characterProgress?.let { state ->
                CharacterPanel.draw(state, player.level, w, h, cursorX, cursorY,
                    wounds = player.wounds,
                    image = staticImages::image,
                    onControl = { x1, y1, x2, y2, action -> uiRects += UiRect(x1, y1, x2, y2, action) },
                    onNavigate = ::navigateNotebook,
                    onPageTurn = { GameAudio.pageTurn() },
                ) { x1, y1, x2, y2, attribute, target ->
                    uiRects += UiRect(x1, y1, x2, y2) { raiseAttribute(attribute, target) }
                }
            }
            UiMode.QUESTS -> progression?.let {
                AdventureHud.quest(it, w, h, bellStage,
                    control = { x1, y1, x2, y2, action -> uiRects += UiRect(x1, y1, x2, y2, action) },
                    navigate = ::navigateNotebook)
            }
            UiMode.NONE -> {}
        }
    }

    private fun drawPistolSight(w: Float, h: Float) {
        if (player.weapon != Weapon.PISTOL) return
        val progress = characterProgress ?: CharacterProgress.START
        val spread = WoundRules.pistolSpread(
            Flintlock.spread(progress.attribute(Attribute.DEXTERITY), progress.skillLevel(Skill.PISTOLS)),
            player.wounds,
        )
        val gap = h * kotlin.math.tan(spread) / (2f * kotlin.math.tan(FIELD_OF_VIEW / 2f))
        val cx = w * 0.5f
        val cy = h * 0.5f
        Ui.rect(cx - 1f, cy - 1f, 2f, 2f, 0.94f, 0.85f, 0.66f, 0.9f)
        for (side in listOf(-1f, 1f)) {
            Ui.rect(cx + side * gap - 3f, cy, 6f, 1f, 0.94f, 0.85f, 0.66f, 0.9f)
            Ui.rect(cx, cy + side * gap - 3f, 1f, 6f, 0.94f, 0.85f, 0.66f, 0.9f)
        }
    }

    /** Общая латунная пластина: готовая панель жизней слева, десять слотов справа. */
    private fun drawHotbar(w: Float, windowHeight: Float) {
        val slot = 46f
        val gap = 6f
        val slotsW = 10f * slot + 9f * gap
        val vitalsW = 300f
        val vitalsH = 91f
        val inset = 16f
        val rightInset = 23f
        val mid = 14f
        val width = inset + vitalsW + mid + slotsW + rightInset
        val height = 114f
        val centeredX = ((w - width) / 2f).coerceAtLeast(12f)
        val woundSpace = 118f
        val x = kotlin.math.floor(if (!player.isDead && player.wounds.afflicted)
            centeredX.coerceAtLeast(woundSpace + 12f).coerceAtMost((w - width - 12f).coerceAtLeast(12f))
            else centeredX)
        val y = kotlin.math.floor(windowHeight - height - 28f)
        drawBrassPlate(x, y, width, height)

        val woundSize = minOf(50f, ((x - 24f - 6f) / 2f).coerceAtLeast(0f))
        val woundY = kotlin.math.floor(y + (height - woundSize) / 2f)
        if (!player.isDead && woundSize > 0f) {
            WoundHud.armIcon(player.wounds)?.let { key ->
                Ui.icon(key, staticImages.image(key), "Р", x - 12f - 2f * woundSize - 6f, woundY, woundSize)
            }
            WoundHud.legIcon(player.wounds)?.let { key ->
                Ui.icon(key, staticImages.image(key), "Н", x - 12f - woundSize, woundY, woundSize)
            }
        }

        val vx = x + inset
        val vy = kotlin.math.floor(y + (height - vitalsH) / 2f)
        Ui.rect(vx + 43f, vy + 7f, 1f, vitalsH - 14f, 0.45f, 0.32f, 0.17f, 0.8f)
        Ui.rect(vx + 49f, vy + 45f, vitalsW - 57f, 1f, 0.32f, 0.25f, 0.15f, 0.7f)

        val hpPercent = (player.hp.toFloat() / player.maxHp).coerceIn(0f, 1f)
        val hpColor = when {
            hpPercent > 0.6f -> Triple(0.34f, 0.48f, 0.19f)
            hpPercent > 0.3f -> Triple(0.66f, 0.48f, 0.16f)
            else -> Triple(0.62f, 0.20f, 0.13f)
        }
        val staminaLabel = if (player.exhausted) "Одышка" else "Выносливость"
        drawVitalRow(vx, vy + 6f, "lung-stamina", "В", staminaLabel,
            "${player.stamina.toInt()}/100", (player.stamina / 100f).coerceIn(0f, 1f),
            if (player.exhausted) Triple(0.65f, 0.24f, 0.12f) else Triple(0.68f, 0.43f, 0.13f))
        drawVitalRow(vx, vy + 50f, "heart-hp", "HP", "Здоровье",
            "${player.hp}/${player.maxHp}", hpPercent, hpColor)

        val dividerX = kotlin.math.floor(x + inset + vitalsW + 6f)
        Ui.rect(dividerX, y + 16f, 1f, height - 32f, 0.45f, 0.32f, 0.17f, 0.8f)

        val slotsX = kotlin.math.floor(x + width - rightInset - slotsW)
        val levelLabel = "Уровень ${player.level}"
        val headerHeight = 22f
        val slotsBlock = headerHeight + slot
        val slotsY = kotlin.math.floor(y + (height - slotsBlock) / 2f) + headerHeight
        val levelSize = 16f
        val levelHeight = Ui.textHeight(levelSize)
        val levelY = kotlin.math.floor(y + (slotsY - y - levelHeight) / 2f)
        // Надпись уровня — над первыми четырьмя слотами, опыт — над пятым–десятым.
        val leftBlockWidth = 4f * slot + 3f * gap
        Ui.text(levelLabel, slotsX + (leftBlockWidth - Ui.textWidth(levelLabel, levelSize)) / 2f,
            levelY, levelSize, 0.95f, 0.82f, 0.55f)
        val xpX = slotsX + 4f * (slot + gap)
        val xpWidth = slotsX + slotsW - xpX
        val xpHeight = 12f
        val xpY = kotlin.math.floor(y + (slotsY - y - xpHeight) / 2f)
        val xpFraction = Leveling.progressToNext(player.xp).coerceIn(0f, 1f)
        Ui.rect(xpX, xpY, xpWidth, xpHeight, 0.035f, 0.03f, 0.025f, 1f)
        if (xpFraction > 0f) {
            Ui.rect(xpX + 1f, xpY + 1f, (xpWidth - 2f) * xpFraction, xpHeight - 2f,
                0.82f, 0.65f, 0.28f, 0.95f)
        }
        Ui.frame(xpX, xpY, xpWidth, xpHeight, 0.48f, 0.35f, 0.19f, 0.9f, 1f)
        for (i in 0 until 10) {
            val sx = slotsX + i * (slot + gap)
            Ui.rect(sx, slotsY, slot, slot, 0.62f, 0.50f, 0.34f, 0.96f)
            Ui.frame(sx, slotsY, slot, slot, 0.38f, 0.27f, 0.14f, 0.95f, 1f)
            val selected = (i == 0 && player.weapon == Weapon.SWORD) || (i == 1 && player.weapon == Weapon.PISTOL)
            if (selected) Ui.frame(sx - 2f, slotsY - 2f, slot + 4f, slot + 4f, 0.86f, 0.68f, 0.32f, 1f, 2f)
            when (i) {
                0 -> {
                    drawHotbarIcon("hotbar-saber", sx, slotsY, slot)
                    DurabilityHud.drawFrame(sx, slotsY, slot, swordDurability, GameItems.SWORD)
                }
                1 -> {
                    drawHotbarIcon("hotbar-pistol", sx, slotsY, slot)
                    DurabilityHud.drawFrame(sx, slotsY, slot, pistolDurability, GameItems.PISTOL)
                }
            }
        }

        if (player.weapon == Weapon.PISTOL) {
            val status = when {
                reloadLeft > 0f -> "Заряжание ${kotlin.math.ceil(reloadLeft).toInt()} с"
                loaded -> "Заряжен 1/1"
                else -> "Пуст 0/1"
            }
            uiCentered(w, "$status   ·   Пули $spareRounds   ·   Прочность $pistolDurability/100",
                y - 20f, 13f, 0.88f, 0.80f, 0.68f)
        }
    }

    private fun drawBrassPlate(x: Float, y: Float, width: Float, height: Float) {
        val rim = 7f
        val corner = 14f
        Ui.roundedRect(x, y, width, height, 0.46f, 0.34f, 0.17f, 0.97f, corner)
        Ui.roundedFrame(x, y, width, height, 0.74f, 0.58f, 0.30f, 0.98f, 2f, corner)
        Ui.roundedFrame(x + 2f, y + 2f, width - 4f, height - 4f, 0.30f, 0.22f, 0.11f, 0.95f, 1f, corner - 2f)
        Ui.roundedRect(x + rim, y + rim, width - rim * 2f, height - rim * 2f,
            0.055f, 0.045f, 0.035f, 0.94f, (corner - rim).coerceAtLeast(0f))
        Ui.roundedFrame(x + rim, y + rim, width - rim * 2f, height - rim * 2f,
            0.58f, 0.44f, 0.23f, 0.94f, 1f, (corner - rim).coerceAtLeast(0f))
        val rivet = 5f
        val rivetY = kotlin.math.floor(y + (height - rivet) / 2f)
        Ui.rect(x + 2f, rivetY, rivet, rivet, 0.72f, 0.56f, 0.28f, 0.98f)
        Ui.rect(x + width - 2f - rivet, rivetY, rivet, rivet, 0.72f, 0.56f, 0.28f, 0.98f)
        Ui.frame(x + 2f, rivetY, rivet, rivet, 0.28f, 0.20f, 0.10f, 0.9f, 1f)
        Ui.frame(x + width - 2f - rivet, rivetY, rivet, rivet, 0.28f, 0.20f, 0.10f, 0.9f, 1f)
    }

    private fun drawHotbarIcon(key: String, x: Float, y: Float, size: Float) {
        val inset = 3f
        val image = staticImages.image(key)
        if (image != null) Ui.icon(key, image, "", x + inset, y + inset, size - inset * 2f)
        else NotebookArt.drawContained(key, x + inset, y + inset, size - inset * 2f, size - inset * 2f)
    }

    private fun drawVitalRow(x: Float, y: Float, key: String, fallback: String, label: String,
                             value: String, fraction: Float, color: Triple<Float, Float, Float>) {
        val image = staticImages.image(key)
        if (image != null) Ui.icon(key, image, fallback, x + 7f, y + 1f, 30f)
        else NotebookArt.drawContained(key, x + 7f, y + 1f, 30f, 30f)
        val barX = x + 50f
        val barWidth = 242f
        Ui.text(label, barX, y, 12f, 0.88f, 0.79f, 0.63f)
        Ui.text(value, barX + barWidth - Ui.textWidth(value, 12f), y, 12f, 0.91f, 0.83f, 0.68f)
        val barY = y + 19f
        Ui.rect(barX, barY, barWidth, 10f, 0.035f, 0.03f, 0.025f, 1f)
        Ui.rect(barX + 1f, barY + 1f, (barWidth - 2f) * fraction, 8f, color.first, color.second, color.third, 0.94f)
        Ui.frame(barX, barY, barWidth, 10f, 0.48f, 0.35f, 0.19f, 0.9f, 1f)
        for (tick in 1..9) Ui.rect(barX + barWidth * tick / 10f, barY + 2f, 1f, 3f, 0.83f, 0.72f, 0.50f, 0.55f)
    }

    /** Красная виньетка при смерти. */
    private fun drawDeathOverlay(w: Float, h: Float) {
        // Полупрозрачный красный слой
        val pulse = kotlin.math.sin(glfwGetTime().toFloat() * 2f) * 0.05f + 0.15f
        Ui.rect(0f, 0f, w, h, 0.6f, 0.05f, 0.05f, pulse)
    }

    private fun drawFpsCounter(w: Float) {
        val label = "${overlayMenu.controls.bindings.label(GLFW_KEY_F6)} · ${RenderQuality.current.label}   " + if (displayedFps > 0) "$displayedFps FPS" else "-- FPS"
        val px = 16f
        val padX = 10f
        val textW = Ui.textWidth(label, px)
        val textH = Ui.textHeight(px)
        val x = w - textW - 18f
        val y = 10f
        Ui.rect(x - padX, y - 4f, textW + padX * 2f, textH + 8f, 0.04f, 0.05f, 0.06f, 0.72f)
        Ui.text(label, x, y, px, 0.92f, 0.95f, 0.88f)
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
        when (mode) {
            UiMode.ATTRIBUTES -> GameAudio.play("open_skill.wav", 0.75f)
            UiMode.INVENTORY, UiMode.QUESTS, UiMode.SHOP -> GameAudio.pageTurn()
            UiMode.NONE -> Unit
        }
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
        add(WorldMap.Point(Stable.CENTER_X, Stable.CENTER_Z, WorldMap.Marker.STABLE))
        for (horse in horses.all()) if (horse.riderId == 0L)
            add(WorldMap.Point(horse.x, horse.z, WorldMap.Marker.HORSE))
        add(WorldMap.Point(CreepCamp.X, CreepCamp.Z, WorldMap.Marker.CAMP))
        for (enemy in entities + serverCreeps.values) {
            if (!enemy.isDead) mark(enemy.position, if (enemy.bandit) WorldMap.Marker.BANDIT else WorldMap.Marker.ENEMY)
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
        val entry = shopCatalog.getOrNull(index) ?: return
        if (player.gold < entry.price) {
            showNotice("Не хватает золота", 2f)
            return
        }
        val server = link
        if (server == null) {
            player.gold -= entry.price
            localAmmo++
            showNotice("Куплена пуля")
            return
        }
        val queued = server.offerBuy(entry.itemId, "Куплено: ${entry.name}", "Покупка не удалась")
        if (!queued) showNotice("Покупка не удалась", 2f)
    }

    private fun inventoryAction(
        invId: Long, request: (Long, Long) -> String, success: String, failure: String,
    ): Boolean {
        val server = link ?: return false
        val queued = server.offer(request(server.selfId, invId), success, failure)
        if (!queued) showNotice(failure, 2f)
        menu = null
        return queued
    }

    private fun useItem(invId: Long) {
        val book = itemTypeOf(invId)?.let(SkillBook::forItem)
        val type = itemTypeOf(invId)
        val success = when {
            book != null -> "Книга прочитана • ${book.skill.title}"
            type == GameItems.BANDAGE -> "Повязка наложена"
            else -> "Зелье использовано"
        }
        if (type == GameItems.BANDAGE) awaitingBandage = true
        if (!inventoryAction(invId, GameProtocol::useRequest, success, "Не удалось использовать предмет"))
            awaitingBandage = false
    }

    private fun sellItem(invId: Long) {
        val entry = shopEntryOf(invId) ?: return
        inventoryAction(invId, GameProtocol::sellRequest, "Продано: +${entry.sellPrice} золота", "Не удалось продать предмет")
    }

    private fun dropItem(invId: Long) =
        inventoryAction(invId, GameProtocol::dropRequest, "Предмет выброшен", "Не удалось выбросить предмет")

    private fun repairItem(invId: Long) =
        inventoryAction(invId, GameProtocol::repairRequest, "Оружие починено", "Не удалось починить предмет")

    private fun repairGear(weapon: Weapon) {
        val current = if (weapon == Weapon.SWORD) swordDurability else pistolDurability
        if (current >= Durability.MAX) {
            showNotice("Оружие уже исправно", 2f)
            return
        }
        val basePrice = if (weapon == Weapon.SWORD) Durability.BASE_SWORD_PRICE else Durability.BASE_PISTOL_PRICE
        val cost = Durability.repairCost(current, basePrice)
        if (player.gold < cost) {
            showNotice("Не хватает золота", 2f)
            return
        }
        val done = if (weapon == Weapon.SWORD) "Меч починен" else "Пистолет починен"
        if (link != null) {
            val queued = link.offer(GameProtocol.repairGearRequest(link.selfId, weapon), done, "Ремонт недоступен")
            if (!queued) showNotice("Не удалось отправить запрос", 2f)
        } else {
            player.gold -= cost
            if (weapon == Weapon.SWORD) offlineSwordDurability = Durability.MAX
            else offlinePistolDurability = Durability.MAX
            showNotice(done)
        }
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
        if (SkillBook.forItem(type) != null) {
            options += MenuOption("Прочитать") { useItem(invId) }
        } else if (GameItems.isConsumable(type)) {
            options += MenuOption("Использовать") { useItem(invId) }
        }
        val entry = shopEntryOf(invId)
        val durability = link?.snapshot?.inventory?.find { it.invId == invId }?.durability ?: Durability.MAX
        if (GameItems.isWeapon(type) && durability < Durability.MAX &&
            GameItems.isNearMerchant(player.position.x, player.position.z)) {
            val cost = Durability.repairCost(durability, entry?.price ?: 0)
            options += MenuOption("Починить (+$cost золота)") { repairItem(invId) }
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

    /** Панель лавки: каталог с ценами; покупка — кликом или клавишами 1–8. */
    private fun drawShop(w: Float, h: Float) {
        val width = 350f
        val height = minOf(620f, h)
        val rowHeight = minOf(55f, ((height - 230f) / shopCatalog.size.coerceAtLeast(1)).coerceAtLeast(32f))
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

        val shop = shopCatalog
        if (shop.isEmpty()) {
            Ui.text("Каталог загружается...", x + 16f, y + 84f, 16f, 0.7f, 0.7f, 0.8f)
            return
        }
        shop.forEachIndexed { index, entry ->
            val rowY = y + 76f + index * rowHeight
            Ui.rect(x + 10f, rowY, width - 20f, rowHeight - 4f, 0.12f, 0.16f, 0.23f, 0.95f)
            Ui.frame(x + 10f, rowY, width - 20f, rowHeight - 4f, 0.35f, 0.3f, 0.15f, 0.9f)
            Ui.text("${index + 1}. ${entry.name}", x + 22f, rowY + 3f, 16f, 1f, 1f, 1f)
            Ui.text(game.shared.GameItems.descriptionOf(entry.type), x + 22f, rowY + rowHeight * 0.47f, 12f, 0.65f, 0.78f, 0.95f)
            val affordable = player.gold >= entry.price
            Ui.text(
                "${entry.price} золота", x + width - 95f, rowY + rowHeight * 0.47f, 13f,
                if (affordable) 1f else 0.9f, if (affordable) 0.84f else 0.35f, if (affordable) 0.1f else 0.3f,
            )
            uiRects += UiRect(x + 10f, rowY, x + width - 10f, rowY + rowHeight - 4f) { buyByIndex(index) }
        }

        val repairY = y + 76f + shop.size * rowHeight + 8f
        Ui.text("Мастерская", x + 16f, repairY, 16f, 1f, 0.84f, 0f)
        val buttonY = repairY + 24f
        val buttonW = (width - 32f) / 2f
        listOf(Weapon.SWORD to swordDurability, Weapon.PISTOL to pistolDurability)
            .forEachIndexed { index, (weapon, current) ->
                val bx = x + 14f + index * (buttonW + 4f)
                val basePrice = if (weapon == Weapon.SWORD) Durability.BASE_SWORD_PRICE else Durability.BASE_PISTOL_PRICE
                val cost = Durability.repairCost(current, basePrice)
                Ui.rect(bx, buttonY, buttonW, 44f, 0.12f, 0.16f, 0.23f, 0.95f)
                Ui.frame(bx, buttonY, buttonW, 44f, 0.35f, 0.3f, 0.15f, 0.9f)
                val label = (if (weapon == Weapon.SWORD) "Меч" else "Пистолет") + " $current/100 · " +
                    Durability.condition(current).title
                Ui.text(label, bx + 7f, buttonY + 4f,
                    minOf(13f, (buttonW - 14f) / Ui.textWidth(label, 1f).coerceAtLeast(1f)),
                    0.95f, 0.85f, 0.65f)
                val action = if (current < Durability.MAX) "Починить +$cost золота" else "Исправно"
                Ui.text(action, bx + 7f, buttonY + 24f,
                    minOf(13f, (buttonW - 14f) / Ui.textWidth(action, 1f).coerceAtLeast(1f)),
                    if (current < Durability.MAX) 1f else 0.55f,
                    if (current < Durability.MAX) 0.84f else 0.6f,
                    if (current < Durability.MAX) 0.1f else 0.55f)
                uiRects += UiRect(bx, buttonY, bx + buttonW, buttonY + 44f) { repairGear(weapon) }
            }
        adventure?.let {
            Ui.text(AdventureHud.objectiveText(it), x + 16f, buttonY + 52f, 15f, 1f, 0.84f, 0.45f)
        }
    }



    private fun spawnCreeps() {
        for (slot in CreepCamp.slots + Flintlock.bandit) entities.add(CombatEntity().apply { spawn(slot) })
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
