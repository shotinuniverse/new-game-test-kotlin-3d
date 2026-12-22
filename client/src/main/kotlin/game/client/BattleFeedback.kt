package game.client

import game.shared.CombatEvent
import game.shared.CombatKind
import game.shared.Flintlock
import game.shared.PlayerSnapshot
import game.shared.ShotPoint
import game.shared.Weapon
import org.joml.Vector3f
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11.*
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** Where a combat event's sound comes from and how much of its distance gain to keep. */
internal data class CombatSoundCue(val source: String, val gain: Float)

internal fun combatSoundCue(kind: CombatKind): CombatSoundCue? = when (kind) {
    CombatKind.HIT, CombatKind.CRITICAL, CombatKind.COUNTER -> CombatSoundCue("hitting with a sword.wav", 0.25f)
    CombatKind.BACKSTAB -> CombatSoundCue("hitting with a sword.wav", 0.4f)
    CombatKind.PARRY -> CombatSoundCue("parrying a blow.wav", 0.5f)
    CombatKind.ABSORBED -> CombatSoundCue("sword_block.wav", 0.5f)
    CombatKind.HEAL -> CombatSoundCue(SynthSfx.POTION, 0.9f)
    CombatKind.SHOT_HIT -> CombatSoundCue("damage_person.wav", 0.8f)
    else -> null
}

/**
 * Older servers sent a bullet hit as [CombatKind.HIT]. Its shooter still visibly holds
 * a pistol in the snapshot, which is enough to avoid playing the sword-hit sound.
 */
internal fun combatSoundKind(event: CombatEvent, players: List<PlayerSnapshot>): CombatKind {
    if (event.kind == CombatKind.HIT &&
        players.any { it.id == event.defenderId && it.weapon == Weapon.PISTOL }) {
        return CombatKind.SHOT_HIT
    }
    return event.kind
}

internal class BattleFeedback {
    private data class Entry(val event: CombatEvent, var elapsed: Float = 0f)
    private val active = ArrayDeque<Entry>()
    private val log = ArrayDeque<CombatEvent>()
    private var smokeTexture = 0

    fun record(event: CombatEvent, listener: Vector3f? = null) {
        if (active.size == 32) active.removeFirst()
        if (log.size == 20) log.removeFirst()
        active.addLast(Entry(event))
        log.addLast(event)
        val distance = listener?.distance(event.x,event.y,event.z) ?: 0f
        val volume = (1f-distance/40f).coerceIn(0f,1f)
        if (event.kind == CombatKind.HURT && event.amount > 0) GameAudio.damage(volume*0.65f)
        else if (event.kind != CombatKind.MISS) BattleSound.play(event.kind, volume)
    }

    fun update(dt: Float) {
        val step = dt.coerceAtLeast(0f)
        active.forEach { it.elapsed += step }
        active.removeAll {
            it.elapsed >= if (it.event.kind == CombatKind.SHOT) PowderSmoke.LIFETIME else 1.2f
        }
    }

    /** Вызывать при закрытии окна: текстура дыма принадлежит текущему контексту OpenGL. */
    fun dispose() {
        if (smokeTexture != 0) {
            glDeleteTextures(smokeTexture)
            smokeTexture = 0
        }
    }

    /** Все облака рисуются одним проходом, дальние лоскуты раньше ближних. */
    internal fun orderedSmoke(camera: Vector3f): List<SmokeSprite> {
        val puffs = ArrayList<SmokeSprite>(active.size * PowderSmoke.PUFF_COUNT)
        for (entry in active) {
            if (entry.event.kind == CombatKind.SHOT) puffs += PowderSmoke.sprites(entry.event, entry.elapsed)
        }
        puffs.sortByDescending {
            val dx = it.x-camera.x
            val dy = it.y-camera.y
            val dz = it.z-camera.z
            dx*dx + dy*dy + dz*dz
        }
        return puffs
    }

