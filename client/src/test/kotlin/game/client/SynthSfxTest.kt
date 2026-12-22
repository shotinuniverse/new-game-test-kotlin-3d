package game.client

import game.shared.Attribute
import game.shared.Skill
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SynthSfxTest {
    @Test
    fun `every generated cue is playable and unique`() {
        val expectedCues = Attribute.entries.size + Skill.entries.size + 3
        assertEquals(expectedCues, SynthSfx.generators.size)
        val clips = SynthSfx.generators.mapValues { it.value() }
        for ((name, bytes) in clips) {
            assertTrue(bytes.isNotEmpty(), name)
            assertEquals(0, bytes.size % 2, name)
            assertContentEquals(bytes, SynthSfx.generators.getValue(name)(), name)
            var peak = 0
            var nonzero = false
            for (i in bytes.indices step 2) {
                val sample = ((bytes[i].toInt() and 255) or (bytes[i + 1].toInt() shl 8)).toShort().toInt()
                peak = maxOf(peak, abs(sample))
                nonzero = nonzero || sample != 0
            }
            assertTrue(nonzero, name)
            assertTrue(peak < Short.MAX_VALUE, "$name clipped at $peak")
        }
        val hashes = clips.values.map { it.contentHashCode() }
        assertEquals(clips.size, hashes.toSet().size, "every cue should have its own waveform")
    }

    @Test
    fun `attributes and skills each own a distinct sound`() {
        val attributes = Attribute.entries.map { SynthSfx.attributeRaised(it) }
        val skills = Skill.entries.map { SynthSfx.skillThreshold(it) }
        assertEquals(Attribute.entries.size, attributes.map { it.contentHashCode() }.toSet().size)
        assertEquals(Skill.entries.size, skills.map { it.contentHashCode() }.toSet().size)
        assertEquals(Attribute.entries.size, Attribute.entries.map { SynthSfx.attributeSound(it) }.toSet().size)
        assertEquals(Skill.entries.size, Skill.entries.map { SynthSfx.skillSound(it) }.toSet().size)
        assertTrue(SynthSfx.questCompleted().size > SynthSfx.questAccepted().size)
    }
}
