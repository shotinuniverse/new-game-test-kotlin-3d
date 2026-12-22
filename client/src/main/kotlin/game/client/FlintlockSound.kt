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

    /**
     * Сухой металлический щелчок курка и короткое шипение затравки на полке.
     * Заметно короче и тише порохового отчёта [pcm], без низкого удара выстрела.
     */
    fun misfirePcm(volume: Float): ByteArray {
        val gain = volume.coerceIn(0f, 1f)
        val random = java.util.Random(4217)
        val samples = (22050 * 0.36).toInt()
        var bright = 0.0
        var low = 0.0
        return ByteArray(samples * 2).also { bytes ->
            repeat(samples) { i ->
                val time = i / 22050.0
                val noise = random.nextDouble() * 2 - 1
                bright += (noise - bright) * 0.55
                low += (noise - low) * 0.025
                val cock = if (time < 0.035) {
                    (sin(2 * PI * 2350 * time) + 0.55 * sin(2 * PI * 3710 * time) +
                        0.32 * sin(2 * PI * 1240 * time)) * exp(-time * 95) * 0.45
                } else 0.0
                val frizzen = if (time in 0.055..0.12) {
                    sin(2 * PI * 1830 * (time - 0.055)) * exp(-(time - 0.055) * 160) * 0.18
                } else 0.0
                val hiss = if (time >= 0.04) {
                    (bright - low) * exp(-(time - 0.04) * 8.0) * 0.11
                } else 0.0
                val lock = sin(2 * PI * 95 * time) * exp(-time * 22) * 0.05
                val attack = min(1.0, time / 0.0015)
                val sample = ((cock + frizzen + hiss + lock) * attack * gain * 16800)
                    .toInt().coerceIn(-32767, 32767)
                bytes[i * 2] = sample.toByte()
                bytes[i * 2 + 1] = (sample shr 8).toByte()
            }
        }
    }
}
