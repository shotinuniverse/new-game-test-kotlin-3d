package game.client

import kotlin.math.PI
import kotlin.math.sin

/** Short flush on the sword arm when a wounded hand spoils the strike. */
internal object WoundPulse {
    const val DURATION = 1.2f

    fun flush(elapsed: Float): Float {
        if (elapsed <= 0f || elapsed >= DURATION) return 0f
        val rise = (elapsed / (DURATION * 0.07f / 0.82f)).coerceAtMost(1f)
        val fade = 1f - elapsed / DURATION
        val beat = 0.70f + 0.30f * sin(elapsed / DURATION * PI.toFloat() * 2.15f).let { if (it < 0f) -it else it }
        return (rise * fade * fade * beat).coerceIn(0f, 1f)
    }
}
