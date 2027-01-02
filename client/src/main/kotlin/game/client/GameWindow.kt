package game.client

import game.shared.CreepCamp
import game.shared.HorseRules
import game.shared.HorseSpawn
import game.shared.GameItems
import game.shared.GameProtocol
import game.shared.Leveling
import game.shared.Weapon
import game.shared.Flintlock
import game.shared.ShotPoint
import game.shared.ShopEntry
import game.shared.AdventureSnapshot
import game.shared.CombatKind
import game.shared.FirstQuest
import game.shared.BellQuest
import game.shared.QuestInteraction
import game.shared.Laboratory
import game.shared.Attribute
import game.shared.CharacterProgress
import game.shared.SkillBook
import game.shared.Skill
import game.shared.Stable
import game.shared.WorldCollision
import game.shared.WorldSnapshot
import game.shared.WorldRules
import game.shared.CombatRules
import game.shared.CombatStance
import game.shared.StanceRules
import game.shared.WoundRules
import game.shared.Durability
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
    link: ServerLink?,
    private val mainMenu: Boolean = false,
    private val graphics: GraphicsOptions = GraphicsOptions(),
    private val imageServer: URI = URI.create("http://127.0.0.1:8080/game"),
) {
    enum class Destination { EXIT, MAIN_MENU, PLAY, NETWORK }

    private var destination = Destination.EXIT
    private companion object {
        const val OFFLINE_NOTICE = "Без сервера: прогресс не сохраняется"
        const val OFFLINE_NOTICE_SECONDS = 8f
        val FIELD_OF_VIEW = Math.toRadians(65.0).toFloat()
        init { AtmosphereDebug.configureFromProperties() }
    }

    private val player = Player()
    private val staticImages = StaticImageCache(imageServer)
    private var input = PlayerInput()
    private val interactables = mutableListOf<InteractableObject>()
    private val horses = StableHorses()
    private val cats = Cats()
    private val offlineAnimals = game.shared.AnimalSystem()
    private val entities get() = offline.entities
    private var displayMessage: String? = null
    private var messageTimer = 0f
    private var detentionFade = 0f
    private var detentionFine = 0
    private var surrenderGold: Int? = null
    private var isCrouching = false
    private val lastServerSnapshot get() = worldView.frame
    private val remotePlayers get() = worldView.remotePlayers
    private val serverCreeps get() = worldView.creeps
    private val serverChests get() = worldView.chests

    // Лавка и монеты в одиночной игре
    private val merchant = Merchant()
    private val goldDrops get() = offline.goldDrops
    private var windowHandle = 0L
    private val scenePass = ScenePass()
    private val terrain = TerrainChunks()
    private val worldMap = WorldMap()
    private val battleFeedback = BattleFeedback()
    private val stepCadence = StepCadence()
    private var latestCombat = 0L
    private val offlineShop = listOf(ShopEntry(0, GameItems.PISTOL_AMMO, "Пуля для пистолета", Flintlock.AMMO_PRICE))
    private val shopCatalog get() = link?.snapshot?.shop ?: offlineShop
    private val loaded get() = selfSnapshot?.pistolLoaded ?: offline.localLoaded
    private val reloadLeft get() = selfSnapshot?.reloadSeconds ?: offline.localReload
    private val spareRounds: Int
        get() {
            val frame = lastServerSnapshot ?: return offline.localAmmo
            val ammoId = frame.shop.firstOrNull { it.type == GameItems.PISTOL_AMMO }?.itemId
            return frame.inventory.count { it.itemId == ammoId }
        }
    private var awaitingBandage = false
    private val characterProgress
        get() = session.route({ lastServerSnapshot?.progress }, { offlineProgress })
    private val progressSounds = ProgressSoundTracker()
    private val adventure: AdventureSnapshot?
        get() = session.route({ lastServerSnapshot?.adventure }, { offlineAdventure.snapshot() })
    private val churchDoors = ChurchDoors()
    private val selfSnapshot get() = worldView.self
    private val swordDurability get() = selfSnapshot?.swordDurability ?: offline.offlineSwordDurability
    private val pistolDurability get() = selfSnapshot?.pistolDurability ?: offline.offlinePistolDurability
    private val bellStage get() = selfSnapshot?.bellQuest ?: offline.localBell
    private val labStage get() = selfSnapshot?.laboratory ?: offline.localLaboratory

    private fun QuestInteraction.inReach() = if (liveCity) {
        this is Laboratory.Station && game.shared.CitySites.nearStation(this,player.position.x,player.position.y,player.position.z)
    } else near(player.position.x, player.position.y, player.position.z)

    private fun bellTarget() = BellQuest.Target.entries.firstOrNull {
        (it == BellQuest.Target.PRIEST || bellStage == BellQuest.SEARCH) && it.inReach()
    }

    private fun nearbyStation() = Laboratory.Station.entries.firstOrNull { it.inReach() }

    private fun nearMerchant() = if (liveCity) game.shared.CitySites.nearMerchant(player.position.x,player.position.z)
        else GameItems.isNearMerchant(player.position.x,player.position.z)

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
        session.route<Unit>(
            online = {
                if (target is Laboratory.Station || change != null) interact(target.id, player.respawnCount)
                if (target is BellQuest.Target && change != null) return
            },
            local = { if (change != null) applyQuest(target, change) },
        )
        val message = when (target) {
            is BellQuest.Target -> if (stage == BellQuest.DONE) "Матвей — Не всякий звон зовёт к молитве."
                else BellQuest.message(bellStage)
                is Laboratory.Station -> if (target == Laboratory.Station.SAMPLE && labStage == Laboratory.BRIEFED)
                "Шкаф заперт. Одолей сторожа с оранжевым кольцом." else Laboratory.journal(labStage,liveCity)
        }
        val observation = if (target is Laboratory.Station) characterProgress?.let { target.observation(it, stage) } else null
        showNotice(observation ?: message)
    }

    private val residents = Residents()
    private val worldView = WorldView(player, residents, horses, cats)
    private val session = ClientSession(link) {
        OfflineSimulation(player, horses, battleFeedback, ::showNotice, onShot = { shot ->
            residents.reactToShot(System.currentTimeMillis() / 1000.0, shot.x, shot.y, shot.z)
        })
    }
    private val offline get() = session.offline
    private val link = session.connection
    private fun nearbyCitizen() = if (nearbyStation() == null &&
        !nearMerchant())
        residents.nearest(player.position,liveCity) else null

    private var mapOpen = false
    private val cityWorldMap=CityWorldMap()
    private var mapDragging = false
    private val camera = FollowCamera()
    private val debugCamera = DebugFlight()
    private var facadeGallery: CityFacadeGallery? = null
    private fun galleryView(index: Int) {
        facadeGallery?.clearFocus()
        when (index) {
            1 -> debugCamera.lookFrom(-22f,2f,0f,-10f,5f,-10f)
            2 -> debugCamera.lookFrom(22f,2f,0f,9f,5f,10f)
            3 -> debugCamera.lookFrom(18f,4f,25f,-9f,4f,30f)
            else -> debugCamera.lookFrom(36f,36f,43f,0f,2f,0f)
        }
    }
    private var cityPreview: CityStream? = null
    private val cityCarriages = CityCarriageRenderer()
    private var cityLandscape: CityLandscape? = null
    private val cityLighting = CityLighting()
    private var cityFacades = true
    private var cityDebugLight: Float? = null
    private fun cityDaylight() = cityDebugLight ?: daylight()
    private val citySites = CitySiteRenderer()
    private var liveCity = false
    private var localCity = false
    private val localPositions = mutableMapOf<Boolean, Pair<Vector3f,Float>>()
    private var localCitySimulation: LocalCitySimulation? = null
    private var lastLocalCityActors: List<game.shared.EntitySnapshot>? = null
    private var citySimulationNs = 0L
    private var cityLastFrame = 0f
    private fun selectLocalWorld(city: Boolean) {
        localPositions[localCity] = Vector3f(player.position) to player.yaw
        localCity = city
        localCitySimulation?.close()
        localCitySimulation=if (city) LocalCitySimulation() else null
        lastLocalCityActors=null
        citySimulationNs = 0L
        liveCity = city
        player.cityWorld = city
        residents.cityWorld = city
        residents.clearSnapshots()
        cityPreview?.close()
        cityLandscape?.close()
        cityFacades = true
        cityPreview = if (city) CityStream("city-full") else null
        cityLandscape = if (city) CityLandscape() else null
        val saved = localPositions[city]
        if (saved != null) {
            player.position.set(saved.first)
            player.yaw = saved.second
        } else if (city) {
            val spawn = game.shared.CitySites.spawn()
            player.position.set(spawn.x,game.shared.CityTerrain.walkingHeight(spawn.x,spawn.z),spawn.z)
            player.yaw = 0f
        } else {
            player.position.set(0f,0f,0f)
            player.yaw = 0f
        }
        player.velocity.zero()
        player.onGround = true
        offline.spawnCreeps(city)
        input = PlayerInput()
    }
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
    private enum class MerchantPage { DIALOG, TRADE, REPAIR }
    private var merchantPage = MerchantPage.DIALOG
    private var merchantSelection = 0
    private var merchantOffset = 0
    private var merchantBagOffset = 0
    private var cursorX = 0f
    private var cursorY = 0f
    private var displayedFps = 0

    private class UiRect(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val action: () -> Unit) {
        fun contains(x: Float, y: Float) = x in x1..x2 && y in y1..y2
    }
    private val uiRects = mutableListOf<UiRect>()
    // Строки инвентаря, чтобы ПКМ нашёл предмет под курсором
    private val inventoryRows = mutableListOf<Pair<UiRect, Long>>()
    private val belt = QuickBelt(link?.let { QuickBelt.profile(imageServer,it.selfId) }) { showNotice(it) }
    private val dressing = InventoryPanel(belt,overlayMenu.controls.bindings::slotLabel)
    private val inventoryArt = InventoryArt(staticImages::image)
    private class Menu(val invId: Long, val x: Float, val y: Float)
    private var menu: Menu? = null

    fun run(): Destination {
        check(glfwInit()) { "Could not initialize GLFW" }
        var window = 0L
        try {
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 4)
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3)
            glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_COMPAT_PROFILE)
            glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_FALSE)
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
            check(GL.getCapabilities().OpenGL43) {
                "OpenGL 4.3 is required (found ${glGetString(GL_VERSION)})"
            }
            Ui.init()
            if (!mainMenu) {
                staticImages.load("heart-hp")
                staticImages.load("gold")
                staticImages.load("lung-stamina")
                staticImages.load("wound-arm")
                staticImages.load("wound-leg")
                staticImages.load("bleeding-arm")
                staticImages.load("bleeding-leg")
                staticImages.load("hotbar-saber")
                staticImages.load("hotbar-pistol")
                staticImages.load("skills-atlas")
                staticImages.load("skills-revised-atlas")
                InventoryArt.keys.forEach(staticImages::load)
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
                if (!mainMenu && game.shared.SiteProfile.configured() == game.shared.SiteProfile.CITY)
                    selectLocalWorld(true)
                else offline.spawnCreeps()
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
            fun attackInput(action: Int) {
                if (action == GLFW_RELEASE) attacking = false
                if (action == GLFW_PRESS && !isOverlayOpen && !mapOpen && uiMode == UiMode.NONE) {
                    attackPressed = true
                    attacking = true
                }
            }

            glfwSetKeyCallback(window) { _, physical, _, action, _ ->
                if (physical == GLFW_KEY_F5 && action == GLFW_PRESS && !mainMenu && link == null &&
                    !isOverlayOpen && !mapOpen && uiMode == UiMode.NONE &&
                    (facadeGallery != null || (!debugCamera.active && cityPreview == null && cityLandscape == null))) {
                    if (facadeGallery != null) {
                        facadeGallery?.close()
                        facadeGallery = null
                        debugCamera.toggle(player.position,player.yaw)
                    } else {
                        facadeGallery = CityFacadeGallery()
                        galleryView(1)
                    }
                    return@glfwSetKeyCallback
                }
                if (facadeGallery != null && action == GLFW_PRESS) {
                    when (physical) {
                        GLFW_KEY_1 -> galleryView(1)
                        GLFW_KEY_2 -> galleryView(2)
                        GLFW_KEY_3 -> galleryView(3)
                        GLFW_KEY_4 -> galleryView(4)
                        GLFW_KEY_LEFT, GLFW_KEY_RIGHT -> {
                            val p=facadeGallery!!.focus(if (physical == GLFW_KEY_RIGHT) 1 else -1)
                            debugCamera.lookFrom(p[0],p[1],p[2],p[3],p[4],p[5])
                        }
                        GLFW_KEY_PAGE_UP, GLFW_KEY_PAGE_DOWN, GLFW_KEY_LEFT_BRACKET, GLFW_KEY_RIGHT_BRACKET -> {
                            val forward = physical == GLFW_KEY_PAGE_DOWN || physical == GLFW_KEY_RIGHT_BRACKET
                            facadeGallery?.changePage(if (forward) 1 else -1)
                            galleryView(4)
                        }
                        GLFW_KEY_ESCAPE -> {
                            facadeGallery?.close()
                            facadeGallery = null
                            debugCamera.toggle(player.position,player.yaw)
                        }
                    }
                    return@glfwSetKeyCallback
                }
                if (physical == GLFW_KEY_F7 && action == GLFW_PRESS && !mainMenu && link == null &&
                    !isOverlayOpen && !mapOpen && uiMode == UiMode.NONE) {
                    selectLocalWorld(!localCity)
                    cityDebugLight=null
                    if (debugCamera.active) debugCamera.toggle(player.position,player.yaw)
                    showNotice(if (localCity) "Городской мир" else "Старая карта",3f)
                    return@glfwSetKeyCallback
                }
                if (liveCity && physical == GLFW_KEY_F4 && action == GLFW_PRESS &&
                    !isOverlayOpen && !mapOpen && uiMode == UiMode.NONE) {
                    cityFacades = !cityFacades
                    cityPreview?.close()
                    cityPreview = CityStream("city-full",cityFacades)
                    showNotice(if (cityFacades) "Процедурные фасады" else "Исходные корпуса",3f)
                    return@glfwSetKeyCallback
                }
                if (liveCity && !isOverlayOpen && !mapOpen && uiMode == UiMode.NONE &&
                    action == GLFW_PRESS && bindings.action(physical) == GLFW_KEY_F6) {
                    RenderQuality.cycle()
                    showNotice("Качество: ${RenderQuality.current.label}",3f)
                    return@glfwSetKeyCallback
                }
                if (!game.shared.WorldTime.FORCE_DAY && liveCity && physical == GLFW_KEY_F3 && action == GLFW_PRESS &&
                    !isOverlayOpen && !mapOpen && uiMode == UiMode.NONE) {
                    cityDebugLight=when (cityDebugLight) { null -> 1f; 1f -> 0f; else -> null }
                    showNotice(when (cityDebugLight) { 1f -> "День"; 0f -> "Ночь"; else -> "Игровое время" },3f)
                    return@glfwSetKeyCallback
                }
                if (physical == GLFW_KEY_F8 && action == GLFW_PRESS && !mainMenu && link == null && !liveCity &&
                    !isOverlayOpen && !mapOpen && uiMode == UiMode.NONE) {
                    cityPreview?.close()
                    cityPreview = null
                    if (cityLandscape == null) {
                        cityLandscape = CityLandscape()
                        debugCamera.landscapeSurvey()
                        input = PlayerInput()
                        attacking = false
                    } else {
                        cityLandscape?.close()
                        cityLandscape = null
                        if (debugCamera.active) debugCamera.toggle(player.position, player.yaw)
                    }
                    return@glfwSetKeyCallback
                }
                if (physical == GLFW_KEY_F9 && action == GLFW_PRESS && !mainMenu && link == null && !liveCity &&
                    !isOverlayOpen && !mapOpen && uiMode == UiMode.NONE) {
                    cityLandscape?.close()
                    cityLandscape = null
                    if (cityPreview == null) {
                        cityPreview = CityStream()
                        debugCamera.survey()
                        input = PlayerInput()
                        attacking = false
                    } else {
                        cityPreview?.close()
                        cityPreview = null
                        if (debugCamera.active) debugCamera.toggle(player.position, player.yaw)
                    }
                    return@glfwSetKeyCallback
                }
                if (physical == GLFW_KEY_F12 && action == GLFW_PRESS && !mainMenu && link == null && !liveCity &&
                    !isOverlayOpen && !mapOpen && uiMode == UiMode.NONE) {
                    if (cityPreview != null || cityLandscape != null) return@glfwSetKeyCallback
                    debugCamera.toggle(player.position, player.yaw)
                    input = PlayerInput()
                    attacking = false
                    attackPressed = false
                    return@glfwSetKeyCallback
                }
                if (liveCity && physical == GLFW_KEY_F12 && action == GLFW_PRESS &&
                    !isOverlayOpen && !mapOpen && uiMode == UiMode.NONE) {
                    debugCamera.toggle(player.position,player.yaw)
                    input = PlayerInput()
                    attacking = false
                    attackPressed = false
                    return@glfwSetKeyCallback
                }
                if (debugCamera.active && physical != GLFW_KEY_ESCAPE && physical != GLFW_KEY_M &&
                    action != GLFW_RELEASE) return@glfwSetKeyCallback
                if (detentionFade > 0f && action != GLFW_RELEASE) return@glfwSetKeyCallback
                if (controls.open && physical != GLFW_KEY_ESCAPE) {
                    if (action == GLFW_PRESS) controls.capture(physical)
                    return@glfwSetKeyCallback
                }
                val key = if (physical == GLFW_KEY_ESCAPE) physical else bindings.action(physical)
                    ?: return@glfwSetKeyCallback
                if (key == ATTACK) {
                    attackInput(action)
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
                        uiMode == UiMode.INVENTORY && menu != null -> menu = null
                        uiMode == UiMode.INVENTORY && dressing.cancel() -> Unit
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
                if (mapOpen) {
                    if (liveCity && action==GLFW_PRESS && physical in listOf(GLFW_KEY_EQUAL,GLFW_KEY_KP_ADD,GLFW_KEY_MINUS,GLFW_KEY_KP_SUBTRACT)) {
                        val step=if (physical==GLFW_KEY_EQUAL || physical==GLFW_KEY_KP_ADD) 1f else -1f
                        withWindowSize { w,h -> cityWorldMap.zoom(step,w,h,w/2,h/2) }
                    }
                    return@glfwSetKeyCallback
                }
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
                            liveCity && interactWithNearbyQuest() -> Unit
                            lootNearbyCorpse() -> Unit
                            interactWithNearbyQuest() -> Unit
                            nearMerchant() -> {
                                talkToMerchant()
                                merchantPage = MerchantPage.DIALOG
                                merchantSelection = 0
                                merchantOffset = 0
                                merchantBagOffset = 0
                                openUi(UiMode.SHOP)
                            }
                            nearbyCitizen() != null -> nearbyCitizen()?.let { showNotice(it.reply()) }
                            else -> interactWithNearbyObject()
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
                        in GLFW_KEY_0..GLFW_KEY_9 -> if (action == GLFW_PRESS) {
                            val slot = (key - GLFW_KEY_0 + 9) % 10
                            if (uiMode == UiMode.SHOP && merchantPage == MerchantPage.TRADE) {
                                if (slot in 0..6) buyByIndex(merchantOffset + slot)
                            } else if (uiMode == UiMode.INVENTORY && menu == null) {
                                val id = inventoryRows.lastOrNull { it.first.contains(cursorX,cursorY) }?.second
                                dressing.bindKey(slot,id?.let(::itemTypeOf))
                            } else if (uiMode == UiMode.NONE && !player.isDead) {
                                when (slot) {
                                    0 -> selectWeapon(Weapon.SWORD)
                                    1 -> selectWeapon(Weapon.PISTOL)
                                    else -> usePocket(slot)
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
                    if (liveCity) cityWorldMap.pan(x-cursorX,y-cursorY,w,h)
                    else worldMap.pan(x - cursorX, y - cursorY, w, h)
                }
                cursorX = x
                val dy = y - cursorY
                cursorY = y
                val px = previousMouseX
                if (px != null && !mapOpen && !isOverlayOpen && uiMode == UiMode.NONE) {
                    // Мышь вращает камеру только без панели: в интерфейсе курсор свободный.
                    if (debugCamera.active) debugCamera.rotate(x - px, dy, graphics.sensitivity)
                    else camera.rotate(player, x - px, dy, graphics.sensitivity)
                }
                previousMouseX = x
            }

            glfwSetMouseButtonCallback(window) { _, button, action, _ ->
                val physical = -2 - button
                if (controls.open && action == GLFW_PRESS && controls.capture(physical)) return@glfwSetMouseButtonCallback
                if (button == GLFW_MOUSE_BUTTON_LEFT && action == GLFW_RELEASE && uiMode == UiMode.INVENTORY) {
                    if (isOverlayOpen) dressing.cancel() else dressing.release(cursorX,cursorY)
                }
                if (bindings.action(physical) == ATTACK) attackInput(action)
                if (mapOpen) {
                    if (liveCity && button==GLFW_MOUSE_BUTTON_LEFT && action==GLFW_PRESS) {
                        var handled=false
                        withWindowSize { w,h -> handled=cityWorldMap.click(cursorX,cursorY,w,h,
                            game.shared.CityPoint(player.position.x,player.position.z)) }
                        if (handled) return@glfwSetMouseButtonCallback
                    }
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
                    withWindowSize { w, h -> if (liveCity) cityWorldMap.zoom(yoffset.toFloat(),w,h,cursorX,cursorY)
                        else worldMap.zoom(yoffset.toFloat(), w, h, cursorX, cursorY) }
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
                if (link == null && !mainMenu && !localCity) {
                    offlineAnimals.update(dt)
                    cats.applySnapshot(offlineAnimals.snapshots())
                }
                cats.update(dt)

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
                        session.route({ this.attack(player.respawnCount) }, { attack() })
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
                if (!debugCamera.active && detentionFade <= 0f && !mapOpen && !isOverlayOpen && !player.isDead && uiMode == UiMode.NONE) {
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
                if (localCity) {
                    val seconds=System.currentTimeMillis()/1000.0
                    val now=System.nanoTime()
                    localCitySimulation?.setObserver(player.position.x,player.position.z,
                        if (player.weapon != Weapon.HOLSTERED) listOf(player.feet()) else emptyList())
                    val cityActors=localCitySimulation?.snapshots
                    if (cityActors!=null && cityActors!==lastLocalCityActors) {
                        lastLocalCityActors=cityActors
                        residents.applyCivilians(cityActors)
                        cats.applySnapshot(cityActors)
                    }
                    if (citySimulationNs==0L || now-citySimulationNs>=100_000_000L) {
                        citySimulationNs=now
                        residents.applyGuards(game.shared.CityRoutes.guards.mapIndexed { i, route ->
                            val (p,yaw)=route.sample(seconds)
                            game.shared.EntitySnapshot(2300L+i,p.x,game.shared.CityTerrain.walkingHeight(p.x,p.z),
                                p.z,yaw,WorldRules.CITY_GUARD_TYPE,0,3)
                        },seconds)
                    }
                    residents.update(seconds)
                } else if (!mainMenu) {
                    val armed = if (!session.isOnline && !player.isDead && player.weapon != Weapon.HOLSTERED)
                        listOf(player.position) else emptyList()
                    residents.update(System.currentTimeMillis()/1000.0, player.position.takeIf { soundActive }, armed)
                }
                if (soundActive && !session.isOnline) residents.reactToWeapon(System.currentTimeMillis()/1000.0,player.position,player.weapon != Weapon.HOLSTERED)
                GameAudio.setMix(GameAudio.Mix(active = soundActive,
                    walking = recordedWalking, quiet = player.isCrouching, exhausted = player.exhausted,
                    night = 1f-daylight(), leaves = if (nearTrees) 1f else 0f,
                    swimming = swimming && WaterAudio.inWater(player.position.x, player.position.y, player.position.z),
                    lake = WaterAudio.lakeProximity(player.position.x, player.position.z),
                    npcSteps = residents.actorIndices().mapNotNull { index ->
                        val npc=residents.people[index]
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

                if (!isOverlayOpen) session.advanceOffline(dt)
                if (!isOverlayOpen) battleFeedback.update(dt)

                // FPS в заголовке
                fpsFrames++
                fpsSeconds += frameSeconds
                if (fpsSeconds >= 0.5f) {
                    displayedFps = (fpsFrames / fpsSeconds).toInt()
                    val cityStatus = if (facadeGallery != null) {
                        val gallery=facadeGallery!!
                        val focus=if (gallery.focused >= 0) " · Дом ${gallery.focused+1}" else ""
                        "Образцы фасадов · ${gallery.page+1}/${CityFacadeSamples.PAGES}$focus · PgUp/PgDn · ←/→ · 1–4 · F5"
                    }
                        else cityLandscape?.status() ?: cityPreview?.status() ?: RenderQuality.current.label
                    glfwSetWindowTitle(window, "$baseTitle | $displayedFps FPS | $cityStatus")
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

                if (debugCamera.active && !isOverlayOpen && !mapOpen && uiMode == UiMode.NONE)
                    debugCamera.move(window, dt)
                val target = if (debugCamera.active) debugCamera.target() else if (mainMenu) Vector3f(-6f,0.9f,-16f) else
                    Vector3f(player.position.x, player.eyeHeight() - 0.27f * player.crouchAmount, player.position.z)
                val cameraPos = if (debugCamera.active) debugCamera.position else if (mainMenu) Vector3f(0.32f*sin(now.toFloat()*0.16f),1.75f,-7f)
                    else if (liveCity) camera.cityEye(target, player.yaw) else camera.eye(target, player.yaw)

                MemoryStack.stackPush().use { stack ->
                    val width = stack.mallocInt(1)
                    val height = stack.mallocInt(1)
                    glfwGetFramebufferSize(window, width, height)
                    if (width[0] > 0 && height[0] > 0) {
                        glViewport(0, 0, width[0], height[0])
                        if (!mapOpen) scenePass.begin(width[0], height[0], cityDaylight(), AtmosphereDebug.weather(worldView.worldMillis()).rainAmount, RenderQuality.current.sceneScale)
                        if (cityLandscape != null) {
                            val day=cityDaylight()
                            glClearColor(.055f+(.70f-.055f)*day,.078f+(.77f-.078f)*day,
                                .12f+(.77f-.12f)*day,1f)
                        } else glClearColor(.34f,.42f,.43f,1f)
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
            localCitySimulation?.close()
            localCitySimulation=null
            GameAudio.stop()
            if (window != 0L) {
                cityWorldMap.dispose()
                scenePass.dispose()
                cityLighting.close()
                facadeGallery?.close()
                facadeGallery = null
                cityPreview?.close()
                cityPreview = null
                cityLandscape?.close()
                cityLandscape = null
                terrain.dispose()
                TownRenderer.dispose()
                SkeletalModel.disposeClothing()
                CityCrowdModels.dispose()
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
        session.route<Unit>(
            online = {
                val queued = offer(GameProtocol.raiseAttributeRequest(selfId, attribute, target),
                    "${attribute.title} • $target / ${CharacterProgress.MAX_ATTRIBUTE}",
                    "Повышение атрибута недоступно", retryable = true)
                if (!queued) showNotice("Не удалось отправить запрос")
            },
            local = { raiseAttribute(attribute, target) },
        )
    }

    private fun talkToMerchant() {
        session.route({ interact(GameItems.MERCHANT_ID, player.respawnCount) }, { talkToMerchant() })
    }

    private fun surrenderToGuard(): Boolean {
        val server = link ?: return false
        val guard = server.snapshot.entities.firstOrNull {
            it.type == WorldRules.CITY_GUARD_TYPE && it.windup && it.hp >= 3 &&
                player.position.distanceSquared(it.x,it.y,it.z) <= 9f
        } ?: return false
        surrenderGold = selfSnapshot?.gold ?: 0
        if (!server.offer(GameProtocol.interactRequest(server.selfId,guard.id),
                "Вы сдались стражнику", "Не удалось сдаться стражнику", retryable = true)) {
            surrenderGold = null
            showNotice("Не удалось отправить запрос")
        }
        return true
    }

    private fun lootNearbyCorpse(): Boolean = session.route(
        online = {
            val range = WorldRules.INTERACTION_RANGE
            val corpse = snapshot.entities.filter { it.isDead &&
                it.type in listOf(WorldRules.CREEP_TYPE, Flintlock.BANDIT_TYPE) }
                .minByOrNull { player.position.distanceSquared(it.x, it.y, it.z) } ?: return false
            if (player.position.distanceSquared(corpse.x, corpse.y, corpse.z) > range * range) return false
            interact(corpse.id, player.respawnCount)
            true
        },
        local = { lootNearbyCorpse() },
    )

    private fun interactWithNearbyObject() {
        session.route<Unit>(
            online = { nearbyChest()?.let { interact(it.id, player.respawnCount) } },
            local = {
                player.getNearbyInteractable(interactables)?.let {
                    it.interact()
                    showNotice("Взаимодействие с: ${it.name}")
                }
            },
        )
    }

    private fun showNotice(text: String, duration: Float = 3f) {
        displayMessage = text
        messageTimer = duration
    }

    private fun nearbyMountableHorse(): StableHorses.View? =
        if (liveCity || player.isDead || player.ridingHorseId != 0L) null else horses.nearestMountable(player.position)

    private fun mountRider(horse: StableHorses.View) {
        session.route<Unit>(
            online = { ride(horse.id) },
            local = {
                horses.mountLocal(horse, player)
                isCrouching = false
                player.isCrouching = false
                showNotice("Вы в седле: ${horse.name}. W — вперёд, A/D — поворот, Shift — галоп, Пробел — прыжок.", 4.5f)
            },
        )
    }

    private fun dismountRider() {
        session.route<Unit>(
            online = { ride(0L) },
            local = { horses.dismountLocal(player)?.let { showNotice("Вы спешились: ${it.name}", 2f) } },
        )
    }

    private fun selectWeapon(weapon: Weapon) {
        if (player.ridingHorseId != 0L) {
            showNotice("В седле оружие остаётся в ножнах", 1.8f)
            return
        }
        if (link?.snapshot?.supportsWeapons == false) {
            showNotice("Сервер не поддерживает смену оружия. Обновите сервер.")
            return
        }
        if (player.weapon == weapon) showNotice(if (weapon == Weapon.SWORD) "Меч уже в руке" else "Пистолет уже в руке")
        session.route({ equipWeapon(weapon) }, { equip(weapon) })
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
        session.route<Unit>(
            online = { stance(player.respawnCount, stance) },
            local = {
                if (player.switchStance(stance)) showNotice("Стойка: ${stance.title}", 1.8f)
                else showNotice("На смену стойки пока не хватает сил", 1.8f)
            },
        )
    }

    /**
     * Уклонение отзывчивое, но не самовольное: локальный прогноз запускает рывок,
     * а сервер получает ту же команду с осями ввода и yaw из ближайшего POSE.
     * Если сервер откажет, снимок без новой серии откатит прогноз в [Player].
     */
    private fun requestDodge() {
        val connection = link
        val started = player.dodge(input) { forward, strafe ->
            connection?.dodge(player.respawnCount, forward, strafe) ?: true
        }
        if (started && connection != null) player.awaitDodgeAck()
    }

    private fun reloadPistol() {
        if (player.isDead || player.weapon != Weapon.PISTOL || !player.weaponReady || loaded || reloadLeft > 0f) return
        if (spareRounds == 0) {
            showNotice("Нет пуль. Их можно купить у торговца.")
            return
        }
        GameAudio.play("reload_pistol.wav", 0.8f)
        session.route({ reloadPistol() }, { reloadPistol() })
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
        session.route({ firePistol(pitch) }, { firePistol(pitch) })
    }

    private fun applySnapshot(frame: WorldSnapshot) {
        if (frame === lastServerSnapshot) return
        val city = frame.siteProfile == game.shared.SiteProfile.CITY
        if (city != liveCity) {
            liveCity = city
            player.cityWorld = city
            residents.cityWorld = city
            cityPreview?.close()
            cityLandscape?.close()
            cityPreview = if (city) CityStream("city-full") else null
            cityLandscape = if (city) CityLandscape() else null
        }
        if (frame.inventory != lastServerSnapshot?.inventory || frame.shop != lastServerSnapshot?.shop) belt.refresh(frame)
        if (lastServerSnapshot == null) latestCombat = frame.combat.lastOrNull()?.id ?: 0L
        else if (lastServerSnapshot?.combatStream != frame.combatStream) latestCombat = 0L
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
                worldView.applyLocal(saved)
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
            }
        }
        worldView.applyActors(frame)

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
                    residents.reactToShot(System.currentTimeMillis() / 1000.0, event.x, event.y, event.z)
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
        link?.acknowledgeCombat(frame.combatStream, latestCombat)
        val beforeLab = labStage
        val beforeBell = bellStage
        val joined = lastServerSnapshot != null
        worldView.finishFrame(frame)
        if (joined && beforeBell != bellStage) showNotice(BellQuest.message(bellStage))
        if (beforeLab != labStage) showNotice(Laboratory.journal(labStage,liveCity))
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

    private fun skyState(): SkyState = SkyCycle.state(game.shared.WorldTime.displayMillis(worldView.worldMillis()))
    private fun daylight(): Float = skyState().daylight

    private fun drawScene(cameraPos: Vector3f, viewProjection: Matrix4f) {
        facadeGallery?.let {
            it.draw()
            return
        }
        cityLandscape?.let {
            org.lwjgl.opengl.GL20.glUseProgram(0)
            glDisable(GL_TEXTURE_2D)
            glDisable(GL_LIGHTING)
            cityLighting.begin(cityDaylight(),RenderQuality.current,cameraPos)
            val dt = (glfwGetTime().toFloat() - cityLastFrame).coerceIn(0f,.1f)
            it.draw(cameraPos, dt)
            if (liveCity) {
                glEnable(GL_FOG)
                glFogi(GL_FOG_MODE, GL_LINEAR)
                glFogf(GL_FOG_START, 95f)
                glFogf(GL_FOG_END, 150f)
                MemoryStack.stackPush().use { stack ->
                    glFogfv(GL_FOG_COLOR, stack.floats(.70f,.77f,.77f,1f))
                }
                cityPreview?.draw(cameraPos, dt)
                cityLighting.end()
                glDisable(GL_FOG)
                citySites.draw(cameraPos,labStage)
                cityCarriages.apply(if (localCity) lastLocalCityActors.orEmpty()
                    else lastServerSnapshot?.entities.orEmpty())
                val actorChunkLoaded: (Float,Float)->Boolean = { x,z ->
                    cityPreview?.isLoaded(x,z)==true && cityLandscape?.isLoaded(x,z)==true
                }
                cityCarriages.draw(cameraPos,viewProjection,actorChunkLoaded)
                player.drawBody()
                residents.draw(glfwGetTime().toFloat(),drawCivilians = true,view = viewProjection,eye = cameraPos,
                    loaded = actorChunkLoaded)
                cats.draw(viewProjection,cameraPos,actorChunkLoaded)
                remotePlayers.values.filter { !it.isDead }.forEach { it.drawBody() }
                serverCreeps.values.forEach { it.drawBody() }
                if (localCity) entities.forEach { it.drawBody() }
                glColor3f(.91f,.72f,.39f)
                glBegin(GL_LINES)
                for ((previous,point) in lastServerSnapshot?.projectiles.orEmpty()) {
                    glVertex3f(previous.x,previous.y,previous.z)
                    glVertex3f(point.x,point.y,point.z)
                }
                glEnd()
                serverCreeps.values.forEach { it.drawOverhead(cameraPos) }
                remotePlayers.values.forEach { it.drawOverHeadBars(cameraPos) }
            }
            cityLighting.end()
            cityLastFrame = glfwGetTime().toFloat()
            return
        }
        cityPreview?.let {
            org.lwjgl.opengl.GL20.glUseProgram(0)
            glDisable(GL_TEXTURE_2D)
            glDisable(GL_LIGHTING)
            glColor3f(.48f,.46f,.39f)
            glBegin(GL_QUADS)
            glVertex3f(-1500f,-.04f,-1500f)
            glVertex3f(1500f,-.04f,-1500f)
            glVertex3f(1500f,-.04f,1500f)
            glVertex3f(-1500f,-.04f,1500f)
            glEnd()
            it.draw(cameraPos, (glfwGetTime().toFloat() - cityLastFrame).coerceIn(0f,.1f))
            cityLastFrame = glfwGetTime().toFloat()
            return
        }
        val time = glfwGetTime().toFloat()
        val sky = skyState()
        val weather = AtmosphereDebug.weather(worldView.worldMillis())
        val wind = WindCycle.state(worldView.worldMillis(), weather)
        val wetness = WetnessCycle.state(worldView.worldMillis())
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
        for (cat in cats.all()) addShadow(cat.x, cat.y, cat.z, 0.18f, 0.28f)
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
        TownRenderer.draw(churchDoors.angle, viewProjection)
        StableRenderer.draw(time)
        if (bellStage == BellQuest.SEARCH) TownRenderer.clapper(time)
        residents.draw(time, drawCivilians = player.position.z > -5f, view = viewProjection)
        glDisable(GL_FOG)
        for (obj in interactables) obj.draw(player.position)
        for (chest in serverChests.values) chest.draw(player.position)
        merchant.draw(player.position)
        for (drop in goldDrops) drop.draw(time)
        horses.drawFree(viewProjection)
        cats.draw(viewProjection)
        drawActors(terrain, time, cameraPos, player, remotePlayers.values, entities, serverCreeps.values,
            sky = sky, weather = weather, wind = wind)
        val shots = lastServerSnapshot?.projectiles ?: offline.projectiles()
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
            if (mapOpen) {
                if (liveCity) cityWorldMap.draw(w,h,(localCitySimulation?.overview
                    ?: link?.snapshot?.cityOverview.orEmpty()).filter {
                        it.type==WorldRules.TOWN_RESIDENT_TYPE || it.type==WorldRules.CITY_GUARD_TYPE
                    },game.shared.CityPoint(player.position.x,player.position.z))
                else worldMap.drawFull(w, h, mapMarkers())
            }
            else if (uiMode == UiMode.INVENTORY) {
                dressing.draw(w,h,cursorX,cursorY,player,lastServerSnapshot, {
                    player.wardrobe = it
                    link?.dress(it)
                }, ::closeUi, characterProgress, navigate = ::navigateNotebook,
                    swordDurability = swordDurability, pistolDurability = pistolDurability,
                    image = staticImages::image, menuOpen = menu != null) { x,y,width,height,item,action ->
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
        if (uiMode != UiMode.SHOP) drawHotbar(w, vitalsBottom)
        // Leave room for the full text height above the hotbar's top edge.
        val interactionY = h - 176f
        if (!player.isDead && uiMode == UiMode.NONE) {
            val target = bellTarget()
            if (target != null) {
                val action = when {
                    target == BellQuest.Target.CLAPPER -> "Поднять язык колокола"
                    bellStage == BellQuest.FOUND -> "Вернуть язык колокола"
                    bellStage == 0 -> "Взять задание у отца Матвея"
                    else -> "Поговорить с отцом Матвеем"
                }
                uiCentered(w,action,interactionY,18f,1f,0.86f,0.53f)
            } else nearbyCitizen()?.let { uiCentered(w,it.name,interactionY,18f,1f,0.86f,0.53f) }
            residents.people.firstOrNull { it.speaking != null && it.pos.distanceSquared(player.position)<49f }
                ?.let { uiCentered(w,it.name+" — "+it.speaking,interactionY - 24f,16f,0.91f,0.83f,0.68f) }
        }
        if (uiMode == UiMode.NONE && !player.isDead) nearbyStation()?.let { station ->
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
            uiCentered(w,prompt,interactionY,18f,1f,0.86f,0.53f)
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
            } else if (nearMerchant()) {
                val label = when (progression?.questStep) {
                    0 -> "Поговорить с торговцем и взять задание"
                    2 -> "Сдать задание торговцу"
                    else -> "Торговать"
                }
                uiCentered(w, label, interactionY, 18f, 1f, 0.9f, 0.2f, pulse)
            } else if (link != null) {
                nearbyChest()?.let { chest ->
                    val label = if (chest.interacted) "Сундук открыт" else "Открыть сундук"
                    uiCentered(w, label, interactionY, 18f, 1f, 1f, 0.3f, pulse)
                }
            } else {
                val nearby = player.getNearbyInteractable(interactables)
                if (nearby != null && displayMessage == null) {
                    uiCentered(w, "${nearby.name}", interactionY, 18f, 1f, 1f, pulse)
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

    private fun drawHotbar(w: Float, windowHeight: Float) {
        HudBelt.draw(w,windowHeight,player,belt,inventoryArt,
            overlayMenu.controls.bindings::slotLabel,swordDurability,pistolDurability,staticImages::image,
            snapshot = lastServerSnapshot)
        if (player.weapon == Weapon.PISTOL) {
            val status = when {
                reloadLeft > 0f -> "Заряжание ${kotlin.math.ceil(reloadLeft).toInt()} с"
                loaded -> "Заряжен 1/1"
                else -> "Пуст 0/1"
            }
            val scale = HudBelt.scaleFor(w)
            uiCentered(1600f * scale, "$status   •   Пули $spareRounds   •   Прочность $pistolDurability/100",
                windowHeight - 194f*scale, 13f, .88f, .80f, .68f)
        }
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
        dressing.cancel()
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
        if (open) { worldMap.reset(); cityWorldMap.reset() }
        localCitySimulation?.overviewEnabled=open
        link?.cityOverviewEnabled=open && liveCity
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
        dressing.cancel()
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
        session.route<Unit>(
            online = {
                val queued = offerBuy(entry.itemId, "Куплено: ${entry.name}", "Покупка не удалась")
                if (!queued) showNotice("Покупка не удалась", 2f)
            },
            local = {
                buyAmmo(entry.price)
                showNotice("Куплена пуля")
            },
        )
    }

    private fun inventoryAction(
        invId: Long, request: (Long, Long) -> String, success: String, failure: String,
    ): Boolean {
        val server = link ?: return false
        val queued = server.offerInventoryTrade(request(server.selfId, invId), success, failure)
        if (!queued) showNotice(failure, 2f)
        menu = null
        return queued
    }

    private fun usePocket(slot: Int) {
        val type = belt[slot] ?: return
        val stack = belt.supply(type) ?: return showNotice("Предмет закончился")
        when {
            type == GameItems.PISTOL_AMMO -> when {
                player.weapon != Weapon.PISTOL || !player.weaponReady -> showNotice("Возьмите пистолет в руку")
                loaded -> showNotice("Пистолет уже заряжен")
                else -> reloadPistol()
            }
            type == GameItems.POTION && player.hp >= player.maxHp -> showNotice("Здоровье уже полное")
            else -> useItem(stack.representative.invId)
        }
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
        val durability = if (GameItems.isWeapon(entry.type))
            link?.snapshot?.inventory?.find { it.invId == invId }?.durability ?: Durability.MAX else Durability.MAX
        inventoryAction(invId, GameProtocol::sellRequest, "Продано: +${Durability.sellPrice(entry.price, durability)} золота", "Не удалось продать предмет")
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
        val meleeItemId = link?.snapshot?.weapons?.firstOrNull { it.modelKey == player.meleeModelKey }?.itemId
        val basePrice = when (weapon) {
            Weapon.SWORD -> shopCatalog.firstOrNull { it.itemId == meleeItemId }?.price ?: Durability.BASE_SWORD_PRICE
            else -> shopCatalog.firstOrNull { it.type == GameItems.PISTOL }?.price ?: Durability.BASE_PISTOL_PRICE
        }
        val cost = Durability.repairCost(current, basePrice)
        if (player.gold < cost) {
            showNotice("Не хватает золота", 2f)
            return
        }
        val done = if (weapon == Weapon.SWORD) "Оружие починено" else "Пистолет починен"
        session.route<Unit>(
            online = {
                val invId = when (weapon) {
                    Weapon.SWORD -> link?.snapshot?.equipment?.meleeId
                    Weapon.PISTOL -> link?.snapshot?.equipment?.pistolId
                    Weapon.HOLSTERED -> null
                }
                val queued = invId != null &&
                    offerInventoryTrade(GameProtocol.repairRequest(selfId, invId), done, "Ремонт недоступен")
                if (!queued) showNotice("Не удалось отправить запрос", 2f)
            },
            local = {
                repairGear(weapon, cost)
                showNotice(done)
            },
        )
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
        if (dressing.removeAt(cursorX,cursorY)) { menu = null; return }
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
            nearMerchant()) {
            val cost = Durability.repairCost(durability, entry?.price ?: 0)
            options += MenuOption("Починить (-$cost золота)") { repairItem(invId) }
        }
        if (GameItems.isWeapon(type)) {
            options += MenuOption("Взять в руку") { link?.equipItem(invId); menu = null }
        }
        val sellPrice = entry?.let { Durability.sellPrice(it.price, if (GameItems.isWeapon(type)) durability else Durability.MAX) } ?: 0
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
        MerchantPanel.draw(w, h, player.gold, merchantPage.ordinal, merchantSelection, merchantOffset, merchantBagOffset,
            shopCatalog, link?.snapshot?.inventory.orEmpty(), swordDurability, pistolDurability,
            adventure?.let { AdventureHud.objectiveText(it) },
            control = { x1, y1, x2, y2, action -> uiRects += UiRect(x1, y1, x2, y2, action) },
            page = { merchantPage = MerchantPage.entries[it]; merchantSelection = 0; merchantOffset = 0; merchantBagOffset = 0 },
            select = { merchantSelection = it }, offsetChange = { merchantOffset = it }, bagOffsetChange = { merchantBagOffset = it },
            buy = ::buyByIndex, sell = ::sellItem, repairItem = ::repairItem, repairGear = ::repairGear, close = ::closeUi,
            meleePrice = shopCatalog.firstOrNull {
                it.itemId == link?.snapshot?.weapons?.firstOrNull { w -> w.modelKey == player.meleeModelKey }?.itemId
            }?.price ?: Durability.BASE_SWORD_PRICE,
            cursorX = cursorX, cursorY = cursorY, image = staticImages::image)
        if (messageTimer > 0f && displayMessage != OFFLINE_NOTICE) {
            displayMessage?.let { uiCentered(w, it, h - 25f, 17f, 1f, 0.82f, 0.55f) }
        }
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
