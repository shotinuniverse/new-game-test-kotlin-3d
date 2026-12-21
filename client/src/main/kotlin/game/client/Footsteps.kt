package game.client

import game.shared.Terrain
import kotlin.math.*
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem

internal enum class StepSurface { EARTH, STONE, WOOD }

/** Distance-based cadence does not emit footsteps against a wall or in midair. */
internal class StepCadence {
    private var distance = 0f
    fun advance(moved: Float, grounded: Boolean, crouching: Boolean): Boolean {
        if (!grounded || !moved.isFinite() || moved > 2f) { distance = 0f; return false }
        if (moved <= 0.001f) return false
        distance += moved
        val stride = if (crouching) 0.7f else 1.15f
        if (distance < stride) return false
        distance %= stride
        return true
    }
}

internal object Footsteps {
    private val executor = ThreadPoolExecutor(2,2,0L,TimeUnit.SECONDS,ArrayBlockingQueue(2),
        { task -> Thread(task,"footsteps-audio").apply { isDaemon = true } },ThreadPoolExecutor.DiscardPolicy())
    @Volatile private var available = true

    fun surface(x: Float,z: Float) = when {
        Terrain.onPier(x,z) -> StepSurface.WOOD
        z > 15f && Terrain.roadDistance(x,z) < 2f -> StepSurface.STONE
        else -> StepSurface.EARTH
    }

    fun pcm(surface: StepSurface, quiet: Boolean): ByteArray {
        val random = java.util.Random(937 + surface.ordinal.toLong())
        var low = 0.0
        val hz = when (surface) { StepSurface.WOOD -> 180; StepSurface.STONE -> 640; else -> 85 }
        return ByteArray(6174).also { bytes ->
            repeat(bytes.size/2) { i ->
                val time = i/22050.0
                val noise = random.nextDouble()*2-1
                low += (noise-low)*0.16
                val attack = min(1.0,time/0.003)
                val texture = when (surface) {
                    StepSurface.WOOD -> sin(2*PI*hz*time)*0.5 + low*0.5
                    StepSurface.STONE -> noise*0.55 + sin(2*PI*hz*time)*0.12
                    StepSurface.EARTH -> low*0.65 + noise*0.12
                }
                val sample = (texture*attack*exp(-time*32)*9000*(if (quiet) 0.3 else 1.0)).toInt()
                bytes[i*2] = sample.toByte()
                bytes[i*2+1] = (sample shr 8).toByte()
            }
        }
    }

    fun play(surface: StepSurface, quiet: Boolean, volume: Float = 1f, channel: SoundChannel = SoundChannel.MASTER) {
        if (!available || volume <= 0f) return
        executor.execute {
            if (!available) return@execute
            val gain = volume * AudioSettings.current.gain(channel)
            if (gain <= 0f) return@execute
            runCatching {
                val format = AudioFormat(22050f,16,1,true,false)
                val line = AudioSystem.getSourceDataLine(format)
                try {
                    line.open(format)
                    val samples = pcm(surface,quiet)
                    for (i in samples.indices step 2) {
                        val value = ((samples[i].toInt() and 255) or (samples[i+1].toInt() shl 8))
                        val adjusted = (value*gain).toInt()
                        samples[i] = adjusted.toByte()
                        samples[i+1] = (adjusted shr 8).toByte()
                    }
                    line.start()
                    line.write(samples,0,samples.size)
                    line.drain()
                } finally { line.close() }
            }.onFailure { available = false }
        }
    }
}
