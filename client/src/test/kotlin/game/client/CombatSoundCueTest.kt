package game.client

import game.shared.CombatEvent
import game.shared.CombatKind
import game.shared.PlayerSnapshot
import game.shared.Weapon
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class CombatSoundCueTest {
    @Test
    fun `sword hit is at quarter gain and block and parry at half gain`() {
        for (kind in listOf(CombatKind.HIT, CombatKind.CRITICAL, CombatKind.COUNTER)) {
            assertEquals(CombatSoundCue("hitting with a sword.wav", 0.25f), combatSoundCue(kind))
        }
        assertEquals(CombatSoundCue("sword_block.wav", 0.5f), combatSoundCue(CombatKind.ABSORBED))
        assertEquals(CombatSoundCue("parrying a blow.wav", 0.5f), combatSoundCue(CombatKind.PARRY))
    }

    @Test
    fun `gunshot and bullet hit never use the sword recording`() {
        assertNull(combatSoundCue(CombatKind.SHOT), "a gunshot is synthesized separately")
        assertEquals("damage_person.wav", combatSoundCue(CombatKind.SHOT_HIT)?.source)
        assertNotEquals(combatSoundCue(CombatKind.HIT)?.source, combatSoundCue(CombatKind.SHOT_HIT)?.source)
    }

    @Test
    fun `legacy pistol HIT event is heard as a bullet hit rather than a sword hit`() {
        val event = CombatEvent(1L, CombatKind.HIT, 20, 0f, 0f, 0f, defenderId = 7L)
        val pistol = PlayerSnapshot(7L, 0f, 0f, 0f, 0f, weapon = Weapon.PISTOL)
        val sword = pistol.copy(weapon = Weapon.SWORD)
        assertEquals(CombatKind.SHOT_HIT, combatSoundKind(event, listOf(pistol)))
        assertEquals(CombatKind.HIT, combatSoundKind(event, listOf(sword)))
        assertEquals(CombatKind.SHOT_HIT, combatSoundKind(event.copy(kind = CombatKind.SHOT_HIT), emptyList()))
    }
}
