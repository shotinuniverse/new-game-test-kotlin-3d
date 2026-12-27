package game.client

import game.shared.SkyState
import game.shared.Stable
import game.shared.Terrain
import game.shared.WeatherState
import game.shared.WorldCollision
import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import kotlin.math.cos
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Dynamic projected shadows for the compatibility renderer.
 *
 * Sun shadows are the actual projection of caster geometry along the current world-space sun
 * direction onto the terrain: tall buildings/trees cast long shadows near sunrise/sunset and
 * short ones at noon. After sundown the same routine projects nearby characters/trees away
 * from the nearest lanterns instead. Soft blobs use a centre-to-edge alpha falloff; building
 * footprints use a convex hull of the base and projected roof corners.
 */
internal object DynamicShadows {
    data class Character(val x: Float, val y: Float, val z: Float, val radius: Float, val height: Float)

    private data class Box(
        val x: Float, val y: Float, val z: Float,
        val width: Float, val height: Float, val depth: Float,
    )

    private val buildings: List<Box> by lazy {
        WorldCollision.town.map { Box(it.x, it.y, it.z, it.width, it.height, it.depth) } +
            WorldCollision.Building.entries.map { Box(it.x, 0f, 44f, 8.3f, 4.8f, 8.3f) } +
            listOf(Box(Stable.BARN_X, 0f, Stable.BARN_Z, Stable.BARN_WIDTH + 0.5f,
                Stable.RIDGE_HEIGHT, Stable.BARN_DEPTH + 0.4f))
    }
    private val smallSolids by lazy {
        WorldCollision.CUBES + WorldCollision.MERCHANT + WorldCollision.CHEST + WorldCollision.tents +
            WorldCollision.stable.filter { it.name == "Стог" || it.name == "Телега" || it.name == "Тюки сена" }
    }

    /** Relative strength of sun shadows: none at night/overcast, full in clear daylight. */
    fun sunStrength(sky: SkyState, weather: WeatherState): Float {
        if (sky.sunY <= 0.03f) return 0f
        val t = ((sky.sunY - 0.03f) / 0.17f).coerceIn(0f, 1f)
        return sky.daylight * weather.sunVisibility * t * t * (3f - 2f * t)
    }

    /** Lanterns take over exactly where StreetLighting turns on: dusk to dawn. */
    fun lampStrength(sky: SkyState): Float = ((0.75f - sky.daylight) / 0.55f).coerceIn(0f, 1f)

    /** Ground point where a point at [topY] casts its sun shadow. */
    fun projectSun(x: Float, topY: Float, z: Float, groundY: Float, sky: SkyState): FloatArray {
        val sy = max(sky.sunY, 0.025f)
        var t = ((topY - groundY) / sy).coerceIn(0f, 36f)
        var px = x - sky.sunX * t
        var pz = z - sky.sunZ * t
        val targetGround = Terrain.walkingHeight(px, pz)
        t = ((topY - targetGround) / sy).coerceIn(0f, 36f)
        px = x - sky.sunX * t
        pz = z - sky.sunZ * t
        return floatArrayOf(px, Terrain.walkingHeight(px, pz), pz)
    }

    /** Ground point where a point at [topY] casts a shadow from a lantern at (lx, ly, lz). */
    fun projectLamp(lx: Float, ly: Float, lz: Float, x: Float, topY: Float, z: Float, groundY: Float): FloatArray? {
        val denom = ly - topY
        if (denom <= 0.05f) return null
        val s = (ly - groundY) / denom
        if (s <= 0.01f || s > 12f) return null
        val px = lx + (x - lx) * s
        val pz = lz + (z - lz) * s
        return floatArrayOf(px, Terrain.walkingHeight(px, pz), pz)
    }

