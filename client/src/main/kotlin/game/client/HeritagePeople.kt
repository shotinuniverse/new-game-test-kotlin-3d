package game.client

import game.shared.Outfit
import game.shared.Wardrobe
import game.shared.WearSlot
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL14.GL_GENERATE_MIPMAP
import javax.imageio.ImageIO
import kotlin.math.pow

/**
 * Blender-authored townsfolk / guard / wardrobe / weapon kit.
 * people.obj was exported from notes/visual/blender/heritage_people.blend. Every material name
 * carries its bone-local part, outfit and WearSlot, so the existing skeleton animation, wound
 * flush and dressing-room toggles keep working without any procedural geometry here.
 */
internal object HeritagePeople {
    private class Group(
        val part: String, val outfit: String, val slot: String, val label: String,
        val r: Float, val g: Float, val b: Float, val metal: Boolean,
    ) {
        var data = FloatArray(0); var used = 0; var list = 0; var flushList = 0
        val texture: String? = textureKeyFor(label)
        fun add(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float) {
            if (used + 8 > data.size) data = data.copyOf(maxOf(1024, data.size * 2, used + 8))
            data[used++] = x; data[used++] = y; data[used++] = z
            data[used++] = nx; data[used++] = ny; data[used++] = nz
            data[used++] = u; data[used++] = v
        }
    }
    private var prepared = false
    private val groups = ArrayList<Group>()
    private val byName = HashMap<String, Group>()
    private val lights = floatArrayOf(-0.38f, 0.72f, 0.58f)
    private val textures = HashMap<String, Int>()
    private var normalizedLight = false

    fun draw(part: String, wardrobe: Wardrobe, flush: Float = 0f) {
        prepare()
        val outfit = when (wardrobe.outfit) { Outfit.DAILY -> "daily"; Outfit.ARMOR -> "armor"; Outfit.STEALTH -> "stealth" }
        val t = flush.coerceIn(0f, 1f)
        glEnable(GL_TEXTURE_2D)
        glTexEnvi(GL_TEXTURE_ENV, GL_TEXTURE_ENV_MODE, GL_MODULATE)
        for (group in groups) {
            if (group.part != part || group.outfit != "all" && group.outfit != outfit) continue
            // The generic all-outfit torso/limb shell was only an old mannequin underlayer.
            // It poked through the tailored costumes as pale linen puffs at the shoulders;
            // each outfit now supplies its own complete body, sleeves, trousers and hands.
            // Keep only the universal head (sculpted face + short hair for every NPC).
            if (group.outfit == "all" && part != "head") continue
            if (group.slot != "none" && !wardrobe.wearing(WearSlot.valueOf(group.slot.uppercase()))) continue
            bind(group)
            glCallList(if (t > 0f) group.flushList else group.list)
        }
        glDisable(GL_TEXTURE_2D)
    }

    fun drawWeapon(kind: String) {
        prepare()
        glPushMatrix()
        // the taller body must not turn the arming sword into a two-handed greatsword
        glScalef(1f, 0.80f, 1f)
        val slot = if (kind == "pistol") "pistol" else "none"
        glEnable(GL_TEXTURE_2D)
        glTexEnvi(GL_TEXTURE_ENV, GL_TEXTURE_ENV_MODE, GL_MODULATE)
        for (group in groups) {
            if (group.part == "weapon" && group.slot == slot) { bind(group); glCallList(group.list) }
        }
        glDisable(GL_TEXTURE_2D)
        glPopMatrix()
    }

    /** Static prop/rig pieces without wardrobe filters: currently the guild door leaf. */
    fun drawSpecial(part: String) {
        prepare()
        glEnable(GL_TEXTURE_2D)
        glTexEnvi(GL_TEXTURE_ENV, GL_TEXTURE_ENV_MODE, GL_MODULATE)
        for (group in groups) if (group.part == part) { bind(group); glCallList(group.list) }
        glDisable(GL_TEXTURE_2D)
    }

    private fun bind(group: Group) {
        val tex = group.texture?.let { texture(it) } ?: 0
        if (tex != 0) glBindTexture(GL_TEXTURE_2D, tex)
    }

