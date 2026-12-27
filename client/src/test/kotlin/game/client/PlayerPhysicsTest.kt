package game.client

import game.shared.Terrain
import game.shared.WorldCollision
import org.joml.Vector3f
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Физика персонажа без окна: те же кубы, что GameWindow расставляет в сцене.
 */
class PlayerPhysicsTest {
    private val dt = 1f / 60f
    private lateinit var player: Player
    private lateinit var cubes: List<InteractableObject>

    @BeforeTest
    fun setUp() {
        cubes = WorldCollision.CUBES.map { solid ->
            InteractableObject(Vector3f(solid.x, solid.y, solid.z), solid.width, solid.height, solid.depth, solid.name)
        }
        player = Player()
    }

    @Test
    fun `player stands on the ground`() {
        settle()
        assertTrue(player.isOnGround())
        assertEquals(0f, player.position.y, 1e-4f)
    }

    @Test
    fun `jump lifts the player and lands back`() {
        settle()
        step(PlayerInput(jump = true))
        var highest = 0f
        var frames = 0
        while (!player.isOnGround() || frames < 2) {
            step()
            highest = maxOf(highest, player.position.y)
            frames++
            assertTrue(frames < 300, "Player did not land")
        }
        // v² / 2g = 8² / 40 = 1.6
        assertEquals(1.65f, highest, 0.1f)
        assertEquals(0f, player.position.y, 1e-4f)
    }

    @Test
    fun `short jump tap is not lost between frames`() {
        settle()
        // Нажатие и отпускание пришли между кадрами: в вводе прыжок уже отпущен
        player.queueJump()
        step()
        assertTrue(player.position.y > 0f, "Expected the queued jump to fire")
        val rising = player.velocity.y
        step()
        // Запомненное нажатие одноразовое: дальше скорость меняет только гравитация
        assertEquals(rising - 20f * dt, player.velocity.y, 1e-4f)
    }

    @Test
    fun `walking into a cube stops at its face`() {
        place(3f, 0f) // перед кубом (x 2.25..3.75, z -3.75..-2.25), смотрит на -Z
        settle()
        repeat(180) { step(PlayerInput(forward = true)) }
        // Коробка персонажа глубиной 0.3: передней гранью упирается в z = -2.25
        assertEquals(-2.05f, player.position.z, 0.06f)
        assertEquals(3f, player.position.x, 1e-4f)
    }

    @Test
    fun `sprinting at worst-case frame time does not tunnel through a cube`() {
        place(3f, 6f) // перед «платформой» (x и z: 2.6..3.4)
        val slowFrame = 0.1f // максимальный dt в GameWindow
        repeat(12) { player.update(slowFrame, PlayerInput(forward = true, sprint = true), cubes) }
        val contact = 3.4f + WorldCollision.BODY_DEPTH / 2f
        assertTrue(player.position.z in contact..(contact + slowFrame * WorldCollision.MAX_HORIZONTAL_SPEED))
        val remaining = player.stamina
        repeat(30) { step(PlayerInput(forward = true, sprint = true)) }
        assertEquals(remaining, player.stamina, 0.01f)
    }

    @Test
    fun `player stands on a cube and falls off its edge`() {
        place(3f, -3f, y = 3f) // над центром большого куба
        repeat(60) { step() }
        assertTrue(player.isOnGround())
        assertEquals(1.5f, player.position.y, 1e-4f)

        repeat(180) { step(PlayerInput(forward = true)) }
        settle()
        assertTrue(player.isOnGround())
        assertEquals(Terrain.height(player.position.x, player.position.z), player.position.y, 1e-4f)
    }

    @Test
    fun `jumping next to a cube lands on top of it`() {
        place(3f, -1.95f)
        settle()
        step(PlayerInput(forward = true, jump = true))
        // Вверх персонаж идёт только когда ноги выше куба (1.5): это ~16 кадров у вершины прыжка
        repeat(20) { step(PlayerInput(forward = true)) }
        repeat(40) { step() }
        assertTrue(player.isOnGround())
        assertEquals(1.5f, player.position.y, 1e-4f)
        assertTrue(player.position.z < -2.1f, "Player should be over the cube, z=${player.position.z}")
    }

    @Test
    fun `jump under a block stops the head on its underside`() {
        place(-4f, -5f) // под парящим кубом: низ на 1.5, верх на 2.5, макушка на 1.4
        settle()
        var highest = 0f
        repeat(40) {
            step(PlayerInput(jump = true))
            highest = maxOf(highest, player.position.y)
        }
        // Ноги останавливаются так, чтобы макушка коснулась низа: 1.5 - 1.4 = 0.1
        assertEquals(0.1f, highest, 0.05f)
        assertTrue(player.position.y < 1f, "Popped onto the block, y=${player.position.y}")
        settle()
        assertEquals(0f, player.position.y, 1e-4f)
        assertTrue(player.isOnGround())
    }

    @Test
    fun `player lands on procedural terrain`() {
        val (x, z) = (-28..28).asSequence()
            .flatMap { x -> (-28..28).asSequence().map { z -> x.toFloat() to z.toFloat() } }
            .first { (x, z) -> Terrain.height(x, z) > 0.75f }
        val ground = Terrain.height(x, z)
        place(x, z, ground + 1f)
        settle()
        assertTrue(player.isOnGround())
        assertEquals(ground, player.position.y, 1e-4f)
    }

