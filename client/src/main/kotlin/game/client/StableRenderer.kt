package game.client

import game.client.SceneGeometry.box
import game.shared.Stable
import org.lwjgl.opengl.GL11.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Северная конюшня: тесовый сарай с сеновалом, загоны, стога и упряжь. */
internal object StableRenderer {
    // Чертёж двора до поворота: сарай стоит на севере и смотрит входом на юг.
    private const val BARN_X = 12.6f
    private const val BARN_Z = 12f
    private const val BARN_WIDTH = 8.2f
    private const val BARN_DEPTH = 4.6f
    private const val EAVES = 3.35f
    private const val RIDGE = 5.35f
    private const val DOOR_LEFT = 10.75f
    private const val DOOR_RIGHT = 14.45f

    fun draw(time: Float) {
        // Поворачиваем весь двор на -90°: ворота и вывеска теперь смотрят на запад, к дороге.
        glPushMatrix()
        glTranslatef(Stable.CENTER_X, 0f, Stable.CENTER_Z)
        glRotatef(-90f, 0f, 1f, 0f)
        glTranslatef(-Stable.CENTER_X, 0f, -Stable.CENTER_Z)
        glPushAttrib(GL_ENABLE_BIT or GL_CURRENT_BIT or GL_COLOR_BUFFER_BIT or GL_LINE_BIT or GL_DEPTH_BUFFER_BIT)
        glDisable(GL_TEXTURE_2D)
        glDisable(GL_ALPHA_TEST)
        glDisable(GL_LIGHTING)
        glDisable(GL_CULL_FACE)
        drawYardDressing()
        Materials.use(Materials.Kind.WOOD)
        drawBarn(time)
        drawFences()
        Materials.use(Materials.Kind.CLOTH)
        drawHaystacks()
        Materials.end()
        drawProps(time)
        drawCart()
        drawHitchingRail()
        glPopAttrib()
        drawBarnLabel()
        glPopMatrix()

        // Столб с указателем стоит уже в мировых координатах, у самой дороги.
        glPushAttrib(GL_ENABLE_BIT or GL_CURRENT_BIT or GL_COLOR_BUFFER_BIT or GL_LINE_BIT or GL_DEPTH_BUFFER_BIT)
        glDisable(GL_TEXTURE_2D)
        glDisable(GL_ALPHA_TEST)
        glDisable(GL_LIGHTING)
        drawSignpost()
        glPopAttrib()
        drawSignLabel()
    }

    private fun drawYardDressing() {
        // Утоптанные соломинки и следы копыт у калиток и кормушек.
        val straw = listOf(
            Triple(7.0f, 19.8f, 0.55f), Triple(8.4f, 19.2f, -0.3f), Triple(9.5f, 17.2f, 0.8f),
            Triple(13.4f, 16.4f, 0.3f), Triple(15.2f, 19.1f, -0.6f), Triple(16.0f, 16.7f, 0.15f),
            Triple(13.1f, 14.8f, 0.7f), Triple(11.7f, 16.8f, -0.4f), Triple(11.3f, 21.4f, 0.2f),
            Triple(6.5f, 12.4f, 0.65f), Triple(7.4f, 12.6f, -0.5f), Triple(8.0f, 13.9f, 0.3f),
            Triple(9.7f, 14.85f, 0.05f), Triple(11.4f, 14.82f, -0.3f), Triple(14.9f, 14.74f, 0.6f),
            Triple(10.2f, 13.4f, 0.4f), Triple(7.1f, 17.4f, 0.9f), Triple(14.3f, 19.6f, -0.25f),
        )
        for ((x, z, angle) in straw) {
            glPushMatrix()
            glTranslatef(x, 0.035f, z)
            glRotatef(angle * 57.3f, 0f, 1f, 0f)
            box(0f, 0f, 0f, 0.34f, 0.028f, 0.045f, 0xB89A57)
            glPopMatrix()
        }
        // Две вязанки хвороста у стены конюшни.
        for (i in 0..3) {
            glPushMatrix()
            glTranslatef(16.7f, 0.12f + i * 0.09f, 14.92f)
            glRotatef(88f, 0f, 0f, 1f)
            glRotatef((i - 1.5f) * 4f, 0f, 1f, 0f)
            box(0f, 0f, 0f, 0.055f, 0.035f, 0.95f, if (i % 2 == 0) 0x4A3424 else 0x5D4330)
            glPopMatrix()
        }
    }

