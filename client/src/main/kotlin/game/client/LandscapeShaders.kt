package game.client

import game.shared.WorldCollision
import org.joml.Vector3f
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL20.*
import kotlin.math.*
import kotlin.random.Random

/** OpenGL 2.1 compatibility shaders. The lookup texture packs noise and canopy shade. */
internal class LandscapeShaders {
    private val programs = mutableMapOf<String, Int>()
    private var lookup = 0

    fun use(name: String, time: Float, camera: Vector3f, daylight: Float = 1f) {
        if (DynamicShadows.casting && DynamicShadows.depthProgram != 0) {
            glUseProgram(DynamicShadows.depthProgram)
            return
        }
        if (lookup == 0) lookup = makeLookup()
        glBindTexture(GL_TEXTURE_2D, lookup)
        val program = programs.getOrPut(name) { link(name) }
        glUseProgram(program)
        glUniform1f(glGetUniformLocation(program, "time"), time)
        glUniform3f(glGetUniformLocation(program, "camera"), camera.x, camera.y, camera.z)
        glUniform1f(glGetUniformLocation(program, "daylight"), daylight)
        glUniform3f(glGetUniformLocation(program, "sunDir"), SkyCycle.sunX, SkyCycle.sunY, SkyCycle.sunZ)
        glUniform3f(glGetUniformLocation(program, "moonDir"), SkyCycle.moonX, SkyCycle.moonY, SkyCycle.moonZ)
        glUniform1f(glGetUniformLocation(program, "moonPhase"), SkyCycle.moonPhase)
        glUniform1f(glGetUniformLocation(program, "windAmount"), WeatherCycle.wind)
        glUniform1f(glGetUniformLocation(program, "rainAmount"), WeatherCycle.rain)
        glUniform1f(glGetUniformLocation(program, "cloudiness"), WeatherCycle.cloud)
        glUniform2f(glGetUniformLocation(program, "cloudDrift"), WeatherCycle.cloudDriftX, WeatherCycle.cloudDriftY)
    }

    fun end() {
        glUseProgram(0)
        glBindTexture(GL_TEXTURE_2D, 0)
    }

    fun dispose() {
        programs.values.forEach { glDeleteProgram(it) }
        programs.clear()
        glDeleteTextures(lookup)
        lookup = 0
    }

    private fun link(name: String): Int {
        fun source(file: String) = checkNotNull(javaClass.getResourceAsStream("/landscape/$file"))
            .bufferedReader().use { it.readText() }
        val program = glCreateProgram()
        try {
            fun attach(type: Int, code: String) {
                val shader = glCreateShader(type)
                try {
                    glShaderSource(shader, "#version 120\n$code")
                    glCompileShader(shader)
                    check(glGetShaderi(shader, GL_COMPILE_STATUS) != 0) { "$name: ${glGetShaderInfoLog(shader)}" }
                    glAttachShader(program, shader)
                } finally {
                    glDeleteShader(shader)
                }
            }
            attach(GL_VERTEX_SHADER, source(if (name == "sky") "sky.vert" else "world.vert"))
            attach(GL_FRAGMENT_SHADER, source("common.glsl") + "\n" + source("$name.frag"))
            glLinkProgram(program)
            check(glGetProgrami(program, GL_LINK_STATUS) != 0) { glGetProgramInfoLog(program) }
            return program
        } catch (e: Exception) {
            glDeleteProgram(program)
            throw e
        }
    }

    private fun makeLookup(): Int {
        val n = 512
        val shadows = FloatArray(n*n)
        for (tree in WorldCollision.trees) {
            val cx = n/2 + ((tree.x + 0.85f)*3.2f).roundToInt()
            val cz = n/2 + ((tree.z + 1.7f)*3.2f).roundToInt()
            for (j in -24..24) for (i in -18..18) {
                val dx = (i - j*0.33f)/(tree.height*0.975f)
                val dz = j/(tree.height*1.75f)
                val shade = (1.4f-dx*dx-dz*dz).coerceIn(0f,1f)
                val index = (cz+j)*n+cx+i
                shadows[index] = max(shadows[index], shade)
            }
        }
        val pixels = BufferUtils.createByteBuffer(n*n*4)
        val random = Random(905)
        for (shade in shadows) {
            pixels.put(random.nextInt(256).toByte()).put((shade*255).toInt().toByte())
            pixels.put(random.nextInt(256).toByte()).put(255.toByte())
        }
        pixels.flip()
        val id = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, id)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,n,n,0,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
        return id
    }
}
