package game.client

import game.shared.Outfit
import game.shared.Wardrobe
import game.shared.WearSlot.*
import org.lwjgl.opengl.GL11.*
import kotlin.math.*

/** Mesh sections use each bone's own origin, both in the dressing room and in combat. */
internal object Clothing {
    private const val LINEN = 0xE0D2AB
    private const val SKIN = 0xB58B72
    private const val LEATHER = 0x472F23
    private const val DARK = 0x302831
    private const val GOLD = 0xA28557
    private const val STEEL = 0x56656A
    private const val MAIL = 0x383844
    private val Wardrobe.plate get() = outfit == Outfit.ARMOR
    private val Wardrobe.shadow get() = outfit == Outfit.STEALTH
    private val Wardrobe.outer get() = if (plate) STEEL else if (shadow) 0x182422 else 0x282530
    private val Wardrobe.cloth get() = if (plate) 0x223A52 else if (shadow) 0x202328 else 0x20242D
    private val Wardrobe.trim get() = if (shadow) 0x80A392 else GOLD
    private val Wardrobe.hide get() = if (shadow) 0x24212B else LEATHER
    private val Wardrobe.sleeve get() = if (wearing(PADDING)) cloth else LINEN
    private const val N = 16
    private val dx = FloatArray(N+1) { sin(it*2*PI/N).toFloat() }
    private val dz = FloatArray(N+1) { cos(it*2*PI/N).toFloat() }

    private var woundFlush = 0f

