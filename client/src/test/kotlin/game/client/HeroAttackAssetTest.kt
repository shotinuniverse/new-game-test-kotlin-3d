package game.client

import game.shared.WorldRules
import org.joml.Vector3f
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HeroAttackAssetTest {
    @Test fun attacksFollowComboAndPreserveGait() {
        val bytes = requireNotNull(javaClass.getResourceAsStream("/meshes/hero-nobleman-underwear-preview.glb"))
            .use { it.readBytes() }
        val asset = GlbAnimatedAsset.read(bytes)
        fun index(name: String) = asset.nodes.indexOfFirst { it.name == name }.also { require(it >= 0) }
        val walk = asset.animations.single { it.name == "Walk" }
        val base = GlbPose.evaluate(asset.nodes, walk, .13f)
        val clips = mapOf(
            "K3" to listOf("K3_High", "K3_Abdomen", "K3_Slice"),
            "H2" to listOf("H2_High", "H2_Abdomen", "H2_High"),
            "T1" to List(3) { "T1_Chop" }
        )
        assertNull(SkeletalModel.attackClip("Sword", 1))
        assertTrue(SkeletalModel.shortGrip("H2"))
        assertTrue(SkeletalModel.shortGrip("K3"))
        assertEquals(false, SkeletalModel.shortGrip("T1"))
        assertEquals("Ready_Short", SkeletalModel.carryClip("H2"))
        for ((key, names) in clips) names.forEachIndexed { stage, name ->
            assertEquals(name, SkeletalModel.attackClip(key, stage + 1))
            val clip = asset.animations.single { it.name == name }
            assertEquals(WorldRules.ATTACK_COOLDOWN, clip.channels.maxOf { it.times.last() }, .0001f)
            val hit = GlbPose.evaluateLayered(asset.nodes, walk, .13f, upper = clip, upperTime = WorldRules.SWORD_CONTACT_SECONDS)
            for (bone in listOf("leftFoot", "rightFoot")) assertEquals(base[index(bone)], hit[index(bone)])
            fun point(bone: String) = hit[index(bone)].getTranslation(Vector3f())
            assertTrue(point("wrist").distance(base[index("wrist")].getTranslation(Vector3f())) > .1f)
            if (name.endsWith("_High")) {
                val upper = point("elbow").sub(point("rightArm")).normalize()
                val lower = point("wrist").sub(point("elbow")).normalize()
                assertTrue(upper.dot(lower) > .995f)
            }
            assertTrue(clip.channels.any { it.node == index("ForearmBase_R") })
        }
    }
}
