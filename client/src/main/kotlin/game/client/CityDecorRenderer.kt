package game.client

import game.shared.CityDecor
import game.shared.CityPlaces
import game.shared.CityTerrain
import org.lwjgl.opengl.GL11.*
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.math.*

/** Exterior models, compiled with their owning terrain chunk. */
internal object CityDecorRenderer {
    private const val IRON=0x393735
    private const val WOOD=0x735039
    private const val STONE=0x908573
    private const val BRASS=0xB29455
    private fun color(c: Int,s: Float=1f) =
        glColor3f((c shr 16 and 255)*s/255f,(c shr 8 and 255)*s/255f,(c and 255)*s/255f)

    private fun face(c: Int,vararg p: FloatArray) {
        color(c)
        glBegin(if (p.size==3) GL_TRIANGLES else GL_QUADS)
        for (v in p) glVertex3f(v[0],v[1],v[2])
        glEnd()
    }
    private fun p(x: Float,y: Float,z: Float) = floatArrayOf(x,y,z)
    private fun box(x: Float,y: Float,z: Float,w: Float,h: Float,d: Float,c: Int) {
        val a=x-w/2; val b=x+w/2; val l=z-d/2; val r=z+d/2; val t=y+h
        val v=arrayOf(p(a,y,l),p(b,y,l),p(a,y,r),p(b,y,r),p(a,t,l),p(b,t,l),p(a,t,r),p(b,t,r))
        for ((shade,indices) in listOf(1f to intArrayOf(4,5,7,6),.79f to intArrayOf(0,1,5,4),
            .89f to intArrayOf(2,3,7,6),.73f to intArrayOf(0,2,6,4),.94f to intArrayOf(1,3,7,5))) {
            color(c,shade)
            glBegin(GL_QUADS)
            for (i in indices) glVertex3fv(v[i])
            glEnd()
        }
    }
    private fun cylinder(x: Float,y: Float,z: Float,lo: Float,hi: Float,h: Float,c: Int,n: Int=8) {
        for (i in 0 until n) {
            val a=2*PI.toFloat()*i/n
            val b=2*PI.toFloat()*(i+1)/n
            color(c,.78f+.18f*(cos(a)+1)/2)
            glBegin(GL_QUADS)
            glVertex3f(x+cos(a)*lo,y,z+sin(a)*lo)
            glVertex3f(x+cos(b)*lo,y,z+sin(b)*lo)
            glVertex3f(x+cos(b)*hi,y+h,z+sin(b)*hi)
            glVertex3f(x+cos(a)*hi,y+h,z+sin(a)*hi)
            glEnd()
        }
        if (hi>0f) {
            color(c)
            glBegin(GL_TRIANGLE_FAN)
            glVertex3f(x,y+h,z)
            for (i in 0..n) {
                val a=2*PI.toFloat()*i/n
                glVertex3f(x+cos(a)*hi,y+h,z+sin(a)*hi)
            }
            glEnd()
        }
    }
    private fun roof(w: Float,d: Float,y: Float,rise: Float,c: Int) {
        val a=p(-w/2,y,-d/2); val b=p(w/2,y,-d/2)
        val e=p(-w/2,y,d/2); val f=p(w/2,y,d/2)
        val l=p(-w/2,y+rise,0f); val r=p(w/2,y+rise,0f)
        face(c,a,b,r,l); face(c,e,f,r,l); face(c,a,e,l); face(c,b,f,r)
    }
    private fun lamp() {
        cylinder(0f,0f,0f,.25f,.18f,.23f,IRON)
        cylinder(0f,.23f,0f,.15f,.065f,2.5f,IRON)
        for (y in listOf(.34f,2.55f,2.72f)) cylinder(0f,y,0f,.13f,.13f,.08f,BRASS)
        box(0f,2.8f,0f,.42f,.10f,.42f,IRON)
        // This green tint is the emissive glass convention used by CityLighting.
        box(0f,2.91f,0f,.32f,.53f,.32f,0x4B786F)
        for (x in listOf(-.19f,.19f)) for (z in listOf(-.19f,.19f)) box(x,2.89f,z,.035f,.58f,.035f,IRON)
        cylinder(0f,3.46f,0f,.36f,.04f,.28f,IRON,4)
        cylinder(0f,3.73f,0f,.05f,0f,.13f,BRASS)
    }
    private fun tree() {
        cylinder(0f,0f,0f,.34f,.20f,2.7f,0x66503C)
        cylinder(-.32f,2.1f,0f,.15f,.09f,1.1f,WOOD)
        for ((x,y,z,r) in listOf(floatArrayOf(0f,2.7f,0f,1.35f),
            floatArrayOf(-.72f,3.15f,.1f,.92f),floatArrayOf(.69f,3.2f,.2f,1f),
            floatArrayOf(0f,3.65f,-.3f,1.13f))) {
            cylinder(x,y,z,r*.55f,r,.55f,0x657A48,7)
            cylinder(x,y+.55f,z,r,r*.5f,.63f,0x748751,7)
        }
    }
    private fun bench() {
        for (x in listOf(-.68f,.68f)) {
            box(x,0f,-.22f,.09f,.49f,.09f,IRON)
            box(x,0f,.22f,.09f,1.02f,.09f,IRON)
        }
        for (z in listOf(-.24f,0f,.24f)) box(0f,.46f,z,1.8f,.09f,.20f,WOOD)
        for (y in listOf(.74f,.95f)) box(0f,y,.24f,1.8f,.15f,.07f,WOOD)
    }
    private fun well() {
        cylinder(0f,0f,0f,1.05f,1.05f,.66f,STONE,10)
        cylinder(0f,.64f,0f,1.13f,1.13f,.14f,0xAA9C87,10)
        cylinder(0f,.79f,0f,.78f,.78f,.01f,0x47666B,10)
        for (x in listOf(-.88f,.88f)) box(x,.7f,0f,.16f,1.85f,.16f,WOOD)
        box(0f,2.28f,0f,2.2f,.15f,.16f,WOOD)
        roof(2.55f,1.8f,2.52f,.55f,0x655343)
    }
    private fun fountain() {
        cylinder(0f,0f,0f,2.18f,2.18f,.20f,STONE,16)
        cylinder(0f,.20f,0f,1.98f,1.98f,.43f,0xA79A85,16)
        cylinder(0f,.64f,0f,1.73f,1.73f,.02f,0x517D83,16)
        cylinder(0f,.65f,0f,.54f,.24f,1.15f,STONE,10)
        cylinder(0f,1.67f,0f,.28f,.94f,.32f,0xA79A85,12)
        cylinder(0f,1.99f,0f,.8f,.8f,.025f,0x517D83,12)
        cylinder(0f,2.02f,0f,.21f,.13f,.58f,STONE,8)
        cylinder(0f,2.57f,0f,.18f,0f,.23f,BRASS,8)
    }
    private fun stall(id: Int) {
        for (x in listOf(-1.05f,1.05f)) for (z in listOf(-.72f,.72f))
            box(x,0f,z,.10f,2.35f,.10f,WOOD)
        box(0f,.76f,0f,2.25f,.17f,1.6f,WOOD)
        val stripe=when (id%4) {
            0 -> 0x8A493B
            1 -> 0x65755E
            2 -> 0x596A78
            else -> 0x96703F
        }
        for (i in 0..7) {
            val x=-1.3f+i*.325f
            val c=if (i%2==0) stripe else 0xC3AD84
            face(c,p(x,2.34f,-1f),p(x+.325f,2.34f,-1f),p(x+.325f,2.62f,0f),p(x,2.62f,0f))
            face(c,p(x,2.34f,1f),p(x+.325f,2.34f,1f),p(x+.325f,2.62f,0f),p(x,2.62f,0f))
            box(x+.1625f,2.19f,.99f,.325f,.16f,.04f,c)
        }
        when (id%4) {
            0 -> for (i in -2..2) {
                glPushMatrix()
                glTranslatef(i*.38f,.94f,.05f)
                glScalef(1.35f,.72f,.8f)
                cylinder(0f,0f,0f,.15f,.08f,.28f,0xBA904B,8)
                glPopMatrix()
            }
            1 -> for (i in -2..2) {
                val x=i*.38f
                face(0x829591,p(x-.17f,.97f,0f),p(x+.14f,.97f,-.09f),p(x+.10f,.97f,.09f))
                face(0x657A78,p(x+.10f,.97f,0f),p(x+.22f,.97f,-.08f),p(x+.22f,.97f,.08f))
            }
            2 -> for (i in -2..2) {
                box(i*.38f,.94f,0f,.33f,.15f,.65f,
                    listOf(0x875847,0x777E69,0x9F875C)[Math.floorMod(i,3)])
            }
            else -> for (i in -2..2) {
                cylinder(i*.38f,.94f,0f,.13f,.17f,.23f,0x81715B,8)
                cylinder(i*.38f,1.17f,0f,.18f,.16f,.045f,BRASS,8)
            }
        }
    }
    private fun banner() {
        cylinder(0f,0f,0f,.13f,.055f,3.8f,IRON)
        cylinder(0f,3.8f,0f,.12f,0f,.20f,BRASS,6)
        box(.40f,3.48f,0f,.85f,.055f,.055f,BRASS)
        face(0x82443B,p(.06f,3.48f,0f),p(.80f,3.48f,0f),p(.80f,2.10f,0f),p(.06f,2.10f,0f))
        box(.43f,2.60f,.015f,.10f,.55f,.025f,BRASS)
        box(.43f,2.82f,.015f,.40f,.09f,.025f,BRASS)
    }
    private fun notice() {
        cylinder(0f,0f,0f,.42f,.42f,1.9f,WOOD,8)
        for (i in 0..7) {
            glPushMatrix()
            glRotatef(i*45f,0f,1f,0f)
            box(0f,.75f,.405f,.26f,.68f,.025f,0xC2AD82)
            glPopMatrix()
        }
        cylinder(0f,1.9f,0f,.64f,.10f,.35f,IRON,8)
    }
    private fun yard(kind: CityDecor.Kind) {
        when (kind) {
            CityDecor.Kind.WOODPILE -> {
                box(0f,0f,0f,1.8f,.12f,.95f,WOOD)
                for (row in 0..2) for (col in 0 until 5-row) {
                    glPushMatrix()
                    glTranslatef(-.68f+col*.31f+row*.15f,.25f+row*.27f,-.43f)
                    glRotatef(90f,1f,0f,0f)
                    cylinder(0f,0f,0f,.15f,.15f,.86f,WOOD,6)
                    cylinder(0f,.86f,0f,.13f,.13f,.012f,0xAE8A60,6)
                    glPopMatrix()
                }
            }
            CityDecor.Kind.CLOTHES -> {
                for (x in listOf(-1.5f,1.5f)) box(x,0f,0f,.09f,2.1f,.09f,WOOD)
                box(0f,1.99f,0f,3f,.035f,.035f,IRON)
                for (i in -1..1) box(i*.85f,1.18f,0f,.70f,.80f,.035f,0xBFB094)
            }
            CityDecor.Kind.COOP -> {
                box(0f,.12f,0f,1.45f,.95f,1.3f,WOOD)
                roof(1.75f,1.6f,1.07f,.45f,0x655343)
                box(0f,.18f,.665f,.38f,.55f,.04f,IRON)
                box(0f,.11f,.89f,.48f,.07f,.45f,WOOD)
            }
            CityDecor.Kind.DOGHOUSE -> {
                box(0f,0f,0f,1.5f,.13f,1.5f,WOOD)
                box(-.66f,.13f,0f,.17f,.95f,1.35f,WOOD)
                box(.66f,.13f,0f,.17f,.95f,1.35f,WOOD)
                box(0f,.13f,-.62f,1.3f,.95f,.15f,WOOD)
                for (x in listOf(-.49f,.49f)) box(x,.13f,.62f,.34f,.95f,.15f,WOOD)
                box(0f,.86f,.62f,1.3f,.22f,.15f,WOOD)
                roof(1.85f,1.8f,1.08f,.55f,0x655343)
            }
            CityDecor.Kind.FENCE -> {
                for (x in listOf(-.85f,0f,.85f)) box(x,0f,0f,.10f,1.12f,.10f,WOOD)
                for (y in listOf(.38f,.83f)) box(0f,y,0f,1.8f,.12f,.08f,WOOD)
            }
            CityDecor.Kind.HITCH -> {
                for (x in listOf(-.7f,.7f)) box(x,0f,0f,.14f,1.18f,.14f,WOOD)
                box(0f,.88f,0f,1.65f,.16f,.14f,WOOD)
            }
            else -> Unit
        }
    }
    private fun prop(p: CityDecor.Prop) {
        glPushMatrix()
        glTranslatef(p.x,CityTerrain.walkingHeight(p.x,p.z),p.z)
        glRotatef(p.angle*180f/PI.toFloat(),0f,1f,0f)
        when (p.kind) {
            CityDecor.Kind.LAMP -> lamp()
            CityDecor.Kind.TREE -> tree()
            CityDecor.Kind.BENCH -> bench()
            CityDecor.Kind.WELL -> well()
            CityDecor.Kind.FOUNTAIN -> fountain()
            CityDecor.Kind.STALL -> stall(p.id)
            CityDecor.Kind.BANNER -> banner()
            CityDecor.Kind.NOTICE -> notice()
            else -> yard(p.kind)
        }
        glPopMatrix()
    }