    private fun paint(rgb: Int, l: Float) {
        var r = (rgb shr 16)*l/255f
        var g = ((rgb shr 8) and 255)*l/255f
        var b = (rgb and 255)*l/255f
        val t = woundFlush.coerceIn(0f, 1f)
        if (t > 0f) {
            val shade = l.coerceAtMost(1.15f)
            r += (0.78f * shade - r) * t
            g += (0.15f * shade - g) * t
            b += (0.12f * shade - b) * t
        }
        glColor3f(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    }

    private fun band(y: Float, top: Float, width: Float, depth: Float, rgb: Int,
                     taper: Float = 1f, shift: Float = 0f, cut: Int = 0) {
        val woven = rgb != STEEL && rgb != GOLD && rgb != SKIN
        if (woven) Weathering.begin()
        glBegin(GL_QUADS)
        for (i in cut until N-cut) {
            val light = 0.79f+0.21f*dz[i]-0.22f*dx[i]
            val gloss = if (rgb == STEEL || rgb == GOLD) 0.32f*abs(dx[i]+0.15f).coerceAtMost(1f).pow(12) else 0f
            paint(rgb,light*0.87f+gloss)
            glVertex3f(dx[i]*width,y,shift+dz[i]*depth)
            glVertex3f(dx[i+1]*width,y,shift+dz[i+1]*depth)
            paint(rgb,light*1.07f+gloss)
            glVertex3f(dx[i+1]*width*taper,top,shift+dz[i+1]*depth*taper)
            glVertex3f(dx[i]*width*taper,top,shift+dz[i]*depth*taper)
        }
        glEnd()
        if (woven) Weathering.end()
    }

    private fun stud(x: Float, y: Float, z: Float, size: Float, color: Int) {
        glBegin(GL_TRIANGLE_FAN)
        paint(color,1.29f)
        glVertex3f(x,y,z+size*0.45f)
        for (i in 0..N step 4) {
            paint(color,0.92f+dx[i]*0.34f)
            glVertex3f(x+dx[i]*size,y+dz[i]*size*1.35f,z)
        }
        glEnd()
    }

    fun head(w: Wardrobe) = with(w) {
        // Chin, jaw, cheekbones and brow follow the helmet opening.
        band(-0.013f,0.021f,0.056f,0.079f,SKIN,1.58f,0.018f)
        band(0.021f,0.074f,0.089f,0.125f,SKIN,1.19f)
        band(0.074f,0.108f,0.106f,0.149f,SKIN,0.96f)
        band(0.108f,0.166f,0.102f,0.143f,SKIN,1.04f)
        band(0.02f,0.16f,0.112f,0.151f,0x422B22,1.07f,cut=4)
        for (side in listOf(-1f,1f)) {
            glPushMatrix()
            glTranslatef(side*0.043f,0.094f,0.135f)
            glScalef(1f,0.37f,0.68f)
            stud(0f,0f,0f,0.018f,DARK)
            stud(0f,0.048f,0f,0.026f,0x41251B)
            glPopMatrix()
        }
        band(0.054f,0.106f,0.016f,0.018f,0xB67850,0.38f,0.146f)
        band(0.032f,0.039f,0.029f,0.009f,0x743E32,0.84f,0.133f)
        band(0.124f,0.19f,0.141f,0.145f,0x482D24,0.96f)
        band(0.19f,0.245f,0.136f,0.141f,0x543326,0f)
        if (!wearing(HEAD)) return@with
        when (outfit) {
            Outfit.DAILY -> {
                band(0.142f,0.157f,0.211f,0.214f,DARK)
                band(0.157f,0.166f,0.211f,0.214f,DARK,0.62f)
                band(0.163f,0.308f,0.132f,0.138f,cloth,1.09f)
                band(0.308f,0.321f,0.144f,0.151f,cloth,0f)
                band(0.164f,0.201f,0.137f,0.143f,0x732B27)
                stud(0.065f,0.184f,0.131f,0.018f,trim)
            }
            Outfit.ARMOR -> {
                band(-0.018f,0.15f,0.145f,0.156f,MAIL,1.07f,cut=2)
                band(0.123f,0.198f,0.162f,0.164f,STEEL,0.93f)
                band(0.198f,0.257f,0.151f,0.153f,STEEL,0.6f)
                band(0.257f,0.285f,0.091f,0.092f,STEEL,0f)
                band(0.115f,0.139f,0.166f,0.177f,GOLD)
                band(0.012f,0.077f,0.139f,0.148f,STEEL,1.15f)
                band(0.074f,0.083f,0.16f,0.171f,MAIL)
                stud(0f,0.121f,0.178f,0.029f,GOLD)
                for (i in -2..2) stud(i*0.025f,0.048f,0.161f,0.008f,DARK)
            }
            Outfit.STEALTH -> {
                band(-0.073f,0.156f,0.19f,0.181f,cloth,0.92f,cut=2)
                band(0.135f,0.214f,0.178f,0.19f,outer,0.91f)
                band(0.214f,0.314f,0.162f,0.173f,outer,0f)
                band(-0.035f,0.077f,0.145f,0.144f,DARK,1.07f)
                band(0.065f,0.077f,0.155f,0.157f,trim)
            }
        }
    }

    fun body(w: Wardrobe) = with(w) {
        band(0.345f,0.435f,0.078f,0.076f,SKIN,0.86f)
        band(0f,0.28f,0.138f,0.092f,LINEN,1.16f)
        band(0.28f,0.39f,0.16f,0.107f,LINEN,0.45f)
        if (wearing(PADDING)) {
            band(-0.095f,0.022f,0.209f,0.149f,cloth,0.83f)
            band(-0.096f,-0.079f,0.211f,0.151f,trim,0.975f)
            band(0.073f,0.305f,0.16f,0.113f,cloth,1.14f)
            band(0.305f,0.397f,0.183f,0.129f,cloth,0.49f)
            if (plate) for (i in 0..6) {
                val r = 0.16f+i*0.0036f
                band(0.076f+i*0.036f,0.083f+i*0.036f,r+0.002f,r*0.72f,LEATHER)
            }
        }
        if (wearing(CHEST)) {
            band(0.044f,0.116f,0.17f,0.128f,outer,1.02f)
            band(0.116f,0.24f,0.174f,0.131f,outer,1.16f)
            band(0.24f,0.313f,0.201f,0.151f,outer,0.98f)
            band(0.313f,0.368f,0.197f,0.148f,outer,0.61f)
            band(0.36f,0.378f,0.14f,0.111f,trim,0.83f)
            if (plate) {
                for (i in 0..2) band(0.065f+i*0.034f,0.097f+i*0.034f,0.18f,0.136f,MAIL,0.94f)
                glBegin(GL_QUAD_STRIP)
                for (i in 1..N) {
                    paint(trim,1.12f+dx[i]*0.25f)
                    glVertex3f(dx[i]*0.056f,0.251f+dz[i]*0.056f,0.155f)
                    glVertex3f(dx[i]*0.044f,0.251f+dz[i]*0.044f,0.159f)
                }
                glEnd()
                stud(0f,0.251f,0.156f,0.029f,DARK)
                stud(0f,0.251f,0.17f,0.014f,cloth)
            } else {
                // Double-breasted wool coat with brass buttons and a folded linen stock.
                for (side in listOf(-1f,1f)) for (i in 0..4) {
                    val buttonDepth = 0.131f + 0.0045f*min(i,3)
                    stud(side*(0.045f+0.009f*i),0.118f+i*0.044f,buttonDepth,0.012f,trim)
                }
                if (!shadow) {
                    band(0.361f,0.404f,0.113f,0.108f,LINEN,0.91f)
                    stud(0f,0.323f,0.15f,0.035f,LINEN)
                    stud(0f,0.34f,0.168f,0.016f,0x923927)
                }
            }
        }
        band(0.003f,0.065f,0.185f,0.138f,hide,0.94f)
        stud(0f,0.034f,0.153f,0.032f,trim)
        for (i in listOf(-1,1)) stud(0.095f*i,0.032f,0.128f,0.008f,trim)
        if (wearing(SHOULDERS) && shadow) {
            band(0.24f,0.395f,0.247f,0.18f,cloth,0.47f,cut=2)
            band(0.236f,0.251f,0.25f,0.182f,trim,0.95f,cut=2)
        }
    }

    fun shoulder(w: Wardrobe, flush: Float = 0f) = withWoundFlush(flush) {
        with(w) {
            band(-0.196f,0.01f,0.063f,0.071f,sleeve,1.31f)
            band(0.01f,0.054f,0.083f,0.094f,sleeve,0f)
            if (wearing(SHOULDERS)) {
                val cap = if (plate) STEEL else cloth
                if (!plate && !shadow) {
                    band(-0.037f,0.029f,0.096f,0.112f,cloth,0.92f)
                    band(0.029f,0.059f,0.091f,0.106f,trim,0.59f)
                    band(0.059f,0.063f,0.055f,0.064f,trim,0f)
                    return@withWoundFlush
                }
                band(-0.113f,-0.035f,0.101f,0.112f,cap,1.13f)
                band(-0.035f,0.03f,0.115f,0.128f,cap,0.92f)
                band(0.03f,0.079f,0.106f,0.119f,cap,0.45f)
                band(0.079f,0.084f,0.049f,0.055f,trim,0f)
                band(-0.118f,-0.102f,0.105f,0.116f,trim)
                if (plate) {
                    band(-0.057f,-0.042f,0.118f,0.131f,MAIL)
                    stud(0f,-0.012f,0.131f,0.017f,GOLD)
                }
            }
        }
    }

    fun forearm(w: Wardrobe, flush: Float = 0f) = withWoundFlush(flush) {
        with(w) {
            band(-0.141f,0.014f,0.048f,0.055f,sleeve,1.33f)
            if (wearing(WRISTS)) {
                band(-0.124f,0.008f,0.061f,0.065f,if (plate) STEEL else hide,1.24f)
                band(-0.126f,-0.11f,0.065f,0.07f,trim)
                band(-0.02f,0f,0.077f,0.082f,trim)
            }
            val glove = if (wearing(HANDS)) hide else SKIN
            band(-0.189f,-0.212f,0.053f,0.058f,glove,0f)
            band(-0.189f,-0.12f,0.054f,0.06f,glove,1.06f)
            if (wearing(HANDS)) {
                band(-0.14f,-0.108f,0.063f,0.073f,if (plate) MAIL else hide,1.1f)
                if (plate) for (i in 0..2) band(-0.191f+i*0.018f,-0.178f+i*0.018f,0.059f,0.067f,STEEL)
            }
        }
    }

    private inline fun withWoundFlush(flush: Float, draw: () -> Unit) {
        woundFlush = flush.coerceIn(0f, 1f)
        try {
            draw()
        } finally {
            woundFlush = 0f
        }
    }

    fun thigh(w: Wardrobe) = with(w) {
        val fabric = if (wearing(LEGS)) if (plate) MAIL else cloth else DARK
        band(-0.263f,0.01f,0.072f,0.078f,fabric,1.3f)
        if (wearing(LEGS)) {
            band(-0.216f,-0.075f,0.086f,0.094f,if (plate) STEEL else hide,1.13f,cut=if (plate) 0 else 3)
            band(-0.225f,-0.209f,0.09f,0.098f,trim)
        }
        band(-0.285f,-0.245f,0.067f,0.074f,fabric,1.08f)
    }

    fun shin(w: Wardrobe) = with(w) {
        band(-0.475f,-0.255f,0.055f,0.063f,DARK,1.28f)
        if (wearing(SHINS)) {
            val shin = if (plate) STEEL else hide
            band(-0.441f,-0.338f,0.059f,0.068f,shin,1.38f)
            band(-0.338f,-0.26f,0.082f,0.094f,shin,0.91f)
            band(-0.29f,-0.242f,0.089f,0.099f,if (plate) MAIL else outer)
            stud(0f,-0.262f,0.103f,0.019f,trim)
        }
    }

    fun foot(w: Wardrobe) = with(w) {
        val boot = if (wearing(FEET)) hide else DARK
        band(-0.535f,-0.503f,0.08f,0.125f,DARK,1f,0.042f)
        band(-0.503f,-0.437f,0.08f,0.125f,if (plate && wearing(FEET)) STEEL else boot,0.67f,0.042f)
        band(-0.458f,-0.411f,0.075f,0.082f,boot)
        if (wearing(FEET)) band(-0.424f,-0.407f,0.078f,0.085f,trim)
    }
}
