package game.client

import org.joml.Vector2f
import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL15.*
import org.lwjgl.system.MemoryUtil
import java.io.Reader
import javax.imageio.ImageIO
import kotlin.math.abs

internal object ObjLoader {
    data class Vertex(val position: Vector3f, val uv: Vector2f?, val normal: Vector3f?)
    data class Triangle(val a: Vertex, val b: Vertex, val c: Vertex)

    fun read(source: Reader): List<Triangle> {
        val positions = mutableListOf<Vector3f>()
        val coordinates = mutableListOf<Vector2f>()
        val normals = mutableListOf<Vector3f>()
        val triangles = mutableListOf<Triangle>()
        source.buffered().useLines { lines ->
            lines.forEachIndexed { index, line ->
                val fields = line.substringBefore('#').trim().split(WHITESPACE)
                fun number(i: Int) = fields[i].toFloat().also { require(it.isFinite()) }
                try {
                    when (fields[0]) {
                        "v" -> positions += Vector3f(number(1), number(2), number(3))
                        "vt" -> coordinates += Vector2f(number(1), fields.getOrNull(2)?.let { number(2) } ?: 0f)
                        "vn" -> normals += Vector3f(number(1), number(2), number(3))
                        "f" -> {
                            val polygon = fields.drop(1).map { field ->
                                val refs = field.split('/')
                                Vertex(
                                    lookup(positions, refs[0]),
                                    refs.getOrNull(1)?.takeIf(String::isNotEmpty)?.let { lookup(coordinates, it) },
                                    refs.getOrNull(2)?.takeIf(String::isNotEmpty)?.let { lookup(normals, it) },
                                )
                            }
                            require(polygon.size >= 3)
                            for (i in 1 until polygon.lastIndex) {
                                triangles += Triangle(polygon[0], polygon[i], polygon[i + 1])
                            }
                        }
                    }
                } catch (failure: RuntimeException) {
                    throw IllegalArgumentException("Invalid OBJ record at line ${index + 1}: $line", failure)
                }
            }
        }
        return triangles
    }

    private fun <T> lookup(values: List<T>, raw: String): T {
        val index = raw.toInt()
        require(index != 0) { "OBJ indices are one-based" }
        return values[if (index > 0) index - 1 else values.size + index]
    }

    private val WHITESPACE = Regex("\\s+")
}

internal object ObjModels {
    enum class Asset(val file: String) {
        HEAD("head"), TORSO("torso"), ARM("arm"), LEG("leg"), SWORD("sword"), CREEP("creep"),
        UPPER_ARM("arm"), FOREARM("arm"),
        MERCHANT("merchant"), CHEST("chest-body"), CHEST_LID("chest-lid"), COIN("coin"),
    }

    private var texture = 0
    private var context: org.lwjgl.opengl.GLCapabilities? = null
    private data class Mesh(val buffer: Int, val count: Int)
    private val meshes = mutableMapOf<Asset, Mesh>()

    fun draw(asset: Asset) {
        val current = org.lwjgl.opengl.GL.getCapabilities()
        if (context !== current) {
            meshes.clear()
            texture = 0
            context = current
        }
        if (texture == 0) texture = loadTexture()
        val mesh = meshes.getOrPut(asset) { compile(asset) }
        glEnable(GL_TEXTURE_2D)
        glBindTexture(GL_TEXTURE_2D, texture)
        glPushClientAttrib(GL_CLIENT_VERTEX_ARRAY_BIT)
        val previous = glGetInteger(GL_ARRAY_BUFFER_BINDING)
        try {
            glBindBuffer(GL_ARRAY_BUFFER, mesh.buffer)
            glEnableClientState(GL_VERTEX_ARRAY)
            glEnableClientState(GL_TEXTURE_COORD_ARRAY)
            glEnableClientState(GL_COLOR_ARRAY)
            glEnableClientState(GL_NORMAL_ARRAY)
            glVertexPointer(3, GL_FLOAT, 44, 0L)
            glTexCoordPointer(2, GL_FLOAT, 44, 12L)
            glColorPointer(3, GL_FLOAT, 44, 20L)
            glNormalPointer(GL_FLOAT, 44, 32L)
            glDrawArrays(GL_TRIANGLES, 0, mesh.count)
        } finally {
            glPopClientAttrib()
            glBindBuffer(GL_ARRAY_BUFFER, previous)
        }
        glDisable(GL_TEXTURE_2D)
        glColor3f(1f, 1f, 1f)
    }

