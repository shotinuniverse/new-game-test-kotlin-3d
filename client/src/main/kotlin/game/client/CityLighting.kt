package game.client

import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL20.*
import org.lwjgl.opengl.GL11.GL_MODELVIEW_MATRIX
import org.lwjgl.opengl.GL11.glGetFloatv
import org.lwjgl.system.MemoryStack
import org.joml.Vector3f
import game.shared.CityDecor
import game.shared.CityTerrain

/** Compatibility shader for the streamed city meshes and terrain. */
internal class CityLighting : AutoCloseable {
    private var program=0
    private var attempted=false
    private var day=-1
    private var quality=-1
    private var lampCount=-1
    private val lampLocations=IntArray(4)
    private var lampChunk: CityKey?=null
    private var nearbyLamps=emptyList<CityDecor.Prop>()
    internal val available get() = program != 0
    private fun initialize() {
        if (attempted) return
        attempted=true
        if (!GL.getCapabilities().OpenGL20) return
        val p=glCreateProgram()
        try {
            fun attach(type: Int, source: String) {
                val s=glCreateShader(type)
                try {
                    glShaderSource(s,source)
                    glCompileShader(s)
                    check(glGetShaderi(s,GL_COMPILE_STATUS) != 0) { glGetShaderInfoLog(s) }
                    glAttachShader(p,s)
                } finally { glDeleteShader(s) }
            }
            attach(GL_VERTEX_SHADER,"""
                #version 120
                varying vec4 tint;
                varying vec3 world;
                varying vec3 eye;
                void main() {
                    tint=gl_Color;
                    world=gl_Vertex.xyz;
                    eye=(gl_ModelViewMatrix*gl_Vertex).xyz;
                    gl_Position=ftransform();
                }
            """.trimIndent())
            attach(GL_FRAGMENT_SHADER,"""
                #version 120
                varying vec4 tint;
                varying vec3 world;
                varying vec3 eye;
                uniform float daylight;
                uniform float detail;
                uniform int lampCount;
                uniform vec3 lampEye[4];
                float hash(vec2 p) {
                    return fract(sin(dot(p,vec2(127.1,311.7)))*43758.5453);
                }
                float noise(vec2 p) {
                    vec2 i=floor(p), f=fract(p);
                    f=f*f*(3.0-2.0*f);
                    return mix(mix(hash(i),hash(i+vec2(1,0)),f.x),
                        mix(hash(i+vec2(0,1)),hash(i+vec2(1,1)),f.x),f.y);
                }
                void main() {
                    float dist=length(eye);
                    vec3 c=tint.rgb;
                    if (detail>0.0 && dist<90.0) {
                        vec2 uv=vec2(world.x+world.z*.73,world.y+world.z*.41);
                        float wear=(noise(uv*.65)-.5)*.085+(noise(uv*3.2)-.5)*.035;
                        c*=1.0+wear*detail*(1.0-smoothstep(35.0,90.0,dist));
                    }
                    bool lit=c.g-c.r>.065 && c.g-c.b>.012 && c.r<.34;
                    vec3 light=mix(vec3(.24,.30,.43),vec3(1.0),daylight);
                    c*=light;
                    if (lit) c=mix(c,vec3(.87,.59,.26),(.90-daylight*.90));
                    if (daylight<.95) {
                        float glow=0.0;
                        for (int i=0;i<4;i++) if (i<lampCount) {
                            float falloff=1.0-smoothstep(0.4,7.0,length(eye-lampEye[i]));
                            glow+=falloff*falloff;
                        }
                        c+=vec3(.68,.39,.16)*min(glow,1.0)*(1.0-daylight);
                    }
                    vec3 fog=mix(vec3(.055,.078,.12),vec3(.70,.77,.77),daylight);
                    c=mix(c,fog,smoothstep(95.0,150.0,dist));
                    gl_FragColor=vec4(c,1.0);
                }
            """.trimIndent())
            glLinkProgram(p)
            check(glGetProgrami(p,GL_LINK_STATUS) != 0) { glGetProgramInfoLog(p) }
            program=p
            day=glGetUniformLocation(p,"daylight")
            quality=glGetUniformLocation(p,"detail")
            lampCount=glGetUniformLocation(p,"lampCount")
            for (i in lampLocations.indices) lampLocations[i]=glGetUniformLocation(p,"lampEye[$i]")
        } catch (e: Exception) {
            glDeleteProgram(p)
            System.err.println("City lighting unavailable: ${e.message}")
        }
    }
    fun begin(daylight: Float, renderQuality: RenderQuality, camera: Vector3f? = null) {
        initialize()
        if (program == 0) return
        glUseProgram(program)
        glUniform1f(day,daylight.coerceIn(0f,1f))
        glUniform1f(quality,when (renderQuality) {
            RenderQuality.HIGH -> 1f
            RenderQuality.BALANCED -> .6f
            RenderQuality.LOW -> 0f
        })
        if (camera==null || daylight>=.95f) {
            glUniform1i(lampCount,0)
            return
        }
        val key=CityKey.at(camera.x,camera.z)
        if (key!=lampChunk) {
            nearbyLamps=buildList {
                for (z in key.z-1..key.z+1) for (x in key.x-1..key.x+1)
                    addAll(CityDecor.inChunk(x,z).filter { it.kind==CityDecor.Kind.LAMP })
            }
            lampChunk=key
        }
        val lamps=nearbyLamps.sortedBy {
            val dx=it.x-camera.x
            val dz=it.z-camera.z
            dx*dx+dz*dz
        }.take(4)
        glUniform1i(lampCount,lamps.size)
        MemoryStack.stackPush().use { stack ->
            val view=stack.mallocFloat(16)
            glGetFloatv(GL_MODELVIEW_MATRIX,view)
            for ((i,lamp) in lamps.withIndex()) {
                val x=lamp.x
                val z=lamp.z
                val y=CityTerrain.walkingHeight(x,z)+3.2f
                fun component(row: Int) = view[row]*x+view[4+row]*y+view[8+row]*z+view[12+row]
                glUniform3f(lampLocations[i],component(0),component(1),component(2))
            }
        }
    }
    fun end() { glUseProgram(0) }
    override fun close() {
        if (program != 0) glDeleteProgram(program)
        program=0
        attempted=false
    }
}
