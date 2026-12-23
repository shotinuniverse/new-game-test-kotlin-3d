package game.client

import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL14.GL_GENERATE_MIPMAP
import org.lwjgl.BufferUtils
import javax.imageio.ImageIO
import kotlin.math.pow

/**
 * The high street's houses were authored in Blender (`notes/visual/blender/heritage_town.blend`)
 * and exported to `meshes/heritage/town.obj`. This class turns the exported groups into display
 * lists: lit stone and plaster first, then the unlit window glass and lantern panes which feed
 * the bloom pass. Geometry is never built in Kotlin.
 */
internal object HeritageTown {
    private class Material(val name: String, val r: Float, val g: Float, val b: Float, val glow: Boolean, val texture: String?) {
        val luminance = 0.2126f * r + 0.7152f * g + 0.0722f * b
    }
    private class Group(val material: Material, var list: Int = 0, var floats: FloatArray = FloatArray(0), var used: Int = 0) {
        fun add(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float) {
            if (used + 8 > floats.size) floats = floats.copyOf(maxOf(1024, floats.size * 2, used + 8))
            floats[used++] = x; floats[used++] = y; floats[used++] = z
            floats[used++] = nx; floats[used++] = ny; floats[used++] = nz
            floats[used++] = u; floats[used++] = v
        }
    }

    private var prepared = false
    private var lit: List<Group> = emptyList()
    private var glow: List<Group> = emptyList()
    private val groups = LinkedHashMap<String, Group>()
    private val materials = LinkedHashMap<String, Material>()
    private val textures = HashMap<String, Int>()

    fun draw() {
        prepare()
        glEnable(GL_TEXTURE_2D)
        glTexEnvi(GL_TEXTURE_ENV, GL_TEXTURE_ENV_MODE, GL_MODULATE)
        for (group in lit) {
            val m = group.material
            val tex = m.texture?.let { texture(it) } ?: 0
            if (tex != 0) glBindTexture(GL_TEXTURE_2D, tex)
            glColor3f(m.r, m.g, m.b)
            glCallList(group.list)
        }
        glDisable(GL_TEXTURE_2D)
        // Emissive glaze is drawn without scene lights or depth fog so distant panes stay alive.
        glPushAttrib(GL_ENABLE_BIT or GL_CURRENT_BIT or GL_FOG_BIT or GL_LIGHTING_BIT)
        glDisable(GL_LIGHTING)
        glDisable(GL_FOG)
        glDisable(GL_TEXTURE_2D)
        glEnable(GL_BLEND)
        glBlendFunc(GL_ONE, GL_ONE)
        glDepthMask(false)
        val pulse = 0.94f + 0.06f * kotlin.math.sin((System.nanoTime() / 1_000_000_000.0).toFloat() * 1.7f)
        for (group in glow) {
            val m = group.material
            val candle = m.name.contains("glow_candle")
            val gain = if (candle) 0.86f else 0.68f + 0.16f * m.luminance
            // Brass lantern panes keep their amber even when the additive pass meets the halo.
            val gr = if (candle) 0.98f else 1f
            val gg = if (candle) 0.80f else 1f
            val gb = if (candle) 0.55f else 1f
            glColor3f(m.r * gain * pulse * gr, m.g * gain * pulse * gg, m.b * gain * pulse * gb)
            glCallList(group.list)
        }
        glDepthMask(true)
        glPopAttrib()
    }

    private fun prepare() {
        if (prepared) return
        prepared = true
        parseMaterials(resource("/meshes/heritage/town.mtl").reader(Charsets.UTF_8).readText())
        parseObj(resource("/meshes/heritage/town.obj").bufferedReader(Charsets.UTF_8))
        for (group in groups.values) {
            if (group.used == 0) continue
            group.list = glGenLists(1)
            check(group.list != 0) { "Could not allocate heritage display list" }
            glNewList(group.list, GL_COMPILE)
            glBegin(GL_TRIANGLES)
            var i = 0
            val data = group.floats
            while (i < group.used) {
                glNormal3f(data[i + 3], data[i + 4], data[i + 5])
                glTexCoord2f(data[i + 6], data[i + 7])
                glVertex3f(data[i], data[i + 1], data[i + 2])
                i += 8
            }
            glEnd()
            glEndList()
            if (group.material.glow) glow += group else lit += group
        }
        lit = lit.sortedBy { it.material.name }
        glow = glow.sortedBy { it.material.name }
        groups.clear()
    }

