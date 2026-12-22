package game.client

import game.shared.CombatEvent
import game.shared.CombatKind
import game.shared.Weapon
import org.joml.Vector3f
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class FlintlockMisfireTest {
    private fun energy(pcm: ByteArray): Double {
        var sum = 0.0
        for (i in 0 until pcm.size step 2) {
            val sample = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xff)).toShort().toInt()
            sum += sample.toDouble() * sample
        }
        return sum
    }

    @Test
    fun `misfire sound is a short click and hiss instead of a powder report`() {
        val shot = FlintlockSound.pcm(1f)
        val misfire = FlintlockSound.misfirePcm(1f)
        assertTrue(misfire.size < shot.size)
        assertTrue(energy(misfire) > 0.0)
        assertTrue(energy(misfire) < energy(shot) * 0.5, "A misfire must not be as loud as a shot")
        assertTrue(shot.indices.take(4000).any { shot[it] != misfire[it] }, "Waveforms must be distinguishable")
        assertTrue(FlintlockSound.misfirePcm(0f).all { it == 0.toByte() }, "Zero gain must be silent")
    }

    @Test
    fun `misfire pose differs from shot recoil and returns to rest`() {
        val hero = Player()
        hero.equip(Weapon.PISTOL)
        hero.updateAnimations(1f)
        assertTrue(hero.weaponReady)

        hero.misfireAnimation()
        assertEquals(0f, hero.misfirePose())
        hero.updateAnimations(Player.MISFIRE_ANIMATION_SECONDS / 2f)
        val peak = hero.misfirePose()
        assertTrue(peak > 0.99f)

        fun pose(recoil: Float, misfire: Float): SkeletalModel {
            val model = SkeletalModel()
            SkeletalAnimator.animate(model, SkeletalAnimator.State.IDLE, 0f, 0f)
            SkeletalAnimator.readyWeapon(model, Weapon.PISTOL, 1f, reload = false, recoil = recoil, misfire = misfire)
            return model
        }

        val normal = pose(0f, 0f)
        val shot = pose(1f, 0f)
        val misfire = pose(0f, peak)
        assertNotEquals(normal.rightArm.animRot.x, misfire.rightArm.animRot.x)
        assertNotEquals(shot.rightArm.animRot.x, misfire.rightArm.animRot.x)
        assertNotEquals(normal.wrist.animRot.x, misfire.wrist.animRot.x)
        assertTrue(misfire.rightArm.animRot.x > normal.rightArm.animRot.x, "The barrel should dip on a misfire")
        assertTrue(shot.rightArm.animRot.x < normal.rightArm.animRot.x, "A shot should kick upward")

        hero.updateAnimations(1f)
        assertEquals(0f, hero.misfirePose())
        hero.shotAnimation()
        assertEquals(0f, hero.misfirePose())
    }

    @Test
    fun `misfire event produces no powder cloud or haze`() {
        val feedback = BattleFeedback()
        feedback.record(CombatEvent(1, CombatKind.MISFIRE, 0, -2f, 1.13f, -7f))
        feedback.update(0.12f)
        assertTrue(feedback.orderedSmoke(Vector3f(0f, 1.7f, -5f)).isEmpty())
        assertEquals(0f, feedback.obscuration(Vector3f(-1.8f, 1.4f, -6.7f)))
        feedback.dispose()
    }
}
