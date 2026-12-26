package game.client

import com.google.gson.JsonParser
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads static node transforms and hierarchy for animation pose evaluation. */
internal object GlbNodeLoader {
    fun read(bytes: ByteArray): List<GlbPose.Node> {
        val file = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(file.remaining() >= 20 && file.int == 0x46546c67 && file.int == 2 && file.int == bytes.size)
        val length = file.int
        require(file.int == 0x4e4f534a && length >= 0 && length <= file.remaining())
        val json = ByteArray(length).also(file::get).toString(Charsets.UTF_8).trimEnd(' ', '\u0000')
        val root = JsonParser.parseString(json).asJsonObject
        require(root.getAsJsonObject("asset")?.get("version")?.asString == "2.0")
        val nodes = root.getAsJsonArray("nodes") ?: return emptyList()
        return nodes.map { entry ->
            val node = entry.asJsonObject
            fun values(name: String, count: Int): FloatArray? = node.getAsJsonArray(name)?.let { array ->
                require(array.size() == count)
                FloatArray(count) { array[it].asFloat.also { value -> require(value.isFinite()) } }
            }
            val matrix = values("matrix", 16)
            require(matrix == null || (!node.has("translation") && !node.has("rotation") && !node.has("scale"))) {
                "A node matrix cannot be combined with translation, rotation or scale"
            }
            val translation = values("translation", 3) ?: floatArrayOf(0f, 0f, 0f)
            val rotation = values("rotation", 4) ?: floatArrayOf(0f, 0f, 0f, 1f)
            val scale = values("scale", 3) ?: floatArrayOf(1f, 1f, 1f)
            val quaternion = Quaternionf(rotation[0], rotation[1], rotation[2], rotation[3])
            require(quaternion.lengthSquared() > 1e-12f)
            GlbPose.Node(
                name = node.get("name")?.asString ?: "",
                children = node.getAsJsonArray("children")?.map { it.asInt }?.toIntArray() ?: intArrayOf(),
                translation = Vector3f(translation), rotation = quaternion.normalize(), scale = Vector3f(scale),
                matrix = matrix?.let { Matrix4f().set(it) },
            )
        }.also { GlbPose.evaluate(it, null, 0f) }
    }
}