    private fun drawBarn(time: Float) {
        val x = BARN_X
        val z = BARN_Z
        val w = BARN_WIDTH
        val d = BARN_DEPTH
        // Каменный цоколь и пол.
        Materials.use(Materials.Kind.STONE)
        box(x, 0f, 9.96f, w + 0.16f, 0.34f, 0.22f, 0x59554F)
        for (i in 0..4) {
            val bx = x - 3.8f + i * 1.9f
            box(bx, 0.02f, 14.34f, 1.0f, 0.30f, 0.10f, if (i % 2 == 0) 0x625C54 else 0x514C46)
        }
        Materials.use(Materials.Kind.WOOD)
        box(x, 0.015f, z + 0.05f, w - 0.55f, 0.03f, d - 0.45f, 0x40312A)
        box(x, 0.05f, z + 0.35f, 2.9f, 0.025f, 3.4f, 0x7B623B)
        for (i in 0..5) box(x - 1.2f + (i % 3) * 1.15f, 0.075f, z - 0.5f + (i / 3) * 1.8f,
            0.55f, 0.015f, 0.6f, if (i % 2 == 0) 0x8C7043 else 0x735B38)

        // Стены: доски чередуются по тону, углы держат тёмные стойки.
        box(x, 0.32f, 9.94f, w, 3.03f, 0.26f, 0x5A4233)
        box(8.73f, 0.32f, z, 0.26f, 3.03f, d - 0.1f, 0x5E4535)
        box(16.47f, 0.32f, z, 0.26f, 3.03f, d - 0.1f, 0x593F31)
        val leftW = DOOR_LEFT - 8.5f
        val rightW = 16.7f - DOOR_RIGHT
        box((8.5f + DOOR_LEFT) / 2f, 0.32f, 14.13f, leftW, 3.03f, 0.28f, 0x5F4535)
        box((DOOR_RIGHT + 16.7f) / 2f, 0.32f, 14.13f, rightW, 3.03f, 0.28f, 0x5B4132)
        drawFrontage()
        // Горизонтальный тёс и пятна сырости у земли.
        for (y in listOf(0.72f, 1.48f, 2.24f)) {
            box(x, y, 9.79f, w + 0.06f, 0.08f, 0.045f, 0x392A22)
            for (side in listOf(-1f, 1f)) {
                val wx = if (side < 0f) 8.58f else 16.62f
                box(wx, y, z, 0.045f, 0.08f, d, 0x382820)
                box(wx, y, 14.0f, 0.045f, 0.08f, 0.24f, 0x382820)
            }
        }
        for (side in listOf(-1f, 1f)) {
            box(x + side * (w / 2f - 0.05f), 0.30f, 14.23f, 0.22f, 3.1f, 0.22f, 0x34261F)
            box(x + side * (w / 2f - 0.05f), 0.30f, 9.92f, 0.22f, 3.1f, 0.22f, 0x31231D)
        }
        box(8.62f, 0.3f, 14.25f, 0.25f, 3.12f, 0.25f, 0x30221C)
        box(DOOR_LEFT, 0.3f, 14.25f, 0.23f, 3.12f, 0.25f, 0x33241D)
        box(DOOR_RIGHT, 0.3f, 14.25f, 0.23f, 3.12f, 0.25f, 0x33241D)
        box(16.58f, 0.3f, 14.25f, 0.25f, 3.12f, 0.25f, 0x30221C)
        box(x, 2.98f, 14.25f, w + 0.05f, 0.28f, 0.31f, 0x30221C)
        box(x, 2.68f, 14.30f, 3.92f, 0.11f, 0.15f, 0x4D3526)

        // Тёмные дверцы денников с решётками, сложенные у стен.
        for (side in listOf(-1f, 1f)) {
            val dx = 10.65f + side * 1.36f
            box(dx, 0.34f, 11.0f, 1.55f, 1.58f, 0.12f, if (side < 0f) 0x3C2B21 else 0x493326)
            if (side > 0f) box(dx, 0.34f, 11.0f, 0.16f, 1.6f, 0.17f, 0x2C201B)
            for (i in 0..2) box(dx - 0.5f + i * 0.5f, 0.66f, 10.92f, 0.05f, 1.03f, 0.07f, 0x241A17)
            box(dx, 0.64f, 10.91f, 1.58f, 0.075f, 0.08f, 0x7D6144)
        }
        // Внутри: деревянные перегородки, сено и ведро.
        for (side in listOf(-1f, 1f)) {
            val px = if (side < 0f) 10.64f else 14.56f
            box(px, 0.05f, 11.03f, 0.16f, 0.85f, 1.9f, 0x4B3426)
            box(px, 0.86f, 11.03f, 0.21f, 0.13f, 2.0f, 0x7B5F42)
            val stallX = if (side < 0f) 9.62f else 15.58f
            box(stallX, 0.05f, 10.62f, 1.1f, 0.25f, 1.0f, 0x9B7C43)
            box(stallX + 0.12f, 0.3f, 10.7f, 0.8f, 0.16f, 0.72f, 0xB18F4D)
        }
        box(9.25f, 0.05f, 13.15f, 0.34f, 0.42f, 0.34f, 0x5A5A55)
        box(9.25f, 0.46f, 13.15f, 0.38f, 0.045f, 0.38f, 0x77736A)
        box(15.95f, 0.05f, 13.2f, 0.55f, 0.38f, 0.42f, 0x755C34)
        box(15.95f, 0.4f, 13.2f, 0.57f, 0.035f, 0.44f, 0xB1904C)

        // Фронтон над воротами.
        glColor3f(0.25f, 0.18f, 0.14f)
        glBegin(GL_TRIANGLES)
        for (side in listOf(-1f, 1f)) {
            glColor3f(if (side < 0f) 0.33f else 0.28f, 0.25f, 0.20f)
            glVertex3f(x + side * (w / 2f), EAVES, 14.24f)
            glVertex3f(x, EAVES, 14.24f)
            glVertex3f(x, RIDGE - 0.05f, 14.24f)
        }
        glEnd()
        // Люк сеновала, балка и блок.
        box(x, 3.54f, 13.88f, 1.28f, 1.08f, 0.20f, 0x2D211B)
        box(x, 3.52f, 13.95f, 1.42f, 0.09f, 0.16f, 0x8A6E4A)
        box(x, 3.48f, 13.95f, 0.09f, 1.16f, 0.16f, 0x8A6E4A)
        box(x, 4.61f, 13.95f, 1.42f, 0.09f, 0.16f, 0x8A6E4A)
        box(x, 4.98f, 14.48f, 0.12f, 0.12f, 1.3f, 0x34261F)
        box(x, 4.82f, 15.02f, 0.06f, 0.2f, 0.06f, 0x3B352E)
        box(x, 4.70f, 15.02f, 0.17f, 0.11f, 0.07f, 0x716C5B)

        drawRoof()

        // Тёплый фонарь над входом и пара подвешенных вожжей.
        glPushMatrix()
        try {
            glTranslatef(x, 3.01f, 13.75f)
            GlbModels.drawAnimated("/meshes/stable-lamp.glb", time)
        } finally {
            glPopMatrix()
        }

        // Вывеска над воротами.
        box(x, 3.27f, 14.38f, 3.15f, 0.60f, 0.13f, 0x3B2A21)
        box(x, 3.30f, 14.455f, 2.92f, 0.055f, 0.035f, 0xB99457)
        box(x, 3.79f, 14.455f, 2.92f, 0.055f, 0.035f, 0xB99457)
        for (side in listOf(-1f, 1f)) box(x + side * 1.50f, 3.30f, 14.455f, 0.055f, 0.54f, 0.035f, 0xB99457)
    }

