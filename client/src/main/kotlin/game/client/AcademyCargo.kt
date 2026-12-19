package game.client

import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL14.GL_GENERATE_MIPMAP
import java.awt.*
import java.awt.image.BufferedImage
import kotlin.random.Random

/** One cached plank texture with iron straps, a letterpress label and a wax seal. */
internal object AcademyCargo {
    private const val SIZE = 512
    private var texture = 0

    private fun create(): Int {
        val rng = Random(1789)
        val tile = BufferedImage(SIZE,SIZE,BufferedImage.TYPE_INT_RGB)
        val g = tile.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON)
        for (row in 0..7) {
            val y = row*64
            g.color = Color(112+rng.nextInt(24),74+rng.nextInt(15),48)
            g.fillRect(0,y,SIZE,64)
            repeat(270) {
                val x = rng.nextInt(-140,SIZE)
                val v = y+rng.nextInt(64)
                g.color = if (rng.nextBoolean()) Color(44,27,14,49) else Color(233,189,115,35)
                g.drawLine(x,v,x+rng.nextInt(20,210),v+rng.nextInt(-3,4))
            }
            g.color = Color(0x291D16)
            g.fillRect(0,y,SIZE,4)
            g.color = Color(0xC49159)
            g.drawLine(0,y+4,SIZE,y+4)
        }
        repeat(2) {
            for (x in intArrayOf(19,451)) {
                g.color = Color(0x191D1D)
                g.fillRect(x,0,42,512)
                g.color = Color(0x3B4745)
                g.fillRect(x+4,0,34,512)
                g.color = Color(0x94816A)
                g.fillRect(x+4,0,2,512)
                for (y in 40..472 step 72) {
                    g.color = Color(0x191919)
                    g.fillOval(x+12,y-7,19,19)
                    g.color = Color(0xB59359)
                    g.fillOval(x+13,y-7,15,15)
                }
            }
            g.rotate(Math.PI/2,256.0,256.0)
        }
        g.rotate(Math.PI,256.0,256.0)
        g.rotate(-0.047,256.0,256.0)
        g.color = Color(0xD7BF88)
        g.fillRect(115,151,282,208)
        g.color = Color(0x392E24)
        g.stroke = BasicStroke(3f)
        g.drawRect(124,160,264,190)
        g.font = Font(Font.SERIF,Font.BOLD,28)
        g.drawString("АКАДЕМИЯ",150,197)
        g.drawLine(143,209,368,209)
        for (x in intArrayOf(207,237)) g.drawOval(x,218,68,68)
        g.drawPolygon(intArrayOf(219,256,293),intArrayOf(278,218,278),3)
        g.font = Font(Font.SERIF,Font.PLAIN,19)
        g.drawString("SOLVE ET COAGULA",143,324)
        g.color = Color(0x822A20)
        g.fillOval(334,307,72,72)
        g.color = Color(0xD4864B)
        g.drawOval(342,315,56,56)
        g.drawString("IV",359,350)
        g.dispose()

        val pixels = BufferUtils.createByteBuffer(SIZE*SIZE*3)
        for (y in SIZE-1 downTo 0) for (x in 0 until SIZE) {
            val rgb = tile.getRGB(x,y)
            val noise = rng.nextInt(-13,14)
            for (shift in 16 downTo 0 step 8)
                pixels.put((((rgb ushr shift) and 255)+noise).coerceIn(0,255).toByte())
        }
        pixels.flip()
        val id = glGenTextures()
        glBindTexture(GL_TEXTURE_2D,id)
        glTexParameteri(GL_TEXTURE_2D,GL_GENERATE_MIPMAP,GL_TRUE)
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR_MIPMAP_LINEAR)
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGB8,SIZE,SIZE,0,GL_RGB,GL_UNSIGNED_BYTE,pixels)
        return id
    }

    fun draw(opened: Boolean) {
        glPushAttrib(GL_TEXTURE_BIT or GL_ENABLE_BIT or GL_CURRENT_BIT)
        if (texture == 0) texture = create()
        glEnable(GL_TEXTURE_2D)
        glBindTexture(GL_TEXTURE_2D,texture)
        fun face(shade: Float) {
            if (opened) glColor3f(shade*0.52f,shade*0.87f,shade*0.78f)
            else glColor3f(shade,shade,shade)
            glBegin(GL_QUADS)
            glTexCoord2f(0f,0f); glVertex3f(-0.5f,-0.5f,0.5f)
            glTexCoord2f(1f,0f); glVertex3f(0.5f,-0.5f,0.5f)
            glTexCoord2f(1f,1f); glVertex3f(0.5f,0.5f,0.5f)
            glTexCoord2f(0f,1f); glVertex3f(-0.5f,0.5f,0.5f)
            glEnd()
        }
        glPushMatrix()
        repeat(4) {
            face(if (it%2 == 0) 0.83f else 0.63f)
            glRotatef(90f,0f,1f,0f)
        }
        glRotatef(-90f,1f,0f,0f)
        face(1f)
        glRotatef(180f,1f,0f,0f)
        face(0.43f)
        glPopMatrix()
        glPopAttrib()
    }

    fun dispose() {
        if (texture != 0) glDeleteTextures(texture)
        texture = 0
    }
}
