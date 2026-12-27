package game.client

import game.shared.AdventureRules
import game.shared.AdventureState
import game.shared.CharacterProgress
import game.shared.CombatKind
import game.shared.CombatRules
import game.shared.CreepCamp
import game.shared.Durability
import game.shared.Flintlock
import game.shared.StealthRules
import game.shared.WoundRules
import game.shared.Wounds
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class OfflineSimulationTest {
    @Test
    fun `a concealed strike uses shared damage and stealth multiplier`() {
        val player = Player()
        val simulation = offline(player, 0.99f)
        val target = CombatEntity().apply {
            spawn(CreepCamp.Spawn(42, 0f, -1f))
            yaw = Math.PI.toFloat()
        }
        simulation.entities += target
        val base = CombatRules.meleeDamage(player.level, 0, 0, CombatKind.HIT)
        val expected = (base * StealthRules.backstabMultiplier(1, 0)).roundToInt()
        simulation.attack()
        assertEquals(expected, target.maxHp - target.hp)
    }

    @Test
    fun `shots and misfires both spend the chamber and wear the pistol`() {
        for (roll in listOf(0f, 0.99f)) {
            val simulation = offline(Player(), roll)
            simulation.firePistol(0f)
            assertEquals(!Flintlock.misfires(0, roll), simulation.projectiles().isNotEmpty())
            assertFalse(simulation.localLoaded)
            assertEquals(Durability.wear(Durability.MAX, Durability.PISTOL_SHOT_WEAR), simulation.offlinePistolDurability)
        }
    }

    @Test
    fun `damage causes the same wound as the shared rule`() {
        val player = Player()
        val simulation = offline(player, 0f)
        val taken = player.takeDamage(30)
        simulation.hurtOfflinePlayer(taken)
        assertEquals(WoundRules.consider(taken, Wounds.NONE, CharacterProgress.START, 0f, 0f, 0f, 0f, 0f), player.wounds)
    }

    @Test
    fun `merchant interaction advances the same quest as the server rule`() {
        val simulation = offline(Player(), 0.99f)
        val expected = AdventureState()
        AdventureRules.talkToMerchant(expected, CharacterProgress.START)
        simulation.talkToMerchant()
        assertEquals(expected.snapshot(), simulation.offlineAdventure.snapshot())
    }

    private fun offline(player: Player, roll: Float) =
        OfflineSimulation(player, StableHorses(), BattleFeedback(), { _, _ -> }, {}, { roll })
}