    // Closed silhouettes for the depth pass. Actor widths taper at the head and feet.
    fun casters(camera: Vector3f, actors: List<Character>) {
        fun box(x:Float,y:Float,z:Float,w:Float,h:Float,d:Float) {
            if (sq(x-camera.x)+sq(z-camera.z)>64f*64f) return
            val a=x-w*.5f; val b=x+w*.5f; val c=z-d*.5f; val e=z+d*.5f
            fun wall(u:Float,v:Float,r:Float,t:Float) {
                glVertex3f(u,y,v); glVertex3f(r,y,t)
                glVertex3f(r,y+h,t); glVertex3f(u,y+h,v)
            }
            wall(a,c,b,c); wall(b,c,b,e); wall(b,e,a,e); wall(a,e,a,c)
            fun cap(level:Float) {
                glVertex3f(a,level,c); glVertex3f(b,level,c)
                glVertex3f(b,level,e); glVertex3f(a,level,e)
            }
            cap(y+h); cap(y)
        }
        for (b in buildings) {
            if (b.x==Stable.BARN_X && b.z==Stable.BARN_Z) {
                for(i in -4..4) box(b.x+i*.55f,3.65f,b.z,.56f,1.7f-.33f*kotlin.math.abs(i),b.depth)
            } else box(b.x,b.y,b.z,b.width,b.height,b.depth)
        }
        for (a in actors) {
            val w=a.radius
            box(a.x,a.y,a.z,w*.76f,a.height*.46f,w*.68f)
            box(a.x,a.y+a.height*.46f,a.z,w*1.36f,a.height*.39f,w*.88f)
            box(a.x,a.y+a.height*.85f,a.z,.22f,a.height*.15f,.23f)
        }
    }

