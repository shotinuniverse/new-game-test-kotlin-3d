package game.client

import game.shared.SkyState
import game.shared.WeatherState
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GLCapabilities
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL13.*
import org.lwjgl.opengl.GL14.GL_DEPTH_COMPONENT24
import org.lwjgl.opengl.GL20.*
import org.lwjgl.opengl.GL30.*
import kotlin.math.round

/** Texel-snapped orthographic depth pass. Texture units 0–4 belong to Materials. */
internal object SunMap {
    private const val size = 1024
    private var context: GLCapabilities? = null
    private var texture = 0
    private var fbo = 0
    private val matrix = Matrix4f()
    private var strength = 0f
    val active get() = strength > 0f && context === GL.getCapabilities()
    val source by lazy {
        checkNotNull(javaClass.getResourceAsStream("/landscape/shadow.glsl")).bufferedReader().use { it.readText() }
    }

    fun render(eye: Vector3f, sky: SkyState, weather: WeatherState, actors: List<DynamicShadows.Character>) {
        val current = GL.getCapabilities()
        if (context !== current) {
            texture = 0
            fbo = 0
            context = current
        }
        strength = 0f
        val light = DynamicShadows.sunStrength(sky,weather)
        if (light <= .01f || !current.OpenGL30) return
        val oldDraw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING)
        val oldRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING)
        val program = glGetInteger(GL_CURRENT_PROGRAM)
        glPushAttrib(GL_ALL_ATTRIB_BITS)
        glMatrixMode(GL_PROJECTION)
        glPushMatrix()
        glMatrixMode(GL_MODELVIEW)
        glPushMatrix()
        try {
            if (fbo == 0) {
                texture = glGenTextures()
                glBindTexture(GL_TEXTURE_2D,texture)
                glTexImage2D(GL_TEXTURE_2D,0,GL_DEPTH_COMPONENT24,size,size,0,GL_DEPTH_COMPONENT,GL_UNSIGNED_INT,0L)
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST)
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST)
                fbo = glGenFramebuffers()
                glBindFramebuffer(GL_FRAMEBUFFER,fbo)
                glFramebufferTexture2D(GL_FRAMEBUFFER,GL_DEPTH_ATTACHMENT,GL_TEXTURE_2D,texture,0)
                glDrawBuffer(GL_NONE)
                glReadBuffer(GL_NONE)
            } else glBindFramebuffer(GL_FRAMEBUFFER,fbo)
            if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) return
            val sun = Vector3f(sky.sunX,sky.sunY,sky.sunZ).normalize()
            val up = if (kotlin.math.abs(sun.y) > .999f) Vector3f(0f,0f,1f) else Vector3f(0f,1f,0f)
            matrix.setOrtho(-32f,32f,-32f,32f,1f,161f)
                .lookAt(Vector3f(sun).mul(81f).add(eye),eye,up)
            fun snap(v: Float) = round(v*size/2f)*2f/size
            matrix.m30(snap(matrix.m30())).m31(snap(matrix.m31()))
            glUseProgram(0)
            glMatrixMode(GL_PROJECTION)
            glLoadMatrixf(matrix.get(FloatArray(16)))
            glMatrixMode(GL_MODELVIEW)
            glLoadIdentity()
            glViewport(0,0,size,size)
            glDisable(GL_SCISSOR_TEST)
            glDisable(GL_CULL_FACE)
            glDisable(GL_ALPHA_TEST)
            glDisable(GL_TEXTURE_2D)
            glEnable(GL_DEPTH_TEST)
            glDepthFunc(GL_LESS)
            glDepthMask(true)
            glClearDepth(1.0)
            glClear(GL_DEPTH_BUFFER_BIT)
            glBegin(GL_QUADS)
            try { DynamicShadows.casters(eye,actors) } finally { glEnd() }
            strength = light
        } finally {
            glPopMatrix()
            glMatrixMode(GL_PROJECTION)
            glPopMatrix()
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,oldDraw)
            glBindFramebuffer(GL_READ_FRAMEBUFFER,oldRead)
            glPopAttrib()
            glUseProgram(program)
        }
    }

    fun bind(program: Int) {
        val hasShadow = active
        val unit = glGetInteger(GL_ACTIVE_TEXTURE)
        glActiveTexture(GL_TEXTURE5)
        glBindTexture(GL_TEXTURE_2D, if (hasShadow) texture else 0)
        glActiveTexture(unit)
        glUniform1i(glGetUniformLocation(program,"sunDepth"),5)
        glUniform1f(glGetUniformLocation(program,"shadowPower"), if (hasShadow) strength else 0f)
        if (hasShadow) glUniformMatrix4fv(glGetUniformLocation(program,"sunMatrix"),false,matrix.get(FloatArray(16)))
    }

    fun dispose() {
        if (context != null && context === GL.getCapabilities()) {
            if (fbo != 0) glDeleteFramebuffers(fbo)
            if (texture != 0) glDeleteTextures(texture)
        }
        context = null
        fbo = 0
        texture = 0
        strength = 0f
    }
}
