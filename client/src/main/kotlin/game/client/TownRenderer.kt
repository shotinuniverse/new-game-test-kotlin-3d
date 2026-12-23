package game.client

import game.client.SceneGeometry.box
import game.shared.WorldCollision
import org.lwjgl.opengl.GL11.*

internal object TownRenderer {
    private fun drawBuilding(building: WorldCollision.Building) {
        val shop = building == WorldCollision.Building.SHOP
        val x = building.x
        val paint = if (shop) 0x61504B else 0x475251
        val trim = if (shop) 0x391B24 else 0x172932
        for (wall in building.walls()) {
            box(wall.x,wall.y,wall.z,wall.width,wall.height,wall.depth,
                if (wall.y>4f) trim else paint)
        }
        for (side in listOf(-1f,1f)) {
            glPushMatrix()
            glTranslatef(x,5.38f,44f+side*2f)
            glRotatef(side*22f,1f,0f,0f)
            box(0f,0f,0f,8.9f,0.21f,4.64f,trim)
            glPopMatrix()
            spire(x+side*3.96f,0f,40f,0.55f,5f,1.8f)
            glPushMatrix()
            glTranslatef(x,0f,44f)
            glRotatef(-90f*side,0f,1f,0f)
            for (i in -1..1) {
                lancet(i*2.35f,0.86f,-4.21f,1.05f,2.14f,
                    if (i == 0) 0x283136 else if (shop) 0xCE8840 else 0x6C9693)
                box(i*2.35f+1.17f,0f,-4.22f,0.23f,4.5f,0.27f,0x393438)
            }
            box(0f,0f,-4.21f,8f,0.48f,0.25f,0x312F34)
            glPopMatrix()
            val window = x+side*2.65f
            box(x+side*1.34f,0f,39.78f,0.17f,3.47f,0.21f,0x563421)
            box(window,0.75f,39.8f,1.85f,2.24f,0.12f,0x402F23)
            for (i in 0..2) for (j in 0..2) {
                box(window+(i-1)*0.57f,0.85f+j*0.69f,39.72f,0.5f,0.62f,0.06f,
                    if (shop) 0xEDB966 else 0x88B3AD)
            }
            box(window,0.63f,39.7f,2.04f,0.14f,0.44f,0x80786B)
            box(x+side*1.68f,2.21f,39.56f,0.24f,0.44f,0.24f,0xFFD071)
            box(x+side*1.68f,2.65f,39.56f,0.35f,0.1f,0.35f,trim)
            // Shelves line both side walls, leaving the central aisle open.
            val shelfX = x+side*3.63f
            for (level in 0..3) {
                val y = 0.42f+level*0.66f
                box(shelfX,y,44.2f,0.45f,0.085f,5.6f,0x513523)
                for (i in 0..9) {
                    val z = 41.8f+i*0.53f
                    val color = if (i%2==0) 0x956447 else 0x46716B
                    box(shelfX,y+0.085f,z,0.27f,0.29f,if (shop) 0.41f else 0.22f,color)
                    if (!shop) box(shelfX,y+0.37f,z,0.12f,0.09f,0.12f,0xD1A15C)
                }
            }
        }
        box(x,3.37f,39.7f,4.8f,0.92f,0.21f,0xC9A266)
        box(x,3.43f,39.57f,4.66f,0.8f,0.08f,trim)
        box(x,4.34f,39.7f,8.65f,0.17f,0.56f,0x847463)
        box(x,3.8f,44f,0.54f,0.34f,0.54f,0xFFD387)
        box(x,4.12f,44f,0.08f,0.4f,0.08f,0x624533)
        glPushAttrib(GL_ENABLE_BIT or GL_COLOR_BUFFER_BIT)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA)
        glAlphaFunc(GL_GREATER,0.15f)
        glEnable(GL_ALPHA_TEST)
        glPushMatrix()
        glTranslatef(x,4.13f,39.51f)
        glScalef(-0.016f,-0.016f,0.016f)
        val title = building.title.uppercase()
        Ui.text(title,-Ui.textWidth(title,34f)/2f,0f,34f,1f,0.87f,0.58f)
        glPopMatrix()
        glPopAttrib()
    }

    private fun spire(x: Float,y: Float,z: Float,w: Float,h: Float,tip: Float) {
        box(x,y,z,w,h,w,0x494549)
        box(x,y+h-0.2f,z,w*1.18f,0.24f,w*1.18f,0x847464)
        glPushMatrix()
        glTranslatef(x,y+h,z)
        val r = w*0.58f
        repeat(4) {
            glBegin(GL_TRIANGLES)
            glColor3f(0.12f,0.14f,0.18f)
            glVertex3f(-r,0f,-r)
            glVertex3f(r,0f,-r)
            glColor3f(0.33f,0.35f,0.36f)
            glVertex3f(0f,tip,0f)
            glEnd()
            glRotatef(90f,0f,1f,0f)
        }
        glPopMatrix()
    }

    private fun lancet(x: Float,y: Float,z: Float,w: Float,h: Float,glass: Int) {
        box(x,y,z,w+0.13f,h,0.12f,0x19191E)
        box(x,y+0.05f,z-0.07f,w,h-0.05f,0.05f,glass)
        glBegin(GL_TRIANGLES)
        glColor3f((glass shr 16)/310f,((glass shr 8) and 255)/310f,(glass and 255)/310f)
        glVertex3f(x-w/2,y+h,z-0.095f)
        glVertex3f(x+w/2,y+h,z-0.095f)
        glVertex3f(x,y+h+w*0.86f,z-0.095f)
        glEnd()
        for (side in listOf(-1f,1f)) {
            glPushMatrix()
            glTranslatef(x+side*w*0.52f,y+h,z-0.1f)
            glRotatef(side*30f,0f,0f,1f)
            box(0f,0f,0f,0.09f,w*1.09f,0.12f,0x827565)
            glPopMatrix()
        }
        box(x,y,z-0.11f,0.055f,h+w*0.8f,0.05f,0x262125)
        box(x,y+h*0.66f,z-0.11f,w,0.06f,0.05f,0x262125)
        box(x,y-0.08f,z-0.1f,w+0.25f,0.12f,0.22f,0x786C61)
    }

    fun clapper(time: Float) {
        val target = game.shared.BellQuest.Target.CLAPPER
        glPushMatrix()
        glTranslatef(target.x,0.12f,target.z)
        box(0f,0f,0f,0.26f,0.12f,0.66f,0x443128)
        box(0f,0.12f,0f,0.07f,0.07f,0.55f,0xDBAC5A)
        box(0f,0.12f,0.19f,0.16f,0.16f,0.16f,0xBC8E45)
        glTranslatef(0f,0.67f+0.06f*kotlin.math.sin(time*3f),0f)
        glRotatef(45f,0f,0f,1f)
        box(0f,-0.08f,0f,0.16f,0.16f,0.04f,0xFFCE42)
        glPopMatrix()
    }

    /**
     * Only the moving parts of the chapel live here. The domed shell, pews, altar, stained
     * glass and lights are authored in Blender and arrive through HeritageTown.
     */
    private fun church(angle: Float) {
        for (s in listOf(-1f, 1f)) {
            glPushMatrix()
            glTranslatef(s, 0f, -2.08f)
            glRotatef(s * angle, 0f, 1f, 0f)
            for (i in 0..4) box(-s * (0.1f + 0.2f * i), 0f, 0f, 0.199f, 2.6f, 0.118f,
                if (i % 2 == 0) 0x502B21 else 0x42231D)
            for (y in listOf(0.25f, 1.3f, 2.32f)) {
                box(-s * 0.5f, y, 0f, 0.97f, 0.096f, 0.15f, 0x201E21)
                for (i in 1..4) box(-s * i * 0.2f, y + 0.025f, 0f, 0.045f, 0.045f, 0.17f, 0xAF824A)
            }
            box(-s * 0.86f, 0.98f, 0f, 0.07f, 0.23f, 0.25f, 0xD8A555)
            glPopMatrix()
        }
        // Отец Матвей у алтаря по-прежнему рисуется анимируемым персонажем жителей.
        glPushMatrix()
        glTranslatef(0f, 0.04f, 1f)
        glRotatef(180f, 0f, 1f, 0f)
        Residents.drawPerson(1)
        box(0f, 0.12f, 0f, 0.37f, 0.72f, 0.28f, 0x191721)
        for (s in listOf(-1f, 1f)) box(s * 0.087f, 0.24f, 0.153f, 0.053f, 0.86f, 0.025f, 0xB28A4F)
        box(0f, 0.86f, 0.17f, 0.02f, 0.15f, 0.025f, 0xFFCC70)
        box(0f, 0.95f, 0.17f, 0.095f, 0.02f, 0.025f, 0xFFCC70)
        glPopMatrix()
    }

    /** The old procedural chapel is kept for reference only; it is not drawn any more. */
    private fun legacyChurch(angle: Float) {
        for (wall in WorldCollision.chapelWalls)
            box(wall.x,wall.y,wall.z-51f,wall.width,wall.height,wall.depth,0x544F50)
        spire(0f,2.6f,-0.62f,3.1f,8.1f,5.6f)
        box(0f,0f,0f,6.6f,0.02f,3.6f,0x38333A)
        box(0f,0.02f,-0.2f,1.7f,0.015f,3.6f,0x641F2C)
        for (s in listOf(-1f,1f)) {
            box(s*0.81f,0.035f,-0.2f,0.035f,0.01f,3.6f,0xBA8749)
            glPushMatrix()
            glTranslatef(s,0f,-2.08f)
            glRotatef(s*angle,0f,1f,0f)
            for (i in 0..4) box(-s*(0.1f+0.2f*i),0f,0f,0.199f,2.6f,0.118f,
                if (i%2 == 0) 0x502B21 else 0x42231D)
            for (y in listOf(0.25f,1.3f,2.32f)) {
                box(-s*0.5f,y,0f,0.97f,0.096f,0.15f,0x201E21)
                for (i in 1..4) box(-s*i*0.2f,y+0.025f,0f,0.045f,0.045f,0.17f,0xAF824A)
            }
            box(-s*0.86f,0.98f,0f,0.07f,0.23f,0.25f,0xD8A555)
            glPopMatrix()
            lancet(s*1.95f,0.85f,1.76f,0.68f,0.94f,0xCA794B)
            for (i in 0..2) {
                val x = s*(0.68f+0.14f*i)
                val h = 0.17f+i*0.08f
                box(x,1f,1.54f,0.07f,h,0.07f,0xE5CF99)
                box(x,1f+h,1.54f,0.042f,0.11f,0.042f,0xFFBD48)
            }
        }
        for (bench in WorldCollision.chapelFixtures.filter { it.name == "Скамья" }) {
            val z = bench.z-51f
            box(bench.x,0.38f,z,bench.width,0.1f,0.46f,0x694432)
            box(bench.x,0.43f,z-0.2f,bench.width,0.44f,0.09f,0x4C2F29)
            for (s in listOf(-1f,1f)) box(bench.x+s*0.66f,0f,z,0.11f,0.4f,0.39f,0x382224)
        }
        box(0f,0f,1.57f,2.2f,1f,0.42f,0x64544D)
        box(0f,0.91f,1.57f,2.26f,0.09f,0.48f,0xAE8A54)
        box(0f,1.12f,1.71f,0.1f,1.36f,0.1f,0xE5AB54)
        box(0f,2.06f,1.71f,0.72f,0.1f,0.1f,0xE5AB54)
        glPushMatrix()
        glTranslatef(0f,0.04f,1f)
        glRotatef(180f,0f,1f,0f)
        Residents.drawPerson(1)
        box(0f,0.12f,0f,0.37f,0.72f,0.28f,0x191721)
        for (s in listOf(-1f,1f)) box(s*0.087f,0.24f,0.153f,0.053f,0.86f,0.025f,0xB28A4F)
        box(0f,0.86f,0.17f,0.02f,0.15f,0.025f,0xFFCC70)
        box(0f,0.95f,0.17f,0.095f,0.02f,0.025f,0xFFCC70)
        glPopMatrix()
        box(0f,16f,-0.62f,0.1f,1.65f,0.1f,0xBE9157)
        box(0f,17.1f,-0.62f,1f,0.1f,0.1f,0xBE9157)
        for (s in listOf(-1f,1f)) {
            spire(s*3.23f,0f,-1.86f,0.76f,6.8f,3.1f)
            spire(s*3.23f,0f,1.86f,0.76f,6.8f,3.1f)
            spire(s*1.54f,0f,-2.1f,0.43f,8f,1.8f)
            lancet(s*2.22f,1.2f,-2.07f,0.8f,3.4f,0xDA8541)
            lancet(s*0.56f,7.7f,-2.22f,0.68f,1.65f,0xEDAD57)
            box(s*1.15f,1.8f,-2.45f,0.18f,0.47f,0.2f,0xFFBE6A)
        }
        for (s in listOf(-1f,1f)) {
            box(s*1.08f,0f,-2.17f,0.16f,2.6f,0.22f,0x857262)
            glPushMatrix()
            glTranslatef(s*1.08f,2.57f,-2.25f)
            glRotatef(s*30f,0f,0f,1f)
            box(0f,0f,0f,0.16f,2.2f,0.15f,0x857262)
            glPopMatrix()
        }
        box(0f,7.2f,-0.62f,3.32f,0.22f,3.32f,0x887869)
        glPushMatrix()
        glTranslatef(0f,5.65f,-2.31f)
        repeat(12) {
            box(0f,0f,0f,0.36f,0.94f,0.08f,0xDE914B)
            box(0f,0f,-0.07f,0.065f,1f,0.08f,0x271E25)
            box(0f,0.94f,-0.08f,0.56f,0.12f,0.14f,0x98806A)
            glRotatef(30f,0f,0f,1f)
        }
        glPopMatrix()
    }

    /**
     * @param camera where the street is seen from; local lights are picked around this point.
     * @param daylight 1 during the day and 0 at night (see game.shared.WorldTime).
     */
    fun draw(
        doorAngle: Float = 0f, camera: org.joml.Vector3f = org.joml.Vector3f(0f, 2f, 25f), daylight: Float = 0.5f,
        guildDoorAngles: FloatArray = floatArrayOf(0f, 0f),
    ) {
        // High-street houses, workshops and both guild halls: authored in Blender, exported as OBJ.
        // The lit pass uses local gas-lamp lights; emissive window glass is drawn by the same asset.
        UrbanLighting.begin(camera, daylight, (System.nanoTime() / 1_000_000_000.0).toFloat())
        HeritageTown.draw()
        UrbanLighting.end()
        drawGuildDoors(guildDoorAngles)
        drawGuildSigns()
        // The chapel interior and its animated doors still use the old renderer until the
        // Blender chapel replacement lands. It keeps the old weathered texture.
        Weathering.begin()
        glPushMatrix()
        glTranslatef(0f, 0f, 51f)
        church(doorAngle)
        glPopMatrix()
        Weathering.end()
    }

    /** Two carved Blender door leaves per guild hall; hinges sit on the portal jambs. */
    private fun drawGuildDoors(angles: FloatArray) {
        glPushAttrib(GL_ENABLE_BIT or GL_DEPTH_BUFFER_BIT or GL_CURRENT_BIT or GL_LIGHTING_BIT)
        glDisable(GL_LIGHTING)
        glDisable(GL_TEXTURE_2D)
        glDisable(GL_FOG)
        for ((index, building) in WorldCollision.Building.entries.withIndex()) {
            val angle = angles.getOrElse(index) { 0f }
            for (side in listOf(-1, 1)) {
                glPushMatrix()
                glTranslatef(building.x + side * 1.30f, 0.015f, 39.955f)
                glRotatef(side * angle, 0f, 1f, 0f)
                if (side < 0) glScalef(-1f, 1f, 1f)
                HeritagePeople.drawSpecial("guilddoor")
                glPopMatrix()
            }
        }
        glPopAttrib()
    }

    /** Ink lettering on the Blender-built fascia boards; the boards themselves come from town.obj. */
    private fun drawGuildSigns() {
        glPushAttrib(GL_ENABLE_BIT or GL_COLOR_BUFFER_BIT or GL_CURRENT_BIT or GL_DEPTH_BUFFER_BIT)
        glDisable(GL_LIGHTING)
        glDisable(GL_FOG)
        glDisable(GL_TEXTURE_2D)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glEnable(GL_ALPHA_TEST)
        glAlphaFunc(GL_GREATER, 0.12f)
        glDepthMask(false)
        for (building in WorldCollision.Building.entries) {
            val title = building.title.uppercase()
            val worldPerPixel = 0.016f
            val basePx = 36f
            val fit = minOf(
                3.32f / (Ui.textWidth(title, basePx) * worldPerPixel),
                0.43f / (Ui.textHeight(basePx) * worldPerPixel),
            )
            val px = basePx * fit
            val textHeight = Ui.textHeight(px) * worldPerPixel
            // Centre the lettering inside the carved fascia so neither long guild name
            // ("ЛАБОРАТОРИЯ") spills off the board or touches the cornice.
            val boardCentreY = 4.075f
            glPushMatrix()
            glTranslatef(building.x, boardCentreY + textHeight / 2f, 39.70f)
            glScalef(-worldPerPixel, -worldPerPixel, worldPerPixel)
            Ui.text(title, -Ui.textWidth(title, px) / 2f, 0f, px, 1f, 0.86f, 0.58f)
            glPopMatrix()
        }
        glDepthMask(true)
        glPopAttrib()
    }
}
