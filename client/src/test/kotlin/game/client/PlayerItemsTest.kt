package game.client

import game.shared.Leveling
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Предметы и их бонусы: броня гасит урон, меч усиливает удары, зелье лечит,
 * кольцо добавляет всего понемногу. Потеря предмета убирает бонус.
 */
class PlayerItemsTest {
    private fun creep(x: Float, z: Float) = CombatEntity().apply {
        position.set(x, 0f, z)
        hp = 80
        maxHp = 80
    }

    @Test
    fun `armor blunts creep damage but never below one`() {
        val player = Player()
        player.applyBonuses(defense = 5, damage = 0, hp = 0)

        assertEquals(5, player.takeDamage(10))
        assertEquals(95, player.hp)
        // Удар лишь чуть сильнее защиты гасится почти целиком, но не до нуля
        assertEquals(1, player.takeDamage(6))
        assertEquals(94, player.hp)
    }

    @Test
    fun `sword adds damage to every attack`() {
        val player = Player()
        val creep = creep(1f, 0f)

        player.applyBonuses(defense = 0, damage = 10, hp = 0)
        val hits = player.attack(listOf(creep))
        assertEquals(Leveling.attackDamage(1) + 10, hits.single().second)
        assertEquals(80 - Leveling.attackDamage(1) - 10, creep.hp)
    }

    @Test
    fun `potion heals but not above the max`() {
        val player = Player().apply { hp = 30 }

        assertEquals(50, player.heal(50))
        assertEquals(80, player.hp)
        // Остаток — до максимума
        assertEquals(20, player.heal(50))
        assertEquals(100, player.hp)
        assertEquals(0, player.heal(50))
    }

    @Test
    fun `ring adds a bit of everything`() {
        val player = Player().apply { hp = 80 }

        player.applyBonuses(defense = 2, damage = 3, hp = 20)

        assertEquals(2, player.defense)
        assertEquals(3, player.damageBonus)
        assertEquals(20, player.hpBonus)
        assertEquals(Leveling.maxHp(1) + 20, player.maxHp)
        // Прибавка здоровья от предмета подлечивает
        assertEquals(100, player.hp)
    }

    @Test
    fun `losing the item removes its bonus and clamps hp`() {
        val player = Player().apply { hp = 100 }
        player.applyBonuses(defense = 2, damage = 3, hp = 20)
        assertEquals(120, player.maxHp)

        // Кольцо продали: максимум снова 100, здоровье не выше него
        player.applyBonuses(defense = 0, damage = 0, hp = 0)

        assertEquals(Leveling.maxHp(1), player.maxHp)
        assertEquals(100, player.hp)
        assertTrue(player.takeDamage(10) == 10)
    }
}
