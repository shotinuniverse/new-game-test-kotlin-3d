package game.client

import kotlin.math.*

/** Temporary synthesized powder report, 22050 Hz mono signed 16-bit PCM. */
internal object FlintlockSound {
    fun pcm(volume: Float): ByteArray {
        val gain = volume.coerceIn(0f,1f)
        val random = java.util.Random(7831)
        var low = 0.0
        return ByteArray(22050).also { bytes ->
            repeat(bytes.size/2) { i ->
                val time = i/22050.0
                val noise = random.nextDouble()*2-1
                low += (noise-low)*0.18
                val attack = min(1.0,time/0.002)
                val crack = noise*exp(-time*90)*0.36
                val body = low*exp(-time*13)*0.65 + sin(2*PI*83*time)*exp(-time*24)*0.18
                val sample = ((crack+body)*attack*gain*22000).toInt().coerceIn(-32767,32767)
                bytes[i*2] = sample.toByte()
                bytes[i*2+1] = (sample shr 8).toByte()
            }
        }
    }
}