    /**
     * Кратковременная завеса, когда камера оказывается внутри облака. Стены её перекрывают:
     * учитываются только лоскуты, до которых от глаза есть прямой путь.
     */
    internal fun obscuration(
        camera: Vector3f,
        lineOfSight: (ShotPoint, ShotPoint) -> Boolean = Flintlock::clearLine,
    ): Float {
        val eye = ShotPoint(camera.x, camera.y, camera.z)
        var density = 0f
        for (entry in active) {
            if (entry.event.kind != CombatKind.SHOT) continue
            for (puff in PowderSmoke.sprites(entry.event, entry.elapsed)) {
                val reach = maxOf(0.34f, puff.radius * 1.25f)
                val dx = puff.x-camera.x
                val dy = puff.y-camera.y
                val dz = puff.z-camera.z
                val distance2 = dx*dx + dy*dy + dz*dz
                if (distance2 >= reach*reach) continue
                val near = 1f - sqrt(distance2)/reach
                val contribution = puff.alpha * near * near
                if (contribution < 0.002f) continue
                if (distance2 > 0.0004f && !lineOfSight(eye, ShotPoint(puff.x, puff.y, puff.z))) continue
                density += contribution
            }
        }
        return (density*0.95f).coerceIn(0f, PowderSmoke.MAX_HAZE)
    }

