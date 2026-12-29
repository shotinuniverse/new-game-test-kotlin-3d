package game.client

import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GLCapabilities
import org.lwjgl.opengl.GL11.*
import kotlin.math.*

/** Reuse complete poses across residents sharing a wardrobe and animation frame. */
internal object CityCrowdModels {
    private var context: GLCapabilities? = null
    private val lists=HashMap<Int,Int>()
    private val warmed=HashSet<Int>()

    fun dispose() {
        if (context === GL.getCapabilities()) for (list in lists.values) glDeleteLists(list,1)
        lists.clear()
        warmed.clear()
        context=null
    }

    fun draw(model: SkeletalModel, variant: Int, moving: Boolean, running: Boolean,
             phase: Float, distant: Boolean) {
        val current=GL.getCapabilities()
        if (context !== current) {
            context=current
            lists.clear()
            warmed.clear()
        }
        val mode=if (running && moving) 2 else if (moving) 1 else 0
        val frames=if (distant) { if (mode==0) 1 else 4 }
            else if (mode==1) 8 else if (mode==2) 6 else 2
        val frame=Math.floorMod(floor(phase/(2*PI)*frames).toInt(),frames)
        val key=variant*256+mode*32+frame+(if (distant) 128 else 0)
        val cached=lists[key]
        if (cached!=null) { glCallList(cached); return }
        val pose=frame*2*PI.toFloat()/frames
        fun full() {
            val state=if (mode==2) SkeletalAnimator.State.SPRINT else if (mode==1)
                SkeletalAnimator.State.WALK else SkeletalAnimator.State.IDLE
            SkeletalAnimator.animate(model,state,pose,0f)
            model.head.animRot.x+=.17f
            model.draw()
        }
        // Clothing has its own display lists. Initialize them outside a list compilation.
        if (!distant && warmed.add(model.wardrobe.code)) { full(); return }
        val list=glGenLists(1)
        if (list==0) { if (distant) simple(variant,mode,pose) else full(); return }
        glNewList(list,GL_COMPILE)
        try { if (distant) simple(variant,mode,pose) else full() }
        finally { glEndList() }
        lists[key]=list
        glCallList(list)
    }

    private fun simple(variant: Int, mode: Int, phase: Float) {
        fun box(x: Float,y: Float,z: Float,w: Float,h: Float,d: Float, rgb: Int) {
            val r=(rgb shr 16 and 255)/255f
            val g=(rgb shr 8 and 255)/255f
            val b=(rgb and 255)/255f
            val a=x-w/2; val c=x+w/2; val lo=y; val hi=y+h
            val f=z+d/2; val back=z-d/2
            glBegin(GL_QUADS)
            glColor3f(r,g,b)
            glVertex3f(a,lo,f); glVertex3f(c,lo,f); glVertex3f(c,hi,f); glVertex3f(a,hi,f)
            glColor3f(r*.77f,g*.77f,b*.77f)
            glVertex3f(c,lo,back); glVertex3f(a,lo,back); glVertex3f(a,hi,back); glVertex3f(c,hi,back)
            glVertex3f(a,lo,back); glVertex3f(a,lo,f); glVertex3f(a,hi,f); glVertex3f(a,hi,back)
            glColor3f(r*.88f,g*.88f,b*.88f)
            glVertex3f(c,lo,f); glVertex3f(c,lo,back); glVertex3f(c,hi,back); glVertex3f(c,hi,f)
            glColor3f(r,g,b)
            glVertex3f(a,hi,f); glVertex3f(c,hi,f); glVertex3f(c,hi,back); glVertex3f(a,hi,back)
            glVertex3f(a,lo,back); glVertex3f(c,lo,back); glVertex3f(c,lo,f); glVertex3f(a,lo,f)
            glEnd()
        }
        val coat=if (variant==6) 0x283445 else listOf(0x303641,0x49372c,0x696049,0x343f3c,0x51434a,0x72644e)[variant%6]
        val swing=if (mode==0) 0f else sin(phase)*(if (mode==2) 35f else 22f)
        for (side in listOf(-1f,1f)) {
            glPushMatrix()
            glTranslatef(side*.09f,.88f,0f)
            glRotatef(side*swing,1f,0f,0f)
            box(0f,-.78f,0f,.14f,.78f,.16f,0x29292b)
            box(0f,-.88f,.035f,.15f,.15f,.23f,0x332820)
            glPopMatrix()
            glPushMatrix()
            glTranslatef(side*.23f,1.37f,0f)
            glRotatef(-side*swing,1f,0f,0f)
            box(0f,-.49f,0f,.14f,.49f,.17f,coat)
            box(0f,-.58f,0f,.12f,.12f,.13f,0xb78e74)
            glPopMatrix()
        }
        box(0f,.77f,0f,.39f,.62f,.23f,coat)
        box(0f,1.39f,0f,.22f,.26f,.22f,0xb78e74)
        if (variant%3!=1) {
            box(0f,1.63f,0f,.34f,.045f,.33f,0x292526)
            box(0f,1.67f,0f,.23f,.16f,.23f,0x292526)
        }
    }
}
