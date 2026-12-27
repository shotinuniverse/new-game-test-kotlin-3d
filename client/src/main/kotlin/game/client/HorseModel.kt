package game.client

import org.lwjgl.opengl.GL11.*
import org.joml.Matrix4f
import kotlin.math.*

internal object HorseModel {
    data class Step(val travel:Float, val lift:Float)

    // During stance the hoof moves back at constant speed. The return curve has
    // zero vertical velocity at both ends to avoid a snap at ground contact.
    fun step(phase:Float, speed:Float, gallop:Boolean, jump:Boolean, front:Boolean, right:Boolean):Step {
        if (jump) return if(front) Step(-.19f,.49f) else Step(-.33f,.24f)
        val trot = ((speed-.26f)/.21f).coerceIn(0f,1f)
        val offset = if(gallop) (if(front) 0f else .48f)+(if(right) .13f else 0f)
            else (if(right) .5f else 0f)+(if(front) 0f else .25f+.25f*trot)
        val cycle = phase/(2f*PI.toFloat())+offset
        val t = cycle-floor(cycle)
        val stance = if(gallop) .31f else .63f-.15f*trot
        val reach = if(gallop) .47f else min(.395f,speed*1.45f)
        if(t<=stance) return Step(reach*(1f-2f*t/stance),0f)
        val u=(t-stance)/(1f-stance)
        val lift=sin(PI.toFloat()*u)
        return Step(reach*(2f*u*u*(3f-2f*u)-1f), lift*lift*min(1f,speed*5f)*(if(gallop) .34f else .12f+.095f*trot))
    }

    fun draw(coat:Int, phase:Float, speed:Float, galloping:Boolean, airborne:Boolean, horseId:Long) {
        val path=if(coat==0x814D2A) "/meshes/bay.glb" else "/meshes/black.glb"
        val motion=speed.coerceIn(0f,1f)
        val breath=sin(phase+horseId.toFloat())
        val bounce=if(airborne) 0f else .006f*breath+sin(2f*phase)*motion*.036f
        val steps = Array(4) { index -> step(phase,motion,galloping,airborne,index < 2,index % 2 == 1) }
        GlbModels.pose(path) { name, bone ->
            when(name) {
                "body" -> bone.translateLocal(0f,bounce,0f)
                "neck" -> {
                    val nod=if(airborne) -.17f else breath*.034f+motion*.078f*sin(phase)
                    Matrix4f().translation(0f,1.54f+bounce,.56f).rotateX(nod)
                        .translate(0f,-1.54f,-.56f).mul(bone,bone)
                }
                "tail" -> Matrix4f().translation(0f,1.51f+bounce,-.85f)
                    .rotateZ(.13f*breath).rotateX(.47f*motion).translate(0f,-1.51f,.85f).mul(bone,bone)
                else -> {
                    val front=name.startsWith("F")
                    val right=!name.contains('-')
                    val (travel,lift)=steps[(if (front) 0 else 2) + if (right) 1 else 0]
                    val footZ=if(front) .54f else -.69f
                    val kneeZ=if(front) .56f else -.736f
                    val hipZ=if(front) .51f else -.62f
                    val dy=.99f+bounce-lift
                    val dz=footZ+travel-hipZ
                    val length=hypot(dy,dz)
                    val bend=sqrt(max(0f,.51f*.51f-length*length*.25f))*min(1f,lift*8f)
                    val sign=if(front) 1f else -1f
                    val ky=.56f+(bounce+lift)*.5f+sign*dz/length*bend
                    val kz=kneeZ+travel*.54f+sign*dy/length*bend*.79f
                    when {
                        name.endsWith("foot") -> bone.translateLocal(0f,lift,travel)
                        name.endsWith("knee") -> segment(bone,.16f,footZ,.56f,kneeZ,.16f+lift,footZ+travel,ky,kz)
                        else -> segment(bone,.56f,kneeZ,1.15f,hipZ,ky,kz,1.15f+bounce,hipZ)
                    }
                }
            }
        }
    }

    private fun segment(bone:Matrix4f, y:Float,z:Float, y2:Float,z2:Float,
                        py:Float,pz:Float, py2:Float,pz2:Float) {
        val angle=atan2(z2-z,y2-y)
        val ratio=hypot(py2-py,pz2-pz)/hypot(y2-y,z2-z)
        Matrix4f().translation(0f,py,pz).rotateX(atan2(pz2-pz,py2-py))
            .scale(1f,ratio,1f).rotateX(-angle).translate(0f,-y,-z).mul(bone,bone)
    }

    /** Мягкая овальная тень под свободной лошадью. */
    fun drawShadow() {
        glPushAttrib(GL_ENABLE_BIT or GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT or GL_CURRENT_BIT)
        try {
            glDisable(GL_TEXTURE_2D)
            glDisable(GL_ALPHA_TEST)
            glDisable(GL_FOG)
            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
            glDepthMask(false)
            val rx = 0.46f
            val rz = 0.92f
            val radii = floatArrayOf(0f, 0.42f, 0.72f, 0.9f, 1f)
            for (ring in 0 until radii.lastIndex) {
                val inner = radii[ring]
                val outer = radii[ring + 1]
                glBegin(GL_TRIANGLE_STRIP)
                for (i in 0..20) {
                    val a = i * 2f * kotlin.math.PI.toFloat() / 20f
                    val dx = cos(a)
                    val dz = sin(a)
                    glColor4f(0f, 0f, 0f, 0.37f * (1f - inner * inner) * (1f - inner * inner))
                    glVertex3f(dx * rx * inner, 0.021f, dz * rz * inner)
                    glColor4f(0f, 0f, 0f, 0.37f * (1f - outer * outer) * (1f - outer * outer))
                    glVertex3f(dx * rx * outer, 0.021f, dz * rz * outer)
                }
                glEnd()
            }
        } finally {
            glPopAttrib()
        }
    }
}
