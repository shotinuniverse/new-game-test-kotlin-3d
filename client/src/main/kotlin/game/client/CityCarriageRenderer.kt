package game.client

import game.shared.CityCarriages
import game.shared.CityTerrain
import game.shared.EntitySnapshot
import org.lwjgl.opengl.GL11.*
import org.joml.Matrix4f
import kotlin.math.*

/** Exterior carriage models. Only nearby combinations use the animated horse mesh. */
internal class CityCarriageRenderer {
    private data class View(var from: CityCarriages.VehiclePose,var target: CityCarriages.VehiclePose,
        var received: Double,val type: String, var fullDetail: Boolean = true)
    private val views=linkedMapOf<Long,View>()
    private var lastStates: List<EntitySnapshot>?=null
    fun apply(states: List<EntitySnapshot>) {
        if (lastStates===states) return
        lastStates=states
        val cars=states.filter { it.vehicle!=null }
        views.keys.retainAll(cars.map { it.id }.toSet())
        val now=org.lwjgl.glfw.GLFW.glfwGetTime()
        for (car in cars) {
            val pose=car.vehicle ?: continue
            val view=views[car.id]
            if (view==null) views[car.id]=View(pose,pose,now,car.type)
            else {
                view.from=sample(view,now)
                view.target=pose
                view.received=now
            }
        }
    }
    private fun sample(view: View,now: Double): CityCarriages.VehiclePose {
        val t=((now-view.received)/.1).toFloat().coerceIn(0f,1f)
        fun pose(a: CityCarriages.Pose,b: CityCarriages.Pose): CityCarriages.Pose {
            val angle=atan2(sin(b.yaw-a.yaw),cos(b.yaw-a.yaw))
            return CityCarriages.Pose(a.x+(b.x-a.x)*t,a.z+(b.z-a.z)*t,a.yaw+angle*t)
        }
        val a=view.from; val b=view.target
        return CityCarriages.VehiclePose(pose(a.body,b.body),pose(a.horse,b.horse),
            a.wheelAngle+(b.wheelAngle-a.wheelAngle)*t,b.speed,a.cargo+(b.cargo-a.cargo)*t)
    }

