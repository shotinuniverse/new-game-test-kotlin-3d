package game.client

import game.shared.CombatEvent
import game.shared.CombatKind
import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

internal class BattleFeedback {
    private data class Entry(val event: CombatEvent, var elapsed: Float = 0f)
    private val active = ArrayDeque<Entry>()
    private val log = ArrayDeque<CombatEvent>()

    fun record(event: CombatEvent, listener: Vector3f? = null) {
        if (active.size == 32) active.removeFirst()
        if (log.size == 20) log.removeFirst()
        active.addLast(Entry(event))
        log.addLast(event)
        val distance = listener?.distance(event.x,event.y,event.z) ?: 0f
        val volume = (1f-distance/40f).coerceIn(0f,1f)
        if (event.kind == CombatKind.HURT && event.amount > 0) GameAudio.damage(volume*0.65f)
        else BattleSound.play(event.kind, volume)
    }

    fun update(dt: Float) {
        active.forEach { it.elapsed += dt }
        active.removeAll { it.elapsed >= if (it.event.kind == CombatKind.SHOT) 3.6f else 1.2f }
    }

    fun draw(camera: Vector3f) {
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDepthMask(false)
        for (entry in active.filter { it.event.kind == CombatKind.SHOT }
            .sortedByDescending { camera.distanceSquared(it.event.x,it.event.y,it.event.z) })
            smoke(entry.event,entry.elapsed,camera)
        for ((event, elapsed) in active) {
            drawEffect(event, elapsed)
            if (event.amount <= 0) continue
            val color = color(event.kind)
            val value = when (event.kind) {
                CombatKind.HEAL -> "+${event.amount}"
                else -> event.amount.toString()
            }
            val yaw = atan2(camera.x - event.x, camera.z - event.z)
            glPushMatrix()
            glTranslatef(event.x, event.y + 0.25f + elapsed * 0.6f, event.z)
            glRotatef(Math.toDegrees(yaw.toDouble()).toFloat(), 0f, 1f, 0f)
            glColor4f(color.r, color.g, color.b, (1.2f - elapsed).coerceIn(0f, 1f))
            val px = if (event.kind == CombatKind.CRITICAL) 0.045f else 0.034f
            PixelFont.draw(value, -PixelFont.width(value, px) / 2f, 0f, px)
            glPopMatrix()
        }
        glDepthMask(true)
        glDisable(GL_BLEND)
    }

    fun drawLog(w: Float, h: Float) {
        if (log.isEmpty() || h < 420f) return
        val x = (w - 218f).coerceAtLeast(0f)
        val y = h - 192f
        val entries = log.takeLast(4)
        Ui.rect(x, y, 206f, 26f + entries.size * 20f, 0.045f, 0.065f, 0.095f, 0.85f)
        Ui.text("Боевой журнал", x + 10f, y + 6f, 16f, 0.93f, 0.94f, 1f)
        entries.forEachIndexed { index, event ->
            val color = color(event.kind)
            val text = if (event.amount > 0) "${label(event.kind)} ${event.amount}" else label(event.kind)
            Ui.text(text, x + 10f, y + 27f + index * 20f,
                15f, color.r, color.g, color.b)
        }
    }

    private fun drawEffect(event: CombatEvent, time: Float) {
        if (event.kind == CombatKind.SHOT && time < 0.075f) {
            val haze = time / 0.55f
            glPointSize(if (time < 0.075f) 8f else 4f)
            glBegin(GL_POINTS)
            for (i in 0..7) {
                val angle = i * (PI / 4)
                val opacity = (1f - haze) * 0.78f
                if (time < 0.075f) glColor4f(1f, 0.69f, 0.28f, opacity)
                else glColor4f(0.66f, 0.63f, 0.58f, opacity)
                glVertex3f(event.x + cos(angle).toFloat() * haze * 0.32f,
                    event.y + haze * (0.18f + i * 0.014f), event.z + sin(angle).toFloat() * haze * 0.32f)
            }
            glEnd()
            glPointSize(1f)
        }
        if (event.kind == CombatKind.HEAL && time < 0.85f) {
            ring(event.x, event.y - 1.2f + time, event.z, 0.55f + time * 0.35f,
                color(event.kind), 0.85f - time)
        }
    }

