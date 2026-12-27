package game.client

import game.shared.HorseRules
import game.shared.HorseSnapshot
import game.shared.HorseSpawn
import game.shared.Terrain
import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Две лошади Северной конюшни. В одиночной игре класс хранит их позиции сам,
 * в сети — плавно догоняет свободных лошадей по строкам H серверного снимка.
 * Лошадь под собственным всадником рисует [Player.drawBody], поэтому здесь
 * остаются только стоящие на дворе.
 */
internal class StableHorses {
    class View(val spawn: HorseSpawn) {
        val id = spawn.id
        val name = spawn.name
        val coat = spawn.coat
        var x = spawn.x
        var z = spawn.z
        var y = Terrain.walkingHeight(spawn.x, spawn.z)
        var yaw = spawn.yaw
        var riderId = 0L
        var galloping = false
        var phase = 0f
        var targetX: Float? = null
        var targetZ = 0f
        var targetY = 0f
        var targetYaw = 0f
        var synced = false
        val moving get() = targetX != null
    }

    private companion object { const val LOCAL_RIDER = -1L }

    private val views = LinkedHashMap<Long, View>().apply {
        for (spawn in HorseRules.spawns) put(spawn.id, View(spawn))
    }
    private var selfId = 0L

    fun all(): Collection<View> = views.values
    fun byId(id: Long): View? = views[id]

    fun applySnapshot(saved: List<HorseSnapshot>, self: Long) {
        selfId = self
        for (horse in saved) {
            val view = views[horse.id] ?: continue
            view.riderId = horse.riderId
            view.galloping = horse.galloping
            if (horse.riderId == selfId && selfId != 0L) {
                // Свою лошадь ведёт локальная физика; снимок лишь подтверждает посадку.
                view.targetX = null
                continue
            }
            val farDismount = view.synced && hypot(horse.x - view.x, horse.z - view.z) > 8f
            if (!view.synced || farDismount) {
                view.x = horse.x
                view.y = horse.y
                view.z = horse.z
                view.yaw = horse.yaw
                view.synced = true
                view.targetX = null
            } else {
                view.targetX = horse.x
                view.targetY = horse.y
                view.targetZ = horse.z
                view.targetYaw = horse.yaw
            }
        }
    }

    /** Своя лошадь всегда находится ровно под седлом. */
    fun syncOwnRider(horseId: Long, player: Player) {
        if (horseId == 0L) return
        val view = views[horseId] ?: return
        view.x = player.position.x
        view.y = player.position.y
        view.z = player.position.z
        view.yaw = player.yaw
        view.phase = player.horseGaitPhase()
        view.galloping = player.gallopingNow
        view.riderId = if (selfId > 0L) selfId else LOCAL_RIDER
        view.targetX = null
        view.synced = true
    }

    fun update(dt: Float) {
        val easing = 1f - exp(-16f * dt)
        for (view in views.values) {
            if (view.riderId == LOCAL_RIDER || (selfId > 0L && view.riderId == selfId)) continue
            val tx = view.targetX
            if (tx != null) {
                view.x += (tx - view.x) * easing
                view.z += (view.targetZ - view.z) * easing
                view.y += (view.targetY - view.y) * easing
                val delta = atan2(sin(view.targetYaw - view.yaw), kotlin.math.cos(view.targetYaw - view.yaw))
                view.yaw += delta * easing
                if (hypot(tx - view.x, view.targetZ - view.z) < 0.004f) {
                    view.x = tx
                    view.y = view.targetY
                    view.z = view.targetZ
                    view.yaw = view.targetYaw
                    view.targetX = null
                }
            }
            val fast = view.moving
            view.phase += dt * HorseModel.phaseRate(if (fast) 1.9f else 0f, false)
        }
    }

    fun nearestMountable(position: Vector3f): View? = views.values
        .asSequence()
        .filter { it.riderId == 0L }
        .filter { HorseRules.inMountReach(it.x - position.x, it.y - position.y, it.z - position.z) }
        .minByOrNull { (it.x - position.x) * (it.x - position.x) + (it.z - position.z) * (it.z - position.z) }

    /** Одиночная игра: сесть в седло сразу, без ожидания сети. */
    fun mountLocal(view: View, player: Player) {
        view.riderId = LOCAL_RIDER
        view.targetX = null
        player.position.set(view.x, view.y, view.z)
        player.velocity.y = 0f
        player.onGround = true
        player.yaw = view.yaw
        player.ridingHorseId = view.id
    }

    /** Одиночная игра: спешиться на свободный бок лошади. */
    fun dismountLocal(player: Player, placeAtSide: Boolean = true): View? {
        val view = views.values.firstOrNull { it.riderId == LOCAL_RIDER }
        if (view == null) {
            player.endRideLocal()
            return null
        }
        val hx = player.position.x
        val hy = player.position.y
        val hz = player.position.z
        val hyaw = player.yaw
        if (placeAtSide) {
            val (x, y, z) = HorseRules.dismountPoint(hx, hz, hyaw)
            player.position.set(x, y, z)
            player.onGround = true
        }
        view.x = hx
        view.y = Terrain.walkingHeight(hx, hz)
        view.z = hz
        view.yaw = hyaw
        view.riderId = 0L
        view.targetX = null
        view.synced = true
        player.endRideLocal()
        return view
    }

    fun drawFree(frustum: org.joml.Matrix4f? = null) {
        for (view in views.values) {
            if (view.riderId != 0L) continue
            if (frustum!=null && !frustum.testSphere(view.x,view.y+1.1f,view.z,2.2f)) continue
            glPushMatrix()
            glTranslatef(view.x, view.y, view.z)
            glRotatef(-view.yaw * 180f / kotlin.math.PI.toFloat() + 180f, 0f, 1f, 0f)
            HorseModel.drawShadow()
            HorseModel.draw(view.coat, view.phase, if (view.moving) .22f else 0f, false, false, view.id)
            glPopMatrix()
        }
    }
}