    private fun drawFrontage() {
        // Overlapping planks, recessed shutters and iron strap hinges flank the passage.
        for (side in listOf(-1f,1f)) {
            val cx = BARN_X+side*2.95f
            for (i in 0..13) {
                val color = listOf(0x79583F,0x684B38,0x72503A,0x634736)[(i*7+i/3)%4]
                box(cx+(i-6.5f)*.15f,.29f,14.286f,.144f,2.69f,.056f,color)
            }
            Materials.use(Materials.Kind.STONE)
            for (i in 0..4) box(cx+(i-2)*.43f,.025f,14.31f,.418f,.34f,.24f,if(i%2==0) 0x696254 else 0x575449)
            Materials.use(Materials.Kind.WOOD)
            box(cx,1.38f,14.344f,1.28f,1.14f,.05f,0x191814)
            for (i in -3..3) box(cx+i*.169f,1.42f,14.405f,.145f,1.03f,.055f,0x45382C)
            for (d in listOf(-1,1)) {
                box(cx+d*.64f,1.35f,14.43f,.11f,1.26f,.15f,0x38271C)
                for (y in listOf(1.58f,2.24f)) {
                    box(cx+d*.395f,y,14.476f,.48f,.051f,.048f,0x231F1A)
                    for (offset in listOf(.21f,.54f)) box(cx+d*offset,y+.01f,14.51f,.03f,.03f,.025f,0x867055)
                }
            }
            box(cx,1.31f,14.46f,1.55f,.12f,.31f,0x594331)
            box(cx,2.49f,14.43f,1.51f,.135f,.205f,0x493321)
            // Braced gable and projecting rafter ends.
            glPushMatrix()
            glTranslatef(BARN_X+side*2.15f,4.24f,14.36f)
            glRotatef(-side*24f,0f,0f,1f)
            box(0f,0f,0f,4.84f,.135f,.19f,0x483326)
            glPopMatrix()
            for(i in 0..7) box(BARN_X+side*4.14f,3.24f,9.78f+i*.64f,.63f,.135f,.145f,0x443022)
            for (i in 0..6) {
                val y=3.31f+i*.245f
                val width=(RIDGE-y-.17f)*2.12f
                box(BARN_X+side*width/2,y,14.26f,width,.228f,.044f,if(i%2==0) 0x634833 else 0x583F2F)
            }
        }
    }

