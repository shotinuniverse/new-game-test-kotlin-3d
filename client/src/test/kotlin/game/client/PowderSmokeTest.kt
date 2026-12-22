package game.client

import game.shared.CombatEvent
import game.shared.CombatKind
import org.joml.Vector3f
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PowderSmokeTest {
    private fun shot(id: Long, x: Float = -2f, y: Float = 1.13f, z: Float = -7f) =
        CombatEvent(id, CombatKind.SHOT, 0, x, y, z)

    private fun meanRadius(age: Float, event: CombatEvent = shot(7)): Float {
        val puffs = PowderSmoke.sprites(event, age)
        return puffs.sumOf { it.radius.toDouble() }.toFloat() / puffs.size
    }

    private fun meanAlpha(age: Float, event: CombatEvent = shot(7)): Float {
        val puffs = PowderSmoke.sprites(event, age)
        return puffs.sumOf { it.alpha.toDouble() }.toFloat() / puffs.size
    }

    private fun meanY(age: Float, event: CombatEvent = shot(7)): Float {
        val puffs = PowderSmoke.sprites(event, age)
        return puffs.sumOf { it.y.toDouble() }.toFloat() / puffs.size
    }

    @Test
    fun `smoke starts at the muzzle, grows, rises and dissipates`() {
        val event = shot(7)
        val birth = PowderSmoke.sprites(event, 0.06f)
        assertEquals(PowderSmoke.PUFF_COUNT, birth.size)
        assertTrue(abs(birth.sumOf { it.x.toDouble() } / birth.size - event.x) < 0.1)
        assertTrue(abs(birth.sumOf { it.z.toDouble() } / birth.size - event.z) < 0.1)
        assertTrue(abs(meanY(0.06f) - event.y) < 0.1, "The cloud must start at muzzle height")
        assertTrue(meanRadius(0.8f) > meanRadius(0.1f) * 2f, "The cloud must expand")
        assertTrue(meanY(1.4f) > meanY(0.2f) + 0.1f, "Warm powder smoke must rise")
        assertTrue(meanAlpha(1.1f) < meanAlpha(0.2f), "The cloud must thin out")
        assertTrue(meanAlpha(2.6f) < meanAlpha(1.1f), "Late smoke must keep fading")
        assertTrue(PowderSmoke.sprites(event, 0f).all { it.alpha == 0f })
        assertTrue(PowderSmoke.sprites(event, PowderSmoke.LIFETIME).isEmpty())
        assertTrue(PowderSmoke.sprites(event, -0.1f).isEmpty())
        assertTrue(PowderSmoke.sprites(event, 0.8f).all { it.alpha in 0f..0.5f && it.radius > 0f })
    }

    @Test
    fun `smoke is deterministic and only a real shot creates it`() {
        val event = shot(42, 3f, 2f, -5f)
        assertEquals(PowderSmoke.sprites(event, 0.8f), PowderSmoke.sprites(event, 0.8f))
        assertNotEquals(PowderSmoke.sprites(event, 0.8f), PowderSmoke.sprites(shot(43, 3f, 2f, -5f), 0.8f))
        for (kind in CombatKind.entries - CombatKind.SHOT) {
            val other = CombatEvent(42, kind, 35, 3f, 2f, -5f)
            assertTrue(PowderSmoke.sprites(other, 0.4f).isEmpty(), "No smoke for $kind")
        }
        val feedback = BattleFeedback()
        feedback.record(CombatEvent(1, CombatKind.HIT, 35, -2f, 1.2f, -7f))
        assertTrue(feedback.orderedSmoke(Vector3f(0f, 1.6f, -5f)).isEmpty())
        feedback.dispose()
    }

    @Test
    fun `smoke from many shots is bounded, depth sorted and completely removed`() {
        val feedback = BattleFeedback()
        repeat(100) { index ->
            feedback.record(shot(index + 1L, -8f + (index % 10) * 2f, 1.13f, -4f - (index % 7)))
        }
        val eye = Vector3f(0f, 1.7f, 2f)
        val puffs = feedback.orderedSmoke(eye)
        assertEquals(32 * PowderSmoke.PUFF_COUNT, puffs.size)
        val distances = puffs.map {
            val dx = it.x - eye.x
            val dy = it.y - eye.y
            val dz = it.z - eye.z
            dx * dx + dy * dy + dz * dz
        }
        assertTrue(distances.zipWithNext().all { (far, near) -> far >= near },
            "Transparent lobes must be drawn from far to near")
        feedback.update(PowderSmoke.LIFETIME + 0.01f)
        assertTrue(feedback.orderedSmoke(eye).isEmpty())
        assertEquals(0f, feedback.obscuration(eye))
        feedback.dispose()
    }

    @Test
    fun `the camera is briefly veiled only by smoke in front of it and never through walls`() {
        val event = shot(5)
        val feedback = BattleFeedback()
        feedback.record(event)
        feedback.update(0.55f)
        val inside = Vector3f(event.x + 0.2f, event.y + 0.3f, event.z + 0.35f)
        val clear = feedback.obscuration(inside)
        assertTrue(clear > 0.05f, "Smoke around the eye should dim the view, got $clear")
        assertEquals(0f, feedback.obscuration(Vector3f(20f, 20f, 20f)))
        assertTrue(feedback.obscuration(inside) { _, _ -> false } == 0f, "A wall must hide the veil")
        assertTrue(feedback.obscuration(inside) { _, _ -> true } >= clear)
        feedback.update(1.2f)
        assertTrue(feedback.obscuration(inside) < clear, "The veil must clear as smoke dissipates")
        feedback.update(PowderSmoke.LIFETIME)
        assertEquals(0f, feedback.obscuration(inside))
        feedback.dispose()
    }

    @Test
    fun `night smoke is darker and cooler than daylight smoke`() {
        val day = PowderSmoke.tint(1f)
        val night = PowderSmoke.tint(0f)
        assertTrue(night.r < day.r && night.g < day.g && night.b < day.b)
        assertTrue(night.b > night.r)
        assertEquals(day, PowderSmoke.tint(4f))
        assertEquals(night, PowderSmoke.tint(-2f))
    }
}