    private data class Ink(val x: Int,val y: Int,val length: Int)
    private val lettering by lazy {
        CityPlaces.Kind.entries.associateWith { kind ->
            val image=BufferedImage(160,24,BufferedImage.TYPE_INT_ARGB)
            val g=image.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_OFF)
            var size=19
            var font=Font("Serif",Font.BOLD,size)
            while (g.getFontMetrics(font).stringWidth(kind.label)>156 && size>9) {
                font=Font("Serif",Font.BOLD,--size)
            }
            g.font=font
            g.color=Color.WHITE
            g.drawString(kind.label,(160-g.fontMetrics.stringWidth(kind.label))/2,18)
            g.dispose()
            buildList {
                for (y in 0 until 24) {
                    var x=0
                    while (x<160) {
                        if ((image.getRGB(x,y) ushr 24)==0) { x++; continue }
                        val start=x
                        while (x<160 && (image.getRGB(x,y) ushr 24)!=0) x++
                        add(Ink(start,y,x-start))
                    }
                }
            }
        }
    }
    private fun sign(place: CityPlaces.Place) {
        val x=place.door.x-place.nx*.53f
        val z=place.door.z-place.nz*.53f
        glPushMatrix()
        glTranslatef(x,CityTerrain.height(x,z).coerceAtLeast(0f),z)
        glRotatef(atan2(place.nx,place.nz)*180f/PI.toFloat(),0f,1f,0f)
        box(0f,2.75f,.10f,2.2f,.60f,.14f,BRASS)
        box(0f,2.80f,.185f,2.08f,.50f,.04f,0x49392D)
        color(0xD3BB83)
        glBegin(GL_QUADS)
        for (ink in lettering.getValue(place.kind)) {
            val l=-.98f+ink.x*1.96f/160
            val r=l+ink.length*1.96f/160
            val t=3.26f-ink.y*.42f/24
            val b=t-.42f/24
            glVertex3f(l,b,.21f); glVertex3f(r,b,.21f); glVertex3f(r,t,.21f); glVertex3f(l,t,.21f)
        }
        glEnd()
        glPopMatrix()
    }
    private fun tower(place: CityPlaces.Place) {
        val c=place.center
        glPushMatrix()
        glTranslatef(c.x,CityTerrain.height(c.x,c.z).coerceAtLeast(0f)+place.height+.65f,c.z)
        val church=place.kind==CityPlaces.Kind.CATHEDRAL || place.kind==CityPlaces.Kind.CHURCH
        val h=if (church) 4.5f else 2.6f
        box(0f,-.6f,0f,2.3f,h+.6f,2.3f,0xA28E72)
        for (i in 0..3) {
            glPushMatrix()
            glRotatef(i*90f,0f,1f,0f)
            box(0f,h-1.55f,1.16f,.95f,1.15f,.06f,IRON)
            if (!church) {
                glPushMatrix()
                glTranslatef(0f,h-.98f,1.21f)
                glRotatef(90f,1f,0f,0f)
                cylinder(0f,0f,0f,.37f,.37f,.035f,0xD0B982,12)
                glPopMatrix()
                glPushMatrix()
                glTranslatef(0f,h-.98f,1.255f)
                glRotatef(-55f,0f,0f,1f)
                box(0f,0f,0f,.045f,.24f,.025f,IRON)
                glPopMatrix()
                glPushMatrix()
                glTranslatef(0f,h-.98f,1.26f)
                glRotatef(-120f,0f,0f,1f)
                box(0f,0f,0f,.035f,.31f,.025f,IRON)
                glPopMatrix()
            }
            glPopMatrix()
        }
        box(0f,h,0f,2.65f,.19f,2.65f,STONE)
        cylinder(0f,h+.19f,0f,1.65f,0f,if (church) 2.8f else 1.3f,0x535C5B,4)
        if (church) {
            box(0f,h+2.95f,0f,.09f,.72f,.09f,BRASS)
            box(0f,h+3.35f,0f,.45f,.08f,.09f,BRASS)
        }
        glPopMatrix()
    }
    /** Replace the red survey volumes with period masonry while preserving their footprints. */
    fun landmark(piece: CityPiece,ground: Float,simple: Boolean) {
        val l=piece.points.minOf { it[0] }
        val r=piece.points.maxOf { it[0] }
        val t=piece.points.minOf { it[2] }
        val b=piece.points.maxOf { it[2] }
        val bottom=piece.points.minOf { it[1] }
        val top=piece.points.maxOf { it[1] }
        val w=r-l
        val d=b-t
        val h=top-bottom
        if (w<.1f || d<.1f) return
        glPushMatrix()
        glTranslatef((l+r)/2,ground+bottom,(t+b)/2)
        val masonry=if (h>17f) 0xAD9A7D else 0xB3A084
        box(0f,0f,0f,w,h,d,masonry)
        box(0f,.05f,0f,w+.08f,.48f,d+.08f,0x807562)
        box(0f,h-.22f,0f,w+.38f,.25f,d+.38f,0xC0AD8D)
        if (w>=d) roof(w+.45f,d+.45f,h+.03f,min(3.2f,d*.22f),0x525956)
        else {
            glPushMatrix()
            glRotatef(90f,0f,1f,0f)
            roof(d+.45f,w+.45f,h+.03f,min(3.2f,w*.22f),0x525956)
            glPopMatrix()
        }
        if (!simple) {
            for (side in 0..3) {
                glPushMatrix()
                glRotatef(side*90f,0f,1f,0f)
                val length=if (side%2==0) w else d
                val depth=if (side%2==0) d else w
                val count=max(1,floor(length/3f).toInt())
                for (i in 0 until count) {
                    val x=(i+.5f)*length/count-length/2
                    for (floor in 0 until max(1,floor(h/3.2f).toInt())) {
                        val y=.95f+floor*3.2f
                        if (y+1.65f>h-.3f) continue
                        box(x,y,depth/2+.035f,.95f,1.55f,.07f,0x41494A)
                        box(x,y+1.55f,depth/2+.07f,1.19f,.13f,.15f,0xC0AD8D)
                        box(x,y,depth/2+.08f,1.12f,.09f,.17f,0xA3947C)
                    }
                }
                glPopMatrix()
            }
            box(0f,.48f,d/2+.055f,1.30f,2.30f,.11f,0x554332)
        }
        glPopMatrix()
    }
    fun draw(key: CityKey) {
        for (p in CityDecor.inChunk(key.x,key.z)) prop(p)
        for (place in CityPlaces.all) {
            if (CityKey.at(place.door.x,place.door.z)==key) sign(place)
            if (place.kind in setOf(CityPlaces.Kind.TOWN_HALL,CityPlaces.Kind.OFFICE,
                    CityPlaces.Kind.CATHEDRAL,CityPlaces.Kind.CHURCH,CityPlaces.Kind.ACADEMY) &&
                CityKey.at(place.center.x,place.center.z)==key) tower(place)
        }
    }
}
