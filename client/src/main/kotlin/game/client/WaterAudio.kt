package game.client

import game.shared.Terrain
import kotlin.math.hypot

/** Conditions for the water recordings; geometry stays in shared [Terrain]. */
internal object WaterAudio {
    fun inWater(x: Float, y: Float, z: Float): Boolean = y < Terrain.WATER_LEVEL

    /**
     * 1 at the lake and on its shore, fading to 0 roughly eight metres away.
     * The lake in [Terrain] is an ellipse centred at (-8, -22) with radii 17 and 12.
     */
    fun lakeProximity(x: Float, z: Float): Float {
        val radial = hypot((x + 8f) / 17f, (z + 22f) / 12f)
        return ((1.55f - radial) / 0.55f).coerceIn(0f, 1f)
    }
}