    private fun color(c: Int) = glColor3f((c shr 16 and 255)/255f,(c shr 8 and 255)/255f,(c and 255)/255f)
    private fun box(x: Float,y: Float,z: Float,w: Float,h: Float,d: Float,c: Int) {
        color(c)
        val a=x-w/2; val b=x+w/2; val l=z-d/2; val r=z+d/2
        val v=arrayOf(floatArrayOf(a,y,l),floatArrayOf(b,y,l),floatArrayOf(b,y,r),floatArrayOf(a,y,r),
            floatArrayOf(a,y+h,l),floatArrayOf(b,y+h,l),floatArrayOf(b,y+h,r),floatArrayOf(a,y+h,r))
        glBegin(GL_QUADS)
        for (face in arrayOf(intArrayOf(0,1,5,4),intArrayOf(1,2,6,5),intArrayOf(2,3,7,6),
            intArrayOf(3,0,4,7),intArrayOf(4,5,6,7),intArrayOf(0,3,2,1)))
            for (i in face) glVertex3fv(v[i])
        glEnd()
    }
    private fun oval(x: Float,y: Float,z: Float,rx: Float,ry: Float,rz: Float,c: Int) {
        color(c)
        for (row in 0 until 6) {
            glBegin(GL_QUAD_STRIP)
            for (col in 0..10) for (r in listOf(row,row+1)) {
                val lat=-PI/2+PI*r/6
                val lon=2*PI*col/10
                glVertex3f(x+rx*(cos(lat)*cos(lon)).toFloat(),y+ry*sin(lat).toFloat(),
                    z+rz*(cos(lat)*sin(lon)).toFloat())
            }
            glEnd()
        }
    }
    private fun wheel(x: Float,z: Float,r: Float,angle: Float) {
        glPushMatrix()
        glTranslatef(x,r,z)
        glRotatef(angle*180f/PI.toFloat(),1f,0f,0f)
        color(0x47372b)
        for (i in 0 until 16) {
            val a=i*2*PI/16; val b=(i+1)*2*PI/16
            glBegin(GL_QUADS)
            for (xx in listOf(-.065f,.065f)) {
                glVertex3f(xx,cos(a).toFloat()*r,sin(a).toFloat()*r)
                glVertex3f(xx,cos(b).toFloat()*r,sin(b).toFloat()*r)
                glVertex3f(xx,cos(b).toFloat()*(r-.09f),sin(b).toFloat()*(r-.09f))
                glVertex3f(xx,cos(a).toFloat()*(r-.09f),sin(a).toFloat()*(r-.09f))
            }
            glVertex3f(-.065f,cos(a).toFloat()*r,sin(a).toFloat()*r)
            glVertex3f(.065f,cos(a).toFloat()*r,sin(a).toFloat()*r)
            glVertex3f(.065f,cos(b).toFloat()*r,sin(b).toFloat()*r)
            glVertex3f(-.065f,cos(b).toFloat()*r,sin(b).toFloat()*r)
            glEnd()
        }
        for (i in 0 until 8) {
            glPushMatrix(); glRotatef(i*45f,1f,0f,0f)
            box(0f,0f,0f,.08f,r-.06f,.065f,0x805538)
            glPopMatrix()
        }
        box(0f,-.10f,0f,.24f,.20f,.20f,0x9c7942)
        glPopMatrix()
    }
    private fun drawBody(p: CityCarriages.VehiclePose, freight: Boolean) {
        val b=p.body
        val ground=CityTerrain.walkingHeight(b.x,b.z)
        glPushMatrix()
        glTranslatef(b.x,ground,b.z)
        glRotatef(b.yaw*180f/PI.toFloat(),0f,1f,0f)
        val dx=sin(b.yaw)*.85f; val dz=cos(b.yaw)*.85f
        val slope=CityTerrain.walkingHeight(b.x+dx,b.z+dz)-CityTerrain.walkingHeight(b.x-dx,b.z-dz)
        glRotatef(-atan2(slope,1.7f)*180f/PI.toFloat(),1f,0f,0f)
        for (z in listOf(-.83f,.83f)) {
            box(0f,.42f,z,1.9f,.12f,.12f,0x403934)
            for (x in listOf(-.98f,.98f)) wheel(x,z,.48f,p.wheelAngle)
        }
        box(0f,.56f,0f,1.7f,.16f,2.35f,0x705038)
        if (freight) {
            for (x in listOf(-.81f,.81f)) for (y in listOf(.77f,1.02f))
                box(x,y,-.22f,.10f,.19f,1.85f,0x89603c)
            box(0f,.78f,-1.11f,1.7f,.48f,.10f,0x795338)
            for ((index,z) in listOf(-.73f,-.05f).withIndex()) {
                if (p.cargo<=(index*.5f)) continue
                box(0f,.75f,z,1.16f,.52f,.58f,0x93734f)
                box(0f,1.27f,z,1.18f,.045f,.59f,0x62442d)
            }
        } else {
            box(0f,.74f,-.32f,1.65f,.45f,1.65f,0x4d3030)
            box(0f,1.17f,-.99f,1.66f,.63f,.16f,0x633d36)
            for (x in listOf(-.78f,.78f)) box(x,1.16f,-.39f,.12f,.31f,1.34f,0x633d36)
            box(0f,1.19f,-.51f,1.36f,.14f,.69f,0x8d4c42)
        }
        box(0f,.94f,.85f,1.45f,.16f,.57f,0x6b4931)
        // Driver, seated facing the horse.
        oval(0f,1.43f,.82f,.25f,.35f,.19f,0x414d50)
        oval(0f,1.81f,.84f,.145f,.18f,.145f,0xb58965)
        oval(0f,1.97f,.84f,.26f,.045f,.25f,0x42362b)
        box(0f,1.97f,.84f,.27f,.18f,.27f,0x42362b)
        for (x in listOf(-.22f,.22f)) {
            box(x,1.28f,1.04f,.13f,.22f,.44f,0x414d50)
            box(x*.65f,.65f,1.07f,.17f,.45f,.20f,0x393437)
        }
        // Shafts extend forward from the front axle.
        for (x in listOf(-.66f,.66f)) box(x,.77f,1.84f,.075f,.09f,2.0f,0x785137)
        glPopMatrix()
    }
    private fun distantVehicle(p: CityCarriages.VehiclePose,freight: Boolean) {
        val b=p.body
        glPushMatrix()
        glTranslatef(b.x,CityTerrain.walkingHeight(b.x,b.z),b.z)
        glRotatef(b.yaw*180f/PI.toFloat(),0f,1f,0f)
        box(0f,.55f,0f,1.7f,.23f,2.3f,0x705038)
        box(0f,.78f,-.25f,1.55f,.72f,1.65f,if (freight) 0x93734f else 0x633d36)
        for (x in listOf(-.9f,.9f)) for (z in listOf(-.83f,.83f))
            box(x,0f,z,.15f,.95f,.85f,0x47372b)
        box(0f,1.12f,.85f,.42f,.63f,.35f,0x414d50)
        box(0f,1.75f,.85f,.24f,.28f,.24f,0xb58965)
        for (x in listOf(-.66f,.66f)) box(x,.77f,1.84f,.075f,.09f,2f,0x785137)
        glPopMatrix()
        val h=p.horse
        glPushMatrix()
        glTranslatef(h.x,CityTerrain.walkingHeight(h.x,h.z),h.z)
        glRotatef(h.yaw*180f/PI.toFloat(),0f,1f,0f)
        val c=0x814d2a
        box(0f,.90f,0f,.64f,.65f,1.42f,c)
        box(0f,1.35f,.52f,.39f,.61f,.40f,c)
        box(0f,1.70f,.77f,.36f,.30f,.64f,c)
        box(0f,.68f,-.77f,.14f,.72f,.18f,0x493126)
        for (x in listOf(-.23f,.23f)) for (z in listOf(-.48f,.48f)) {
            glPushMatrix()
            glTranslatef(x,1.02f,z)
            glRotatef(sin(p.wheelAngle+x*4f+z*3f)*15f,1f,0f,0f)
            box(0f,-1.02f,0f,.15f,1.02f,.17f,c)
            glPopMatrix()
        }
        glPopMatrix()
    }
    fun draw(eye: org.joml.Vector3f, frustum: Matrix4f, loaded: (Float,Float)->Boolean) {
        glPushAttrib(GL_CURRENT_BIT or GL_ENABLE_BIT)
        glDisable(GL_TEXTURE_2D)
        val depot=CityCarriages.circuit.depot
        if (depot!=null && hypot(eye.x-depot.x,eye.z-depot.z)<70f && loaded(depot.x,depot.z)) {
            // Mark the loading entrance with stacked, banded packing cases.
            val x=depot.x+1.2f; val z=depot.z
            if (game.shared.CityDecor.canStand(x,z,.65f)) {
                glPushMatrix()
                glTranslatef(x,CityTerrain.walkingHeight(x,z),z)
                for ((cx,y) in listOf(-.32f to 0f,.32f to 0f,0f to .55f)) {
                    box(cx,y,0f,.60f,.53f,.65f,0x93734f)
                    for (dx in listOf(-.20f,.20f))
                        box(cx+dx,y+.01f,0f,.045f,.54f,.66f,0x62442d)
                }
                glPopMatrix()
            }
        }
        val now=org.lwjgl.glfw.GLFW.glfwGetTime()
        for ((id,state) in views) {
            val p=sample(state,now)
            val minX=minOf(p.body.x,p.horse.x)-1.35f
            val maxX=maxOf(p.body.x,p.horse.x)+1.35f
            val minZ=minOf(p.body.z,p.horse.z)-1.35f
            val maxZ=maxOf(p.body.z,p.horse.z)+1.35f
            if (!CityActorDetail.areaLoaded(minX,minZ,maxX,maxZ,loaded)) continue
            val distance=hypot(eye.x-p.body.x,eye.z-p.body.z)
            val range=CityActorDetail.range(RenderQuality.current)
            if (distance>range.far+20f) continue
            if (!frustum.testSphere(p.body.x,CityTerrain.walkingHeight(p.body.x,p.body.z)+1f,p.body.z,5f)) continue
            state.fullDetail=CityActorDetail.full(state.fullDetail,distance,range.full+4f)
            if (!state.fullDetail) {
                distantVehicle(p,state.type==CityCarriages.FREIGHT)
                continue
            }
            drawBody(p,state.type==CityCarriages.FREIGHT)
            glPushMatrix()
            glTranslatef(p.horse.x,CityTerrain.walkingHeight(p.horse.x,p.horse.z),p.horse.z)
            glRotatef(p.horse.yaw*180f/PI.toFloat(),0f,1f,0f)
            HorseModel.draw(0x814D2A,p.wheelAngle,p.speed,false,false,id)
            glPopMatrix()
        }
        glPopAttrib()
    }
}
