package game.client

import com.google.gson.JsonParser
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads the first set of joint indices and weights for one glTF mesh primitive. */
internal object GlbInfluenceLoader {
    data class Influences(val joints: IntArray, val weights: FloatArray)

    fun read(bytes: ByteArray, meshIndex: Int, primitiveIndex: Int): Influences {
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
        val bufferLength = buffers[0].asJsonObject.get("byteLength").asInt
        require(bufferLength >= 0 && bufferLength <= bin.limit() && bin.limit() - bufferLength <= 3)
        val primitive = root.getAsJsonArray("meshes")[meshIndex].asJsonObject.getAsJsonArray("primitives")[primitiveIndex].asJsonObject
        val attributes = primitive.getAsJsonObject("attributes")
        require(!attributes.has("JOINTS_1") && !attributes.has("WEIGHTS_1")) { "More than four influences are not supported" }
        val accessors = root.getAsJsonArray("accessors")
        val views = root.getAsJsonArray("bufferViews")
        data class Layout(val start: Int, val count: Int, val stride: Int, val width: Int, val component: Int, val normalized: Boolean)
        fun layout(index: Int, allowed: Set<Int>): Layout {
            val accessor = accessors[index].asJsonObject
            require(!accessor.has("sparse") && accessor.get("type").asString == "VEC4")
            val component = accessor.get("componentType").asInt
            require(component in allowed)
            val width = when (component) { 5121 -> 1; 5123 -> 2; else -> 4 }
            val view = views[accessor.get("bufferView").asInt].asJsonObject
            require((view.get("buffer")?.asInt ?: 0) == 0)
            val start = view.get("byteOffset")?.asInt ?: 0
            val offset = accessor.get("byteOffset")?.asInt ?: 0
            val length = view.get("byteLength").asInt
            val stride = view.get("byteStride")?.asInt ?: width * 4
            val count = accessor.get("count").asInt
            require(start >= 0 && offset >= 0 && length >= 0 && count > 0 && stride >= width * 4)
            require(start.toLong() + length <= bufferLength && offset.toLong() + (count - 1L) * stride + width * 4 <= length)
            return Layout(start + offset, count, stride, width, component, accessor.get("normalized")?.asBoolean ?: false)
        }
        val j = layout(attributes.get("JOINTS_0").asInt, setOf(5121, 5123))
        val w = layout(attributes.get("WEIGHTS_0").asInt, setOf(5121, 5123, 5126))
        val position = accessors[attributes.get("POSITION").asInt].asJsonObject
        require(position.get("count").asInt == j.count && w.count == j.count)
        require(!j.normalized && (w.component == 5126 || w.normalized))
        fun value(layout: Layout, i: Int): Int {
            val at = layout.start + (i / 4) * layout.stride + (i % 4) * layout.width
            return when (layout.component) { 5121 -> bin.get(at).toInt() and 255; 5123 -> bin.getShort(at).toInt() and 65535; else -> bin.getInt(at) }
        }
        val count = Math.multiplyExact(j.count, 4)
        val joints = IntArray(count) { value(j, it) }
        val weights = FloatArray(count) { i ->
            when (w.component) { 5121 -> value(w, i) / 255f; 5123 -> value(w, i) / 65535f; else -> Float.fromBits(value(w, i)) }
                .also { require(it.isFinite() && it >= 0f) }
        }
        for (vertex in 0 until j.count) require((0..3).sumOf { weights[vertex * 4 + it].toDouble() } > 0.0)
        return Influences(joints, weights)
    }
}