    fun dispose() {
        Weathering.dispose()
        AcademyCargo.dispose()
        if (context != null && context === org.lwjgl.opengl.GL.getCapabilities()) {
            meshes.values.forEach { glDeleteBuffers(it.buffer) }
            if (texture != 0) glDeleteTextures(texture)
        }
        meshes.clear()
        texture = 0
        context = null
    }

    private fun compile(asset: Asset): Mesh {
        val triangles = resource("${asset.file}.obj").reader(Charsets.UTF_8).use(ObjLoader::read)
        check(triangles.isNotEmpty()) { "Empty OBJ mesh: ${asset.file}" }
        val vertices = MemoryUtil.memAllocFloat(triangles.size * 3 * 11)
        val ab = Vector3f()
        val ac = Vector3f()
        fun append(vertex: ObjLoader.Vertex, face: Vector3f) {
            val normal = vertex.normal ?: face
            val shade = (0.62f + 0.34f * abs(normal.y) + 0.14f * abs(normal.z)).coerceAtMost(1f)
            vertices.put(vertex.position.x).put(vertex.position.y).put(vertex.position.z)
            vertices.put(vertex.uv?.x ?: 0f).put(vertex.uv?.y ?: 0f)
            vertices.put(shade).put(shade).put(shade)
            vertices.put(normal.x).put(normal.y).put(normal.z)
        }
        for ((a, b, c) in triangles) {
            // The old cap and visor are separate shells above the face.
            if (asset == Asset.HEAD && minOf(a.position.y,b.position.y,c.position.y) >= 0.127f) continue
            // The arm mesh has a complete edge loop at the elbow.
            if (asset == Asset.UPPER_ARM || asset == Asset.FOREARM) {
                val lower = minOf(a.position.y, b.position.y, c.position.y) < -0.155f
                if (lower != (asset == Asset.FOREARM)) continue
            }
            b.position.sub(a.position, ab)
            c.position.sub(a.position, ac)
            ab.cross(ac)
            if (ab.lengthSquared() < 1e-10f) continue
            ab.normalize()
            append(a, ab)
            append(b, ab)
            append(c, ab)
        }
        vertices.flip()
        val count = vertices.remaining() / 11
        val previous = glGetInteger(GL_ARRAY_BUFFER_BINDING)
        val buffer = glGenBuffers()
        try {
            check(buffer != 0) { "Could not allocate OBJ vertex buffer" }
            glBindBuffer(GL_ARRAY_BUFFER, buffer)
            glBufferData(GL_ARRAY_BUFFER, vertices, GL_STATIC_DRAW)
        } catch (failure: Throwable) {
            if (buffer != 0) glDeleteBuffers(buffer)
            throw failure
        } finally {
            glBindBuffer(GL_ARRAY_BUFFER, previous)
            MemoryUtil.memFree(vertices)
        }
        return Mesh(buffer, count)
    }

    private fun loadTexture(): Int {
        val image = resource("materials.png").use { checkNotNull(ImageIO.read(it)) }
        val pixels = MemoryUtil.memAlloc(image.width * image.height * 4)
        try {
            for (y in image.height - 1 downTo 0) for (x in 0 until image.width) {
                val argb = image.getRGB(x, y)
                pixels.put((argb shr 16).toByte()).put((argb shr 8).toByte()).put(argb.toByte()).put((argb ushr 24).toByte())
            }
            pixels.flip()
            val id = glGenTextures()
            glBindTexture(GL_TEXTURE_2D, id)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, image.width, image.height, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
            return id
        } finally {
            MemoryUtil.memFree(pixels)
        }
    }

    private fun resource(name: String) =
        checkNotNull(ObjModels::class.java.getResourceAsStream("/meshes/$name")) { "Missing mesh resource: $name" }
}