    private fun drawRoof() {
        val x = BARN_X
        val half = BARN_WIDTH / 2f + 0.42f
        val z0 = 9.50f
        val z1 = 14.48f
        val eave = EAVES
        val ridge = RIDGE
        val strips = 8
        glBegin(GL_QUADS)
        for (side in listOf(-1f, 1f)) {
            for (i in 0 until strips) {
                val za = z0 + (z1 - z0) * i / strips
                val zb = z0 + (z1 - z0) * (i + 1) / strips
                val shade = 0.82f + 0.14f * ((i * 7 + (if (side < 0f) 2 else 0)) % 4) / 3f
                glColor3f(0.32f * shade, 0.22f * shade, 0.19f * shade)
                glVertex3f(x, ridge, za)
                glVertex3f(x + side * half, eave, za)
                glVertex3f(x + side * half, eave, zb)
                glVertex3f(x, ridge, zb)
                // Толстый торец кровли: видно издалека, не даёт крыше быть бумажной.
                glColor3f(0.15f, 0.11f, 0.10f)
                glVertex3f(x, ridge - 0.12f, zb)
                glVertex3f(x + side * half, eave - 0.12f, zb)
                glVertex3f(x + side * half, eave - 0.12f, za)
                glVertex3f(x, ridge - 0.12f, za)
            }
        }
        glEnd()
        // Конёк и стрехи.
        box(x, ridge - 0.04f, (z0 + z1) / 2f, 0.25f, 0.12f, z1 - z0 + 0.10f, 0x6C594D)
        for (side in listOf(-1f, 1f)) {
            box(x + side * (half - 0.03f), eave - 0.12f, (z0 + z1) / 2f,
                0.16f, 0.17f, z1 - z0 + 0.04f, 0x372923)
        }
        // Стропила выступают из-под свеса.
        for (i in 0..3) {
            val zz = 9.75f + i * 1.42f
            for (side in listOf(-1f, 1f)) {
                val ex = x + side * (half - 0.13f)
                box(ex, eave - 0.36f, zz, 0.14f, 0.15f, 0.16f, 0x31231D)
            }
        }
    }

    private fun drawFences() {
        for (fence in Stable.planFences) {
            val dx = fence.x2 - fence.x1
            val dz = fence.z2 - fence.z1
            val length = hypot(dx, dz)
            val posts = ceil(length / 1.45f).toInt().coerceAtLeast(1)
            for (i in 0..posts) {
                val t = i.toFloat() / posts
                val px = fence.x1 + dx * t
                val pz = fence.z1 + dz * t
                box(px, 0f, pz, 0.17f, 1.2f, 0.17f, 0x3D2D24)
                box(px, 1.2f, pz, 0.25f, 0.08f, 0.25f, 0x806A47)
                box(px, 0f, pz, 0.22f, 0.12f, 0.22f, 0x4D4942)
            }
            val mx = (fence.x1 + fence.x2) / 2f
            val mz = (fence.z1 + fence.z2) / 2f
            for ((index, y) in listOf(0.36f, 0.68f, 1.00f).withIndex()) {
                val color = if (index == 1) 0x70563C else 0x644B35
                if (abs(dx) >= abs(dz)) box(mx, y, mz, abs(dx), 0.105f, 0.085f, color)
                else box(mx, y, mz, 0.085f, 0.105f, abs(dz), color)
            }
        }
    }