    private fun parseMaterials(text: String) {
        var name: String? = null
        var r = 0.5f; var g = 0.5f; var b = 0.5f
        fun flush() {
            val n = name ?: return
            materials[n] = Material(n, linearToSrgb(r), linearToSrgb(g), linearToSrgb(b), n.contains("glow_"), textureKey(n))
        }
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val f = line.split(Regex("\\s+"))
            when (f[0]) {
                "newmtl" -> { flush(); name = f.getOrNull(1); r = 0.5f; g = 0.5f; b = 0.5f }
                "Kd" -> { r = f[1].toFloat(); g = f[2].toFloat(); b = f[3].toFloat() }
            }
        }
        flush()
    }

    private fun parseObj(reader: java.io.BufferedReader) {
        val positions = ArrayList<FloatArray>(160_000)
        val normals = ArrayList<FloatArray>(2_000)
        val coordinates = ArrayList<FloatArray>(160_000)
        var current: Group? = null
        while (true) {
            val raw = reader.readLine() ?: break
            if (raw.isEmpty() || raw[0] == '#') continue
            when {
                raw.startsWith("v ") -> {
                    val p = raw.split(' ')
                    positions += floatArrayOf(p[1].toFloat(), p[2].toFloat(), p[3].toFloat())
                }
                raw.startsWith("vn ") -> {
                    val p = raw.split(' ')
                    normals += floatArrayOf(p[1].toFloat(), p[2].toFloat(), p[3].toFloat())
                }
                raw.startsWith("vt ") -> {
                    val p = raw.split(' ')
                    coordinates += floatArrayOf(p[1].toFloat(), p.getOrNull(2)?.toFloat() ?: 0f)
                }
                raw.startsWith("usemtl ") -> {
                    val name = raw.substring(7).trim()
                    current = groups.getOrPut(name) { Group(materials[name] ?: Material(name, 0.5f, 0.5f, 0.5f, false, null)) }
                }
                raw.startsWith("f ") -> {
                    val group = current ?: continue
                    val corners = raw.split(' ')
                    fun cornerAt(index: Int) {
                        val token = corners[index]
                        val parts = token.split('/')
                        val p = positions[parts[0].toInt() - 1]
                        val n = if (parts.size > 2 && parts[2].isNotEmpty()) normals[parts[2].toInt() - 1] else ZERO
                        val uv = if (parts.size > 1 && parts[1].isNotEmpty()) coordinates[parts[1].toInt() - 1] else ZERO2
                        group.add(p[0], p[1], p[2], n[0], n[1], n[2], uv[0], uv[1])
                    }
                    for (i in 2 until corners.size - 1) {
                        cornerAt(1); cornerAt(i); cornerAt(i + 1)
                    }
                }
            }
        }
    }

    private fun corner(token: String, field: Int): Int {
        val parts = token.split('/')
        return parts[field].toInt()
    }

    private fun lookupNormal(normals: List<FloatArray>, token: String): FloatArray {
        val parts = token.split('/')
        if (parts.size < 3 || parts[2].isEmpty()) return ZERO
        return normals[parts[2].toInt() - 1]
    }
    private val ZERO = floatArrayOf(0f, 1f, 0f)
    private val ZERO2 = floatArrayOf(0f, 0f)

    private fun textureKey(material: String): String? {
        val n = material.lowercase()
        if (n.contains("glow_")) return null
        return when {
            "plaster" in n -> "plaster"
            "stone" in n -> "stone"
            "slate" in n || "roof" in n -> "slate"
            "copper" in n -> "metal"
            "wood" in n -> "wood"
            "brass" in n || "iron" in n || "steel" in n || "gold" in n -> "metal"
            "glass" in n -> "slate"
            else -> null
        }
    }

    private fun texture(key: String): Int {
        textures[key]?.let { return it }
        val image = resource("/meshes/heritage/tex_$key.png").use { ImageIO.read(it) }
        val pixels = BufferUtils.createByteBuffer(image.width * image.height * 4)
        for (y in image.height - 1 downTo 0) for (x in 0 until image.width) {
            val rgb = image.getRGB(x, y)
            pixels.put((rgb shr 16).toByte()).put((rgb shr 8).toByte()).put(rgb.toByte()).put(255.toByte())
        }
        pixels.flip()
        val id = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, id)
        glTexParameteri(GL_TEXTURE_2D, GL_GENERATE_MIPMAP, GL_TRUE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, image.width, image.height, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
        textures[key] = id
        return id
    }

    private fun linearToSrgb(v: Float): Float {
        val c = v.coerceIn(0f, 1f)
        return if (c <= 0.0031308f) c * 12.92f else 1.055f * c.toDouble().pow(1.0 / 2.4).toFloat() - 0.055f
    }

    private fun resource(name: String) =
        checkNotNull(HeritageTown::class.java.getResourceAsStream(name)) { "Missing heritage resource: $name" }

    fun dispose() {
        for (group in lit + glow) if (group.list != 0) glDeleteLists(group.list, 1)
        for (texture in textures.values) glDeleteTextures(texture)
        textures.clear()
        lit = emptyList(); glow = emptyList(); groups.clear(); prepared = false
    }
}
