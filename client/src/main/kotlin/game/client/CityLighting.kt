package game.client

import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL20.*

/** Compatibility shader for the streamed city meshes and terrain. */
internal class CityLighting : AutoCloseable {
    private var program=0
    private var attempted=false
    private var day=-1
    private var quality=-1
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
        } catch (e: Exception) {
            glDeleteProgram(p)
            System.err.println("City lighting unavailable: ${e.message}")
        }
    }
    fun begin(daylight: Float, renderQuality: RenderQuality) {
        initialize()
        if (program == 0) return
        glUseProgram(program)
        glUniform1f(day,daylight.coerceIn(0f,1f))
        glUniform1f(quality,when (renderQuality) {
            RenderQuality.HIGH -> 1f
            RenderQuality.BALANCED -> .6f
            RenderQuality.LOW -> 0f
        })
    }
    fun end() { glUseProgram(0) }
    override fun close() {
        if (program != 0) glDeleteProgram(program)
        program=0
        attempted=false
    }
}