    private fun drawHaystacks() {
        haystack(6.05f, 11.2f, 1.05f, 2.45f, 1)
        haystack(6.55f, 13.75f, 0.82f, 2.05f, 4)
        // Вилы, воткнутые в большой стог.
        glPushMatrix()
        glTranslatef(6.95f, 0.05f, 11.62f)
        glRotatef(22f, 0f, 0f, 1f)
        glRotatef(-8f, 1f, 0f, 0f)
        box(0f, 0f, 0f, 0.045f, 1.42f, 0.045f, 0x4F3928)
        for (i in -1..1) box(i * 0.11f, 1.40f, 0f, 0.035f, 0.48f, 0.035f, 0x6A6458)
        box(0f, 1.39f, 0f, 0.29f, 0.045f, 0.045f, 0x5C5144)
        glPopMatrix()
        // Сложенные тюки у восточной стены.
        val bales = listOf(
            floatArrayOf(17.43f, 0f, 13.0f, 0.86f, 0.50f, 0.70f, 0xB18F4D.toFloat()),
            floatArrayOf(18.32f, 0f, 13.02f, 0.90f, 0.50f, 0.70f, 0xA48342.toFloat()),
            floatArrayOf(17.89f, 0.50f, 13.01f, 0.94f, 0.50f, 0.69f, 0xBE9B56.toFloat()),
            floatArrayOf(17.85f, 1.00f, 12.96f, 0.84f, 0.28f, 0.62f, 0xAE8A48.toFloat()),
        )
        for (b in bales) {
            box(b[0], b[1], b[2], b[3], b[4], b[5], b[6].toInt())
            for (s in listOf(-1f, 1f)) box(b[0] + s * b[3] * 0.27f, b[1], b[2] + b[5] * 0.505f,
                0.035f, b[4], 0.035f, 0x5E482B)
        }
    }

    private fun haystack(cx: Float, cz: Float, radius: Float, height: Float, seed: Int) {
        val sides = 14
        val tiers = 6
        for (i in 0 until sides) {
            val a = i * 2f * PI.toFloat() / sides
            val b = (i + 1) * 2f * PI.toFloat() / sides
            for (tier in 0 until tiers) {
                val t0 = tier.toFloat() / tiers
                val t1 = (tier + 1f) / tiers
                val r0 = radius * (1.03f - 0.90f * t0) * (1f + 0.035f * sin(i * 2.1f + seed))
                val r1 = radius * (1.03f - 0.90f * t1) * (1f + 0.035f * sin(i * 2.1f + seed + 0.5f))
                val y0 = height * t0
                val y1 = height * t1
                val light = 0.88f + 0.18f * cos(a) + 0.05f * sin(i * 1.7f + tier * 2.3f)
                glColor3f(0.72f * light, 0.58f * light, 0.30f * light)
                glBegin(GL_QUADS)
                glVertex3f(cx + cos(a) * r0, y0, cz + sin(a) * r0)
                glVertex3f(cx + cos(b) * r0, y0, cz + sin(b) * r0)
                glVertex3f(cx + cos(b) * r1, y1, cz + sin(b) * r1)
                glVertex3f(cx + cos(a) * r1, y1, cz + sin(a) * r1)
                glEnd()
            }
        }
        // Верхушка-шатёр и перевязи из старой верёвки.
        glColor3f(0.78f, 0.63f, 0.34f)
        glBegin(GL_TRIANGLE_FAN)
        glVertex3f(cx, height + 0.08f, cz)
        for (i in 0..sides) {
            val a = i * 2f * PI.toFloat() / sides
            glVertex3f(cx + cos(a) * radius * 0.12f, height, cz + sin(a) * radius * 0.12f)
        }
        glEnd()
        for (u in listOf(0.34f, 0.67f)) {
            val y = height * u
            val r = radius * (1.03f - 0.90f * u) * 1.035f
            for (i in 0 until sides) {
                val a = i * 2f * PI.toFloat() / sides
                val b = (i + 1) * 2f * PI.toFloat() / sides
                glColor3f(0.34f, 0.24f, 0.13f)
                glBegin(GL_QUADS)
                glVertex3f(cx + cos(a) * r, y - 0.035f, cz + sin(a) * r)
                glVertex3f(cx + cos(b) * r, y - 0.035f, cz + sin(b) * r)
                glVertex3f(cx + cos(b) * r, y + 0.035f, cz + sin(b) * r)
                glVertex3f(cx + cos(a) * r, y + 0.035f, cz + sin(a) * r)
                glEnd()
            }
        }
    }