    private fun smoke(event: CombatEvent, time: Float, camera: Vector3f) {
        val age = (time/3.6f).coerceIn(0f,1f)
        glPushAttrib(GL_ENABLE_BIT or GL_CURRENT_BIT)
        glDisable(GL_TEXTURE_2D)
        for (i in 0..8) {
            val angle = i*2.4f
            val x = event.x + cos(angle)*(0.08f+age*0.75f) + age*0.35f
            val y = event.y + age*(0.5f+i*0.04f)
            val z = event.z + sin(angle)*(0.08f+age*0.75f)
            val radius = 0.12f+age*(0.55f+i*0.02f)
            glPushMatrix()
            glTranslatef(x,y,z)
            glRotatef(atan2(camera.x-x,camera.z-z)*180f/PI.toFloat(),0f,1f,0f)
            glBegin(GL_TRIANGLE_FAN)
            glColor4f(0.66f,0.64f,0.59f,(1f-age)*0.19f)
            glVertex3f(0f,0f,0f)
            glColor4f(0.66f,0.64f,0.59f,0f)
            for (segment in 0..20) {
                val a = segment*2f*PI.toFloat()/20
                glVertex3f(cos(a)*radius,sin(a)*radius,0f)
            }
            glEnd()
            glPopMatrix()
        }
        glPopAttrib()
    }

    private fun ring(x: Float, y: Float, z: Float, radius: Float, color: TerrainColor, alpha: Float) {
        glColor4f(color.r, color.g, color.b, alpha)
        glBegin(GL_LINE_LOOP)
        repeat(20) { index ->
            val angle = (index * PI / 10.0).toFloat()
            glVertex3f(x + cos(angle) * radius, y, z + sin(angle) * radius)
        }
        glEnd()
    }

    private fun color(kind: CombatKind) = when (kind) {
        CombatKind.HURT, CombatKind.CRITICAL -> TerrainColor(1f, 0.36f, 0.31f)
        CombatKind.HEAL -> TerrainColor(0.34f, 0.95f, 0.50f)
        CombatKind.PARRY -> TerrainColor(1f, 0.8f, 0.3f)
        CombatKind.ABSORBED -> TerrainColor(0.70f, 0.74f, 0.80f)
        else -> TerrainColor(0.98f, 0.98f, 1f)
    }

    private fun label(kind: CombatKind) = when (kind) {
        CombatKind.HIT -> "Урон"
        CombatKind.HURT -> "Получено"
        CombatKind.COUNTER -> "Контрудар"
        CombatKind.CRITICAL -> "Критический удар"
        CombatKind.HEAL -> "Лечение"
        CombatKind.PARRY -> "Парирование"
        CombatKind.ABSORBED -> "Блок"
        CombatKind.SHOT -> "Выстрел"
    }
}

private object BattleSound {
    private val executor = ThreadPoolExecutor(1, 1, 0L, TimeUnit.SECONDS, ArrayBlockingQueue(3),
        { job -> Thread(job, "game-audio").apply { isDaemon = true } }, ThreadPoolExecutor.DiscardPolicy())
    @Volatile private var available = true

    fun play(kind: CombatKind, volume: Float = 1f) {
        val volume = volume*AudioSettings.current.gain(SoundChannel.MASTER)
        if (volume <= 0f) return
        if (!available) return
        val hz = when (kind) {
            CombatKind.HIT, CombatKind.HURT -> 145.0
            CombatKind.COUNTER -> 250.0
            CombatKind.CRITICAL -> 190.0
            CombatKind.HEAL -> 535.0
            CombatKind.PARRY -> 760.0
            CombatKind.ABSORBED -> 380.0
            CombatKind.SHOT -> 90.0
        }
        executor.execute {
            if (!available) return@execute
            runCatching {
                val format = AudioFormat(22050f, 16, 1, true, false)
                val line = AudioSystem.getSourceDataLine(format)
                try {
                    line.open(format)
                    val pcm = if (kind == CombatKind.SHOT) FlintlockSound.pcm(volume) else
                        ByteArray(3600).also { bytes ->
                            repeat(1800) { i ->
                                val sample = (sin(2*PI*hz*i/format.sampleRate)*(1-i/1800.0)*5600*volume).toInt()
                                bytes[i*2] = sample.toByte()
                                bytes[i*2+1] = (sample shr 8).toByte()
                            }
                        }
                    line.start()
                    line.write(pcm, 0, pcm.size)
                    line.drain()
                } finally { line.close() }
            }.onFailure { available = false }
        }
    }
}