    fun draw(camera: Vector3f, daylight: Float = 1f) {
        if (active.isEmpty()) return
        glPushAttrib(GL_ENABLE_BIT or GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT or
            GL_CURRENT_BIT or GL_TEXTURE_BIT or GL_POINT_BIT)
        try {
            glDisable(GL_ALPHA_TEST)
            glDisable(GL_FOG)
            glDisable(GL_LIGHTING)
            glDisable(GL_CULL_FACE)
            glDisable(GL_TEXTURE_2D)
            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
            glDepthMask(false)
            drawSmoke(camera, daylight)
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
                val px = if (event.kind == CombatKind.CRITICAL || event.kind == CombatKind.BACKSTAB) 0.045f else 0.034f
                PixelFont.draw(value, -PixelFont.width(value, px) / 2f, 0f, px)
                glPopMatrix()
            }
        } finally {
            glPopAttrib()
        }
    }

    /** Рисуется после уличных огней, чтобы дым на мгновение закрывал и их, но не интерфейс. */
    fun drawVeil(camera: Vector3f, daylight: Float = 1f) {
        val amount = obscuration(camera)
        if (amount < 0.001f) return
        val tint = PowderSmoke.tint(daylight)
        glPushAttrib(GL_ENABLE_BIT or GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT or GL_CURRENT_BIT)
        try {
            glDisable(GL_ALPHA_TEST)
            glDisable(GL_FOG)
            glDisable(GL_LIGHTING)
            glDisable(GL_CULL_FACE)
            glDisable(GL_TEXTURE_2D)
            glDisable(GL_DEPTH_TEST)
            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
            glDepthMask(false)
            glMatrixMode(GL_PROJECTION)
            glPushMatrix()
            glLoadIdentity()
            glOrtho(-1.0, 1.0, -1.0, 1.0, -1.0, 1.0)
            glMatrixMode(GL_MODELVIEW)
            glPushMatrix()
            glLoadIdentity()
            glColor4f(tint.r, tint.g, tint.b, amount)
            glBegin(GL_QUADS)
            glVertex2f(-1f, -1f)
            glVertex2f(1f, -1f)
            glVertex2f(1f, 1f)
            glVertex2f(-1f, 1f)
            glEnd()
            glMatrixMode(GL_PROJECTION)
            glPopMatrix()
            glMatrixMode(GL_MODELVIEW)
            glPopMatrix()
        } finally {
            glPopAttrib()
        }
    }

    private fun drawSmoke(camera: Vector3f, daylight: Float) {
        val puffs = orderedSmoke(camera)
        if (puffs.isEmpty()) return
        val tint = PowderSmoke.tint(daylight)
        glEnable(GL_TEXTURE_2D)
        glBindTexture(GL_TEXTURE_2D, smokeTexture())
        glTexEnvi(GL_TEXTURE_ENV, GL_TEXTURE_ENV_MODE, GL_MODULATE)
        try {
            for (puff in puffs) {
                glPushMatrix()
                glTranslatef(puff.x, puff.y, puff.z)
                glRotatef(atan2(camera.x - puff.x, camera.z - puff.z) * 180f / PI.toFloat(), 0f, 1f, 0f)
                glRotatef(puff.roll * 180f / PI.toFloat(), 0f, 0f, 1f)
                glScalef(puff.radius * puff.aspect, puff.radius, 1f)
                glColor4f((tint.r * puff.shade).coerceIn(0f, 1f),
                    (tint.g * puff.shade).coerceIn(0f, 1f),
                    (tint.b * puff.shade).coerceIn(0f, 1f), puff.alpha)
                glBegin(GL_QUADS)
                glTexCoord2f(0f, 0f)
                glVertex3f(-1f, -1f, 0f)
                glTexCoord2f(1f, 0f)
                glVertex3f(1f, -1f, 0f)
                glTexCoord2f(1f, 1f)
                glVertex3f(1f, 1f, 0f)
                glTexCoord2f(0f, 1f)
                glVertex3f(-1f, 1f, 0f)
                glEnd()
                glPopMatrix()
            }
        } finally {
            glBindTexture(GL_TEXTURE_2D, 0)
            glDisable(GL_TEXTURE_2D)
        }
    }

    /** Мягкая клочковатая маска: край рваный, середина плотнее, за границей квадрата альфа нулевая. */
    private fun smokeTexture(): Int {
        if (smokeTexture != 0) return smokeTexture
        val size = 96
        val pixels = BufferUtils.createByteBuffer(size * size * 4)
        for (y in 0 until size) for (x in 0 until size) {
            val nx = ((x + 0.5f) / size) * 2f - 1f
            val ny = ((y + 0.5f) / size) * 2f - 1f
            val radius = sqrt(nx * nx + ny * ny)
            val cloud = valueNoise(nx * 2.6f + 11.3f, ny * 2.6f + 5.7f, 7) * 0.6f +
                valueNoise(nx * 6.1f - 3.2f, ny * 6.1f + 8.4f, 29) * 0.4f
            val edge = 1f - radius + (cloud - 0.5f) * 0.80f
            val t = (edge / 0.78f).coerceIn(0f, 1f)
            val body = t * t * (3f - 2f * t)
            val border = ((1f - radius) / 0.08f).coerceIn(0f, 1f)
            val density = body * (0.70f + 0.30f * cloud) * border
            val shade = (0.82f + 0.18f * cloud).coerceIn(0f, 1f)
            val tone = (shade * 255f).toInt().coerceIn(0, 255)
            pixels.put(tone.toByte()).put(tone.toByte()).put(tone.toByte())
                .put((density * 255f).toInt().coerceIn(0, 255).toByte())
        }
        pixels.flip()
        val texture = glGenTextures()
        check(texture != 0) { "Could not allocate the powder-smoke texture" }
        glBindTexture(GL_TEXTURE_2D, texture)
        try {
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP)
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, size, size, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
        } finally {
            glBindTexture(GL_TEXTURE_2D, 0)
        }
        smokeTexture = texture
        return texture
    }

    fun drawLog(w: Float, h: Float) {
        if (h < 420f) return
        val entries = log.filter { it.kind != CombatKind.MISS }.takeLast(4)
        if (entries.isEmpty()) return
        val x = (w - 218f).coerceAtLeast(0f)
        val y = h - 192f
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
            glPointSize(8f)
            glBegin(GL_POINTS)
            for (i in 0..7) {
                val angle = i * (PI / 4)
                val opacity = (1f - haze) * 0.78f
                glColor4f(1f, 0.69f, 0.28f, opacity)
                glVertex3f(event.x + cos(angle).toFloat() * haze * 0.32f,
                    event.y + haze * (0.18f + i * 0.014f), event.z + sin(angle).toFloat() * haze * 0.32f)
            }
            glEnd()
        }
        if (event.kind == CombatKind.MISFIRE && time < 0.22f) {
            // Короткие искры с полки: дыма и вспышки ствола при осечке нет.
            val fade = 1f - time / 0.22f
            glPointSize(4f)
            glBegin(GL_POINTS)
            for (i in 0..4) {
                val drift = time * 0.55f
                glColor4f(1f, 0.62f, 0.22f, fade * 0.65f)
                glVertex3f(event.x + (i - 2) * 0.035f + cos(i * 1.7).toFloat() * drift * 0.16f,
                    event.y + 0.04f - drift * (0.3f + i * 0.08f),
                    event.z + sin(i * 1.7).toFloat() * drift * 0.16f)
            }
            glEnd()
        }
        if (event.kind == CombatKind.HEAL && time < 0.85f) {
            ring(event.x, event.y - 1.2f + time, event.z, 0.55f + time * 0.35f,
                color(event.kind), 0.85f - time)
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
        CombatKind.HURT, CombatKind.CRITICAL -> TerrainColor(1f, 0.36f, 0.31f)
        CombatKind.BACKSTAB -> TerrainColor(1f, 0.72f, 0.28f)
        CombatKind.HEAL -> TerrainColor(0.34f, 0.95f, 0.50f)
        CombatKind.PARRY -> TerrainColor(1f, 0.8f, 0.3f)
        CombatKind.ABSORBED -> TerrainColor(0.70f, 0.74f, 0.80f)
        CombatKind.MISFIRE -> TerrainColor(1f, 0.58f, 0.25f)
        CombatKind.MISS -> TerrainColor(0.86f, 0.28f, 0.24f)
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
        CombatKind.MISFIRE -> "Осечка"
        CombatKind.SHOT_HIT -> "Попадание"
        CombatKind.MISS -> "Срыв"
        CombatKind.BACKSTAB -> "Скрытая атака"
    }
}

