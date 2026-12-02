package game.client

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
        Chunk.solidChunks.clear()
        Chunk.createGround()
        cubes = listOf(
            InteractableObject(Vector3f(3f, 0f, -3f), 1.5f, 1.5f, 1.5f, "Тестовый куб"),
            InteractableObject(Vector3f(-4f, 1.5f, -5f), 1f, 1f, 1f, "Маленький куб"),
            InteractableObject(Vector3f(3f, 0.8f, 3f), 0.8f, 0.8f, 0.8f, "Платформа"),
        )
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
        // Шаг 10.8 * 0.1 = 1.08: 6.0 -> 4.92 -> 3.84, дальше грань z = 3.4
        assertEquals(3.84f, player.position.z, 0.01f)
    }

    @Test
    fun `player stands on a cube and falls off its edge`() {
        place(3f, -3f, y = 3f) // над центром большого куба
        repeat(60) { step() }
        assertTrue(player.isOnGround())
        assertEquals(1.5f, player.position.y, 1e-4f)

        repeat(180) { step(PlayerInput(forward = true)) }
        assertTrue(player.isOnGround())
        assertEquals(0f, player.position.y, 1e-4f)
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
    fun `jump is cancelled under a low ceiling`() {
        place(-4f, -5f) // под парящим кубом (низ на высоте 1.5, верх на 2.5)
        settle()
        var highest = 0f
        repeat(30) {
            step(PlayerInput(jump = true))
            highest = maxOf(highest, player.position.y)
        }
        // Потолок выше предела «запрыгивания» (2.5 > 2.0): подъём откатывается в том же кадре
        assertEquals(0f, highest, 1e-4f)
        settle()
        assertEquals(0f, player.position.y, 1e-4f)
        assertTrue(player.isOnGround())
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
