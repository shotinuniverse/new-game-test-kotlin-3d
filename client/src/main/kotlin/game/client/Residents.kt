package game.client

import game.shared.*
import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import kotlin.math.*

internal class Residents {
    private data class Stop(val time: Int, val x: Float, val z: Float)
    // Mirror the route across the avenue. Repeated points are stops for conversation or errands.
    private val route = listOf(
        Stop(0,7f,30f), Stop(4,7f,35f), Stop(9,0.8f,35f), Stop(17,0.8f,35f),
        Stop(23,0.8f,43f), Stop(27,0.8f,48f), Stop(31,0.8f,48f),
        Stop(39,4f,38f), Stop(43,9f,38f), Stop(48,9f,44f), Stop(54,9f,44f),
        Stop(61,9f,35f), Stop(63,7f,35f), Stop(67,7f,30f), Stop(72,7f,30f)
    )
    class Citizen(val name: String, val lines: List<String>) {
        val pos = Vector3f()
        var yaw = 0f
        var walking = false
        var speaking: String? = null
        internal val steps = StepCadence()
        private var next = 0
        fun reply() = "$name — " + lines[next++ % lines.size]
    }
    val people = listOf(
        Citizen("Илья, звонарь", listOf("Колокол сняли за долги.", "А к утру он снова звонит.")),
        Citizen("Фёдор, писарь", listOf("Я веду список воскресших.", "Вчера нашёл там свою подпись.")),
        Citizen("Марк, аптекарь", listOf("Лавка под бордовой вывеской.", "Спросите, почём нынче забвение.")),
        Citizen("Лев, посыльный", listOf("Несу письмо в лабораторию.", "Печать тёплая. Оно дышит.")),
        Citizen("Пётр, сторож", listOf("Не стойте под шпилем.", "С него каплет воск. Даже зимой.")),
        Citizen("Савва, печатник", listOf("Печатаю отпущения оптом.", "Беднякам полагается полгреха."))
    )
    private val gossip = listOf(
        "Ты тоже слышал звон?" to "Тише. В башне пусто.",
        "Опять подорожали свечи?" to "Теперь и тени платят за свет.",
        "Видел вчерашний указ?" to "Да. Сны теперь сдают под расписку."
    )

    fun update(seconds: Double, listener: Vector3f? = null) {
        people.forEachIndexed { i, p ->
            val side = if (i%2 == 0) -1f else 1f
            val t = ((seconds + i/2*24) % 72).toFloat().coerceAtMost(71.99999f)
            val k = route.indexOfFirst { it.time > t }
            val a = route[k-1]
            val b = route[k]
            val fraction = (t-a.time)/(b.time-a.time)
            val dx = side*(b.x-a.x)
            val dz = b.z-a.z
            val x = side*a.x+fraction*dx
            val z = a.z+fraction*dz
            p.pos.set(x,0f,z)
            p.walking = dx != 0f || dz != 0f
            p.yaw = when {
                p.walking -> Math.toDegrees(atan2(dx,dz).toDouble()).toFloat()
                a.time == 9 -> -90f*side
                else -> 0f
            }
            p.speaking = when {
                a.time != 9 -> null
                t < 13 && side < 0 -> gossip[i/2].first
                t >= 13 && side > 0 -> gossip[i/2].second
                else -> null
            }
        }
    }

    fun nearest(eye: Vector3f) = people.minByOrNull { it.pos.distanceSquared(eye) }
        ?.takeIf { it.pos.distanceSquared(eye) < 5f && (1..5).none { step ->
            val f = step/6f
            WorldCollision.blocked(eye.x+(it.pos.x-eye.x)*f,0f,eye.z+(it.pos.z-eye.z)*f)
        } }

    fun draw(time: Float) {
        people.forEachIndexed { i, p ->
            glPushMatrix()
            glTranslatef(p.pos.x,0f,p.pos.z)
            glRotatef(p.yaw,0f,1f,0f)
            drawPerson(i,p.walking,time)
            glPopMatrix()
        }
    }

    companion object {
        private val models = List(6) { i ->
            SkeletalModel().apply {
                if (i%2 == 0) wardrobe = wardrobe.select(Outfit.STEALTH)
                if (i%3 == 1) wardrobe = wardrobe.toggle(WearSlot.HEAD)
                if (i%3 != 2) wardrobe = wardrobe.toggle(WearSlot.SHOULDERS)
            }
        }

        fun drawPerson(i: Int, moving: Boolean = false, time: Float = 0f) {
            val model = models[i]
            val state = if (moving) SkeletalAnimator.State.WALK else SkeletalAnimator.State.IDLE
            SkeletalAnimator.animate(model,state,time*(if (moving) 8f else 2f)+i,0f)
            model.head.animRot.x += 0.17f
            glPushMatrix()
            glScalef(1f,0.93f+0.024f*i,1f)
            model.draw()
            glPopMatrix()
        }
    }
}
