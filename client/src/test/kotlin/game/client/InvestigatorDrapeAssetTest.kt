package game.client

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

class InvestigatorDrapeAssetTest {
    @Test fun skinnedStudyLoadsAndMoves() {
        val bytes = requireNotNull(javaClass.getResourceAsStream("/meshes/hero_drape.glb")).use { it.readBytes() }
        val asset = GlbAnimatedAsset.read(bytes)
        assertTrue(asset.animations.size >= 3)
        assertTrue(asset.parts.isNotEmpty())
        val rest = GlbPose.evaluate(asset.nodes, null, 0f)
        val pose = GlbPose.evaluate(asset.nodes, asset.animations[1], .25f)
        var moved = false
        for (part in asset.parts) {
            val bind = part.skeleton.jointMatrices(rest[part.node], rest)
            val animated = part.skeleton.jointMatrices(pose[part.node], pose)
            val source = GlbSkinning.positions(part.mesh.positions, part.influences.joints, part.influences.weights, bind)
            val result = GlbSkinning.positions(part.mesh.positions, part.influences.joints, part.influences.weights, animated)
            assertTrue(result.all { it.isFinite() })
            if (source.indices.any { abs(source[it] - result[it]) > .001f }) moved = true
        }
        assertTrue(moved, "The exported walk must deform the mesh")
    }
}
