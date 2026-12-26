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
    private const val N = 32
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
        glBegin(GL_QUAD_STRIP)
        val metal = rgb==STEEL || rgb==GOLD
        val fabric = woven && rgb!=LEATHER && abs(top-y)>.042f && taper>.3f
        for (i in cut*2..N-cut*2) {
            val fold=if(fabric) sin(i*1.1780972f+y*21f)*.009f else 0f
            val light=.75f+.31f*dz[i]-.26f*dx[i]+fold*2.8f
            val gloss=if(metal) .53f*(1f-abs(dx[i]+.37f)).coerceAtLeast(0f).pow(9) else 0f
            paint(rgb,light*.90f+gloss)
            glVertex3f(dx[i]*width*(1f+fold),y,shift+dz[i]*depth*(1f+fold))
            paint(rgb,light*1.05f+gloss)
            glVertex3f(dx[i]*width*taper,top,shift+dz[i]*depth*taper)
        }
        glEnd()
        if (woven) Weathering.end()
    }

    private fun stud(x: Float, y: Float, z: Float, size: Float, color: Int) {
        oval(x,y,z,size,size*.76f,size*.52f,color)
        if(color!=DARK) oval(x-size*.2f,y+size*.22f,z+size*.45f,size*.29f,size*.13f,size*.09f,color)
    }

    // Cross sections of the skull, from the underside of the chin to the crown.
    // Height, half-width, anterior and posterior limits, light.
    private val skull = arrayOf(
        floatArrayOf(-.018f,.031f,.118f,.042f,.54f),
        floatArrayOf(-.009f,.054f,.135f,.012f,.68f),
        floatArrayOf(.008f,.077f,.141f,-.043f,.84f),
        floatArrayOf(.024f,.083f,.135f,-.075f,.77f),
        floatArrayOf(.040f,.087f,.142f,-.101f,.92f),
        floatArrayOf(.060f,.093f,.137f,-.115f,.90f),
        floatArrayOf(.078f,.101f,.135f,-.127f,1.04f),
        floatArrayOf(.093f,.099f,.126f,-.132f,.75f),
        floatArrayOf(.108f,.101f,.138f,-.135f,.94f),
        floatArrayOf(.126f,.102f,.134f,-.137f,1.03f),
        floatArrayOf(.168f,.100f,.124f,-.131f,.96f),
        floatArrayOf(.204f,.084f,.094f,-.118f,.94f),
        floatArrayOf(.23f,.04f,.037f,-.067f,1f)
    )

    private fun oval(x:Float,y:Float,z:Float,w:Float,h:Float,d:Float,color:Int) {
        glBegin(GL_TRIANGLE_FAN)
        paint(color,1.13f)
        glVertex3f(x,y,z+d)
        for(i in 0..N step 2) {
            paint(color,.78f+.23f*dz[i]-.19f*dx[i])
            glVertex3f(x+dx[i]*w,y+dz[i]*h,z)
        }
        glEnd()
    }

    private fun face(covered:Boolean) {
        for(j in 1 until skull.size) {
            glBegin(GL_QUAD_STRIP)
            for(i in 0..N) for(k in j-1..j) {
                val row=skull[k]
                val front=max(0f,dz[i])
                val cheek=abs(dx[i])
                val z=row[3]+(row[2]-row[3])*(.5f+.5f*dz[i])
                val plane=front*cheek*(if(k in 5..6) .025f else .009f)
                val light=(.67f+.32f*dz[i]-.24f*dx[i])*row[4]
                paint(if(k<4) 0xA27B66 else SKIN,light)
                glVertex3f(dx[i]*row[1],row[0],z+plane)
            }
            glEnd()
        }
        for(side in listOf(-1f,1f)) {
            oval(side*.099f,.071f,.012f,.017f,.035f,.022f,SKIN)
            oval(side*.102f,.075f,.033f,.008f,.021f,.004f,0x895643)
            glPushMatrix()
            glTranslatef(side*.042f,.093f,.128f)
            glRotatef(side*24f,0f,1f,0f)
            glRotatef(side*5f,0f,0f,1f)
            oval(0f,0f,0f,.032f,.014f,.005f,0x81513C)
            oval(0f,.001f,.005f,.024f,.008f,.003f,0x3A231D)
            oval(0f,-.0006f,.008f,.020f,.0048f,.002f,0xBCA88F)
            oval(0f,0f,.010f,.0073f,.0065f,.001f,0x413425)
            oval(0f,0f,.011f,.0038f,.005f,.001f,0x1D1715)
            oval(-.002f,.002f,.012f,.0016f,.0015f,.001f,0xF7E9D4)
            oval(.002f*side,.014f,.009f,.033f,.0047f,.005f,0x43291E)
            glPopMatrix()
        }
        band(.051f,.061f,.011f,.010f,0x92604B,1.38f,.152f)
        band(.061f,.073f,.015f,.019f,SKIN,.81f,.146f)
        band(.073f,.109f,.012f,.015f,SKIN,.54f,.144f)
        for(side in listOf(-1f,1f)) {
            oval(side*.014f,.057f,.148f,.011f,.007f,.008f,0xBE8564)
            oval(side*.012f,.053f,.157f,.005f,.0025f,.001f,0x533126)
            oval(side*.012f,.035f,.141f,.018f,.0046f,.005f,0x925446)
        }
        oval(0f,.029f,.141f,.024f,.005f,.004f,0xB0705B)
        oval(0f,.032f,.146f,.03f,.0018f,.001f,0x55312A)
        band(.016f,.070f,.090f,.119f,0x39261F,1.20f,cut=5)
        band(.070f,.143f,.108f,.144f,0x39261F,1.05f,cut=5)
        if(covered) {
            band(.123f,.16f,.111f,.142f,0x442D23,.92f)
            return
        }
        band(.131f,.177f,.113f,.145f,0x442D23,1.04f)
        band(.177f,.218f,.118f,.151f,0x4D3325,.84f)
        band(.218f,.239f,.099f,.127f,0x4D3325,.58f)
        band(.239f,.247f,.057f,.074f,0x4D3325,0f)
    }

    fun head(w: Wardrobe) = with(w) {
        face(wearing(HEAD))
        if (!wearing(HEAD)) return@with
        when (outfit) {
            Outfit.DAILY -> {
                band(.142f,.141f,.211f,.214f,DARK,0f)
                band(0.142f,0.157f,0.211f,0.214f,DARK)
                band(0.157f,0.166f,0.211f,0.214f,DARK,0.62f)
                band(0.163f,0.308f,0.132f,0.138f,cloth,1.09f)
                band(0.308f,0.321f,0.144f,0.151f,cloth,0f)
                band(0.164f,0.201f,0.137f,0.143f,0x732B27)
                stud(0.065f,0.184f,0.131f,0.018f,trim)
            }
            Outfit.ARMOR -> {
                band(-0.018f,0.132f,0.145f,0.156f,MAIL,1.03f,cut=2)
                band(0.123f,0.198f,0.162f,0.164f,STEEL,0.93f)
                band(0.198f,0.257f,0.151f,0.153f,STEEL,0.6f)
                band(0.257f,0.285f,0.091f,0.092f,STEEL,0f)
                band(0.115f,0.139f,0.166f,0.177f,GOLD)
                band(0.012f,0.077f,0.139f,0.16f,STEEL,1.15f)
                band(0.074f,0.083f,0.16f,0.185f,MAIL)
                stud(0f,0.121f,0.178f,0.029f,GOLD)
                for (i in -2..2) stud(i*0.025f,0.048f,0.172f,0.008f,DARK)
            }
            Outfit.STEALTH -> {
                band(-.073f,.056f,.208f,.211f,cloth,.96f,cut=2)
                band(.056f,.156f,.200f,.203f,cloth,.88f,cut=2)
                band(0.135f,0.214f,0.178f,0.19f,outer,0.91f)
                band(.214f,.258f,.162f,.173f,outer,.84f)
                band(.258f,.286f,.136f,.145f,outer,.69f)
                band(.286f,.298f,.094f,.100f,outer,0f)
                band(-.035f,.046f,.145f,.143f,DARK,1.17f)
                band(.044f,.078f,.169f,.168f,DARK,1.055f)
                band(.071f,.078f,.18f,.18f,trim)
            }
        }
    }

    fun body(w: Wardrobe) = with(w) {
        band(0.345f,0.435f,0.078f,0.076f,SKIN,0.86f)
        band(0f,0.28f,0.138f,0.092f,LINEN,1.16f)
        band(0.28f,0.39f,0.16f,0.107f,LINEN,0.45f)
        if (wearing(PADDING)) {
            band(-0.095f,0.022f,0.209f,0.149f,cloth,0.83f)
            band(-0.096f,-0.079f,0.216f,0.154f,trim,0.975f)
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
                for (i in 0..N) {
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
                    val buttonDepth = 0.128f + 0.0045f*min(i,3)
                    stud(side*(0.045f+0.009f*i),0.118f+i*0.044f,buttonDepth,0.009f,trim)
                }
                for(side in listOf(-1f,1f)) {
                    glBegin(GL_TRIANGLE_STRIP)
                    paint(outer,.58f)
                    glVertex3f(side*.009f,.18f,.147f)
                    paint(cloth,1.45f)
                    glVertex3f(side*.026f,.26f,.158f)
                    glVertex3f(side*.069f,.312f,.146f)
                    paint(outer,1.72f)
                    glVertex3f(side*.041f,.346f,.135f)
                    glVertex3f(side*.108f,.349f,.106f)
                    paint(outer,.88f)
                    glVertex3f(side*.082f,.38f,.085f)
                    glEnd()
                }
                if (!shadow) {
                    band(0.361f,0.404f,0.113f,0.108f,LINEN,0.91f)
                    oval(0f,.346f,.139f,.033f,.026f,.019f,LINEN)
                    stud(0f,.34f,.158f,.012f,0x923927)
                }
            }
        }
        band(0.003f,0.065f,0.185f,0.138f,hide,0.94f)
        stud(0f,0.034f,0.153f,0.032f,trim)
        for (i in listOf(-1,1)) stud(0.095f*i,0.032f,0.128f,0.008f,trim)
        if (wearing(SHOULDERS) && shadow) {
            band(.248f,.385f,.245f,.170f,cloth,.49f,cut=3)
            band(.236f,.251f,.253f,.174f,trim,.97f,cut=3)
        }
    }

    fun shoulder(w: Wardrobe, flush: Float = 0f) = withWoundFlush(flush) {
        with(w) {
            band(-.182f,-.126f,.061f,.068f,sleeve,1.17f)
            band(-.126f,-.071f,.071f,.08f,sleeve,1.14f)
            band(-.071f,.01f,.081f,.091f,sleeve,1.02f)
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
                band(.078f,.084f,.050f,.056f,cap,0f)
                band(-0.118f,-0.102f,0.109f,0.122f,trim)
                if (plate) {
                    band(-0.057f,-0.042f,0.118f,0.131f,MAIL)
                    stud(0f,-0.012f,0.131f,0.017f,GOLD)
                }
            }
        }
    }

    fun forearm(w: Wardrobe, flush: Float = 0f, side: Float = 1f) = withWoundFlush(flush) {
        with(w) {
            band(-0.141f,0.014f,0.048f,0.055f,sleeve,1.33f)
            if (wearing(WRISTS)) {
                band(-0.124f,0.008f,0.061f,0.065f,if (plate) STEEL else hide,1.24f)
                band(-0.126f,-0.11f,0.065f,0.07f,trim)
                band(-0.02f,0f,0.077f,0.082f,trim)
            }
            val glove = if (wearing(HANDS)) hide else SKIN
            band(-.187f,-.174f,.026f,.049f,glove,1.15f)
            band(-.174f,-.126f,.031f,.056f,glove,1.09f)
            for(i in 0..3) {
                glPushMatrix()
                glTranslatef(0f,-.174f,.037f-i*.024f)
                glRotatef(-side*(9f+i*2f),0f,0f,1f)
                val length=.047f-.005f*abs(i-1)
                band(-length,0f,.0125f,.013f,glove,1.17f)
                glTranslatef(0f,-length,0f)
                glRotatef(-side*38f,0f,0f,1f)
                band(-.024f,.003f,.010f,.011f,glove,1.21f)
                band(-.024f,-.031f,.01f,.011f,glove,0f)
                glPopMatrix()
            }
            glPushMatrix()
            glTranslatef(-side*.025f,-.147f,.034f)
            glRotatef(-side*31f,0f,0f,1f)
            band(-.047f,0f,.014f,.017f,glove,1.35f)
            band(-.047f,-.06f,.014f,.017f,glove,0f)
            glPopMatrix()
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
        band(-.263f,-.168f,.066f,.072f,fabric,1.23f)
        band(-.168f,.01f,.081f,.089f,fabric,1.16f)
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
            band(-.449f,-.404f,.061f,.072f,shin,1.09f)
            band(-.404f,-.338f,.067f,.079f,shin,1.21f)
            if(!plate) {
                band(-.416f,-.409f,.07f,.084f,hide,.96f)
                band(-.394f,-.386f,.072f,.086f,hide,1.02f)
            }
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
