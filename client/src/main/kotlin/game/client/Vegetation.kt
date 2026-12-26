package game.client

import game.shared.CreepCamp
import game.shared.Terrain
import game.shared.WorldCollision
import org.lwjgl.opengl.GL11.*
import kotlin.math.*
import kotlin.random.Random

// Display list vertex attributes: material (leaf, bark, grass) and wind displacement.
private const val LEAF = 1f
private const val BARK = 2f
private const val GRASS = 3f
private const val TAU = 6.2831855f

internal fun drawTuft(x: Int, z: Int) {
    val rng = Random(x*73856093 xor z*19349663)
    val patch = 0.5f + 0.25f*sin(x*0.72f+z*0.34f) + 0.25f*cos(z*0.96f-x*0.21f)
    repeat(4 + (patch*8).toInt()) {
        val px = x + rng.nextFloat()
        val pz = z + rng.nextFloat()
        if (Terrain.roadDistance(px,pz)<1.18f || (abs(px)<18f && pz in 21f..54f)) return@repeat
        if (abs(px+3f) < 1.42f && pz in -16.5f..-7.6f) return@repeat
        val h = Terrain.height(px,pz)
        val reeds = h in Terrain.WATER_LEVEL-0.12f..-0.08f
        if ((!reeds && h < -0.03f) || CreepCamp.radius(px,pz) < 4.2f || h > 1.55f) return@repeat
        val path = min(abs(px),abs(pz))
        if (!reeds && path < 1.01f && max(abs(px),abs(pz)) < 10f) return@repeat
        val growth = if (reeds) 0.65f else (0.07f+0.18f*patch)*(0.65f+0.6f*rng.nextFloat())*
            (path+0.12f).coerceAtMost(1f)
        val dry = rng.nextFloat()*0.33f + patch*0.23f
        val width = if (reeds) 0.024f else 0.009f + rng.nextFloat()*0.009f
        repeat(if (reeds) 8 else 6) {
            val a = rng.nextFloat()*TAU
            val dx = cos(a)
            val dz = sin(a)
            val length = growth*(0.48f+rng.nextFloat()*0.71f)
            val bx = px + dx*0.057f
            val bz = pz + dz*0.057f
            val by = Terrain.height(bx,bz)-0.014f
            val lean = length*(0.14f+0.42f*rng.nextFloat())
            glTexCoord2f(GRASS,0f)
            glColor3f(0.12f+dry*0.3f,0.28f+dry*0.35f,0.09f)
            glVertex3f(bx-dz*width,by,bz+dx*width)
            glVertex3f(bx+dz*width,by,bz-dx*width)
            glTexCoord2f(GRASS,length*0.19f)
            glColor3f(0.39f+dry,0.63f+dry*0.39f,0.18f+dry*0.22f)
            glVertex3f(bx+dx*lean,by+length,bz+dz*lean)
        }
        if (!reeds && growth > 0.17f && rng.nextFloat() < 0.033f) {
            val yellow = rng.nextBoolean()
            for (i in 0..4) {
                val a = i*TAU/5
                glTexCoord2f(GRASS,growth*0.19f)
                glColor3f(1f,0.56f,0.05f)
                glVertex3f(px,h+growth*0.86f,pz)
                glColor3f(1f,if (yellow) 0.82f else 0.97f,if (yellow) 0.13f else 0.86f)
                for (s in -1..1 step 2) {
                    glVertex3f(px+0.046f*cos(a+s*0.47f),h+growth*0.97f,pz+0.046f*sin(a+s*0.47f))
                }
            }
        }
    }
}

private val bark = TerrainColor(0.36f,0.225f,0.14f)
private val pineGreen = TerrainColor(0.12f,0.35f,0.21f)
private val deepGreen = TerrainColor(0.063f,0.129f,0.119f)
private val springGreen = TerrainColor(0.39f,0.435f,0.192f)

/** Each branch tapers between two rings. The trunk shares the collision centre. */
private fun branch(x: Float, y: Float, z: Float, tx: Float, ty: Float, tz: Float,
                   base: Float, tip: Float, sides: Int) {
    glTexCoord2f(BARK,0f)
    for (i in 0 until sides) {
        val a = i*TAU/sides
        val b = (i+1)*TAU/sides
        val ax = cos(a)
        val az = sin(a)
        val bx = cos(b)
        val bz = sin(b)
        bark.paint(0.84f-0.22f*ax-0.31f*az)
        glVertex3f(x+ax*base,y,z+az*base)
        glVertex3f(tx+ax*tip,ty,tz+az*tip)
        glVertex3f(x+bx*base,y,z+bz*base)
        glVertex3f(x+bx*base,y,z+bz*base)
        glVertex3f(tx+ax*tip,ty,tz+az*tip)
        glVertex3f(tx+bx*tip,ty,tz+bz*tip)
    }
}