    fun draw(camera: Vector3f, sky: SkyState, weather: WeatherState, characters: List<Character> = emptyList()) {
        val sun = sunStrength(sky, weather)
        val lamps = lampStrength(sky)
        if (sun <= 0.01f && lamps <= 0.01f) return

        glPushAttrib(GL_ENABLE_BIT or GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT or GL_CURRENT_BIT or GL_FOG_BIT)
        glDisable(GL_TEXTURE_2D)
        glDisable(GL_CULL_FACE)
        glDisable(GL_FOG)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDepthMask(false)
        glDepthFunc(GL_LEQUAL)

        if (sun > 0.01f) {
            // Tree shadows: elongated soft blobs from the trunk top to its ground projection.
            for (tree in WorldCollision.trees) {
                if (sq(tree.x - camera.x) + sq(tree.z - camera.z) > 48f * 48f) continue
                val base = Terrain.walkingHeight(tree.x, tree.z)
                val tip = projectSun(tree.x, tree.y + tree.height, tree.z, base, sky)
                blob(tree.x, tree.z, tip[0], tip[2], (tree.height * 0.22f).coerceIn(0.45f, 1.25f), sun * 0.22f)
            }
            // Small solid props (crates, stalls, barrels, tent bodies).
            for (solid in smallSolids) {
                if (sq(solid.x - camera.x) + sq(solid.z - camera.z) > 48f * 48f) continue
                val base = Terrain.walkingHeight(solid.x, solid.z)
                val tip = projectSun(solid.x, solid.y + solid.height, solid.z, base, sky)
                blob(solid.x, solid.z, tip[0], tip[2], max(solid.width, solid.depth) * 0.42f, sun * 0.20f)
            }
            // Large buildings: convex hull of the footprint and clipped roof projection.
            if (!SunMap.active) for (b in buildings) {
                if (sq(b.x - camera.x) + sq(b.z - camera.z) > 72f * 72f) continue
                val hull = ArrayList<FloatArray>(8)
                val hw = b.width * 0.5f
                val hd = b.depth * 0.5f
                val topY = b.y + b.height
                for (sx in intArrayOf(-1, 1)) for (sz in intArrayOf(-1, 1)) {
                    val x = b.x + sx * hw
                    val z = b.z + sz * hd
                    val base = Terrain.walkingHeight(x, z)
                    hull += floatArrayOf(x, base + 0.045f, z)
                    val tip = projectSun(x, topY, z, base, sky)
                    hull += floatArrayOf(tip[0], tip[1] + 0.045f, tip[2])
                }
                val poly = convexHull(hull)
                if (poly.size >= 3) {
                    val distance = sqrt(sq(b.x - camera.x) + sq(b.z - camera.z))
                    val fade = 1f - ((distance - 45f) / 27f).coerceIn(0f, 1f)
                    drawDrapedHull(poly, sun * 0.24f * fade)
                }
            }
            // Characters (player, NPC, enemies, remotes) cast soft person-shaped blobs.
            if (!SunMap.active) for (c in characters) {
                if (sq(c.x - camera.x) + sq(c.z - camera.z) > 36f * 36f) continue
                val tip = projectSun(c.x, c.y + c.height, c.z, c.y, sky)
                blob(c.x, c.z, tip[0], tip[2], c.radius, sun * 0.32f)
            }
        }

        for (c in characters) {
            if (sq(c.x-camera.x)+sq(c.z-camera.z)>24f*24f) continue
            val gap = max(0f,c.y-Terrain.walkingHeight(c.x,c.z))
            if(gap<1f) blob(c.x,c.z,c.x+.045f,c.z,c.radius*.92f,.34f*(1f-gap))
        }

        // At night lanterns replace the sun: casters near a lamp are projected away from it.
        if (lamps > 0.01f) {
            for ((lx, lz) in StreetLighting.posts) {
                val lg = Terrain.walkingHeight(lx, lz)
                val ly = lg + 2.75f
                for (c in characters) {
                    if (sq(c.x - lx) + sq(c.z - lz) > 7.5f * 7.5f) continue
                    if (sq(c.x - lx) + sq(c.z - lz) < 0.04f) continue
                    if (c.y + c.height >= ly - 0.05f) continue
                    val tip = projectLamp(lx, ly, lz, c.x, c.y + c.height, c.z, c.y) ?: continue
                    blob(c.x, c.z, tip[0], tip[2], c.radius * 0.9f, lamps * 0.36f)
                }
                for (tree in WorldCollision.trees) {
                    if (sq(tree.x - lx) + sq(tree.z - lz) > 7.5f * 7.5f) continue
                    if (tree.y + tree.height >= ly - 0.05f) continue
                    val tip = projectLamp(lx, ly, lz, tree.x, tree.y + tree.height, tree.z,
                        Terrain.walkingHeight(tree.x, tree.z)) ?: continue
                    blob(tree.x, tree.z, tip[0], tip[2], (tree.height * 0.2f).coerceIn(0.4f, 1.0f), lamps * 0.28f)
                }
            }
        }
        glPopAttrib()
    }

    private fun sq(v: Float): Float = v * v
    private val scratchX = FloatArray(23 * 21)
    private val scratchY = FloatArray(23 * 21)
    private val scratchZ = FloatArray(23 * 21)

