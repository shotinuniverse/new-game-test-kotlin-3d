package game.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WeaponGlbResourceTest {
    @Test
    fun `optimized client weapon glbs parse and keep model meshes materials and blade axis`() {
        val cases = listOf(
            "/meshes/weapons/h2.glb" to 6,
            "/meshes/weapons/t1.glb" to 4,
            "/meshes/weapons/k3.glb" to 5,
        )
        for ((resource, expectedMeshes) in cases) {
            val bytes = checkNotNull(javaClass.getResourceAsStream(resource)) { resource }.use { it.readBytes() }
            val meshes = GlbLoader.readScene(bytes)
            assertEquals(expectedMeshes, meshes.size, resource)
            assertTrue(meshes.all { m -> m.material != null && m.normals != null && m.texCoords != null })
            var maxY = Float.NEGATIVE_INFINITY
            for (m in meshes) {
                var i = 1
                while (i < m.positions.size) {
                    if (m.positions[i] > maxY) maxY = m.positions[i]
                    i += 3
                }
            }
            assertTrue(maxY > 0.24f && maxY < 0.32f, "$resource maxY=$maxY")
            assertTrue(meshes.first().material!!.baseColorImage != null, "base color texture present for $resource")
        }
    }
}
