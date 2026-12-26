package game.client

import com.google.gson.JsonParser
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads uncompressed node translation, rotation and scale animation channels. */
internal object GlbAnimationLoader {
    data class Channel(val node: Int, val path: String, val times: FloatArray, val values: FloatArray,
                       val interpolation: GlbAnimation.Interpolation) {
        fun sample(time: Float): FloatArray = GlbAnimation.sample(times, values, if (path == "rotation") 4 else 3,
            time, interpolation, path == "rotation")
    }
    data class Animation(val name: String?, val channels: List<Channel>)

    fun read(bytes: ByteArray): List<Animation> {
        val file = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(file.remaining() >= 20 && file.int == 0x46546c67 && file.int == 2 && file.int == bytes.size) { "Invalid GLB header" }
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
        val accessors = root.getAsJsonArray("accessors")
        val views = root.getAsJsonArray("bufferViews")
        fun floats(index: Int, type: String, components: Int): FloatArray {
            val accessor = accessors[index].asJsonObject
            require(!accessor.has("sparse") && accessor.get("componentType").asInt == 5126 && accessor.get("type").asString == type)
            val view = views[accessor.get("bufferView").asInt].asJsonObject
            require((view.get("buffer")?.asInt ?: 0) == 0)
            val start = view.get("byteOffset")?.asInt ?: 0
            val offset = accessor.get("byteOffset")?.asInt ?: 0
            val viewLength = view.get("byteLength").asInt
            val stride = view.get("byteStride")?.asInt ?: components * 4
            val count = accessor.get("count").asInt
            require(start >= 0 && offset >= 0 && viewLength >= 0 && count > 0 && stride >= components * 4)
            require(start.toLong() + viewLength <= length && offset.toLong() + (count - 1L) * stride + components * 4 <= viewLength)
            return FloatArray(Math.multiplyExact(count, components)) { i ->
                bin.getFloat(start + offset + (i / components) * stride + (i % components) * 4).also { require(it.isFinite()) }
            }
        }
        val animations = root.getAsJsonArray("animations") ?: return emptyList()
        val nodeCount = root.getAsJsonArray("nodes")?.size() ?: 0
        return animations.map { entry ->
            val animation = entry.asJsonObject
            val samplers = animation.getAsJsonArray("samplers")
            val channels = animation.getAsJsonArray("channels").map { channelEntry ->
                val channel = channelEntry.asJsonObject
                val target = channel.getAsJsonObject("target")
                val node = target.get("node").asInt
                require(node in 0 until nodeCount)
                val path = target.get("path").asString
                require(path in setOf("translation", "rotation", "scale")) { "Unsupported animation target: $path" }
                val sampler = samplers[channel.get("sampler").asInt].asJsonObject
                val interpolation = when (sampler.get("interpolation")?.asString ?: "LINEAR") {
                    "LINEAR" -> GlbAnimation.Interpolation.LINEAR
                    "STEP" -> GlbAnimation.Interpolation.STEP
                    "CUBICSPLINE" -> GlbAnimation.Interpolation.CUBICSPLINE
                    else -> error("Unsupported animation interpolation")
                }
                val times = floats(sampler.get("input").asInt, "SCALAR", 1)
                val components = if (path == "rotation") 4 else 3
                val values = floats(sampler.get("output").asInt, if (components == 4) "VEC4" else "VEC3", components)
                val multiplier = if (interpolation == GlbAnimation.Interpolation.CUBICSPLINE) 3 else 1
                require(values.size.toLong() == times.size.toLong() * components * multiplier && (1 until times.size).all { times[it] > times[it - 1] })
                Channel(node, path, times, values, interpolation)
            }
            Animation(animation.get("name")?.asString, channels)
        }
    }
}
