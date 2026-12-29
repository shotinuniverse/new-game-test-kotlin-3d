package game.client

import org.lwjgl.opengl.GL11.*
import org.lwjgl.system.MemoryStack
import kotlin.math.*

/** A separate inspection scene. No city chunks or saved state are modified. */
internal class CityFacadeGallery : AutoCloseable {
    private val lists = IntArray(2)
    var page = 0
        private set
    var focused = -1
        private set
    fun changePage(delta: Int) {
        close()
        page = Math.floorMod(page+delta,CityFacadeSamples.PAGES)
        focused = -1
    }
    fun clearFocus() { focused = -1 }
    /** Eye and target for a close view of each street or courtyard house. */
    fun focus(delta: Int): FloatArray {
        val all=houses()
        focused=if (focused < 0) (if (delta > 0) 0 else all.lastIndex)
            else Math.floorMod(focused+delta,all.size)
        val house=all[focused]
        val angle=Math.toRadians(house.turn.toDouble()).toFloat()
        val nx=-sin(angle); val nz=-cos(angle)
        return floatArrayOf(house.x+nx*11f+cos(angle)*2.5f,3f,
            house.z+nz*11f-sin(angle)*2.5f,house.x,4.5f,house.z)
    }
    private data class House(val x: Float,val z: Float,val turn: Float,val plot: CityFacade.Plot)
    private fun houses() = buildList {
        if (page >= 3) {
            val plots=CityFacadeSamples.plots(page)
            for (row in 0..1) for (i in 0..3) {
                val plot=plots[row*4+i]
                add(House((i-1.5f)*12f,if (row == 0) -10f else 10f,
                    if (row == 0) 180f else 0f,plot))
            }
            add(House(-17f,25f,90f,plots[4].copy(width=12f,depth=6f,floors=2,style=CityFacade.Style.WING)))
            add(House(-4f,32f,0f,plots[5].copy(width=12f,depth=6f,floors=2,style=CityFacade.Style.WING)))
            return@buildList
        }
        if (page != 0) {
            val variants=if (page == 1) listOf(
                CityFacade.Variant.ARCADE,CityFacade.Variant.BALCONY,CityFacade.Variant.GATEWAY,CityFacade.Variant.MANSARD,
                CityFacade.Variant.BRICK,CityFacade.Variant.RUSTIC,CityFacade.Variant.GABLE,CityFacade.Variant.SHUTTERS
            ) else listOf(
                CityFacade.Variant.ARCADE,CityFacade.Variant.MANSARD,CityFacade.Variant.GATEWAY,CityFacade.Variant.BRICK,
                CityFacade.Variant.SHUTTERS,CityFacade.Variant.GABLE,CityFacade.Variant.RUSTIC,CityFacade.Variant.BALCONY
            )
            for (row in 0..1) for (i in 0..3) {
                val index=row*4+i
                val style=if (page == 1) {
                    if (index == 5 || index == 6 || index == 7) CityFacade.Style.WOOD else CityFacade.Style.STONE
                } else listOf(CityFacade.Style.SHOP,CityFacade.Style.CORNER,CityFacade.Style.STONE,
                    CityFacade.Style.FACTORY,CityFacade.Style.WOOD,CityFacade.Style.WING,
                    CityFacade.Style.WING,CityFacade.Style.CORNER)[index]
                add(House((i-1.5f)*12f,if (row == 0) -10f else 10f,if (row == 0) 180f else 0f,
                    CityFacade.Plot(100*page+index,11.2f,8f,
                        if (style == CityFacade.Style.WOOD || style == CityFacade.Style.WING) 2 else if (i%2==0) 3 else 2,
                        style,buildSet {
                            add(CityFacade.Side.FRONT); add(CityFacade.Side.BACK)
                            if (i == 0 || style == CityFacade.Style.CORNER) add(CityFacade.Side.LEFT)
                            if (i == 3 || style == CityFacade.Style.CORNER) add(CityFacade.Side.RIGHT)
                        },variants[index])))
            }
            add(House(-17f,25f,90f,CityFacade.Plot(310+page,12f,6f,2,CityFacade.Style.WING,
                variant=CityFacade.Variant.SHUTTERS)))
            add(House(-4f,32f,0f,CityFacade.Plot(320+page,12f,6f,2,CityFacade.Style.WING,
                variant=CityFacade.Variant.GABLE)))
            return@buildList
        }
        val styles = CityFacade.Style.entries
        for (row in 0..1) for (i in 0..4) {
            val style = styles[(i+row*3)%styles.size]
            add(House((i-2)*11.5f,if (row == 0) -10f else 10f,
                if (row == 0) 180f else 0f,
                CityFacade.Plot(10+row*5+i,10.8f,8f,if (i%2 == 0) 3 else 2,style,
                    buildSet {
                        add(CityFacade.Side.FRONT); add(CityFacade.Side.BACK)
                        if (i == 0 || style == CityFacade.Style.CORNER) add(CityFacade.Side.LEFT)
                        if (i == 4 || style == CityFacade.Style.CORNER) add(CityFacade.Side.RIGHT)
                    })))
        }
        add(House(-17f,25f,90f,CityFacade.Plot(31,12f,6f,2,CityFacade.Style.WING)))
        add(House(-4f,32f,0f,CityFacade.Plot(32,12f,6f,2,CityFacade.Style.WING)))
    }