    @Test
    fun `walking and riding downhill keep ground contact at different frame rates`() {
        // Find a clear, consistently descending stretch of the seeded terrain.
        val obstacles = WorldCollision.trees + WorldCollision.tents + WorldCollision.buildingWalls +
            WorldCollision.townSolids + WorldCollision.stable + WorldCollision.CUBES
        val (x, z) = (-55..55).asSequence().flatMap { x ->
            (-55..55).asSequence().map { z -> x.toFloat() to z.toFloat() }
        }.first { (x, z) ->
            val heights = (0..20).map { Terrain.walkingHeight(x, z - it * 0.05f) }
            heights.first() - heights.last() > 0.15f &&
                heights.zipWithNext().all { (a, b) -> a - b in 0f..0.075f } &&
                (0..20).none { Terrain.onPier(x, z - it * 0.05f) } &&
                obstacles.none { x >= it.minX - 1f && x <= it.maxX + 1f &&
                    z >= it.minZ - 1f && z - 1f <= it.maxZ + 1f }
        }
        for (fps in listOf(30, 60, 144)) for (mounted in listOf(false, true)) for (sprint in listOf(false, true)) {
            player = Player()
            place(x, z, Terrain.walkingHeight(x, z))
            player.onGround = true
            if (mounted) player.ridingHorseId = 1L
            var frames = 0
            while (player.position.z > z - 0.8f && frames < fps * 3) {
                player.update(1f / fps, PlayerInput(forward = true, sprint = sprint), cubes)
                assertTrue(player.onGround, "Lost ground at $fps FPS, mounted=$mounted, sprint=$sprint, z=${player.position.z}")
                assertEquals(Terrain.walkingHeight(player.position.x, player.position.z), player.position.y, 1e-4f)
                frames++
            }
            assertTrue(player.position.z <= z - 0.8f, "Failed to move downhill")
            val beforeJump = player.position.y
            player.update(1f / fps, PlayerInput(forward = true, jump = true), cubes)
            assertTrue(!player.onGround && player.position.y > beforeJump, "Jump was snapped to the slope")
        }
    }

    @Test
    fun `walking off a cube begins a real fall`() {
        place(3f, -3f, 3f)
        repeat(60) { step() }
        var fell = false
        repeat(120) {
            step(PlayerInput(forward = true))
            if (!player.onGround && player.position.y > 0.5f) fell = true
        }
        assertTrue(fell, "Stepping off the cube should start a fall")
    }

    @Test fun sprintFatigueAndRecovery() {
        for (fps in listOf(30,60,120)) {
            player = Player()
            place(0f,46f)
            settle()
            val run = PlayerInput(forward = true, sprint = true)
            fun tick(input: PlayerInput) = player.update(1f/fps,input,cubes)
            tick(run)
            assertTrue(player.velocity.z in -1f..0f)
            repeat(9*fps) { tick(run) }
            assertTrue(player.exhausted)
            assertEquals(0f,player.stamina)
            assertEquals(-WorldCollision.WALK_SPEED,player.velocity.z,0.01f)
            repeat(3*fps) { tick(PlayerInput()) }
            assertTrue(!player.exhausted && player.stamina in 40f..60f)
            repeat(4*fps) { tick(PlayerInput()) }
            assertEquals(100f,player.stamina)
        }
    }

    @Test fun diagonalSprintHasSameSpeedAndOpposingKeysCancel() {
        place(0f,37f)
        settle()
        repeat(40) { step(PlayerInput(forward=true,right=true,sprint=true)) }
        assertEquals(WorldCollision.MAX_HORIZONTAL_SPEED,kotlin.math.hypot(player.velocity.x,player.velocity.z),0.001f)
        repeat(30) { step(PlayerInput(forward=true,backward=true,sprint=true)) }
        assertEquals(0f,player.velocity.z,0.001f)
    }

    @Test fun churchDoorsOpenAndClose() {
        val doors = ChurchDoors()
        place(0f,48.4f)
        settle()
        val enter = PlayerInput(backward=true)
        repeat(40) { player.update(dt,enter,cubes,doors.passable) }
        assertTrue(player.position.z < 49f)
        repeat(120) {
            doors.update(dt,doors.near(player.position))
            player.update(dt,enter,cubes,doors.passable)
        }
        assertTrue(player.position.z in 50f..51.7f)
        repeat(240) {
            doors.update(dt,doors.near(player.position))
            player.update(dt,PlayerInput(forward=true),cubes,doors.passable)
        }
        assertTrue(player.position.z < 46f)
        repeat(150) { doors.update(dt,false) }
        assertEquals(0f,doors.angle)
    }

    private fun step(input: PlayerInput = PlayerInput()) = player.update(dt, input, cubes)

    private fun settle() {
        repeat(30) { step() }
    }

    private fun place(x: Float, z: Float, y: Float = 0f) {
        player.position.set(x, y, z)
        player.velocity.set(0f, 0f, 0f)
    }
}
