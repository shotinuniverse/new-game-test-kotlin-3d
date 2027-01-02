package game.client

import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f

/** Evaluates a glTF node hierarchy using the supplied animation channels. */
internal object GlbPose {
    data class Node(
        val children: IntArray = intArrayOf(),
        val translation: Vector3f = Vector3f(),
        val rotation: Quaternionf = Quaternionf(),
        val scale: Vector3f = Vector3f(1f),
        val matrix: Matrix4f? = null,
        val name: String = "",
    )

    fun evaluate(nodes: List<Node>, animation: GlbAnimationLoader.Animation?, time: Float,
                 blend: GlbAnimationLoader.Animation? = null, blendTime: Float = 0f,
                 weight: Float = 0f): List<Matrix4f> =
        evaluateLayered(nodes, animation, time, blend, blendTime, weight, null, 0f)

    fun evaluateLayered(nodes: List<Node>, animation: GlbAnimationLoader.Animation?, time: Float,
                        blend: GlbAnimationLoader.Animation? = null, blendTime: Float = 0f,
                        weight: Float = 0f, upper: GlbAnimationLoader.Animation?,
                        upperTime: Float): List<Matrix4f> {
        require(time.isFinite())
        val translations = nodes.map { Vector3f(it.translation) }
        val rotations = nodes.map { Quaternionf(it.rotation) }
        val scales = nodes.map { Vector3f(it.scale) }
        val targets = mutableSetOf<Pair<Int, String>>()
        animation?.channels?.forEach { channel ->
            require(channel.node in nodes.indices && nodes[channel.node].matrix == null)
            require(targets.add(channel.node to channel.path)) { "Duplicate animation target" }
            val value = channel.sample(time)
            when (channel.path) {
                "translation" -> translations[channel.node].set(value[0], value[1], value[2])
                "rotation" -> rotations[channel.node].set(value[0], value[1], value[2], value[3])
                "scale" -> scales[channel.node].set(value[0], value[1], value[2])
                else -> error("Unsupported animation target")
            }
        }
        if (blend != null && weight > 0f) {
            // Blend local transforms before hierarchy evaluation to preserve bone lengths.
            val t = nodes.map { Vector3f(it.translation) }
            val r = nodes.map { Quaternionf(it.rotation) }
            val s = nodes.map { Vector3f(it.scale) }
            for (channel in blend.channels) {
                val v = channel.sample(blendTime)
                when (channel.path) {
                    "translation" -> t[channel.node].set(v[0], v[1], v[2])
                    "rotation" -> r[channel.node].set(v[0], v[1], v[2], v[3])
                    "scale" -> s[channel.node].set(v[0], v[1], v[2])
                }
            }
            for (i in nodes.indices) {
                translations[i].lerp(t[i], weight)
                rotations[i].slerp(r[i], weight)
                scales[i].lerp(s[i], weight)
            }
        }
        // Keep the gait on the pelvis and legs while the weapon follows the authored swing.
        if (upper != null) {
            val mask = BooleanArray(nodes.size)
            fun mark(index: Int) {
                if (mask[index]) return
                mask[index] = true
                for (child in nodes[index].children) mark(child)
            }
            mark(nodes.indexOfFirst { it.name == "spine" }.also { require(it >= 0) })
            for (channel in upper.channels) {
                if (!mask[channel.node] || channel.path != "rotation") continue
                val q = channel.sample(upperTime)
                rotations[channel.node].set(q[0], q[1], q[2], q[3])
            }
        }
        val parents = IntArray(nodes.size) { -1 }
        for ((parent, node) in nodes.withIndex()) for (child in node.children) {
            require(child in nodes.indices && parents[child] == -1) { "Invalid node hierarchy" }
            parents[child] = parent
        }
        val world = List(nodes.size) { Matrix4f() }
        val state = IntArray(nodes.size)
        fun visit(index: Int) {
            require(state[index] != 1) { "Cycle in node hierarchy" }
            if (state[index] == 2) return
            state[index] = 1
            val parent = parents[index]
            if (parent >= 0) visit(parent)
            val local = nodes[index].matrix?.let(::Matrix4f)
                ?: Matrix4f().translationRotateScale(translations[index], rotations[index], scales[index])
            require(local.isFinite)
            if (parent >= 0) world[index].set(world[parent]).mul(local) else world[index].set(local)
            state[index] = 2
        }
        for (index in nodes.indices) visit(index)
        return world
    }
}
