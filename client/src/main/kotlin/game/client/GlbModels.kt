package game.client

/** GLB resources owned by the current OpenGL context. */
internal object GlbModels {
    private val models = mutableMapOf<String, List<GlbMeshBuffer>>()

    private class Animated(bytes: ByteArray) : AutoCloseable {
        val asset = GlbAnimatedAsset.read(bytes)
        val parts = mutableListOf<GlbAnimatedMesh>()
        init {
            try {
                for (part in asset.parts.sortedBy { it.mesh.material?.alphaMode == "BLEND" }) {
                    parts += GlbAnimatedMesh(part.mesh, part.node, asset.nodes, part.skeleton,
                        part.influences.joints, part.influences.weights)
                }
            } catch (failure: Throwable) {
                close()
                throw failure
            }
        }

        val bind = GlbPose.evaluate(asset.nodes, null, 0f)
        val bones = asset.parts.flatMap { it.skeleton.joints.toList() }.distinct()
            .associateBy { asset.nodes[it].name }
        val parents = IntArray(asset.nodes.size) { -1 }.also { parent ->
            asset.nodes.forEachIndexed { index, node -> node.children.forEach { parent[it] = index } }
        }
        val localBind = asset.nodes.map { node ->
            node.matrix?.let { org.joml.Matrix4f(it) }
                ?: org.joml.Matrix4f().translationRotateScale(node.translation,node.rotation,node.scale)
        }

        fun drawPose(world: List<org.joml.Matrix4f>, armFlush: Float = 0f) {
            val cache = mutableMapOf<Pair<Int,GlbSkeleton>,List<org.joml.Matrix4f>>()
            parts.forEach { it.drawPose(world,armFlush,cache) }
        }

        fun draw(seconds: Float, clip: Int) {
            val animation = asset.animations.getOrNull(clip)
            require(animation != null || (clip == 0 && asset.animations.isEmpty()))
            val duration = animation?.channels?.maxOfOrNull { it.times.last() } ?: 0f
            val time = if (duration > 0f) seconds % duration else 0f
            val pose = GlbPose.evaluate(asset.nodes, animation, time)
            drawPose(pose)
        }

        override fun close() = parts.forEach { it.close() }
    }

    private val animated = mutableMapOf<String, Animated>()

    private var context: org.lwjgl.opengl.GLCapabilities? = null
    private fun checkContext() {
        val current = org.lwjgl.opengl.GL.getCapabilities()
        if (current !== context) {
            // Buffer names belong to the previous context and cannot be deleted here.
            animated.clear()
            models.clear()
            context = current
        }
    }
    private fun model(resource:String): Animated {
        checkContext()
        return animated.getOrPut(resource) {
            Animated(requireNotNull(javaClass.getResourceAsStream(resource)) { resource }.use { it.readBytes() })
        }
    }

    fun drawAnimated(resource: String, seconds: Float, clip: Int = 0) =
        model(resource).draw(seconds,clip)

    fun drawClip(resource: String, clip: String, time: Float,
                 blend: String?, blendTime: Float, weight: Float) {
        val model = model(resource)
        val asset = model.asset
        fun animation(name: String) = asset.animations.single { it.name == name }
        model.drawPose(GlbPose.evaluate(asset.nodes, animation(clip), time,
            blend?.let(::animation), blendTime, weight))
    }

    fun drawCycle(resource: String, clip: String, phase: Float, socket: String,
                  blend: String? = null, blendPhase: Float = 0f, weight: Float = 0f,
                  adjust: (List<GlbPose.Node>, List<org.joml.Matrix4f>) -> Unit): org.joml.Vector3f =
        drawCycle(resource, clip, phase, socket, blend, blendPhase, weight, null, 0f, 0f, adjust)

    fun drawCycle(resource: String, clip: String, phase: Float, socket: String,
                  blend: String?, blendPhase: Float, weight: Float,
                  upperClip: String?, upperPhase: Float,
                  armFlush: Float = 0f,
                  adjust: (List<GlbPose.Node>, List<org.joml.Matrix4f>) -> Unit): org.joml.Vector3f {
        val model = model(resource)
        val asset = model.asset
        fun animation(name: String) = asset.animations.single { it.name == name }
        fun duration(animation: GlbAnimationLoader.Animation) = animation.channels.maxOf { it.times.last() }
        val primary = animation(clip)
        val secondary = blend?.takeIf { weight > 0f }?.let(::animation)
        val upper = upperClip?.let(::animation)
        val world = GlbPose.evaluateLayered(asset.nodes, primary, phase * duration(primary),
            secondary, blendPhase * (secondary?.let(::duration) ?: 0f), weight,
            upper, upperPhase * (upper?.let(::duration) ?: 0f))
        adjust(asset.nodes, world)
        model.drawPose(world, armFlush)
        val index = asset.nodes.indexOfFirst { it.name == socket }
        require(index >= 0) { "Missing attachment $socket in $resource" }
        return world[index].getTranslation(org.joml.Vector3f())
    }

    // Procedural motion is applied in world axes relative to each bone's bind pose.
    fun pose(resource:String, motion:(String,org.joml.Matrix4f)->Unit) {
        val model = model(resource)
        val world = model.bind.map { org.joml.Matrix4f(it) }
        for ((name,index) in model.bones) motion(name,world[index])
        model.drawPose(world)
    }

    /** Applies local joint rotations while preserving the hierarchy and bind transforms. */
    fun poseHierarchy(resource:String,
        armFlush: Float = 0f,
        afterPose: ((List<org.joml.Matrix4f>,List<org.joml.Matrix4f>,Map<String,Int>)->Unit)? = null,
        bindMotion: ((String,org.joml.Matrix4f,org.joml.Matrix4f)->Unit)? = null,
        motion:(String,org.joml.Matrix4f)->Unit) {
        val model = model(resource)
        val nodes = model.asset.nodes
        val parent = model.parents
        val world = List(nodes.size) { org.joml.Matrix4f() }
        val done = BooleanArray(nodes.size)
        fun visit(index:Int) {
            if (done[index]) return
            val node = nodes[index]
            val local = org.joml.Matrix4f(model.localBind[index])
            if (model.bones[node.name] == index) {
                if (bindMotion != null) bindMotion(node.name,local,model.bind[index])
                else motion(node.name,local)
            }
            if (parent[index] >= 0) {
                visit(parent[index])
                world[index].set(world[parent[index]]).mul(local)
            } else world[index].set(local)
            done[index] = true
        }
        nodes.indices.forEach(::visit)
        model.drawPose(world,armFlush)
        afterPose?.invoke(world,model.bind,model.bones)
    }

    fun draw(resource: String) {
        checkContext()
        require(resource.startsWith("/")) { "Expected an absolute classpath resource" }
        val buffers = models.getOrPut(resource) {
            val bytes = requireNotNull(javaClass.getResourceAsStream(resource)) { "Missing GLB resource: $resource" }
                .use { it.readBytes() }
            val created = mutableListOf<GlbMeshBuffer>()
            try {
                for (mesh in GlbLoader.readScene(bytes).sortedBy { it.material?.alphaMode == "BLEND" }) created += GlbMeshBuffer(mesh)
                created
            } catch (failure: Throwable) {
                created.forEach(GlbMeshBuffer::close)
                throw failure
            }
        }
        buffers.forEach(GlbMeshBuffer::draw)
    }

    fun dispose() {
        animated.values.forEach { it.close() }
        animated.clear()
        models.values.flatten().forEach(GlbMeshBuffer::close)
        models.clear()
    }
}
