package game.client

import com.google.gson.Gson
import game.shared.CityTerrain
import game.shared.CitySites
import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Future
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.*

internal data class CityPiece(val points: Array<FloatArray>, val color: FloatArray, val h: Float)
internal data class CityKey(val x: Int, val z: Int) {
    fun distance(px: Float, pz: Float): Float =
        hypot((x + .5f)*SIZE - px, (z + .5f)*SIZE - pz)
    companion object {
        const val SIZE = 64f
        fun at(x: Float, z: Float) = CityKey(floor(x/SIZE).toInt(), floor(z/SIZE).toInt())
    }
}

/** CPU reads and facade generation run off-thread. GL resources belong to the render thread. */
internal class CityStream(private val directory: String = "city-test", private val facades: Boolean = true) : AutoCloseable {
    private val procedural get() = directory == "city-full" && facades
    private data class Chunk(val pieces: Array<CityPiece>, val parcels: List<CityFacadeParcel>, val far: FloatArray)
    private data class Entry(
        var future: Future<Chunk>?,
        var parcels: List<CityFacadeParcel> = emptyList(),
        var mediumFuture: Future<FloatArray>? = null,
        var nearFuture: Future<FloatArray>? = null,
        var mediumReady: Boolean = false,
        var detailed: Boolean = false,
        var detailFailed: Boolean = false,
        var lists: Int = 0,
        var visibility: Float = 0f,
        var detail: Float = 0f
    )
    private val worker = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(24), { task -> Thread(task, "city-chunk-reader").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy())
    private val entries = mutableMapOf<CityKey, Entry>()
    private val absent = mutableSetOf<CityKey>()
    private val gson = Gson()
    private val maxEntries = 96
    var failed = 0
        private set

