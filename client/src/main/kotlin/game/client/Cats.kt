package game.client

import game.shared.EntitySnapshot
import game.shared.AnimalState
import game.shared.CAT_STAND_SECONDS
import game.shared.WorldRules
import org.joml.Matrix4f
import org.lwjgl.opengl.GL11.*
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/** Views follow the authoritative snapshots; offline play supplies the same simulation locally. */
internal class Cats {
    internal class View(saved: EntitySnapshot) {
        var x = saved.x
        var y = saved.y
        var z = saved.z
        var yaw = saved.yaw
        var target = saved
        var clip = if (saved.animalState == AnimalState.SIT) "Sit" else "Walk"
        var time = 0f
        var stride = 0f

        fun animate(dt: Float, distance: Float) {
            val sitting = target.animalState == AnimalState.SIT
            if (sitting && (clip == "Walk" || clip == "StandUp")) {
                time = if (clip == "Walk") 0f else (1f - time / CAT_STAND_SECONDS) * .8f
                clip = "SitDown"
            } else if (!sitting && (clip == "Sit" || clip == "SitDown")) {
                time = if (clip == "Sit") 0f else (1f - time / .8f) * CAT_STAND_SECONDS
                clip = "StandUp"
            }
            time += dt
            if (clip == "SitDown" && time >= .8f) {
                clip = "Sit"
                time -= .8f
            } else if (clip == "StandUp" && time >= CAT_STAND_SECONDS) {
                clip = "Walk"
                time = 0f
            }
            if (clip == "Walk") {
                // One 15-frame cycle at 30 fps covers 21 cm in model space.
                stride = (stride + distance * .5f / .21f) % .5f
                time = stride
            } else if (clip == "Sit") time %= 3f
        }

        fun drawModel() {
            val walkWeight = when (clip) {
                "SitDown" -> 1f - time / .16f
                "StandUp" -> 1f - (CAT_STAND_SECONDS - time) / .16f
                else -> 0f
            }.coerceIn(0f, 1f)
            GlbModels.drawClip("/meshes/cat-animated.glb", clip, time,
                if (walkWeight > 0f) "Walk" else null, stride, walkWeight)
        }
    }

    private val views = linkedMapOf<Long, View>()
    internal fun all(): Collection<View> = views.values

    fun applySnapshot(entities: List<EntitySnapshot>) {
        val cats = entities.filter { it.type == WorldRules.CAT_TYPE ||
            it.type == WorldRules.DOG_TYPE || it.type == WorldRules.CHICKEN_TYPE }
        for (cat in cats) {
            val view = views.getOrPut(cat.id) { View(cat) }
            if (hypot(view.x - cat.x, view.z - cat.z) > 8f) {
                view.x = cat.x; view.y = cat.y; view.z = cat.z; view.yaw = cat.yaw
            }
            view.target = cat
        }
        views.keys.retainAll(cats.map { it.id }.toSet())
    }

    fun update(dt: Float) {
        val ease = 1f - exp(-16f * dt.coerceAtLeast(0f))
        for (view in views.values) {
            val target = view.target
            val distance = hypot(target.x - view.x, target.z - view.z) * ease
            view.animate(dt.coerceAtLeast(0f), distance)
            view.x += (target.x - view.x) * ease
            view.y += (target.y - view.y) * ease
            view.z += (target.z - view.z) * ease
            val angle = atan2(sin(target.yaw - view.yaw), cos(target.yaw - view.yaw))
            view.yaw += angle * ease
        }
    }

    fun draw(frustum: Matrix4f? = null, eye: org.joml.Vector3f? = null,
             loaded: (Float,Float)->Boolean = { _,_ -> true }) {
        for (view in views.values) {
            if (!loaded(view.x,view.z)) continue
            val distance=eye?.let { hypot(it.x-view.x,it.z-view.z) } ?: 0f
            val range=CityActorDetail.range(RenderQuality.current)
            if (distance>range.far) continue
            if (frustum != null && !frustum.testSphere(view.x, view.y + .15f, view.z, .5f)) continue
            glPushMatrix()
            try {
                glTranslatef(view.x, view.y, view.z)
                // The model's face points along +Z, as does a zero server yaw.
                glRotatef(view.yaw * 180f / PI.toFloat(), 0f, 1f, 0f)
                if (view.target.type == WorldRules.CAT_TYPE && distance<range.full) view.drawModel()
                else drawCourtyardAnimal(view.target.type, if (distance>range.full) 0f else view.time)
            } finally {
                glPopMatrix()
            }
        }
    }
}
