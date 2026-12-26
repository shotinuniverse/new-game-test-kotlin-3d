package game.client

import com.google.gson.JsonParser
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f

/** Reader for uncompressed static GLB triangle meshes. */
internal object GlbLoader {
    data class Sampler(val magFilter: Int = 9729, val minFilter: Int = 9987, val wrapS: Int = 10497, val wrapT: Int = 10497)
    data class Material(val baseColor: FloatArray, val metallic: Float, val roughness: Float, val baseColorImage: ByteArray? = null, val sampler: Sampler = Sampler(), val alphaMode: String = "OPAQUE", val alphaCutoff: Float = 0.5f, val doubleSided: Boolean = false,
        val maps: Map<String, ImageMap> = emptyMap(), val normalScale:Float=1f,
        val occlusionStrength:Float=1f, val emission:FloatArray=FloatArray(3))
    data class ImageMap(val bytes: ByteArray, val sampler: Sampler)
    data class Mesh(val positions: FloatArray, val indices: IntArray, val material: Material? = null, val normals: FloatArray? = null, val texCoords: FloatArray? = null)

    fun read(bytes: ByteArray): Mesh {
        val meshes = readScene(bytes)
        require(meshes.size == 1) { "Expected exactly one mesh primitive" }
        return meshes.single()
    }

    fun readScene(bytes: ByteArray): List<Mesh> = readInternal(bytes, null)

    /** Load a primitive in mesh-local coordinates for skinning. */
    fun readPrimitive(bytes: ByteArray, meshIndex: Int, primitiveIndex: Int): Mesh =
        readInternal(bytes, meshIndex to primitiveIndex).single()

