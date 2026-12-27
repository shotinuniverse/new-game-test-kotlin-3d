package game.client

import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL15.*
import org.lwjgl.opengl.GL21.GL_PIXEL_UNPACK_BUFFER
import org.lwjgl.opengl.GL21.GL_PIXEL_UNPACK_BUFFER_BINDING
import org.lwjgl.opengl.GL30.glGenerateMipmap
import org.lwjgl.opengl.EXTFramebufferObject.glGenerateMipmapEXT
import org.lwjgl.opengl.GL
import org.lwjgl.system.MemoryUtil
import javax.imageio.ImageIO
import java.io.ByteArrayInputStream

/** GPU storage for a static GLB mesh. Create, draw and close on the OpenGL thread. */
internal class GlbMeshBuffer(mesh: GlbLoader.Mesh) : AutoCloseable {
    private var vertexBuffer = 0
    private var indexBuffer = 0
    private var normalBuffer = 0
    private var texCoordBuffer = 0
    private var jointBuffer = 0
    private var weightBuffer = 0
    private val textures = IntArray(5)
    private val texture get() = textures[0]
    private val count = mesh.indices.size
    private val positionCount = mesh.positions.size
    private val baseColor = mesh.material?.baseColor?.clone() ?: floatArrayOf(1f, 1f, 1f, 1f)
    private val material = mesh.material

