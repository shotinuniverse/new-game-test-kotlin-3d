package game.client

import game.shared.*
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GLCapabilities
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL13.*
import org.lwjgl.opengl.GL20.*

internal object Materials {
    enum class Kind(val metal: Float, val rough: Float) {
        GLB(0f,1f), STONE(0f,.86f), WOOD(0f,.69f), CLOTH(0f,.94f),
        LEATHER(0f,.48f), COAT(0f,.64f), BRASS(.92f,.32f)
    }
    val available get() = program != 0 && context === GL.getCapabilities()
    var hdr = false
    var gpuSkinning = true
    private var context: GLCapabilities? = null
    private var program = 0
    private val locations = mutableMapOf<String,Int>()
    private val transformArrays = mutableMapOf<Int,FloatArray>()
    private val normalArrays = mutableMapOf<Int,FloatArray>()
    private val normalScratch = org.joml.Matrix3f()
    private var skinAttributes: Pair<Int,Int>? = null
    private var uploadedSkin: List<Matrix4f>? = null
    private fun loc(name:String) = locations.getOrPut(name) { glGetUniformLocation(program,name) }
    fun skinLocations(): Pair<Int,Int>? {
        if (program == 0) return null
        return skinAttributes ?: (glGetAttribLocation(program,"skinJoints") to glGetAttribLocation(program,"skinWeights"))
            .also { skinAttributes = it }
    }
    fun skin(matrices: List<Matrix4f>?) {
        if (program == 0) return
        glUniform1i(loc("skinEnabled"), if (matrices == null) 0 else 1)
        if (matrices != null && matrices.isNotEmpty() && matrices !== uploadedSkin) {
            val transforms = transformArrays.getOrPut(matrices.size) { FloatArray(matrices.size * 16) }
            val normals = normalArrays.getOrPut(matrices.size) { FloatArray(matrices.size * 9) }
            matrices.forEachIndexed { i, matrix ->
                matrix.get(transforms,i * 16)
                normalScratch.set(matrix).invert().transpose().get(normals,i * 9)
            }
            glUniformMatrix4fv(loc("jointTransform[0]"),false,transforms)
            glUniformMatrix3fv(loc("jointNormal[0]"),false,normals)
            uploadedSkin = matrices
        }
    }
    private fun compile(): Int {
        val id = glCreateProgram()
        try {
            for ((type,ext) in listOf(GL_VERTEX_SHADER to "vert", GL_FRAGMENT_SHADER to "frag")) {
                val shader = glCreateShader(type)
                try {
                    var src = checkNotNull(javaClass.getResourceAsStream("/landscape/material.$ext")).bufferedReader().use { it.readText() }
                    if (ext == "vert" && glGetInteger(GL_MAX_VERTEX_UNIFORM_COMPONENTS) < 1400) {
                        gpuSkinning = false
                        src = src.replace("uniform int skinEnabled;", "uniform int skinEnabled;")
                            .replace("uniform mat4 jointTransform[48];", "")
                            .replace("uniform mat3 jointNormal[48];", "")
                        val start = src.indexOf("    if (skinEnabled != 0) {")
                        val end = src.indexOf("    vec4 eye =", start)
                        src = src.removeRange(start,end)
                    }
                    glShaderSource(shader,if(ext=="frag") src.replace("#version 430 compatibility","#version 430 compatibility\n"+SunMap.source+"\n") else src)
                    glCompileShader(shader)
                    check(glGetShaderi(shader,GL_COMPILE_STATUS)!=0) { glGetShaderInfoLog(shader) }
                    glAttachShader(id,shader)
                } finally { glDeleteShader(shader) }
            }
            glLinkProgram(id)
            check(glGetProgrami(id,GL_LINK_STATUS)!=0) { glGetProgramInfoLog(id) }
            return id
        } catch (e:Throwable) { glDeleteProgram(id); throw e }
    }

    // Called once with the unmodified camera modelview.
    fun frame(camera:Vector3f, sky:SkyState, weather:WeatherState, wet:Float=0f) {
        if (!available) {
            locations.clear()
            program = 0
            context = GL.getCapabilities()
            program = compile()
        }
        val previous=glGetInteger(GL_CURRENT_PROGRAM)
        glUseProgram(program)
        SunMap.bind(program)
        glUniform1i(loc("hdrScene"),if(hdr) 1 else 0)
        try {
            val view=FloatArray(16)
            glGetFloatv(GL_MODELVIEW_MATRIX,view)
            glUniformMatrix4fv(loc("inverseView"),false,Matrix4f().set(view).invert().get(view))
            glUniform3f(loc("camera"),camera.x,camera.y,camera.z)
            glUniform3f(loc("sun"),sky.sunX,sky.sunY,sky.sunZ)
            val day=sky.daylight*weather.brightness
            glUniform4f(loc("climate"),day,day*weather.sunVisibility*(sky.sunY*8f).coerceIn(0f,1f),
                weather.cloudCover,maxOf(wet,weather.rainAmount))
            val night=((.75f-sky.daylight)/.55f).coerceIn(0f,1f)
            val lights=StreetLighting.posts.map { (x,z) -> Vector3f(x,Terrain.walkingHeight(x,z)+2.75f,z) }
                .sortedBy { it.distanceSquared(camera) }.take(3) + Vector3f(14.25f,2.66f,15.6f)
            lights.forEachIndexed { i,l -> glUniform4f(loc("lamps[$i]"),l.x,l.y,l.z,if(i==3) 1.1f+night*3f else night*9f) }
            listOf("albedo","surface","bump","ao","glow").forEachIndexed { i,name -> glUniform1i(loc(name),i) }
        } finally { glUseProgram(previous) }
    }

    fun use(kind:Kind, material:GlbLoader.Material?=null, textures:IntArray?=null, normals:Boolean=false) {
        if (!available) return
        glUseProgram(program)
        glUniform1i(loc("kind"),kind.ordinal)
        glUniform1i(loc("fogged"),if(glIsEnabled(GL_FOG)) 1 else 0)
        glUniform1i(loc("smoothNormals"),if(normals) 1 else 0)
        glUniform1i(loc("opaque"),if(material==null || material.alphaMode=="OPAQUE") 1 else 0)
        glUniform2f(loc("factors"),material?.metallic ?: kind.metal,material?.roughness ?: kind.rough)
        glUniform2f(loc("detail"),material?.normalScale ?: 1f,material?.occlusionStrength ?: 1f)
        val e=material?.emission
        glUniform3f(loc("emission"),e?.get(0) ?: 0f,e?.get(1) ?: 0f,e?.get(2) ?: 0f)
        fun has(i:Int)=if(textures!=null && textures[i]!=0) 1f else 0f
        glUniform1i(loc("textured"),has(0).toInt())
        glUniform4f(loc("maps"),has(1),has(2),has(3),has(4))
        if(textures!=null) {
            val active=glGetInteger(GL_ACTIVE_TEXTURE)
            textures.forEachIndexed { i,id ->
                glActiveTexture(GL_TEXTURE0+i)
                glBindTexture(GL_TEXTURE_2D,id)
            }
            glActiveTexture(active)
        }
    }

    fun end() { if (available) glUseProgram(0) }
    fun dispose() {
        if (available) glDeleteProgram(program)
        locations.clear()
        transformArrays.clear()
        normalArrays.clear()
        skinAttributes=null
        uploadedSkin=null
        program=0
        gpuSkinning=true
        program = 0
        context = null
    }
}