    private fun blob(bx: Float, bz: Float, tx: Float, tz: Float, radius: Float, alpha: Float) {
        val dx = tx - bx
        val dz = tz - bz
        val len = hypot(dx, dz)
        if (len < 0.03f || alpha <= 0.004f) return
        val ux = dx / len
        val uz = dz / len
        val ox = (bx + tx) * 0.5f
        val oz = (bz + tz) * 0.5f
        val half = len * 0.5f + radius
        // Drape the ellipse over the terrain with a small ring grid. The previous single
        // fan connected the hills in the middle with huge triangles that pierced the ground
        // and left angular black wedges; rings of <=1.2 m follow the relief instead.
        val rings = (len / 1.1f).toInt().coerceIn(4, 22)
        val segments = (radius * 9f).toInt().coerceIn(8, 20)
        val stride = segments + 1
        for (ring in 0..rings) for (seg in 0..segments) {
            val r = ring.toFloat() / rings
            val a = seg.toFloat() / segments * 6.2831853f
            val along = cos(a) * r * half
            val side = sin(a) * r * radius
            val i = ring * stride + seg
            scratchX[i] = ox + ux * along - uz * side
            scratchZ[i] = oz + uz * along + ux * side
            scratchY[i] = pointY(scratchX[i],scratchZ[i])
        }
        glBegin(GL_QUADS)
        for (ring in 0 until rings) {
            val r0 = ring.toFloat() / rings
            val r1 = (ring + 1).toFloat() / rings
            for (seg in 0 until segments) {
                fun corner(r: Float, i: Int) {
                    glColor4f(0.035f, 0.045f, 0.075f, alpha * (1f - r * r))
                    glVertex3f(scratchX[i],scratchY[i],scratchZ[i])
                }
                val i = ring * stride + seg
                corner(r0,i); corner(r1,i+stride); corner(r1,i+stride+1); corner(r0,i+1)
            }
        }
        glEnd()
    }

    private fun pointY(x: Float, z: Float): Float = Terrain.walkingHeight(x, z) + 0.045f

    /** A coarse grid clipped to a convex hull, every vertex draped onto the terrain. */
    private fun drawDrapedHull(poly: List<FloatArray>, alpha: Float) {
        if (poly.size < 3 || alpha <= 0.004f) return
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (p in poly) {
            minX = minOf(minX, p[0]); maxX = maxOf(maxX, p[0])
            minZ = minOf(minZ, p[2]); maxZ = maxOf(maxZ, p[2])
        }
        val step = 0.9f
        val nx = ceil((maxX - minX) / step).toInt().coerceIn(1, 44)
        val nz = ceil((maxZ - minZ) / step).toInt().coerceIn(1, 44)
        glColor4f(0.035f, 0.045f, 0.075f, alpha)
        glBegin(GL_QUADS)
        for (ix in 0 until nx) {
            val x0 = minX + (maxX - minX) * ix / nx
            val x1 = minX + (maxX - minX) * (ix + 1) / nx
            for (iz in 0 until nz) {
                val z0 = minZ + (maxZ - minZ) * iz / nz
                val z1 = minZ + (maxZ - minZ) * (iz + 1) / nz
                if (!inside(poly, (x0 + x1) * 0.5f, (z0 + z1) * 0.5f)) continue
                glVertex3f(x0, pointY(x0, z0), z0)
                glVertex3f(x1, pointY(x1, z0), z0)
                glVertex3f(x1, pointY(x1, z1), z1)
                glVertex3f(x0, pointY(x0, z1), z1)
            }
        }
        glEnd()
    }

    private fun inside(poly: List<FloatArray>, x: Float, z: Float): Boolean {
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[(i + 1) % poly.size]
            if ((b[0] - a[0]) * (z - a[2]) - (b[2] - a[2]) * (x - a[0]) < -0.001f) return false
        }
        return true
    }

    private fun convexHull(points: List<FloatArray>): List<FloatArray> {
        val pts = points.sortedWith(compareBy<FloatArray> { it[0] }.thenBy { it[2] })
        fun cross(o: FloatArray, a: FloatArray, b: FloatArray) =
            (a[0] - o[0]) * (b[2] - o[2]) - (a[2] - o[2]) * (b[0] - o[0])
        val lower = ArrayList<FloatArray>()
        for (p in pts) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower.last(), p) <= 0f) lower.removeAt(lower.size - 1)
            lower += p
        }
        val upper = ArrayList<FloatArray>()
        for (p in pts.asReversed()) {
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper.last(), p) <= 0f) upper.removeAt(upper.size - 1)
            upper += p
        }
        lower.removeAt(lower.size - 1); upper.removeAt(upper.size - 1)
        lower.addAll(upper)
        return lower
    }
}
