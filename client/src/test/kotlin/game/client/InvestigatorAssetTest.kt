package game.client

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class InvestigatorAssetTest {
    @Test fun defaultInvestigatorHasGripAndAnimatedSkin() {
        val bytes = requireNotNull(javaClass.getResourceAsStream("/meshes/hero_investigator.glb"))
            .use { it.readBytes() }
        val asset = GlbAnimatedAsset.read(bytes)
        val joints = asset.parts.flatMap { it.skeleton.joints.toList() }.map { asset.nodes[it].name }.toSet()
        assertTrue(setOf("root", "head", "wrist", "leftWrist", "leftLeg", "rightLeg").all { it in joints })
        assertTrue(asset.animations.size >= 3)
        val walk = assertNotNull(asset.animations.find { it.name == "Walk study" })
        val rest = GlbPose.evaluate(asset.nodes, null, 0f)
        val pose = GlbPose.evaluate(asset.nodes, walk, .25f)
        var moved = false
        for (part in asset.parts) {
            val a = GlbSkinning.positions(part.mesh.positions, part.influences.joints,
                part.influences.weights, part.skeleton.jointMatrices(rest[part.node], rest))
            val b = GlbSkinning.positions(part.mesh.positions, part.influences.joints,
                part.influences.weights, part.skeleton.jointMatrices(pose[part.node], pose))
            assertTrue(b.all { it.isFinite() })
            if (a.indices.any { abs(a[it] - b[it]) > .001f }) moved = true
        }
        assertTrue(moved)
    }
}
