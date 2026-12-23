package game.client

import game.shared.WorldCollision
import org.joml.Vector3f
import kotlin.math.abs

/**
 * Swinging double doors of the shop and laboratory. They open as the hero approaches, exactly
 * like the chapel doors, and while shut their leaves are solid collision boxes.
 */
internal class GuildDoors {
    private val centers = FloatArray(WorldCollision.Building.entries.size) { WorldCollision.Building.entries[it].x }
    private val fraction = FloatArray(centers.size)
    private val hold = FloatArray(centers.size)

    fun angle(index: Int): Float {
        val f = fraction[index]
        return 90f * f * f * (3f - 2f * f)
    }

    fun angles(): FloatArray = FloatArray(centers.size) { angle(it) }

    fun passable(index: Int) = angle(index) >= 78f

    fun near(index: Int, pos: Vector3f): Boolean =
        abs(pos.x - centers[index]) < 2.35f && abs(pos.z - 40.05f) < 2.25f && pos.y < 3.1f

    fun update(dt: Float, index: Int, near: Boolean) {
        hold[index] = if (near) 1.2f else hold[index] - dt
        fraction[index] = (fraction[index] + if (hold[index] > 0f) dt / 0.52f else -dt / 0.85f).coerceIn(0f, 1f)
    }

    fun blockingBoxes(): List<CollisionBox> = buildList {
        for (i in centers.indices) if (!passable(i)) {
            add(CollisionBox(centers[i] - 1.30f, centers[i] + 1.30f, 0f, 2.95f, 39.90f, 40.08f))
        }
    }
}