    private fun drawProps(time: Float) {
        // Кормушка в западном загоне.
        trough(8.1f, 16.6f, 1.8f, 0.55f, 0.48f)
        box(8.1f, 0.39f, 16.6f, 1.35f, 0.14f, 0.37f, 0xA7894D)
        box(7.75f, 0.47f, 16.55f, 0.55f, 0.08f, 0.26f, 0xB99B58)
        // Поилка в восточном загоне: тёмная вода с бликом.
        trough(17.5f, 16.35f, 1.8f, 0.55f, 0.55f)
        glPushAttrib(GL_ENABLE_BIT or GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDepthMask(false)
        glColor4f(0.16f, 0.29f, 0.31f, 0.88f)
        glBegin(GL_QUADS)
        glVertex3f(16.71f, 0.555f, 16.16f)
        glVertex3f(18.29f, 0.555f, 16.16f)
        glVertex3f(18.29f, 0.555f, 16.54f)
        glVertex3f(16.71f, 0.555f, 16.54f)
        glEnd()
        val glint = 0.55f + 0.35f * sin(time * 1.4f)
        glColor4f(0.72f, 0.85f, 0.82f, 0.20f * glint)
        glBegin(GL_QUADS)
        glVertex3f(16.85f, 0.56f, 16.25f)
        glVertex3f(17.35f, 0.56f, 16.22f)
        glVertex3f(17.72f, 0.56f, 16.47f)
        glVertex3f(17.18f, 0.56f, 16.49f)
        glEnd()
        glPopAttrib()
        // Ясли восточного загона.
        for (s in listOf(-1f, 1f)) {
            box(16.8f + s * 0.74f, 0f, 19.95f, 0.13f, 0.86f, 0.16f, 0x3A2B22)
        }
        box(16.8f, 0.34f, 19.95f, 1.58f, 0.16f, 0.48f, 0x5C4230)
        box(16.8f, 0.70f, 19.95f, 1.58f, 0.10f, 0.14f, 0x785C3E)
        for (i in 0..4) box(16.15f + i * 0.33f, 0.46f, 19.95f, 0.055f, 0.30f, 0.52f, 0x8A6B44)
        for (i in 0..3) box(16.28f + i * 0.36f, 0.52f, 19.95f, 0.22f, 0.30f, 0.34f, if (i%2==0) 0xB79750 else 0xA38344)
        // Ведро и бочка.
        barrel(17.7f, 14.9f)
        box(16.08f, 0.01f, 14.86f, 0.30f, 0.35f, 0.30f, 0x5A5B57)
        box(16.08f, 0.36f, 14.86f, 0.35f, 0.04f, 0.35f, 0x77746A)
        box(16.08f, 0.40f, 14.86f, 0.28f, 0.015f, 0.28f, 0x2F3937)
        // Колода для посадки.
        box(12.9f, 0.02f, 21.8f, 0.95f, 0.34f, 0.42f, 0x5C4431)
        box(12.9f, 0.36f, 21.8f, 1.04f, 0.07f, 0.52f, 0x8A6944)
        for (s in listOf(-1f, 1f)) box(12.9f + s * 0.36f, 0f, 21.8f, 0.12f, 0.25f, 0.58f, 0x493326)
    }

    private fun trough(cx: Float, cz: Float, w: Float, d: Float, h: Float) {
        box(cx, 0.10f, cz, w * 0.86f, h - 0.10f, d * 0.78f, 0x4A3326)
        box(cx, h - 0.05f, cz, w, 0.10f, 0.11f, 0x796042)
        for (s in listOf(-1f, 1f)) {
            box(cx + s * (w / 2f - 0.06f), h - 0.05f, cz, 0.12f, 0.10f, d, 0x796042)
            box(cx + s * (w / 2f - 0.075f), 0.02f, cz, 0.14f, h, 0.14f, 0x382920)
        }
        box(cx, h + 0.005f, cz, w - 0.22f, 0.02f, d - 0.18f, 0x281C16)
    }

    private fun barrel(x: Float, z: Float) {
        glPushMatrix()
        glTranslatef(x, 0f, z)
        val sides = 12
        for (i in 0 until sides) {
            val a = i * 2f * PI.toFloat() / sides
            val b = (i + 1) * 2f * PI.toFloat() / sides
            val bulge: (Float) -> Float = { y -> 0.25f + 0.035f * sin(y / 0.72f * PI.toFloat()) }
            val shade = 0.80f + 0.2f * cos(a)
            glColor3f(0.40f * shade, 0.27f * shade, 0.16f * shade)
            glBegin(GL_QUAD_STRIP)
            for (step in 0..4) {
                val y = 0.72f * step / 4f
                val r = bulge(y)
                glVertex3f(cos(a) * r, y, sin(a) * r)
                glVertex3f(cos(b) * r, y, sin(b) * r)
            }
            glEnd()
        }
        for (y in listOf(0.17f, 0.54f)) box(0f, y, 0f, 0.48f, 0.055f, 0.48f, 0x403D36)
        glPopMatrix()
    }

    private fun drawCart() {
        val x = 18.35f
        val z = 11.55f
        // Стан, борта и оглобли.
        box(x, 0.62f, z, 2.50f, 0.24f, 1.15f, 0x5B4030)
        box(x, 0.86f, z - 0.56f, 2.48f, 0.32f, 0.10f, 0x6A4C36)
        box(x, 0.86f, z + 0.56f, 2.48f, 0.32f, 0.10f, 0x6A4C36)
        box(x - 1.20f, 0.86f, z, 0.10f, 0.52f, 1.10f, 0x644832)
        box(x + 1.20f, 0.86f, z, 0.10f, 0.42f, 1.10f, 0x644832)
        for (i in 0..3) {
            val px = x - 0.93f + i * 0.62f
            box(px, 0.88f, z - 0.60f, 0.07f, 0.50f, 0.07f, 0x392A22)
            box(px, 0.88f, z + 0.60f, 0.07f, 0.50f, 0.07f, 0x392A22)
        }
        for (side in listOf(-0.35f, 0.35f)) {
            glPushMatrix()
            glTranslatef(x - 1.18f, 0.60f, z + side)
            glRotatef(-10f - side * 10f, 0f, 0f, 1f)
            box(-0.68f, 0f, 0f, 1.36f, 0.11f, 0.11f, 0x4B3427)
            glPopMatrix()
        }
        // Груз — мешки и сено, прикрытые рядном.
        box(x - 0.35f, 0.86f, z, 1.15f, 0.48f, 0.84f, 0x8E6D42)
        box(x + 0.48f, 0.86f, z - 0.12f, 0.66f, 0.36f, 0.66f, 0x755B3B)
        box(x - 0.06f, 1.20f, z + 0.06f, 1.95f, 0.11f, 0.87f, 0x49443C)
        box(x - 0.38f, 1.30f, z, 0.58f, 0.11f, 0.66f, 0x6E252B)
        // Колёса: деревянный обод, спицы и латунная ступица.
        wheel(x - 0.35f, 0.72f, z + 0.67f, 0.72f)
        wheel(x - 0.35f, 0.72f, z - 0.67f, 0.72f)
        box(x - 0.35f, 0.65f, z, 0.13f, 0.09f, 1.40f, 0x30231D)
    }

    private fun wheel(cx: Float, cy: Float, cz: Float, radius: Float) {
        glPushMatrix()
        glTranslatef(cx, cy, cz)
        val segments = 16
        glColor3f(0.25f, 0.18f, 0.14f)
        glLineWidth(4f)
        glBegin(GL_LINE_LOOP)
        for (i in 0 until segments) {
            val a = i * 2f * PI.toFloat() / segments
            glVertex3f(cos(a) * radius, sin(a) * radius, 0f)
        }
        glEnd()
        glLineWidth(1.7f)
        glBegin(GL_LINES)
        for (i in 0 until 8) {
            val a = i * 2f * PI.toFloat() / 8f
            glVertex3f(0f, 0f, 0f)
            glVertex3f(cos(a) * (radius - 0.04f), sin(a) * (radius - 0.04f), 0f)
        }
        glEnd()
        glLineWidth(1f)
        box(0f, -0.11f, -0.065f, 0.22f, 0.22f, 0.13f, 0x7A613F)
        glPopMatrix()
    }

    private fun drawHitchingRail() {
        val x = 19.45f
        for (z in listOf(15.55f, 18.05f)) {
            box(x, 0f, z, 0.17f, 1.16f, 0.17f, 0x3B2B22)
            box(x, 1.16f, z, 0.25f, 0.07f, 0.25f, 0x7D6544)
        }
        box(x, 0.96f, 16.8f, 0.11f, 0.10f, 2.5f, 0x6B5038)
        box(x, 0.63f, 16.8f, 0.08f, 0.08f, 2.45f, 0x5C4432)
        // Брошенная попона и витой чумбур.
        box(x - 0.02f, 0.98f, 16.35f, 0.10f, 0.56f, 0.64f, 0x53333C)
        box(x - 0.02f, 1.52f, 16.35f, 0.12f, 0.05f, 0.68f, 0xB59354)
        glColor3f(0.15f, 0.10f, 0.08f)
        glLineWidth(2f)
        glBegin(GL_LINES)
        glVertex3f(x - 0.12f, 1.02f, 17.25f)
        glVertex3f(x - 0.20f, 0.50f, 17.35f)
        glVertex3f(x - 0.20f, 0.50f, 17.35f)
        glVertex3f(x - 0.10f, 0.72f, 17.52f)
        glEnd()
        glLineWidth(1f)
    }

    private fun drawSignpost() {
        val x = Stable.SIGN_X
        val z = Stable.SIGN_Z
        box(x, 0f, z, 0.20f, 2.2f, 0.20f, 0x3A2C23)
        box(x + 0.20f, 2.12f, z, 0.85f, 0.07f, 0.11f, 0x6D5339)
        glPushMatrix()
        glTranslatef(x + 0.66f, 2.02f, z)
        glRotatef(-90f, 0f, 0f, 1f)
        glBegin(GL_TRIANGLES)
        glColor3f(0.42f, 0.32f, 0.21f)
        glVertex3f(-0.16f, -0.15f, 0f); glVertex3f(0.16f, -0.15f, 0f); glVertex3f(0f, 0.25f, 0f)
        glEnd()
        glPopMatrix()
        box(x, 1.58f, z, 1.52f, 0.42f, 0.11f, 0x473228)
        box(x, 1.60f, z + 0.055f, 1.38f, 0.04f, 0.025f, 0xB49358)
        box(x, 1.94f, z + 0.055f, 1.38f, 0.04f, 0.025f, 0xB49358)
    }

    private fun drawBarnLabel() {
        label("КОНЮШНЯ", BARN_X, 3.82f, 14.49f, 1f, 0.86f, 0.56f, 34f, 0.0145f)
    }

    private fun drawSignLabel() {
        label("КОНЮШНЯ", Stable.SIGN_X, 1.94f, Stable.SIGN_Z + 0.12f,
            0.96f, 0.82f, 0.53f, 16f, 0.0135f)
    }

    private fun label(
        text: String, x: Float, y: Float, z: Float,
        r: Float, g: Float, b: Float, pixels: Float, scale: Float,
    ) {
        if (Ui.textWidth(text, pixels) <= 0f) return
        glPushAttrib(GL_ENABLE_BIT or GL_CURRENT_BIT or GL_COLOR_BUFFER_BIT or GL_TEXTURE_BIT or GL_DEPTH_BUFFER_BIT)
        glDisable(GL_LIGHTING)
        glDisable(GL_CULL_FACE)
        // Без отсечения прозрачных клеток соседние глифы перекрывают друг другу глубину.
        glEnable(GL_ALPHA_TEST)
        glAlphaFunc(GL_GREATER, 0.15f)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glPushMatrix()
        glTranslatef(x, y, z)
        // В локальном чертеже табличка смотрит на юг; поворот двора ставит её к дороге.
        glScalef(scale, -scale, scale)
        Ui.text(text, -Ui.textWidth(text, pixels) / 2f, 0f, pixels, r, g, b)
        glPopMatrix()
        glPopAttrib()
    }
}