    private fun readInternal(bytes: ByteArray, selection: Pair<Int, Int>?): List<Mesh> {
        val file = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(file.remaining() >= 20 && file.int == 0x46546c67) { "Invalid GLB header" }
        require(file.int == 2 && file.int == bytes.size) { "Unsupported GLB version or length" }
        fun chunk(type: Int): ByteArray {
            require(file.remaining() >= 8) { "Missing GLB chunk" }
            val size = file.int
            require(file.int == type && size >= 0 && size <= file.remaining()) { "Invalid GLB chunk" }
            return ByteArray(size).also(file::get)
        }
        val root = JsonParser.parseString(chunk(0x4e4f534a).toString(Charsets.UTF_8).trimEnd(' ', '\u0000')).asJsonObject
        require(root.getAsJsonObject("asset")?.get("version")?.asString == "2.0") { "Unsupported glTF asset version" }
        val bin = ByteBuffer.wrap(chunk(0x004e4942)).order(ByteOrder.LITTLE_ENDIAN)
        require(!file.hasRemaining()) { "Unexpected GLB chunks" }
        require(!root.has("extensionsRequired")) { "Required GLB extensions are not supported" }
        require(selection != null || (!root.has("skins") && !root.has("animations"))) { "Animated GLB requires the animated loader" }
        val buffers = root.getAsJsonArray("buffers")
        require(buffers != null && buffers.size() == 1) { "Expected one embedded buffer" }
        val buffer = buffers[0].asJsonObject
        require(!buffer.has("uri")) { "External buffers are not supported" }
        val bufferLength = buffer.get("byteLength").asInt
        require(bufferLength >= 0 && bufferLength <= bin.limit() && bin.limit() - bufferLength <= 3) { "Invalid embedded buffer length" }
        val meshes = root.getAsJsonArray("meshes")
        val accessors = root.getAsJsonArray("accessors")
        val views = root.getAsJsonArray("bufferViews")
        fun readPrimitive(primitive: com.google.gson.JsonObject, world: Matrix4f): Mesh {
            require(!primitive.has("targets")) { "Morph targets are not supported" }
            val material = primitive.get("material")?.asInt?.let { index ->
                val source = root.getAsJsonArray("materials")[index].asJsonObject
                val alphaMode = source.get("alphaMode")?.asString ?: "OPAQUE"
                require(alphaMode in setOf("OPAQUE", "MASK", "BLEND")) { "Invalid alpha mode" }
                val alphaCutoff = source.get("alphaCutoff")?.asFloat ?: 0.5f
                require(alphaCutoff.isFinite() && alphaCutoff in 0f..1f)
                val doubleSided = source.get("doubleSided")?.asBoolean ?: false
                val pbr = source.getAsJsonObject("pbrMetallicRoughness")
                fun map(info: com.google.gson.JsonObject?): ImageMap? = info?.let { textureInfo ->
                    var sampler = Sampler()
                    require((textureInfo.get("texCoord")?.asInt ?: 0) == 0) { "Only TEXCOORD_0 is supported" }
                    val texture = root.getAsJsonArray("textures")[textureInfo.get("index").asInt].asJsonObject
                    texture.get("sampler")?.asInt?.let { samplerIndex ->
                        val s = root.getAsJsonArray("samplers")[samplerIndex].asJsonObject
                        sampler = Sampler(s.get("magFilter")?.asInt ?: 9729, s.get("minFilter")?.asInt ?: 9987,
                            s.get("wrapS")?.asInt ?: 10497, s.get("wrapT")?.asInt ?: 10497)
                        require(sampler.magFilter in setOf(9728, 9729) && sampler.minFilter in setOf(9728, 9729, 9984, 9985, 9986, 9987))
                        require(sampler.wrapS in setOf(33071, 33648, 10497) && sampler.wrapT in setOf(33071, 33648, 10497))
                    }
                    val image = root.getAsJsonArray("images")[texture.get("source").asInt].asJsonObject
                    require(!image.has("uri")) { "External images are not supported" }
                    require(image.get("mimeType").asString in setOf("image/png", "image/jpeg"))
                    val view = root.getAsJsonArray("bufferViews")[image.get("bufferView").asInt].asJsonObject
                    require((view.get("buffer")?.asInt ?: 0) == 0)
                    val offset = view.get("byteOffset")?.asInt ?: 0
                    val length = view.get("byteLength").asInt
                    require(offset >= 0 && length >= 0 && offset.toLong() + length <= bufferLength)
                    ImageMap(ByteArray(length).also { bin.duplicate().position(offset).get(it) }, sampler)
                }
                val color = pbr?.getAsJsonArray("baseColorFactor")?.let { values ->
                    require(values.size() == 4)
                    FloatArray(4) { values[it].asFloat.also { value -> require(value.isFinite() && value in 0f..1f) } }
                } ?: floatArrayOf(1f, 1f, 1f, 1f)
                val metallic = pbr?.get("metallicFactor")?.asFloat ?: 1f
                val roughness = pbr?.get("roughnessFactor")?.asFloat ?: 1f
                require(metallic.isFinite() && metallic in 0f..1f && roughness.isFinite() && roughness in 0f..1f)
                val base = map(pbr?.getAsJsonObject("baseColorTexture"))
                val maps = buildMap {
                    map(pbr?.getAsJsonObject("metallicRoughnessTexture"))?.let { put("metallicRoughness", it) }
                    for (key in listOf("normal", "occlusion", "emissive")) {
                        map(source.getAsJsonObject(key + "Texture"))?.let { put(key, it) }
                    }
                }
                Material(color, metallic, roughness, base?.bytes, base?.sampler ?: Sampler(), alphaMode, alphaCutoff, doubleSided, maps,
                    source.getAsJsonObject("normalTexture")?.get("scale")?.asFloat ?: 1f,
                    source.getAsJsonObject("occlusionTexture")?.get("strength")?.asFloat ?: 1f,
                    FloatArray(3) { source.getAsJsonArray("emissiveFactor")?.get(it)?.asFloat ?: 0f })
            }
            require((primitive.get("mode")?.asInt ?: 4) == 4) { "Expected triangles" }
            fun accessor(index: Int, expectedType: String, allowed: Set<Int>): Pair<IntArray, Int> {
                val a = accessors[index].asJsonObject
                require(!a.has("sparse") && a.get("type").asString == expectedType)
                val component = a.get("componentType").asInt
                require(component in allowed)
                val view = views[a.get("bufferView").asInt].asJsonObject
                require((view.get("buffer")?.asInt ?: 0) == 0)
                val width = when (component) { 5121 -> 1; 5123 -> 2; else -> 4 }
                val element = width * when (expectedType) { "VEC3" -> 3; "VEC2" -> 2; else -> 1 }
                val stride = view.get("byteStride")?.asInt ?: element
                val count = a.get("count").asInt
                val viewStart = view.get("byteOffset")?.asInt ?: 0
                val offset = a.get("byteOffset")?.asInt ?: 0
                val length = view.get("byteLength").asInt
                require(count >= 0 && stride >= element && offset >= 0 && viewStart >= 0 && length >= 0)
                require(viewStart.toLong() + length <= bufferLength && offset.toLong() + (if (count == 0) 0L else (count - 1L) * stride + element) <= length.toLong())
                return intArrayOf(viewStart + offset, stride, count, component) to width
            }
            val positionIndex = primitive.getAsJsonObject("attributes").get("POSITION").asInt
            val (position, _) = accessor(positionIndex, "VEC3", setOf(5126))
            val positions = FloatArray(position[2] * 3) { i -> bin.getFloat(position[0] + (i / 3) * position[1] + (i % 3) * 4) }
            require(positions.all(Float::isFinite))
            val normals = primitive.getAsJsonObject("attributes").get("NORMAL")?.asInt?.let { normalIndex ->
                val (normal, _) = accessor(normalIndex, "VEC3", setOf(5126))
                require(normal[2] == position[2]) { "Normal count does not match positions" }
                FloatArray(normal[2] * 3) { i -> bin.getFloat(normal[0] + (i / 3) * normal[1] + (i % 3) * 4) }
                    .also { require(it.all(Float::isFinite)) }
            }
            val texCoords = primitive.getAsJsonObject("attributes").get("TEXCOORD_0")?.asInt?.let { uvIndex ->
                val (uv, width) = accessor(uvIndex, "VEC2", setOf(5121, 5123, 5126))
                require(uv[2] == position[2]) { "Texture coordinate count does not match positions" }
                require(uv[3] == 5126 || accessors[uvIndex].asJsonObject.get("normalized")?.asBoolean == true) {
                    "Integer texture coordinates must be normalized"
                }
                FloatArray(uv[2] * 2) { i ->
                    val at = uv[0] + (i / 2) * uv[1] + (i % 2) * width
                    when (uv[3]) {
                        5121 -> (bin.get(at).toInt() and 255) / 255f
                        5123 -> (bin.getShort(at).toInt() and 65535) / 65535f
                        else -> bin.getFloat(at)
                    }
                }
                    .also { require(it.all(Float::isFinite)) }
            }
            require(texCoords != null || (material?.baseColorImage == null && material?.maps.isNullOrEmpty())) { "Textured material requires TEXCOORD_0" }
            val indices = if (primitive.has("indices")) {
                val (info, _) = accessor(primitive.get("indices").asInt, "SCALAR", setOf(5121, 5123, 5125))
                IntArray(info[2]) { i ->
                    val at = info[0] + i * info[1]
                    when (info[3]) { 5121 -> bin.get(at).toInt() and 255; 5123 -> bin.getShort(at).toInt() and 65535; else -> bin.getInt(at) }
                }
            } else IntArray(position[2]) { it }
            require(indices.size % 3 == 0 && indices.all { it in 0 until position[2] }) { "Invalid triangle indices" }
            // A mirrored node reverses triangle winding when its transform is baked into vertices.
            if (world.determinant3x3() < 0f) {
                for (i in indices.indices step 3) {
                    val second = indices[i + 1]
                    indices[i + 1] = indices[i + 2]
                    indices[i + 2] = second
                }
            }
            for (i in positions.indices step 3) {
                val p = world.transformPosition(Vector3f(positions[i], positions[i + 1], positions[i + 2]))
                positions[i] = p.x; positions[i + 1] = p.y; positions[i + 2] = p.z
            }
            if (normals != null) {
                val normalMatrix = org.joml.Matrix3f(world)
                require(kotlin.math.abs(normalMatrix.determinant()) > 1e-12f) { "Cannot transform normals with a singular matrix" }
                normalMatrix.invert().transpose()
                for (i in normals.indices step 3) {
                    val normal = normalMatrix.transform(Vector3f(normals[i], normals[i + 1], normals[i + 2])).normalize()
                    require(normal.isFinite) { "Invalid transformed normal" }
                    normals[i] = normal.x; normals[i + 1] = normal.y; normals[i + 2] = normal.z
                }
            }
            return Mesh(positions, indices, material, normals, texCoords)
        }
        val result = mutableListOf<Mesh>()
        fun addMesh(index: Int, world: Matrix4f) {
            val primitives = meshes[index].asJsonObject.getAsJsonArray("primitives")
            for (primitive in primitives) result += readPrimitive(primitive.asJsonObject, world)
        }
        if (selection != null) {
            val primitive = meshes[selection.first].asJsonObject.getAsJsonArray("primitives")[selection.second].asJsonObject
            result += readPrimitive(primitive, Matrix4f())
        } else if (root.has("nodes")) {
            val nodes = root.getAsJsonArray("nodes")
            require(root.has("scenes")) { "GLB has nodes without a scene" }
            val scenes = root.getAsJsonArray("scenes")
            val scene = scenes[root.get("scene")?.asInt ?: 0].asJsonObject
            val active = mutableSetOf<Int>()
            fun visit(index: Int, parent: Matrix4f) {
                require(active.add(index)) { "Cycle in scene graph" }
                val node = nodes[index].asJsonObject
                require(!node.has("skin")) { "Skinning is not supported" }
                fun values(name: String, count: Int): FloatArray? = node.getAsJsonArray(name)?.let { array ->
                    require(array.size() == count)
                    FloatArray(count) { array[it].asFloat.also { v -> require(v.isFinite()) } }
                }
                val matrix = values("matrix", 16)
                val transform = if (matrix != null) Matrix4f().set(matrix) else {
                    val t = values("translation", 3) ?: floatArrayOf(0f, 0f, 0f)
                    val r = values("rotation", 4) ?: floatArrayOf(0f, 0f, 0f, 1f)
                    val s = values("scale", 3) ?: floatArrayOf(1f, 1f, 1f)
                    Matrix4f().translationRotateScale(Vector3f(t), Quaternionf(r[0], r[1], r[2], r[3]), Vector3f(s))
                }
                val world = Matrix4f(parent).mul(transform)
                if (node.has("mesh")) {
                    addMesh(node.get("mesh").asInt, world)
                }
                node.getAsJsonArray("children")?.forEach { visit(it.asInt, world) }
                active.remove(index)
            }
            scene.getAsJsonArray("nodes")?.forEach { visit(it.asInt, Matrix4f()) }
        } else {
            for (i in 0 until meshes.size()) addMesh(i, Matrix4f())
        }
        require(result.isNotEmpty()) { "Scene contains no mesh primitives" }
        return result
    }
}
