package game.client

import game.shared.Terrain
import game.shared.WorldCollision
import org.joml.Vector3f
import kotlin.math.cos
import kotlin.math.sin

internal class FollowCamera {
    private var pitch = 0.24f
    private var distance = 4.1f
    private var resolvedDistance = distance
    private var zoomSeen = distance
    private var clearFor = 0f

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

    fun eye(target: Vector3f, yaw: Float, dt: Float = 1f): Vector3f {
        val back = Vector3f(-sin(yaw)*cos(pitch), sin(pitch), cos(yaw)*cos(pitch))
        val point = Vector3f()
        if (distance != zoomSeen) {
            // zooming in must be immediate; zooming out eases later with the collision spring
            if (distance < resolvedDistance) resolvedDistance = distance
            zoomSeen = distance
            clearFor = 0f
        }
        val steps = kotlin.math.ceil(distance / 0.1f).toInt()
        var allowed = distance
        for (i in 1..steps) {
            point.set(target).fma(distance*i/steps, back)
            if (point.y < Terrain.height(point.x, point.z) + 0.16f ||
                WorldCollision.nearbyObstacles(point.x, point.z).any {
                    point.x >= it.minX-0.1f && point.x <= it.maxX+0.1f &&
                    point.z >= it.minZ-0.1f && point.z <= it.maxZ+0.1f &&
                    point.y >= it.minY-0.1f && point.y <= it.maxY+0.1f
                }) {
                allowed = distance * (i-1).coerceAtLeast(1) / steps
                break
            }
        }
        // Pull in instantly when a trunk comes between camera and hero, but ease back out
        // only after a short clear spell. Earlier every obstacle edge snapped the camera
        // between two points frame by frame, which looked like the hero itself was twitching.
        if (allowed < resolvedDistance || dt >= 0.5f) {
            resolvedDistance = allowed
            clearFor = 0f
        } else if (allowed > resolvedDistance) {
            clearFor += dt
            if (clearFor > 0.18f) {
                resolvedDistance += (allowed - resolvedDistance) * (1f - kotlin.math.exp(-6f * dt))
            }
        }
        resolvedDistance = resolvedDistance.coerceIn(0f, distance)
        return point.set(target).fma(resolvedDistance, back)
    }
}
