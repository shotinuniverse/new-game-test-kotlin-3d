package game.client

import game.shared.CombatKind
import game.shared.CreepCamp
import game.shared.Leveling
import game.shared.PlayerSnapshot
import game.shared.Terrain
import org.joml.Vector3f
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Скрытность в одиночной игре повторяет правила сервера: присевшего со спины
 * не замечают до расстояния вытянутой руки, а удар из-за спины умножает урон.
 */
class StealthTest {
    private val slot = CreepCamp.slots.first()

    private fun creep() = CombatEntity().apply { spawn(slot) }

    // В одиночной игре yaw крипа — направление на цель: (sin yaw, cos yaw).
    // При yaw = 0 крип смотрит в +Z, поэтому его спина — со стороны -Z.
    private fun behind(distance: Float) =
        Vector3f(slot.x, Terrain.walkingHeight(slot.x, slot.z - distance), slot.z - distance)

    @Test
    fun `offline crouched hero behind a creep stays unnoticed`() {
        val crouching = creep()
        crouching.update(0.1f, behind(1.5f), 8f, crouching = true)
        assertTrue(crouching.isUnaware())
        assertEquals(0f, crouching.yaw, 0.001f)

        // В полный рост того же героя слышно сразу, и крип разворачивается.
        val standing = creep()
        standing.update(0.1f, behind(1.5f), 8f, crouching = false)
        assertFalse(standing.isUnaware())
        standing.update(0.1f, behind(1.5f), 8f, crouching = false)
        assertTrue(abs(standing.yaw) > 2f, "creep turned toward standing hero: ${standing.yaw}")
    }

    @Test
    fun `offline crouched hero in front is seen only at half range`() {
        fun front(distance: Float) =
            Vector3f(slot.x, Terrain.walkingHeight(slot.x, slot.z + distance), slot.z + distance)
        val close = creep()
        close.update(0.1f, front(3f), 8f, crouching = true)
        assertFalse(close.isUnaware())
        val far = creep()
        far.update(0.1f, front(5f), 8f, crouching = true)
        assertTrue(far.isUnaware())
    }

    @Test
    fun `offline alert turns the creep and fades after the memory window`() {
        val creep = creep()
        val attacker = behind(1.2f)
        creep.update(0.1f, attacker, 8f, crouching = true)
        assertTrue(creep.isUnaware())
        creep.alert(attacker)
        assertFalse(creep.isUnaware())
        assertTrue(abs(creep.yaw) > 2f, "alerted creep faces the attacker: ${creep.yaw}")

        // Герой пропал из виду: память держит тревогу три секунды.
        val far = Vector3f(slot.x, Terrain.walkingHeight(slot.x, slot.z - 20f), slot.z - 20f)
        repeat(25) { creep.update(0.1f, far, 8f, crouching = true) }
        assertFalse(creep.isUnaware(), "three seconds of memory have not expired yet")
        repeat(10) { creep.update(0.1f, far, 8f, crouching = true) }
        assertTrue(creep.isUnaware(), "the creep forgets the hidden hero after three seconds")
    }

    @Test
    fun `offline attack uses the backstab multiplier only for its target`() {
        val player = Player()
        val creep = CombatEntity().apply {
            position.set(1f, 0f, 0f)
            hp = 200
            maxHp = 200
        }
        val base = Leveling.attackDamage(1) + player.damageBonus
        val hit = player.attack(listOf(creep), CombatKind.HIT, 0) { 1.5f }.single()
        assertEquals((base * 1.5f).roundToInt(), hit.second)
        assertEquals(200 - hit.second, creep.hp)

        val ordinary = CombatEntity().apply {
            position.set(1f, 0f, 0f)
            hp = 200
            maxHp = 200
        }
        val plain = player.attack(listOf(ordinary), CombatKind.HIT, 0).single()
        assertEquals(base, plain.second, "without the backstab predicate damage stays ordinary")
    }

    @Test
    fun `remote crouch arrives in the player snapshot`() {
        val remote = Player()
        remote.adopt(PlayerSnapshot(2, 0f, 0f, 0f, 0f, crouching = true))
        assertTrue(remote.isCrouching)
        remote.adopt(PlayerSnapshot(2, 0f, 0f, 0f, 0f))
        assertFalse(remote.isCrouching)
    }
}
