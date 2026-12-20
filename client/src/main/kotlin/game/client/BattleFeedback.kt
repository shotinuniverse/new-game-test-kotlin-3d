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

    fun record(event: CombatEvent) {
        if (active.size == 32) active.removeFirst()
        if (log.size == 20) log.removeFirst()
        active.addLast(Entry(event))
        log.addLast(event)
        BattleSound.play(event.kind)
    }

    fun update(dt: Float) {
        active.forEach { it.elapsed += dt }
        while (active.firstOrNull()?.elapsed?.let { it >= 1.2f } == true) active.removeFirst()
    }

    fun draw(camera: Vector3f) {
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDepthMask(false)
        for ((event, elapsed) in active) {
            drawEffect(event, elapsed)
            if (event.amount <= 0 || event.kind == CombatKind.SHIELD) continue
            val color = color(event.kind)
            val value = when (event.kind) {
                CombatKind.HEAL, CombatKind.MANA -> "+${event.amount}"
                else -> event.amount.toString()
            }
            val yaw = atan2(camera.x - event.x, camera.z - event.z)
            glPushMatrix()
            glTranslatef(event.x, event.y + 0.25f + elapsed * 0.6f, event.z)
            glRotatef(Math.toDegrees(yaw.toDouble()).toFloat(), 0f, 1f, 0f)
            glColor4f(color.r, color.g, color.b, (1.2f - elapsed).coerceIn(0f, 1f))
            val px = if (event.kind in listOf(CombatKind.CRITICAL, CombatKind.METEOR)) 0.045f else 0.034f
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
            Ui.text("${label(event.kind)} ${event.amount}", x + 10f, y + 27f + index * 20f,
                15f, color.r, color.g, color.b)
        }
    }

    private fun drawEffect(event: CombatEvent, time: Float) {
        when (event.kind) {
            CombatKind.FIRE, CombatKind.ICE, CombatKind.METEOR -> {
                val t = (time / 0.28f).coerceIn(0f, 1f)
                val startX = if (event.kind == CombatKind.METEOR) event.x else event.fromX
                val startY = if (event.kind == CombatKind.METEOR) event.y + 6f else event.fromY
                val startZ = if (event.kind == CombatKind.METEOR) event.z else event.fromZ
                val color = when (event.kind) {
                    CombatKind.ICE -> TerrainColor(0.35f, 0.86f, 1f)
                    else -> TerrainColor(1f, 0.45f, 0.13f)
                }
                if (t < 1f) {
                    val x = startX + (event.x - startX) * t
                    val y = startY + (event.y - startY) * t
                    val z = startZ + (event.z - startZ) * t
                    ring(x, y, z, 0.25f, color, 0.9f)
                    ring(x, y + 0.16f, z, 0.17f, color, 0.8f)
                    glColor4f(color.r, color.g, color.b, 0.7f)
                    glBegin(GL_LINES)
                    glVertex3f(x, y, z)
                    glVertex3f(x - (event.x - startX) * 0.12f, y - (event.y - startY) * 0.12f,
                        z - (event.z - startZ) * 0.12f)
                    glEnd()
                } else if (time < 0.7f) {
                    ring(event.x, event.y, event.z, 0.25f + time, color, (0.7f - time) * 2f)
                }
            }
            CombatKind.SHIELD, CombatKind.HEAL, CombatKind.MANA -> if (time < 0.85f) {
                val color = if (event.kind == CombatKind.HEAL) color(event.kind) else TerrainColor(0.35f, 0.68f, 1f)
                ring(event.x, event.y - 1.2f + time, event.z, 0.55f + time * 0.35f, color, 0.85f - time)
            }
            else -> Unit
        }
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
        CombatKind.HURT, CombatKind.CRITICAL, CombatKind.METEOR -> TerrainColor(1f, 0.36f, 0.31f)
        CombatKind.HEAL -> TerrainColor(0.34f, 0.95f, 0.50f)
        CombatKind.ABSORBED -> TerrainColor(0.70f, 0.74f, 0.80f)
        CombatKind.MANA, CombatKind.SHIELD -> TerrainColor(0.42f, 0.76f, 1f)
        else -> TerrainColor(0.98f, 0.98f, 1f)
    }

    private fun label(kind: CombatKind) = when (kind) {
        CombatKind.HIT -> "Урон"
        CombatKind.HURT -> "Получено"
        CombatKind.CRITICAL, CombatKind.METEOR -> "Критический удар"
        CombatKind.HEAL -> "Лечение"
        CombatKind.ABSORBED -> "Поглощено"
        CombatKind.FIRE -> "Огненный шар"
        CombatKind.ICE -> "Ледяной удар"
        CombatKind.SHIELD -> "Щит"
        CombatKind.MANA -> "Мана"
    }
}

private object BattleSound {
    private val executor = ThreadPoolExecutor(1, 1, 0L, TimeUnit.SECONDS, ArrayBlockingQueue(3),
        { job -> Thread(job, "game-audio").apply { isDaemon = true } }, ThreadPoolExecutor.DiscardPolicy())
    @Volatile private var available = true

    fun play(kind: CombatKind) {
        if (!available) return
        val hz = when (kind) {
            CombatKind.HIT, CombatKind.HURT -> 145.0
            CombatKind.CRITICAL, CombatKind.METEOR -> 190.0
            CombatKind.HEAL, CombatKind.MANA -> 535.0
            CombatKind.SHIELD, CombatKind.ABSORBED -> 380.0
            CombatKind.FIRE, CombatKind.ICE -> 285.0
        }
        executor.execute {
            if (!available) return@execute
            runCatching {
                val format = AudioFormat(22050f, 8, 1, true, false)
                val line = AudioSystem.getSourceDataLine(format)
                try {
                    line.open(format)
                    val pcm = ByteArray(1800) { i ->
                        (sin(2 * PI * hz * i / format.sampleRate) * (1 - i / 1800.0) * 22).toInt().toByte()
                    }
                    line.start()
                    line.write(pcm, 0, pcm.size)
                    line.drain()
                } finally { line.close() }
            }.onFailure { available = false }
        }
    }
}
