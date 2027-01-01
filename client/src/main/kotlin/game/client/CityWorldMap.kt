package game.client

import game.shared.*
import org.lwjgl.opengl.GL11.*
import kotlin.math.*

/** World-space plan of the same buildings, streets and furniture used in the city. */
internal class CityWorldMap {
    private val points=CityStreets.streets.flatMap { it.points }
    private val minX=points.minOf { it.x }-100f
    private val maxX=points.maxOf { it.x }+100f
    private val minZ=points.minOf { it.z }-100f
    private val maxZ=points.maxOf { it.z }+100f
    private var x=(minX+maxX)/2
    private var z=(minZ+maxZ)/2
    private var zoom=1f
    private var highlight=true
    private var objects=true
    private var planList=0
    private var planKey: List<Any> = emptyList()
    fun dispose() { if (planList!=0) glDeleteLists(planList,1); planList=0; planKey=emptyList() }

    fun reset() { x=(minX+maxX)/2; z=(minZ+maxZ)/2; zoom=1f; highlight=true; objects=true }
    private fun scale(w: Float,h: Float)=min(w/(maxX-minX),h/(maxZ-minZ))*zoom
    fun zoom(steps: Float,w: Float,h: Float,px: Float,py: Float) {
        val old=scale(w,h)
        x+=(px-w/2)/old; z+=(py-h/2)/old
        zoom=(zoom*1.5f.pow(steps)).coerceIn(1f,128f)
        val next=scale(w,h)
        x-=(px-w/2)/next; z-=(py-h/2)/next
        bound()
    }
    private fun bound() { x=x.coerceIn(minX,maxX); z=z.coerceIn(minZ,maxZ) }
    fun pan(dx: Float,dy: Float,w: Float,h: Float) { x-=dx/scale(w,h); z-=dy/scale(w,h); bound() }
    fun click(px: Float,py: Float,w: Float,h: Float,player: CityPoint): Boolean {
        if (py !in 12f..48f) return false
        when {
            px in 12f..48f -> zoom(1f,w,h,w/2,h/2)
            px in 54f..90f -> zoom(-1f,w,h,w/2,h/2)
            px in 96f..220f -> highlight=!highlight
            px in 226f..340f -> objects=!objects
            px in 346f..398f -> { x=player.x; z=player.z; zoom=max(zoom,32f); bound() }
            else -> return false
        }
        return true
    }