    init {
        val vertices = MemoryUtil.memAllocFloat(mesh.positions.size)
        val indices = MemoryUtil.memAllocInt(mesh.indices.size)
        val normals = mesh.normals?.let { MemoryUtil.memAllocFloat(it.size).put(it).flip() }
        val texCoords = mesh.texCoords?.let { MemoryUtil.memAllocFloat(it.size).put(it).flip() }
        val oldVertices = glGetInteger(GL_ARRAY_BUFFER_BINDING)
        val oldIndices = glGetInteger(GL_ELEMENT_ARRAY_BUFFER_BINDING)
        val oldTexture = glGetInteger(GL_TEXTURE_BINDING_2D)
        val oldUnpackBuffer = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING)
        glPushClientAttrib(GL_CLIENT_PIXEL_STORE_BIT)
        try {
            vertices.put(mesh.positions).flip()
            indices.put(mesh.indices).flip()
            vertexBuffer = glGenBuffers()
            indexBuffer = glGenBuffers()
            check(vertexBuffer != 0 && indexBuffer != 0)
            glBindBuffer(GL_ARRAY_BUFFER, vertexBuffer)
            glBufferData(GL_ARRAY_BUFFER, vertices, GL_STATIC_DRAW)
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, indexBuffer)
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, indices, GL_STATIC_DRAW)
            if (normals != null) {
                normalBuffer = glGenBuffers()
                check(normalBuffer != 0)
                glBindBuffer(GL_ARRAY_BUFFER, normalBuffer)
                glBufferData(GL_ARRAY_BUFFER, normals, GL_STATIC_DRAW)
            }
            if (texCoords != null) {
                texCoordBuffer = glGenBuffers()
                check(texCoordBuffer != 0)
                glBindBuffer(GL_ARRAY_BUFFER, texCoordBuffer)
                glBufferData(GL_ARRAY_BUFFER, texCoords, GL_STATIC_DRAW)
            }
            fun upload(unit:Int, bytes:ByteArray, sampler:GlbLoader.Sampler) {
                val image = requireNotNull(ImageIO.read(ByteArrayInputStream(bytes))) { "Invalid GLB image" }
                val pixels = MemoryUtil.memAlloc(image.width * image.height * 4)
                try {
                    for (y in 0 until image.height) for (x in 0 until image.width) {
                        val rgba = image.getRGB(x, y)
                        pixels.put((rgba shr 16).toByte()).put((rgba shr 8).toByte()).put(rgba.toByte()).put((rgba ushr 24).toByte())
                    }
                    pixels.flip()
                    val texture = glGenTextures()
                    textures[unit] = texture
                    check(texture != 0)
                    glBindTexture(GL_TEXTURE_2D, texture)
                    glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0)
                    glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
                    glPixelStorei(GL_UNPACK_ROW_LENGTH, 0)
                    glPixelStorei(GL_UNPACK_SKIP_ROWS, 0)
                    glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0)
                    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, sampler.minFilter)
                    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, sampler.magFilter)
                    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, sampler.wrapS)
                    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, sampler.wrapT)
                    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, image.width, image.height, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
                    if (sampler.minFilter in 9984..9987) {
                        val capabilities = GL.getCapabilities()
                        when {
                            capabilities.OpenGL30 || capabilities.GL_ARB_framebuffer_object -> glGenerateMipmap(GL_TEXTURE_2D)
                            capabilities.GL_EXT_framebuffer_object -> glGenerateMipmapEXT(GL_TEXTURE_2D)
                            else -> error("Mipmap generation is not supported by this OpenGL context")
                        }
                    }
                } finally {
                    MemoryUtil.memFree(pixels)
                }
            }
            material?.baseColorImage?.let { upload(0,it,material.sampler) }
            listOf("metallicRoughness","normal","occlusion","emissive").forEachIndexed { i,name ->
                material?.maps?.get(name)?.let { upload(i+1,it.bytes,it.sampler) }
            }
        } catch (failure: Throwable) {
            close()
            throw failure
        } finally {
            glBindBuffer(GL_ARRAY_BUFFER, oldVertices)
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, oldIndices)
            glBindTexture(GL_TEXTURE_2D, oldTexture)
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, oldUnpackBuffer)
            glPopClientAttrib()
            MemoryUtil.memFree(vertices)
            MemoryUtil.memFree(indices)
            if (normals != null) MemoryUtil.memFree(normals)
            if (texCoords != null) MemoryUtil.memFree(texCoords)
        }
    }

    fun configureSkin(joints: IntArray, weights: FloatArray) {
        val old = glGetInteger(GL_ARRAY_BUFFER_BINDING)
        val data = MemoryUtil.memAllocFloat(joints.size)
        try {
            jointBuffer = glGenBuffers()
            glBindBuffer(GL_ARRAY_BUFFER, jointBuffer)
            joints.forEach { data.put(it.toFloat()) }
            data.flip()
            glBufferData(GL_ARRAY_BUFFER, data, GL_STATIC_DRAW)
            data.clear().put(weights).flip()
            weightBuffer = glGenBuffers()
            glBindBuffer(GL_ARRAY_BUFFER, weightBuffer)
            glBufferData(GL_ARRAY_BUFFER, data, GL_STATIC_DRAW)
        } finally { glBindBuffer(GL_ARRAY_BUFFER,old); MemoryUtil.memFree(data) }
    }
    fun draw() = drawTinted(null, 0f)
    private var tint: java.nio.FloatBuffer? = null
    fun drawTinted(weights: FloatArray?, strength: Float, skin: List<org.joml.Matrix4f>? = null) {
        check(vertexBuffer != 0 && indexBuffer != 0) { "Mesh has been closed" }
        val oldVertices = glGetInteger(GL_ARRAY_BUFFER_BINDING)
        val oldIndices = glGetInteger(GL_ELEMENT_ARRAY_BUFFER_BINDING)
        glPushClientAttrib(GL_CLIENT_VERTEX_ARRAY_BIT)
        glPushAttrib(GL_CURRENT_BIT or GL_ENABLE_BIT or GL_TEXTURE_BIT or GL_COLOR_BUFFER_BIT or GL_POLYGON_BIT or GL_DEPTH_BUFFER_BIT)
        try {
            glBindBuffer(GL_ARRAY_BUFFER, vertexBuffer)
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, indexBuffer)
            glEnableClientState(GL_VERTEX_ARRAY)
            glDisableClientState(GL_COLOR_ARRAY)
            glColor4f(baseColor[0], baseColor[1], baseColor[2], baseColor[3])
            glDisable(GL_LIGHTING)
            if (material?.alphaMode == "BLEND") {
                glEnable(GL_BLEND)
                glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
                glDepthMask(false)
            } else glDisable(GL_BLEND)
            if (material?.alphaMode == "MASK") {
                glEnable(GL_ALPHA_TEST)
                glAlphaFunc(GL_GEQUAL, material.alphaCutoff)
            } else {
                glDisable(GL_ALPHA_TEST)
            }
            if (material?.doubleSided == true) glDisable(GL_CULL_FACE) else {
                glEnable(GL_CULL_FACE)
                glCullFace(GL_BACK)
            }
            if (texture != 0) {
                glEnable(GL_TEXTURE_2D)
                glBindTexture(GL_TEXTURE_2D, texture)
            } else {
                glDisable(GL_TEXTURE_2D)
            }
            glVertexPointer(3, GL_FLOAT, 0, 0L)
            if (normalBuffer != 0) {
                glBindBuffer(GL_ARRAY_BUFFER, normalBuffer)
                glEnableClientState(GL_NORMAL_ARRAY)
                glNormalPointer(GL_FLOAT, 0, 0L)
            } else {
                glDisableClientState(GL_NORMAL_ARRAY)
            }
            if (texCoordBuffer != 0) {
                glBindBuffer(GL_ARRAY_BUFFER, texCoordBuffer)
                glEnableClientState(GL_TEXTURE_COORD_ARRAY)
                glTexCoordPointer(2, GL_FLOAT, 0, 0L)
            } else {
                glDisableClientState(GL_TEXTURE_COORD_ARRAY)
            }
            if (weights != null && weights.any { it > 0f }) {
                val colors = tint ?: org.lwjgl.BufferUtils.createFloatBuffer(weights.size * 4).also { tint = it }
                colors.clear()
                for (weight in weights) {
                    val t = (strength * weight).coerceIn(0f,1f)
                    colors.put(baseColor[0]*(1-t)+t).put(baseColor[1]*(1-t)).put(baseColor[2]*(1-t)).put(baseColor[3])
                }
                colors.flip()
                glBindBuffer(GL_ARRAY_BUFFER, 0)
                glEnableClientState(GL_COLOR_ARRAY)
                glColorPointer(4, GL_FLOAT, 0, colors)
            }
            val previous = glGetInteger(org.lwjgl.opengl.GL20.GL_CURRENT_PROGRAM)
            try {
                Materials.use(Materials.Kind.GLB,material,textures,normalBuffer!=0)
                val attributes = if (skin != null) Materials.skinLocations() else null
                if (attributes != null) {
                    glBindBuffer(GL_ARRAY_BUFFER,jointBuffer)
                    org.lwjgl.opengl.GL20.glEnableVertexAttribArray(attributes.first)
                    org.lwjgl.opengl.GL20.glVertexAttribPointer(attributes.first,4,GL_FLOAT,false,0,0L)
                    glBindBuffer(GL_ARRAY_BUFFER,weightBuffer)
                    org.lwjgl.opengl.GL20.glEnableVertexAttribArray(attributes.second)
                    org.lwjgl.opengl.GL20.glVertexAttribPointer(attributes.second,4,GL_FLOAT,false,0,0L)
                    Materials.skin(skin)
                }
                glDrawElements(GL_TRIANGLES, count, GL_UNSIGNED_INT, 0L)
                if (attributes != null) {
                    Materials.skin(null)
                    org.lwjgl.opengl.GL20.glDisableVertexAttribArray(attributes.first)
                    org.lwjgl.opengl.GL20.glDisableVertexAttribArray(attributes.second)
                }
            } finally { org.lwjgl.opengl.GL20.glUseProgram(previous) }
        } finally {
            glPopAttrib()
            glPopClientAttrib()
            glBindBuffer(GL_ARRAY_BUFFER, oldVertices)
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, oldIndices)
        }
    }

    /** Update an existing mesh after animation without reallocating its GPU buffers. */
    private var staging: java.nio.FloatBuffer? = null

    fun updateGeometry(positions: FloatArray, normals: FloatArray? = null) {
        check(vertexBuffer != 0 && indexBuffer != 0) { "Mesh has been closed" }
        require(positions.size == positionCount && positions.all(Float::isFinite))
        require((normals == null) == (normalBuffer == 0)) { "Normal data must match the original mesh" }
        require(normals == null || (normals.size == positionCount && normals.all(Float::isFinite)))
        val oldBuffer = glGetInteger(GL_ARRAY_BUFFER_BINDING)
        val data = staging ?: MemoryUtil.memAllocFloat(positionCount).also { staging=it }
        data.clear()
        try {
            data.put(positions).flip()
            glBindBuffer(GL_ARRAY_BUFFER, vertexBuffer)
            glBufferData(GL_ARRAY_BUFFER, positionCount.toLong() * 4, GL_STREAM_DRAW)
            glBufferSubData(GL_ARRAY_BUFFER, 0L, data)
            if (normals != null) {
                data.clear()
                data.put(normals).flip()
                glBindBuffer(GL_ARRAY_BUFFER, normalBuffer)
                glBufferData(GL_ARRAY_BUFFER, positionCount.toLong() * 4, GL_STREAM_DRAW)
                glBufferSubData(GL_ARRAY_BUFFER, 0L, data)
            }
        } finally {
            glBindBuffer(GL_ARRAY_BUFFER, oldBuffer)
        }
    }

    override fun close() {
        staging?.let { MemoryUtil.memFree(it) }
        staging=null
        if (vertexBuffer != 0) glDeleteBuffers(vertexBuffer)
        if (indexBuffer != 0) glDeleteBuffers(indexBuffer)
        if (normalBuffer != 0) glDeleteBuffers(normalBuffer)
        if (texCoordBuffer != 0) glDeleteBuffers(texCoordBuffer)
        if (jointBuffer != 0) glDeleteBuffers(jointBuffer)
        if (weightBuffer != 0) glDeleteBuffers(weightBuffer)
        textures.forEach { if(it!=0) glDeleteTextures(it) }
        vertexBuffer = 0
        indexBuffer = 0
        normalBuffer = 0
        texCoordBuffer = 0
        textures.fill(0)
    }
}
