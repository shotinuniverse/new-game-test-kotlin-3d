package game.client

import game.shared.WorldCollision
import game.shared.SkyCycle
import game.shared.SkyState
import game.shared.WorldTime
import game.shared.WeatherKind
import game.shared.WeatherState
import game.shared.WindState
import game.shared.WetnessState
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

    fun use(name: String, time: Float, camera: Vector3f, sky: SkyState,
            weather: WeatherState = defaultWeatherState(),
            wind: WindState = defaultWindState(),
            wetness: WetnessState = WetnessState.NONE) {
        if (lookup == 0) lookup = makeLookup()
        glBindTexture(GL_TEXTURE_2D, lookup)
        val program = programs.getOrPut(name) { link(name) }
        glUseProgram(program)
        if (name=="land") {
            SunMap.bind(program)
            StreetLighting.posts.sortedBy { (x,z) -> (x-camera.x)*(x-camera.x)+(z-camera.z)*(z-camera.z) }
                .take(4).forEachIndexed { i,(x,z) ->
                    glUniform2f(glGetUniformLocation(program,"street[$i]"),x,z)
                }
        }
        glUniform1f(glGetUniformLocation(program, "time"), time)
        glUniform3f(glGetUniformLocation(program, "camera"), camera.x, camera.y, camera.z)
        glUniform3f(glGetUniformLocation(program, "sun"), sky.sunX, sky.sunY, sky.sunZ)
        glUniform3f(glGetUniformLocation(program, "moonDir"), sky.moonX, sky.moonY, sky.moonZ)
        glUniform1f(glGetUniformLocation(program, "moonPhase"), sky.moonPhase)
        glUniform1f(glGetUniformLocation(program, "moonIllumination"), sky.moonIllumination)
        glUniform1f(glGetUniformLocation(program, "moonVisible"), if (sky.moonVisible) 1f else 0f)
        glUniform1f(glGetUniformLocation(program, "daylight"), sky.daylight * weather.brightness)
        glUniform1f(glGetUniformLocation(program, "cloudCover"), weather.cloudCover)
        glUniform1f(glGetUniformLocation(program, "rainAmount"), weather.rainAmount)
        glUniform1f(glGetUniformLocation(program, "sunVisibility"), weather.sunVisibility)
        glUniform2f(glGetUniformLocation(program, "windVector"), wind.vectorX, wind.vectorZ)
        val drift = game.shared.WindCycle.cloudOffset(time)
        glUniform2f(glGetUniformLocation(program, "cloudOffset"), drift[0], drift[1])
        glUniform1f(glGetUniformLocation(program, "wetness"), wetness.wetness)
        glUniform1f(glGetUniformLocation(program, "puddle"), wetness.puddle)
    }

    fun end() {
        glUseProgram(0)
        glBindTexture(GL_TEXTURE_2D, 0)
    }

    fun dispose() {
        programs.values.forEach { glDeleteProgram(it) }
        programs.clear()
        SunMap.dispose()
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
            attach(GL_FRAGMENT_SHADER, source("common.glsl") + "\n" + (if(name=="land") SunMap.source+"\n" else "") + source("$name.frag"))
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

/** Static sky used by render tests and previews that do not simulate the world clock. */
internal fun defaultSkyState(): SkyState =
    SkyCycle.state(WorldTime.DAY_MILLIS * 17L / 24L)

/** Cloudy sky used by legacy previews without a weather clock; keeps clouds drifting. */
internal fun defaultWeatherState(): WeatherState =
    WeatherState(WeatherKind.CLOUDY, 0.50f, 0f, 0.79f, 1f)

internal fun defaultWindState(): WindState = WindState(0.82f, 0.42f, 0.55f)
