package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WeaponRulesTest {
    private val sword = WeaponDefinition(2, "sword", 1200, 895, 25, true, "builtin:sword", 0, 120, 0, 895, 100)
    private val knife = WeaponDefinition(10, "knife", 200, 310, 8, false, "H2", 0, 54, 0, 251, 40)
    private val axe = WeaponDefinition(11, "axe", 900, 350, 28, true, "T1", 85, 175, 120, 295, 45)
    private val dagger = WeaponDefinition(12, "dagger", 400, 344, 15, true, "K3", 0, 63, 0, 276, 50)

    @Test
    fun `stamina cost scales linearly by weight with exact reference sword values`() {
        assertEquals(20f, sword.staminaCost(0), 0.0001f)
        assertEquals(15f, sword.staminaCost(50), 0.001f)
        assertEquals(8f, sword.staminaCost(100), 0.0001f)
        assertEquals(10f, WeaponRules.staminaCost(600, 0), 0.0001f)
        assertEquals(30f, WeaponRules.staminaCost(1800, 0), 0.0001f)
        assertEquals(20f * (200.0 / 1200.0).toFloat(), knife.staminaCost(0), 0.0001f)
        assertTrue(knife.staminaCost(0) < dagger.staminaCost(0) && dagger.staminaCost(0) < sword.staminaCost(0))
    }

    @Test
    fun `sword reaches about two meters in front and misses behind`() {
        // yaw = 0 смотрит вдоль -Z: точка на -Z впереди героя.
        assertTrue(WeaponRules.hitsAt(0f, 0f, 0f, sword, 0f, -1.9f))
        assertFalse(WeaponRules.hitsAt(0f, 0f, 0f, sword, 0f, -2.4f))
        assertFalse(WeaponRules.hitsAt(0f, 0f, 0f, sword, 0f, 1.9f))
    }

    @Test
    fun `knife demands closer contact than sword and cannot block`() {
        val at15 = 0f to -1.65f
        assertTrue(WeaponRules.hitsAt(0f, 0f, 0f, sword, at15.first, at15.second))
        assertFalse(WeaponRules.hitsAt(0f, 0f, 0f, knife, at15.first, at15.second))
        assertTrue(WeaponRules.hitsAt(0f, 0f, 0f, knife, 0f, -1.0f))
        assertFalse(knife.canBlock)
        assertFalse(WeaponRules.canBlockWith(knife, CharacterProgress.START))
        assertTrue(sword.canBlock)
    }

    @Test
    fun `equip item command codec accepts positive and zero ids and rejects malformed input`() {
        assertEquals(ClientCommand.EquipItem(5L, 42L), GameProtocol.parseRequest(GameProtocol.equipItemRequest(5L, 42L)))
        assertEquals(ClientCommand.EquipItem(5L, 0L), GameProtocol.parseRequest(GameProtocol.equipItemRequest(5L, 0L)))
        assertEquals(null, GameProtocol.parseRequest("EQUIP_ITEM 5 -3"))
        assertEquals(null, GameProtocol.parseRequest("EQUIP_ITEM 5"))
        assertTrue(GameProtocol.protocolMatches(GameProtocol.VERSION.toString()))
        assertFalse(GameProtocol.protocolMatches((GameProtocol.VERSION - 1).toString()))
    }

    @Test
    fun `axe working part hits with blade head and swept arc covers swing interval`() {
        assertTrue(WeaponRules.sweptHits(0f, 0f, 0f, 0f, 0f, 0f, axe, 0f, -1.05f))
        // За интервал между тиками атакующий сблизился: в конечной позе цель слишком близко (мимо отрезка),
        // но в середине интервала отрезок клинка пересёк её объём.
        assertFalse(WeaponRules.hitsAt(0f, 0f, 0f, knife, 0f, -0.25f))
        assertTrue(WeaponRules.sweptHits(0f, 0.7f, 0f, 0f, 0f, 0f, knife, 0f, -0.25f))
    }
}
