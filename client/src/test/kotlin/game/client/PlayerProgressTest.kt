package game.client

import game.shared.Leveling
import game.shared.PlayerSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Прогрессия игрока без окна: опыт с крипов, уровень, растущие характеристики.
 */
class PlayerProgressTest {
    private fun creep(x: Float, z: Float) = CombatEntity().apply {
        position.set(x, 0f, z)
        hp = 80
        maxHp = 80
    }

    @Test
    fun `kill grants gold and xp`() {
        val player = Player()
        val creep = creep(1f, 0f)
        repeat(4) {
            val hits = player.attack(listOf(creep))
            assertEquals(1, hits.size)
            player.updateRespawn(Player.ATTACK_COOLDOWN)
        }
        assertTrue(creep.isDead)
        // Золото с крипа не даётся сразу: оно падает монетой рядом
        assertEquals(0, player.gold)
        assertEquals(CombatEntity.XP_REWARD, player.xp)
        assertEquals(1, player.level)

        // Подбираем упавшую монету
        val drops = mutableListOf(GoldDrop(creep.position, CombatEntity.GOLD_REWARD))
        player.position.set(creep.position.x, 0f, creep.position.z)
        assertEquals(CombatEntity.GOLD_REWARD, player.pickUpGold(drops))
        assertEquals(CombatEntity.GOLD_REWARD, player.gold)
        assertTrue(drops.isEmpty())
    }

    @Test
    fun `four kills raise the level, heal and grow max hp`() {
        val player = Player()
        // Все крипы в зоне одной атаки: каждый взмах бьёт всех четверых
        val creeps = List(4) { creep(1f, 0f) }
        repeat(4) {
            player.attack(creeps)
            player.updateRespawn(Player.ATTACK_COOLDOWN)
        }
        assertTrue(creeps.all { it.isDead })

        assertEquals(4 * CombatEntity.XP_REWARD, player.xp)
        assertEquals(2, player.level)
        assertEquals(Leveling.maxHp(2), player.maxHp)
        // Повышение уровня полностью лечит
        assertEquals(Leveling.maxHp(2), player.hp)
        // Золото лежит на земле, пока его не подберут
        assertEquals(0, player.gold)
        assertTrue(player.getLevelUpEffectProgress() > 0f)
    }

    @Test
    fun `attack damage grows with level`() {
        val player = Player().apply { level = 3 }
        val creep = creep(1f, 0f)
        player.attack(listOf(creep))
        assertEquals(80 - Leveling.attackDamage(3), creep.hp)
    }

    @Test
    fun `creep respawns with full hp twenty seconds after death`() {
        val player = Player()
        val creep = creep(1f, 0f)
        repeat(4) {
            player.attack(listOf(creep))
            player.updateRespawn(Player.ATTACK_COOLDOWN)
        }
        assertTrue(creep.isDead)

        // Чуть меньше срока — крип ещё мёртв
        repeat((CombatEntity.RESPAWN_TIME / 0.1f).toInt() - 1) { creep.update(0.1f) }
        assertTrue(creep.isDead)

        // Через RESPAWN_TIME секунд крип возрождается с полным здоровьем
        creep.update(0.1f)
        assertTrue(!creep.isDead)
        assertEquals(creep.maxHp, creep.hp)
    }

    @Test
    fun `level up effect fades over time`() {
        val player = Player()
        player.updateRespawn(Player.ATTACK_COOLDOWN)
        assertEquals(0f, player.getLevelUpEffectProgress(), 1e-6f)
    }

    @Test
    fun `level up queues one sound cue while loading a character stays silent`() {
        val player = Player()
        assertFalse(player.consumeLevelUpSound())
        player.gainXp(Leveling.xpForLevel(2))
        assertEquals(2, player.level)
        assertTrue(player.consumeLevelUpSound())
        assertFalse(player.consumeLevelUpSound())

        val loaded = Player()
        loaded.initializeLocal(PlayerSnapshot(1, 0f, 0f, 0f, 0f, level = 2, xp = Leveling.xpForLevel(2)))
        assertFalse(loaded.consumeLevelUpSound(), "logging in at an existing level must not celebrate")

        loaded.applyServerState(PlayerSnapshot(1, 0f, 0f, 0f, 0f, level = 3, xp = Leveling.xpForLevel(3)))
        assertTrue(loaded.consumeLevelUpSound())
        assertFalse(loaded.consumeLevelUpSound())
    }
}