internal fun drawTree(tree: WorldCollision.Solid, distant: Boolean = false) {
    val rng = Random(tree.x.toBits() xor tree.z.toBits())
    val h = tree.height * 1.65f
    val pine = tree.height > 4.85f || (tree.x > 0f && rng.nextFloat() < 0.55f)
    val x = tree.x
    val z = tree.z
    val y = tree.y
    branch(x,y,z,x,y+h*0.38f,z,0.225f,0.145f,9)
    branch(x,y+h*0.38f,z,x,y+h*0.96f,z,0.145f,0.019f,9)
    val warmth = rng.nextFloat()*0.27f
    val spring = if (sin(x*6.81f+z*4.96f) > 0.63f) TerrainColor(0.68f,0.405f,0.127f) else springGreen
    val count = if (distant) (if (pine) 32 else 15) else if (pine) 54 else 19
    for (i in 0 until count) {
        val t = i.toFloat()/count
        val a = i*2.39996f+0.29f*rng.nextFloat()
        val dx = cos(a)
        val dz = sin(a)
        val r = tree.height*1.18f*(if (pine) 0.245f*(1f-t)+0.025f else 0.265f*sqrt(1f-t))*(0.74f+0.41f*rng.nextFloat())
        val level = y+h*(if (pine) 0.34f+t*0.57f else 0.40f+t*0.46f)
        val cy = level+h*(if (pine) 0.045f else 0.125f)
        val cx = x+r*dx
        val cz = z+r*dz
        branch(x,level,z,cx,cy,cz,if (pine) 0.042f else 0.083f,0.014f,4)
        val light = 0.78f + t*0.38f - dx*0.09f - dz*0.15f
        if (pine) {
            for (j in 0..13 step (if (distant) 2 else 1)) {
                val f = j/14f
                val bx = x+r*f*dx
                val bz = z+r*f*dz
                val by = cy + 0.17f*(1f-f)
                val span = (0.07f+0.26f*(1f-t))*(1f-f*0.56f)
                val l = 0.12f+0.27f*(1f-t)*rng.nextFloat()
                glTexCoord2f(4f,0.028f*f)
                pineGreen.paint(light*0.65f)
                glVertex3f(bx-dz*span,by-0.08f,bz+dx*span)
                glVertex3f(bx+dz*span,by-0.08f,bz-dx*span)
                glTexCoord2f(4f,0.055f*f)
                pineGreen.paint(light*(1.1f+rng.nextFloat()*0.46f))
                glVertex3f(bx+dx*l,by-0.12f-rng.nextFloat()*0.19f,bz+dz*l)
            }
        } else {
            val size = h*(0.12f+0.058f*rng.nextFloat())
            val foliage = deepGreen.mix(spring, warmth+t*0.46f)
            // Overlapping folded sprays form an opaque centre and broken, sunlit edges.
            repeat(if (distant) 38 else 105) {
                val angle = rng.nextFloat()*TAU
                val u = cos(angle)
                val v = sin(angle)
                val dy = rng.nextFloat()*2f-1f
                val radius = sqrt(1f-dy*dy)*rng.nextFloat()
                val bx = cx+u*size*radius
                val bz = cz+v*size*radius
                val by = cy+size*dy*0.76f
                val width = size*(0.08f+0.16f*rng.nextFloat())
                val reach = size*(0.17f+0.21f*rng.nextFloat())
                val lit = light*(0.95f+0.27f*dy+0.31f*rng.nextFloat()-0.18f*v)
                val tipY = by+reach*(rng.nextFloat()-0.55f)
                for (side in -1..1 step 2) {
                    glTexCoord4f(LEAF,0.024f,-1f,0f)
                    foliage.paint(lit*0.66f)
                    glVertex3f(bx-u*reach,by-0.045f,bz-v*reach)
                    glTexCoord4f(LEAF,0.036f,0f,side.toFloat())
                    foliage.paint(lit*(1f+side*0.14f))
                    glVertex3f(bx-v*side*width,by+side*width*0.62f,bz+u*side*width)
                    glTexCoord4f(LEAF,0.052f,1f,0f)
                    glVertex3f(bx+u*reach,tipY,bz+v*reach)
                }
            }
        }
    }
}
