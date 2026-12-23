package game.client

import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.ARBFramebufferObject.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE
import org.lwjgl.opengl.GL14.GL_DEPTH_COMPONENT24
import org.lwjgl.opengl.GL14.GL_TEXTURE_COMPARE_MODE
import org.lwjgl.opengl.GL20.*
import java.nio.ByteBuffer
import kotlin.math.cos
import kotlin.math.sin

/**
 * Sun/moon depth map rendered after the main scene. The post pass reconstructs each pixel's
 * world position from the scene depth texture and multiplies in a 3x3 PCF shadow lookup.
 * Receivers are every opaque scene pixel; casters are town, actors and terrain vegetation.
 */
internal object DynamicShadows {
    const val SIZE = 2048
    var depthTexture = 0; private set
    var depthProgram = 0; private set
    var casting = false; private set
    var hasShadow = false; private set
    var strength = 0f; private set
    var shadowMatrix = Matrix4f(); private set
    var lightViewProjection = Matrix4f(); private set
    private var fbo = 0
    private var checked = false
    private var available = false

    private fun ensure(): Boolean {
        if (checked) return available
        checked = true
        val caps = GL.getCapabilities()
        if (!caps.GL_ARB_framebuffer_object || !(caps.OpenGL14 || caps.GL_ARB_depth_texture) || !caps.OpenGL13) return false
        try {
            depthTexture = glGenTextures()
            glBindTexture(GL_TEXTURE_2D, depthTexture)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_COMPARE_MODE, GL_NONE)
            glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH_COMPONENT24, SIZE, SIZE, 0,
                GL_DEPTH_COMPONENT, GL_UNSIGNED_INT, null as ByteBuffer?)
            fbo = glGenFramebuffers()
            glBindFramebuffer(GL_FRAMEBUFFER, fbo)
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depthTexture, 0)
            glDrawBuffer(GL_NONE)
            glReadBuffer(GL_NONE)
            check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "shadow framebuffer incomplete" }
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
            glBindTexture(GL_TEXTURE_2D, 0)

            fun compile(type: Int, src: String): Int {
                val s = glCreateShader(type)
                glShaderSource(s, "#version 120\n$src")
                glCompileShader(s)
                check(glGetShaderi(s, GL_COMPILE_STATUS) != 0) { "shadow: ${glGetShaderInfoLog(s)}" }
                return s
            }
            val v = compile(GL_VERTEX_SHADER, "void main(){ gl_Position = gl_ModelViewProjectionMatrix * gl_Vertex; }")
            val f = compile(GL_FRAGMENT_SHADER, "void main(){ }")
            depthProgram = glCreateProgram()
            glAttachShader(depthProgram, v); glAttachShader(depthProgram, f)
            glLinkProgram(depthProgram)
            glDeleteShader(v); glDeleteShader(f)
            check(glGetProgrami(depthProgram, GL_LINK_STATUS) != 0) { glGetProgramInfoLog(depthProgram) }
            available = true
        } catch (failure: Throwable) {
            System.err.println("Dynamic shadows disabled: ${failure.message}")
            available = false
        }
        return available
    }

    fun dispose() {
        if (fbo != 0) glDeleteFramebuffers(fbo)
        if (depthTexture != 0) glDeleteTextures(depthTexture)
        if (depthProgram != 0) glDeleteProgram(depthProgram)
        fbo = 0; depthTexture = 0; depthProgram = 0; checked = false; available = false
        hasShadow = false; strength = 0f; casting = false
    }

    private fun smooth(lo: Float, hi: Float, v: Float): Float {
        val t = ((v - lo) / (hi - lo)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun render(focus: Vector3f, sun: Vector3f, moon: Vector3f, moonPhase: Float,
               daylight: Float, sunAmount: Float = 1f, casters: () -> Unit): Boolean {
        hasShadow = false
        if (!ensure()) return false
        var lx = sun.x; var ly = sun.y; var lz = sun.z
        var light = 0.84f * smooth(0.045f, 0.22f, ly) * (0.62f + 0.38f * daylight)
        if (ly <= 0.045f && moon.y > 0.09f) {
            lx = moon.x; ly = moon.y; lz = moon.z
            val illumination = 0.5f * (1f - cos(moonPhase * 6.2831853f))
            light = 0.42f * illumination * smooth(0.09f, 0.35f, ly) * (1.0f - daylight * 0.65f)
        }
        light *= sunAmount.coerceIn(0f, 1f)
        if (light < 0.025f) return false

        val half = 36f
        val center = Vector3f(focus.x, 3.0f, focus.z)
        val eye = Vector3f(center).fma(88f, Vector3f(lx, ly, lz))
        val projection = Matrix4f().ortho(-half, half, -half, half, 1f, 180f)
        val view = Matrix4f().lookAt(eye, center, Vector3f(0f, 1f, 0f))
        val lightVp = Matrix4f(projection).mul(view)
        lightViewProjection = lightVp
        // Model-space -> biased light clip space used directly by the post shader.
        // JOML's 16-argument set(...) takes column-major values.
        val bias = Matrix4f().set(
            0.5f, 0f, 0f, 0f,
            0f, 0.5f, 0f, 0f,
            0f, 0f, 0.5f, 0f,
            0.5f, 0.5f, 0.5f, 1f)
        shadowMatrix = Matrix4f(bias).mul(lightVp)

        val prevFbo = glGetInteger(GL_FRAMEBUFFER_BINDING)
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glViewport(0, 0, SIZE, SIZE)
        glPushAttrib(GL_ENABLE_BIT or GL_DEPTH_BUFFER_BIT or GL_COLOR_BUFFER_BIT or GL_TEXTURE_BIT or
            GL_LIGHTING_BIT or GL_FOG_BIT or GL_POLYGON_BIT or GL_VIEWPORT_BIT or GL_CURRENT_BIT)
        glMatrixMode(GL_PROJECTION); glPushMatrix()
        glMatrixMode(GL_MODELVIEW); glPushMatrix()
        try {
            glDisable(GL_BLEND); glDisable(GL_ALPHA_TEST); glDisable(GL_STENCIL_TEST)
            glDisable(GL_CULL_FACE); glDisable(GL_FOG); glDisable(GL_LIGHTING); glDisable(GL_TEXTURE_2D)
            glEnable(GL_DEPTH_TEST); glDepthFunc(GL_LEQUAL); glDepthMask(true)
            glColorMask(false, false, false, false)
            glClearDepth(1.0); glClear(GL_DEPTH_BUFFER_BIT)
            glMatrixMode(GL_PROJECTION); glLoadMatrixf(projection.get(FloatArray(16)))
            glMatrixMode(GL_MODELVIEW); glLoadMatrixf(view.get(FloatArray(16)))
            glUseProgram(depthProgram)
            casting = true
            casters()
        } finally {
            casting = false
            glUseProgram(0)
            glColorMask(true, true, true, true)
            glMatrixMode(GL_PROJECTION); glPopMatrix()
            glMatrixMode(GL_MODELVIEW); glPopMatrix()
            glPopAttrib()
            glBindFramebuffer(GL_FRAMEBUFFER, prevFbo)
        }
        strength = light
        hasShadow = true
        return true
    }
}