    private fun mesh(parcels: List<CityFacadeParcel>, level: Int): FloatArray {
        val out=CityFacadeVertices()
        for (parcel in parcels) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val plot=parcel.plot() ?: continue
            val model=if (level == 2) CityFacade.build(plot) else CityFacade.simplified(plot,level == 1)
            parcel.append(plot,model,out)
        }
        return out.finish()
    }
    private fun read(key: CityKey): Chunk {
        val stream = javaClass.getResourceAsStream("/$directory/${key.x}_${key.z}.json")
            ?: return Chunk(emptyArray(),emptyList(),FloatArray(0))
        val pieces = stream.bufferedReader().use { gson.fromJson(it, Array<CityPiece>::class.java) }
        if (directory != "city-full") return Chunk(pieces,emptyList(),FloatArray(0))
        if (!facades) return Chunk(pieces.filterNot {
            CitySites.replaces((it.points[0][0]+it.points[3][0])*.5f,
                (it.points[0][2]+it.points[3][2])*.5f,it.color)
        }.toTypedArray(),emptyList(),FloatArray(0))
        val surveys=CityFacadeParcel.read(key).filter { it.plot() != null }
        val parcels=mutableListOf<CityFacadeParcel>()
        val remaining=pieces.filterNot {
            val parcel=if (it.h > 3f) surveys.firstOrNull { p -> p.matches(it) } else null
            if (parcel != null) {
                parcels.add(parcel)
                true
            } else CitySites.replaces((it.points[0][0]+it.points[3][0])*.5f,
                (it.points[0][2]+it.points[3][2])*.5f,it.color)
        }.toTypedArray()
        return Chunk(remaining,parcels,mesh(parcels,0))
    }

    private fun compileMesh(list: Int, vertices: FloatArray) {
        glNewList(list,GL_COMPILE)
        if (vertices.isNotEmpty()) {
            val buffer=MemoryUtil.memAllocFloat(vertices.size)
            try {
                buffer.put(vertices).flip()
                glPushClientAttrib(GL_CLIENT_VERTEX_ARRAY_BIT)
                glInterleavedArrays(GL_C3F_V3F,0,buffer)
                glDrawArrays(GL_TRIANGLES,0,vertices.size/6)
                glPopClientAttrib()
            } finally { MemoryUtil.memFree(buffer) }
        }
        glEndList()
    }

    fun draw(camera: Vector3f, dt: Float, quality: RenderQuality = RenderQuality.current) {
        val center = CityKey.at(camera.x, camera.z)
        val candidates = buildList {
            for (z in center.z-3..center.z+3) for (x in center.x-3..center.x+3) {
                val key = CityKey(x,z)
                if (key.distance(camera.x,camera.z) < 180f) add(key)
            }
        }.sortedBy { it.distance(camera.x,camera.z) }
        val wanted = candidates.toSet()
        absent.retainAll(wanted)
        val iter = entries.iterator()
        while (iter.hasNext()) {
            val (key, entry) = iter.next()
            if (key.distance(camera.x,camera.z) > 215f) {
                entry.visibility = (entry.visibility - dt*2.5f).coerceAtLeast(0f)
                if (entry.visibility == 0f) {
                    entry.future?.cancel(true)
                    entry.mediumFuture?.cancel(true)
                    entry.nearFuture?.cancel(true)
                    if (entry.lists != 0) glDeleteLists(entry.lists,4)
                    iter.remove()
                }
            }
        }
        for (key in candidates) {
            if (key in entries || key in absent || entries.size >= maxEntries ||
                worker.queue.remainingCapacity() == 0) continue
            val future = worker.submit<Chunk> { read(key) }
            entries[key] = Entry(future)
        }
        var compiled = 0
        for ((key, entry) in entries) {
            val future=entry.future
            if (entry.lists == 0 && future != null && future.isDone && compiled < 2) {
                val chunk = try { future.get() } catch (_: Exception) {
                    failed++
                    Chunk(emptyArray(),emptyList(),FloatArray(0))
                }
                entry.future=null
                if (chunk.pieces.isEmpty() && chunk.parcels.isEmpty()) {
                    absent.add(key)
                    continue
                }
                entry.parcels=chunk.parcels
                entry.lists = glGenLists(4)
                check(entry.lists != 0)
                if (procedural) {
                    glNewList(entry.lists, GL_COMPILE)
                    for (piece in chunk.pieces) drawPiece(piece,false)
                    glEndList()
                    compileMesh(entry.lists+1,chunk.far)
                } else {
                    for (lod in 0..1) {
                        glNewList(entry.lists+lod, GL_COMPILE)
                        for (piece in chunk.pieces) drawPiece(piece,lod == 1)
                        glEndList()
                    }
                }
                compiled++
            }
            if (entry.lists == 0) continue
            val distance = key.distance(camera.x,camera.z)
            val visible = if (distance < 195f) 1f else 0f
            entry.visibility = approach(entry.visibility, visible, dt*2.5f)
            if (procedural) {
                val detailDistance=hypot(distance,(camera.y-10f).coerceAtLeast(0f))
                val nearLimit=when (quality) {
                    RenderQuality.HIGH -> 75f
                    RenderQuality.BALANCED -> 55f
                    RenderQuality.LOW -> 0f
                }
                if (entry.parcels.isNotEmpty() && !entry.detailFailed) {
                    val parcels=entry.parcels
                    if (!entry.mediumReady && entry.mediumFuture == null && detailDistance < 120f &&
                        worker.queue.remainingCapacity() > 0)
                        entry.mediumFuture=worker.submit<FloatArray> { mesh(parcels,1) }
                    if (entry.mediumReady && !entry.detailed && entry.nearFuture == null &&
                        detailDistance < nearLimit+5f && nearLimit > 0f && worker.queue.remainingCapacity() > 0)
                        entry.nearFuture=worker.submit<FloatArray> { mesh(parcels,2) }
                    for (level in 1..2) {
                        val job=if (level == 1) entry.mediumFuture else entry.nearFuture
                        if (job == null || !job.isDone || compiled >= 2) continue
                        try {
                            compileMesh(entry.lists+level+1,job.get())
                            if (level == 1) entry.mediumReady=true else {
                                entry.detailed=true
                                entry.parcels=emptyList()
                            }
                        } catch (_: Exception) {
                            failed++
                            entry.detailFailed=true
                            entry.parcels=emptyList()
                        }
                        if (level == 1) entry.mediumFuture=null else entry.nearFuture=null
                        compiled++
                    }
                }
                val total=(entry.visibility*16).roundToInt().coerceIn(0,16)
                if (total == 0) continue
                val near=if (entry.detailed) ((nearLimit-detailDistance)/20f*16).roundToInt().coerceIn(0,total) else 0
                val mid=if (entry.mediumReady) ((115f-detailDistance)/20f*16).roundToInt().coerceIn(near,total) else 0
                glEnable(GL_POLYGON_STIPPLE)
                if (total < 16) mask(0,total) else mask(0,16)
                glCallList(entry.lists)
                if (near > 0) { mask(0,near); glCallList(entry.lists+3) }
                if (mid > near) { mask(near,mid); glCallList(entry.lists+2) }
                if (total > mid) { mask(mid,total); glCallList(entry.lists+1) }
                glDisable(GL_POLYGON_STIPPLE)
                continue
            }
            val detail = when {
                distance < 85f -> 1f
                distance > 105f -> 0f
                else -> entry.detail
            }
            entry.detail = approach(entry.detail, detail, dt*3f)
            // Complementary screen-space masks keep depth writes enabled throughout the fade.
            val total = (entry.visibility*16).roundToInt().coerceIn(0,16)
            val near = (entry.detail*total).roundToInt().coerceIn(0,total)
            if (total == 0) continue
            glEnable(GL_POLYGON_STIPPLE)
            if (near > 0) {
                mask(0, near)
                glCallList(entry.lists)
            }
            if (near < total) {
                mask(near, total)
                glCallList(entry.lists+1)
            }
            glDisable(GL_POLYGON_STIPPLE)
        }
        // Empty files need no persistent futures.
        val empty = entries.filter { (key, entry) -> entry.lists == 0 && key in absent }.keys
        for (key in empty) entries.remove(key)
        worker.purge()
    }

    private fun approach(value: Float, target: Float, step: Float) =
        if (value < target) min(target, value+step) else max(target, value-step)

    private fun mask(from: Int, until: Int) {
        MemoryStack.stackPush().use { stack ->
            val bytes = stack.malloc(128)
            for (y in 0 until 32) for (group in 0 until 4) {
                var bits = 0
                for (bit in 0 until 8) {
                    val threshold = ((group*8+bit)*5 + y*3) and 15
                    if (threshold in from until until) bits = bits or (1 shl bit)
                }
                bytes.put(bits.toByte())
            }
            bytes.flip()
            glPolygonStipple(bytes)
        }
    }

    private fun drawPiece(piece: CityPiece, simple: Boolean) {
        if (directory=="city-full" && piece.h>3f && piece.color.size>=3 &&
            piece.color[0]==173f && piece.color[1]==86f && piece.color[2]==56f) {
            val x=(piece.points.minOf { it[0] }+piece.points.maxOf { it[0] })/2
            val z=(piece.points.minOf { it[2] }+piece.points.maxOf { it[2] })/2
            CityDecorRenderer.landmark(piece,CityTerrain.height(x,z).coerceAtLeast(0f),simple)
            return
        }
        val original = piece.points
        val p = if (simple && piece.h > 0f) {
            val left = original.minOf { it[0] }
            val right = original.maxOf { it[0] }
            val back = original.minOf { it[2] }
            val front = original.maxOf { it[2] }
            val bottom = original.minOf { it[1] }
            val top = original.maxOf { it[1] }
            Array(8) { i -> floatArrayOf(
                if (i and 1 == 0) left else right,
                if (i and 4 == 0) bottom else top,
                if (i and 2 == 0) back else front
            ) }
        } else original
        val ground = if (directory == "city-full") {
            val x = (original[0][0]+original[3][0])*.5f
            val z = (original[0][2]+original[3][2])*.5f
            CityTerrain.height(x,z).coerceAtLeast(0f)
        } else 0f
        fun face(a: Int, b: Int, c: Int, d: Int, shade: Float) {
            glColor3f(piece.color[0]/255f*shade, piece.color[1]/255f*shade, piece.color[2]/255f*shade)
            for (i in intArrayOf(a,b,c,d)) glVertex3f(p[i][0],p[i][1]+ground,p[i][2])
        }
        glBegin(GL_QUADS)
        face(4,5,7,6,1f)
        if (piece.h > 0f) {
            face(0,1,5,4,.83f)
            face(2,3,7,6,.58f)
            face(0,2,6,4,.67f)
            face(1,3,7,5,.91f)
        }
        glEnd()
    }

    fun status() = "Чанки ${entries.values.count { it.lists != 0 }} / ${entries.size} · очередь ${worker.queue.size} · ошибки $failed"

    internal fun loadedCount() = entries.values.count { it.lists != 0 }
    internal fun detailedCount() = entries.values.count { it.detailed }
    internal fun pendingCount() = entries.values.sumOf {
        (if (it.future != null) 1 else 0) +
            (if (it.mediumFuture != null) 1 else 0) +
            (if (it.nearFuture != null) 1 else 0)
    }
    internal fun queuedCount() = worker.queue.size
    internal fun isDetailed(key: CityKey) = entries[key]?.detailed == true
    internal fun isLoaded(x: Float,z: Float): Boolean {
        val key=CityKey.at(x,z)
        return key in absent || entries[key]?.lists?.let { it!=0 } == true
    }

    override fun close() {
        for (entry in entries.values) {
            entry.future?.cancel(true)
            entry.mediumFuture?.cancel(true)
            entry.nearFuture?.cancel(true)
            if (entry.lists != 0) glDeleteLists(entry.lists,4)
        }
        entries.clear()
        absent.clear()
        worker.shutdownNow()
    }
}