    private fun color(c: Int, s: Float = 1f) {
        glColor3f((c shr 16 and 255)*s/255f,(c shr 8 and 255)*s/255f,(c and 255)*s/255f)
    }
    fun draw(blocks: Boolean = false) {
        org.lwjgl.opengl.GL20.glUseProgram(0)
        glDisable(GL_TEXTURE_2D)
        glDisable(GL_LIGHTING)
        glEnable(GL_DEPTH_TEST)
        glEnable(GL_FOG)
        glFogi(GL_FOG_MODE,GL_LINEAR)
        glFogf(GL_FOG_START,90f); glFogf(GL_FOG_END,145f)
        MemoryStack.stackPush().use { glFogfv(GL_FOG_COLOR,it.floats(.70f,.77f,.77f,1f)) }
        val index = if (blocks) 1 else 0
        if (lists[index] == 0) {
            val list = glGenLists(1)
            check(list != 0)
            lists[index] = list
            glNewList(list,GL_COMPILE)
            fun ground(x: Float,z: Float,w: Float,d: Float,y: Float,c: Int) {
                color(c)
                glBegin(GL_QUADS)
                glVertex3f(x-w/2,y,z-d/2); glVertex3f(x-w/2,y,z+d/2)
                glVertex3f(x+w/2,y,z+d/2); glVertex3f(x+w/2,y,z-d/2)
                glEnd()
            }
            ground(0f,0f,250f,250f,-.06f,0x777B5C)
            ground(0f,0f,82f,10f,-.02f,0x766F61)
            ground(0f,0f,75f,1.6f,.005f,0xA09780)
            ground(0f,23f,42f,19f,-.025f,0x8E846F)
            for (house in houses()) {
                glPushMatrix()
                glTranslatef(house.x,0f,house.z)
                glRotatef(house.turn,0f,1f,0f)
                if (blocks) {
                    SceneGeometry.box(0f,0f,0f,house.plot.width,
                        .62f+house.plot.floors*3.05f,house.plot.depth,0xA59376)
                    glPopMatrix()
                    continue
                }
                for (face in CityFacade.build(house.plot).faces) {
                    val a=face.points[0]; val b=face.points[1]; val c=face.points[2]
                    val ux=b.x-a.x; val uy=b.y-a.y; val uz=b.z-a.z
                    val vx=c.x-a.x; val vy=c.y-a.y; val vz=c.z-a.z
                    val nx=uy*vz-uz*vy; val ny=uz*vx-ux*vz; val nz=ux*vy-uy*vx
                    val length=sqrt(nx*nx+ny*ny+nz*nz).coerceAtLeast(.001f)
                    val shade=(.78f+.18f*abs(ny/length)+.10f*abs(nx/length)).coerceAtMost(1f)
                    color(face.color,shade)
                    glBegin(if (face.points.size == 3) GL_TRIANGLES else GL_QUADS)
                    for (p in face.points) glVertex3f(p.x,p.y,p.z)
                    glEnd()
                }
                glPopMatrix()
            }
            glEndList()
        }
        glCallList(lists[index])
        glPushMatrix()
        glTranslatef(30f,0f,23f)
        TownRenderer.drawReferenceHouse()
        glPopMatrix()
        glDisable(GL_FOG)
    }
    override fun close() {
        for (i in lists.indices) {
            if (lists[i] != 0) glDeleteLists(lists[i],1)
            lists[i] = 0
        }
    }
}