    private fun prepare() {
        if (prepared) return
        prepared = true
        parseMaterials(resource("/meshes/heritage/people.mtl").bufferedReader().use { it.readText() })
        val normals = ArrayList<FloatArray>(2000)
        val positions = ArrayList<FloatArray>(60_000)
        val coordinates = ArrayList<FloatArray>(60_000)
        var current: Group? = null
        resource("/meshes/heritage/people.obj").bufferedReader().use { reader ->
            while (true) {
                val raw = reader.readLine() ?: break
                if (raw.isEmpty() || raw[0] == '#') continue
                when {
                    raw.startsWith("v ") -> { val p = raw.split(' '); positions += floatArrayOf(p[1].toFloat(), p[2].toFloat(), p[3].toFloat()) }
                    raw.startsWith("vn ") -> { val p = raw.split(' '); normals += floatArrayOf(p[1].toFloat(), p[2].toFloat(), p[3].toFloat()) }
                    raw.startsWith("vt ") -> { val p = raw.split(' '); coordinates += floatArrayOf(p[1].toFloat(), p.getOrNull(2)?.toFloat() ?: 0f) }
                    raw.startsWith("usemtl ") -> current = byName[raw.substring(7).trim()]
                    raw.startsWith("f ") -> {
                        val group = current ?: continue
                        val c = raw.split(' ')
                        for (i in 1 until c.size) {
                            val refs = c[i].split('/')
                            val p = positions[refs[0].toInt() - 1]
                            val n = if (refs.size > 2 && refs[2].isNotEmpty()) normals[refs[2].toInt() - 1] else ZERO
                            val uv = if (refs.size > 1 && refs[1].isNotEmpty()) coordinates[refs[1].toInt() - 1] else ZERO2
                            group.add(p[0], p[1], p[2], n[0], n[1], n[2], uv[0], uv[1])
                        }
                    }
                }
            }
        }
        if (!normalizedLight) {
            val len = kotlin.math.sqrt(lights[0] * lights[0] + lights[1] * lights[1] + lights[2] * lights[2])
            for (i in 0..2) lights[i] /= len
            normalizedLight = true
        }
        for (group in groups) {
            if (group.used == 0) continue
            group.list = glGenLists(1)
            group.flushList = glGenLists(1)
            check(group.list != 0) { "Could not allocate people display list" }
            compileList(group, group.list, false)
            compileList(group, group.flushList, true)
            group.data = FloatArray(0)
        }
    }

    private fun compileList(group: Group, list: Int, flush: Boolean) {
        glNewList(list, GL_COMPILE)
        glBegin(GL_TRIANGLES)
        val d = group.data
        var i = 0
        while (i < group.used) {
            val nx = d[i + 3]; val ny = d[i + 4]; val nz = d[i + 5]
            val nl = nx * lights[0] + ny * lights[1] + nz * lights[2]
            val lambert = maxOf(0f, nl)
            val rim = kotlin.math.abs(nz) * 0.10f
            val spec = if (group.metal) 0.35f * maxOf(0f, nl).toDouble().pow(18.0).toFloat() else 0f
            val shade = (0.48f + 0.58f * lambert + rim + spec).coerceIn(0.35f, 1.3f)
            var r = (group.r * shade).coerceAtMost(1f)
            var g = (group.g * shade).coerceAtMost(1f)
            var b = (group.b * shade).coerceAtMost(1f)
            if (flush) {
                r = (r + (0.86f - r) * 0.88f).coerceAtMost(1f)
                g *= 0.30f
                b *= 0.28f
            }
            glColor3f(r, g, b)
            glTexCoord2f(d[i + 6], d[i + 7])
            glVertex3f(d[i], d[i + 1], d[i + 2])
            i += 8
        }
        glEnd()
        glEndList()
    }

    private fun parseMaterials(text: String) {
        var name: String? = null
        var r = 0.5f; var g = 0.5f; var b = 0.5f
        fun flush() {
            val n = name ?: return
            val tokens = n.removePrefix("P_").split("_", limit = 5)
            if (tokens.size < 5) return
            val metal = tokens[4].startsWith("steel") || tokens[4] in setOf("brass", "brass_dark", "gold", "iron")
            val grp = Group(tokens[1], tokens[2], tokens[3], tokens[4], linearToSrgb(r), linearToSrgb(g), linearToSrgb(b), metal)
            groups += grp; byName[n] = grp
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

    private fun linearToSrgb(v: Float): Float {
        val c = v.coerceIn(0f, 1f)
        return if (c <= 0.0031308f) c * 12.92f else 1.055f * c.toDouble().pow(1.0 / 2.4).toFloat() - 0.055f
    }

    private fun textureKeyFor(label: String): String? {
        val l = label.lowercase()
        return when {
            l in setOf("eye", "eye_white", "lip", "glow") -> null
            l.startsWith("skin") -> "skin"
            l.startsWith("hair") -> "leather"
            l.startsWith("linen") || l.startsWith("wool") || l.startsWith("cloth") ||
                l in setOf("hood", "mail") -> "cloth"
            l.startsWith("leather") || l in setOf("glove", "boot", "sole") -> "leather"
            l.startsWith("steel") || l in setOf("brass", "brass_dark", "gold", "iron") -> "metal"
            l.startsWith("wood") -> "wood"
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

    private fun resource(name: String) =
        checkNotNull(HeritagePeople::class.java.getResourceAsStream(name)) { "Missing people resource: $name" }

    fun dispose() {
        for (group in groups) {
            if (group.list != 0) glDeleteLists(group.list, 1)
            if (group.flushList != 0) glDeleteLists(group.flushList, 1)
        }
        for (tex in textures.values) glDeleteTextures(tex)
        textures.clear()
        groups.clear(); byName.clear(); prepared = false
    }

    private val ZERO = floatArrayOf(0f, 1f, 0f)
    private val ZERO2 = floatArrayOf(0f, 0f)
}
