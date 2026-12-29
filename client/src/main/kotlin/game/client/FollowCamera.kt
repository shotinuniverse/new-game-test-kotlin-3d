package game.client

import game.shared.Terrain
import game.shared.WorldCollision
import org.joml.Vector3f
import kotlin.math.cos
import kotlin.math.sin

internal class FollowCamera {
    private var pitch = 0.24f
    private var distance = 4.1f

    fun rotate(player: Player, dx: Float, dy: Float, sensitivity: Float) {
        player.yaw += dx * 0.003f * sensitivity
        pitch = (pitch + dy * 0.003f * sensitivity).coerceIn(-0.55f, 1.42f)
    }

    fun zoom(steps: Float) {
        distance = (distance - steps * 0.4f).coerceIn(1.65f, 8f)
    }

    fun pistolPitch(feet: game.shared.ShotPoint, target: Vector3f, yaw: Float): Float {
        val horizontal = 8f * cos(pitch)
        val point = game.shared.ShotPoint(target.x + sin(yaw) * horizontal,
            target.y - 8f * sin(pitch), target.z - cos(yaw) * horizontal)
        return game.shared.Flintlock.pitch(game.shared.Flintlock.muzzle(feet), point)
    }

    fun eye(target: Vector3f, yaw: Float): Vector3f {
        val back = Vector3f(-sin(yaw)*cos(pitch), sin(pitch), cos(yaw)*cos(pitch))
        val point = Vector3f()
        val steps = kotlin.math.ceil(distance / 0.1f).toInt()
        for (i in 1..steps) {
            point.set(target).fma(distance*i/steps, back)
            if (point.y < Terrain.height(point.x, point.z) + 0.16f ||
                WorldCollision.nearbyObstacles(point.x, point.z).any {
                    point.x >= it.minX-0.1f && point.x <= it.maxX+0.1f &&
                    point.z >= it.minZ-0.1f && point.z <= it.maxZ+0.1f &&
                    point.y >= it.minY-0.1f && point.y <= it.maxY+0.1f
                }) {
                return point.set(target).fma(distance*(i-1).coerceAtLeast(1)/steps, back)
            }
        }
        return point
    }

    fun cityEye(target: Vector3f, yaw: Float): Vector3f {
        val back = Vector3f(-sin(yaw)*cos(pitch), sin(pitch), cos(yaw)*cos(pitch))
        val point = Vector3f()
        val steps = kotlin.math.ceil(distance / .1f).toInt()
        for (i in 1..steps) {
            point.set(target).fma(distance*i/steps, back)
            if (point.y < game.shared.CityTerrain.walkingHeight(point.x,point.z) + .16f ||
                game.shared.CityBuildings.blocked(point.x,point.z,.1f)) {
                return point.set(target).fma(distance*(i-1)/steps,back)
            }
        }
        return point
    }
}