private fun latticeNoise(ix: Int, iy: Int, seed: Int): Float {
    var hash = ix * 374761393 + iy * 668265263 + seed * 1274126177
    hash = (hash xor (hash ushr 13)) * 1274126177
    hash = hash xor (hash ushr 16)
    return (hash and 0x7fffffff) / 2147483647f
}

private fun valueNoise(x: Float, y: Float, seed: Int): Float {
    val ix = floor(x).toInt()
    val iy = floor(y).toInt()
    val fx = x - ix
    val fy = y - iy
    val ux = fx * fx * (3f - 2f * fx)
    val uy = fy * fy * (3f - 2f * fy)
    val a = latticeNoise(ix, iy, seed)
    val b = latticeNoise(ix + 1, iy, seed)
    val c = latticeNoise(ix, iy + 1, seed)
    val d = latticeNoise(ix + 1, iy + 1, seed)
    val top = a + (b - a) * ux
    val bottom = c + (d - c) * ux
    return top + (bottom - top) * uy
}

private object BattleSound {
    private val executor = ThreadPoolExecutor(1, 1, 0L, TimeUnit.SECONDS, ArrayBlockingQueue(3),
        { job -> Thread(job, "game-audio").apply { isDaemon = true } }, ThreadPoolExecutor.DiscardPolicy())
    @Volatile private var available = true

    fun play(kind: CombatKind, volume: Float = 1f) {
        combatSoundCue(kind)?.let {
            GameAudio.play(it.source, (volume * it.gain).coerceIn(0f, 1f))
            return
        }
        val volume = volume*AudioSettings.current.gain(SoundChannel.MASTER)
        if (volume <= 0f) return
        if (!available) return
        val hz = when (kind) {
            CombatKind.HIT, CombatKind.HURT -> 145.0
            CombatKind.BACKSTAB -> 170.0
            CombatKind.COUNTER -> 250.0
            CombatKind.CRITICAL -> 190.0
            CombatKind.HEAL -> 535.0
            CombatKind.PARRY -> 760.0
            CombatKind.ABSORBED -> 380.0
            CombatKind.SHOT -> 90.0
            CombatKind.MISFIRE -> 0.0
            CombatKind.SHOT_HIT -> 185.0
            CombatKind.MISS -> 210.0
        }
        executor.execute {
            if (!available) return@execute
            runCatching {
                val format = AudioFormat(22050f, 16, 1, true, false)
                val line = AudioSystem.getSourceDataLine(format)
                try {
                    line.open(format)
                    val pcm = when (kind) {
                        CombatKind.SHOT -> FlintlockSound.pcm(volume)
                        CombatKind.MISFIRE -> FlintlockSound.misfirePcm(volume)
                        else -> ByteArray(3600).also { bytes ->
                            repeat(1800) { i ->
                                val sample = (sin(2*PI*hz*i/format.sampleRate)*(1-i/1800.0)*5600*volume).toInt()
                                bytes[i*2] = sample.toByte()
                                bytes[i*2+1] = (sample shr 8).toByte()
                            }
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
