package game.client

import com.google.gson.JsonParser
import org.joml.Matrix4f
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads skin joints and inverse bind matrices from the embedded buffer of a GLB. */
internal object GlbSkeletonLoader {
    fun read(bytes: ByteArray): List<GlbSkeleton> {
        val file = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(file.remaining() >= 20 && file.int == 0x46546c67 && file.int == 2 && file.int == bytes.size)
        fun chunk(type: Int): ByteArray {
            require(file.remaining() >= 8)
            val size = file.int
            require(file.int == type && size >= 0 && size <= file.remaining())
            return ByteArray(size).also(file::get)
        }
        val root = JsonParser.parseString(chunk(0x4e4f534a).toString(Charsets.UTF_8).trimEnd(' ', '\u0000')).asJsonObject
        require(root.getAsJsonObject("asset")?.get("version")?.asString == "2.0")
        val bin = ByteBuffer.wrap(chunk(0x004e4942)).order(ByteOrder.LITTLE_ENDIAN)
        require(!file.hasRemaining())
        val buffers = root.getAsJsonArray("buffers")
        require(buffers != null && buffers.size() == 1 && !buffers[0].asJsonObject.has("uri"))
        val length = buffers[0].asJsonObject.get("byteLength").asInt
        require(length >= 0 && length <= bin.limit() && bin.limit() - length <= 3)
        val skins = root.getAsJsonArray("skins") ?: return emptyList()
        val nodeCount = root.getAsJsonArray("nodes")?.size() ?: 0
        return skins.map { element ->
            val skin = element.asJsonObject
            val joints = skin.getAsJsonArray("joints").map { it.asInt }.toIntArray()
            require(joints.all { it in 0 until nodeCount })
            val inverse = skin.get("inverseBindMatrices")?.asInt?.let { index ->
                val accessor = root.getAsJsonArray("accessors")[index].asJsonObject
                require(!accessor.has("sparse") && accessor.get("type").asString == "MAT4" && accessor.get("componentType").asInt == 5126)
                require(accessor.get("count").asInt == joints.size)
                val view = root.getAsJsonArray("bufferViews")[accessor.get("bufferView").asInt].asJsonObject
                require((view.get("buffer")?.asInt ?: 0) == 0)
                val start = view.get("byteOffset")?.asInt ?: 0
                val offset = accessor.get("byteOffset")?.asInt ?: 0
                val size = view.get("byteLength").asInt
                val stride = view.get("byteStride")?.asInt ?: 64
                require(start >= 0 && offset >= 0 && size >= 0 && stride >= 64)
                require(start.toLong() + size <= length && offset.toLong() + (joints.size - 1L) * stride + 64 <= size)
                List(joints.size) { joint ->
                    Matrix4f().set(FloatArray(16) { component -> bin.getFloat(start + offset + joint * stride + component * 4) })
                }
            } ?: List(joints.size) { Matrix4f() }
            GlbSkeleton(joints, inverse)
        }
    }
}
