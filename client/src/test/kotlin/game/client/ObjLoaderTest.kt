package game.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ObjLoaderTest {
    @Test
    fun `quad faces with negative position indices are triangulated with texture coordinates`() {
        val source = """
            v 0 0 0
            v 1 0 0
            v 1 1 0
            v 0 1 0
            vt 0 0
            vt 1 0
            vt 1 1
            vt 0 1
            vn 0 0 1
            f -4/1/1 -3/2/1 -2/3/1 -1/4/1
        """.trimIndent()
        val result = ObjLoader.read(source.reader())
        assertEquals(2, result.size)
        assertEquals(1f, result[1].c.uv?.y)
        assertEquals(1f, result[0].a.normal?.z)
        assertFailsWith<IllegalArgumentException> { ObjLoader.read("f 0 1 2".reader()) }
    }

    @Test
    fun `all shipped models contain textured triangles`() {
        for (asset in ObjModels.Asset.entries) {
            val mesh = checkNotNull(javaClass.getResourceAsStream("/meshes/${asset.file}.obj"))
            val triangles = mesh.reader().use(ObjLoader::read)
            assertTrue(triangles.isNotEmpty(), asset.file)
            assertTrue(triangles.all { it.a.uv != null && it.b.uv != null && it.c.uv != null }, asset.file)
        }
    }
}