    fun draw(w: Float,h: Float, residents: List<CityMapActor>, player: CityPoint) {
        val s=scale(w,h)
        val ox=w/2-x*s; val oy=h/2-z*s
        val lx=max(minX,x-w/2/s); val rx=min(maxX,x+w/2/s)
        val lz=max(minZ,z-h/2/s); val rz=min(maxZ,z+h/2/s)
        Ui.rect(0f,0f,w,h,.16f,.24f,.27f,1f)
        fun vertex(p: CityPoint) { glVertex2f(ox+p.x*s,oy+p.z*s) }
        fun rect(a: Float,b: Float,c: Float,d: Float) {
            glVertex2f(ox+a*s,oy+b*s); glVertex2f(ox+c*s,oy+b*s)
            glVertex2f(ox+c*s,oy+d*s); glVertex2f(ox+a*s,oy+d*s)
        }
        val key=listOf(w,h,x,z,zoom,objects)
        val rebuild=key!=planKey || planList==0
        if (rebuild) {
            dispose()
            planList=glGenLists(1)
            planKey=key
            if (planList!=0) glNewList(planList,GL_COMPILE)
        }
        if (rebuild) {
        val step=if (s>2) 4 else 16
        glBegin(GL_QUADS)
        for (j in floor(lz/step).toInt()..floor(rz/step).toInt())
            for (i in floor(lx/step).toInt()..floor(rx/step).toInt()) {
                val a=i*step.toFloat(); val b=j*step.toFloat()
                if (CityTerrain.isWater(a+step/2f,b+step/2f)) glColor3f(.26f,.46f,.52f)
                else glColor3f(.57f,.56f,.43f)
                rect(a,b,a+step,b+step)
            }
        glEnd()
        for (road in CityStreets.streets) {
            glColor3f(if (road.primary) .48f else .40f,.37f,.30f)
            glBegin(GL_QUADS)
            for ((a,b) in road.points.zipWithNext()) {
                val len=hypot(b.x-a.x,b.z-a.z).coerceAtLeast(.01f)
                val dx=-(b.z-a.z)/len*road.halfWidth
                val dz=(b.x-a.x)/len*road.halfWidth
                vertex(CityPoint(a.x+dx,a.z+dz)); vertex(CityPoint(b.x+dx,b.z+dz))
                vertex(CityPoint(b.x-dx,b.z-dz)); vertex(CityPoint(a.x-dx,a.z-dz))
            }
            glEnd()
        }
        glColor3f(.52f,.46f,.35f)
        glBegin(GL_QUADS)
        for (yard in CityStreets.yards) for ((a,b) in yard.zipWithNext()) {
            val len=hypot(b.x-a.x,b.z-a.z).coerceAtLeast(.01f)
            val dx=-(b.z-a.z)/len*.65f; val dz=(b.x-a.x)/len*.65f
            vertex(CityPoint(a.x+dx,a.z+dz)); vertex(CityPoint(b.x+dx,b.z+dz))
            vertex(CityPoint(b.x-dx,b.z-dz)); vertex(CityPoint(a.x-dx,a.z-dz))
        }
        glEnd()
        glBegin(GL_QUADS)
        for (cz in floor(lz/64).toInt()-2..floor(rz/64).toInt()+2)
            for (cx in floor(lx/64).toInt()-2..floor(rx/64).toInt()+2) {
                if (objects) {
                    glColor3f(.36f,.30f,.25f)
                    for (poly in CityBuildings.footprints(cx,cz)) poly.forEach(::vertex)
                    for (p in CityDecor.inChunk(cx,cz)) {
                        when (p.kind) {
                            CityDecor.Kind.TREE -> glColor3f(.23f,.37f,.22f)
                            CityDecor.Kind.FOUNTAIN -> glColor3f(.23f,.53f,.64f)
                            else -> glColor3f(.69f,.43f,.19f)
                        }
                        val r=max(p.kind.radius,.6f)
                        rect(p.x-r,p.z-r,p.x+r,p.z+r)
                    }
                }
            }
        if (objects) for (site in CitySites.all) {
            glColor3f(.43f,.33f,.24f)
            val cx=site.building.x
            listOf(site.world(cx-4.15f,39.85f),site.world(cx+4.15f,39.85f),
                site.world(cx+4.15f,48.15f),site.world(cx-4.15f,48.15f)).forEach(::vertex)
        }
        glEnd()
        if (planList!=0) { glEndList(); glCallList(planList) }
        } else glCallList(planList)
        if (objects && s>3f) {
            val names=mapOf(CityDecor.Kind.DOGHOUSE to "Будка",CityDecor.Kind.COOP to "Курятник",
                CityDecor.Kind.WELL to "Колодец",CityDecor.Kind.FOUNTAIN to "Фонтан",
                CityDecor.Kind.STALL to "Прилавок",CityDecor.Kind.LAMP to "Фонарь")
            for (cz in floor(lz/64).toInt()..floor(rz/64).toInt())
                for (cx in floor(lx/64).toInt()..floor(rx/64).toInt())
                    for (p in CityDecor.inChunk(cx,cz)) {
                        val name=names[p.kind] ?: continue
                        val px=ox+p.x*s; val py=oy+p.z*s
                        if (px in 0f..w-60 && py in 55f..h-18) Ui.text(name,px+3,py+3,13f,1f,.92f,.72f)
                    }
        }
        if (highlight) {
            val r=(s*.38f).coerceIn(1.5f,6f)
            glColor3f(1f,.79f,.22f)
            glBegin(GL_QUADS)
            for (p in residents) {
                val px=ox+p.x*s; val py=oy+p.z*s
                if (px !in 0f..w || py !in 0f..h) continue
                glVertex2f(px-r,py-r); glVertex2f(px+r,py-r); glVertex2f(px+r,py+r); glVertex2f(px-r,py+r)
            }
            glEnd()
        }
        Ui.rect(ox+player.x*s-4,oy+player.z*s-4,8f,8f,1f,1f,1f,1f)
        for ((left,label) in listOf(12f to "+",54f to "−",96f to "Жители ${if (highlight) "✓" else ""}",
            226f to "Объекты ${if (objects) "✓" else ""}",346f to "Вы")) {
            val width=when (left) { 96f -> 124f; 226f -> 114f; 346f -> 52f; else -> 36f }
            Ui.rect(left,12f,width,36f,.06f,.08f,.1f,.94f)
            Ui.text(label,left+7,19f,17f,1f,1f,1f)
        }
    }
}
