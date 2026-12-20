package game.client

import org.joml.Vector3f
import kotlin.math.abs

internal class ChurchDoors {
    companion object {
        val closedBox = CollisionBox(-1f,1f,0f,2.6f,48.84f,49.03f)
    }
    private var fraction = 0f
    private var hold = 0f
    val angle get() = 90f*fraction*fraction*(3f-2f*fraction)
    val passable get() = angle >= 78f

    fun near(pos: Vector3f) = abs(pos.x)<2.2f && abs(pos.z-49f)<3.3f && pos.y<2.6f

    fun update(dt: Float, near: Boolean) {
        hold = if (near) 1.2f else hold-dt
        fraction = (fraction + if (hold > 0f) dt/0.52f else -dt/0.85f).coerceIn(0f,1f)
    }
}
