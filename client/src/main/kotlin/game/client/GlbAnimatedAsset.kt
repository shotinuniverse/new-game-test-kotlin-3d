package game.client

import com.google.gson.JsonParser
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** CPU representation of the skinned primitives attached to GLB scene nodes. */
internal object GlbAnimatedAsset {
    data class Part(val node: Int, val mesh: GlbLoader.Mesh, val skeleton: GlbSkeleton,
                    val influences: GlbInfluenceLoader.Influences)
    data class Asset(val nodes: List<GlbPose.Node>, val animations: List<GlbAnimationLoader.Animation>, val parts: List<Part>)

    fun read(bytes: ByteArray): Asset {
        val file = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(file.remaining() >= 20 && file.int == 0x46546c67 && file.int == 2 && file.int == bytes.size)
        val length = file.int
        require(file.int == 0x4e4f534a && length >= 0 && length <= file.remaining())
        val json = ByteArray(length).also(file::get).toString(Charsets.UTF_8).trimEnd(' ', '\u0000')
        val root = JsonParser.parseString(json).asJsonObject
        val nodes = GlbNodeLoader.read(bytes)
        val animations = GlbAnimationLoader.read(bytes)
        val skins = GlbSkeletonLoader.read(bytes)
        val nodeJson = root.getAsJsonArray("nodes") ?: error("Animated GLB has no nodes")
        val meshes = root.getAsJsonArray("meshes") ?: error("Animated GLB has no meshes")
        val parts = mutableListOf<Part>()
        for ((nodeIndex, entry) in nodeJson.withIndex()) {
            val node = entry.asJsonObject
            if (!node.has("skin")) continue
            require(node.has("mesh")) { "Skinned node has no mesh" }
            val meshIndex = node.get("mesh").asInt
            val skinIndex = node.get("skin").asInt
            require(meshIndex in 0 until meshes.size() && skinIndex in skins.indices)
            val primitives = meshes[meshIndex].asJsonObject.getAsJsonArray("primitives")
            for (primitiveIndex in 0 until primitives.size()) {
                val mesh = GlbLoader.readPrimitive(bytes, meshIndex, primitiveIndex)
                val influences = GlbInfluenceLoader.read(bytes, meshIndex, primitiveIndex)
                require(influences.joints.size == mesh.positions.size / 3 * 4)
                for (i in influences.joints.indices) if (influences.weights[i] > 0f) {
                    require(influences.joints[i] in skins[skinIndex].joints.indices) { "Invalid joint index" }
                }
                parts += Part(nodeIndex, mesh, skins[skinIndex], influences)
            }
        }
        require(parts.isNotEmpty()) { "No skinned meshes found" }
        return Asset(nodes, animations, parts)
    }
}
