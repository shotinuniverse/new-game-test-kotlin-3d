package game.client

import game.shared.CombatEvent
import game.shared.CombatKind
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/** One soft, camera-facing lobe of a powder-smoke cloud. */
internal data class SmokeSprite(
    val x: Float, val y: Float, val z: Float,
    val radius: Float, val aspect: Float, val roll: Float,
    val alpha: Float, val shade: Float,
)

/**
 * Deterministic picture of a flintlock shot at a given age. Nothing is stored per particle:
 * the same event and age always produce the same cloud, while the fixed number of lobes keeps
 * a street full of shots bounded.
 */
internal object PowderSmoke {
    const val LIFETIME = 3.6f
    const val PUFF_COUNT = 18
    const val MAX_HAZE = 0.58f

    fun sprites(event: CombatEvent, age: Float): List<SmokeSprite> {
        if (event.kind != CombatKind.SHOT || age < 0f || age >= LIFETIME) return emptyList()
        val random = Random(event.id * -0x61c8864680b583ebL xor 0x5DEECE66DL)
        val life = (age / LIFETIME).coerceIn(0f, 1f)
        val fadeIn = (age / 0.055f).coerceIn(0f, 1f)
        val fadeOut = (1f - life).pow(1.45f)
        // Exponentially damped burst: fast first expansion, then a slow drift with the air.
        val drag = 0.62f
        val burst = drag * (1f - exp(-age / drag))
        val puffs = ArrayList<SmokeSprite>(PUFF_COUNT)
        repeat(PUFF_COUNT) {
            val angle = random.nextFloat() * TWO_PI
            val speed = 0.45f + random.nextFloat() * 1.15f
            val lift = 0.10f + random.nextFloat() * 0.30f
            val maxRadius = 0.40f + random.nextFloat() * 0.36f
            val weight = 0.68f + random.nextFloat() * 0.32f
            val shade = 0.82f + random.nextFloat() * 0.16f
            val aspect = 0.84f + random.nextFloat() * 0.30f
            val spin = (random.nextFloat() - 0.5f) * 0.65f
            val roll = random.nextFloat() * TWO_PI + spin * age
            val jitterAngle = random.nextFloat() * TWO_PI
            val jitterRadius = 0.012f + random.nextFloat() * 0.035f
            val drift = speed * burst
            val x = event.x + cos(angle) * drift + 0.22f * age + cos(jitterAngle) * jitterRadius
            val y = event.y + 0.01f + lift * age + 0.055f * age * age +
                (random.nextFloat() - 0.5f) * 0.035f
            val z = event.z + sin(angle) * drift + 0.075f * age + sin(jitterAngle) * jitterRadius
            val grow = 1f - exp(-age / 0.52f)
            val radius = 0.045f + (maxRadius - 0.045f) * grow
            puffs += SmokeSprite(x, y, z, radius, aspect, roll,
                0.50f * weight * fadeIn * fadeOut, shade)
        }
        return puffs
    }

    /** Cool sooty grey at night, warm pale grey in daylight. */
    fun tint(daylight: Float): TerrainColor {
        val day = daylight.coerceIn(0f, 1f)
        return TerrainColor(0.42f + 0.27f * day, 0.43f + 0.24f * day, 0.46f + 0.16f * day)
    }

    private const val TWO_PI = (2.0 * PI).toFloat()
}
