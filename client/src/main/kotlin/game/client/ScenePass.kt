package game.client

import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE
import org.lwjgl.opengl.GL13.*
import org.lwjgl.opengl.GL14.GL_DEPTH_COMPONENT24
import org.lwjgl.opengl.GL20.*
import org.lwjgl.opengl.GL30.*

/** Extended display RGB keeps fixed-function colours compatible with the material shaders.
 * Only the scene goes through this target. The HUD stays at native resolution. */
internal class ScenePass {
    private var width = 0
    private var height = 0
    private var outputWidth = 0
    private var outputHeight = 0
    private var program = 0
    private var target = 0
    private var color = 0
    private var depth = 0
    private var draw = 0
    private var read = 0
    private var failed = false
    private var exposure = 1f
    var active = false
        private set

    private fun compile(): Int {
        val id = glCreateProgram()
        fun attach(type: Int, code: String) {
            val shader = glCreateShader(type)
            try {
                glShaderSource(shader,code)
                glCompileShader(shader)
                check(glGetShaderi(shader,GL_COMPILE_STATUS)!=0) { glGetShaderInfoLog(shader) }
                glAttachShader(id,shader)
            } finally { glDeleteShader(shader) }
        }
        try {
            attach(GL_VERTEX_SHADER,"#version 430 compatibility\nvoid main(){gl_Position=gl_Vertex;}")
            attach(GL_FRAGMENT_SHADER,checkNotNull(javaClass.getResourceAsStream("/landscape/resolve.frag"))
                .bufferedReader().use { it.readText() })
            glLinkProgram(id)
            check(glGetProgrami(id,GL_LINK_STATUS)!=0) { glGetProgramInfoLog(id) }
            return id
        } catch (e: Exception) {
            glDeleteProgram(id)
            throw e
        }
    }

    fun begin(w: Int,h: Int,daylight: Float,rain: Float, scale: Float = 1f) {
        check(!active)
        if (failed || !GL.getCapabilities().OpenGL30 || w<=0 || h<=0) return
        draw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING)
        read = glGetInteger(GL_READ_FRAMEBUFFER_BINDING)
        val renderWidth = (w * scale.coerceIn(.5f,1f)).toInt().coerceAtLeast(1)
        val renderHeight = (h * scale.coerceIn(.5f,1f)).toInt().coerceAtLeast(1)
        try {
            if (target==0) {
                program = compile()
                target = glGenFramebuffers()
                color = glGenTextures()
                depth = glGenRenderbuffers()
            }
            glBindFramebuffer(GL_FRAMEBUFFER,target)
            if (width!=renderWidth || height!=renderHeight) {
                val oldTex = glGetInteger(GL_TEXTURE_BINDING_2D)
                val oldDepth = glGetInteger(GL_RENDERBUFFER_BINDING)
                try {
                    glBindTexture(GL_TEXTURE_2D,color)
                    glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA16F,renderWidth,renderHeight,0,GL_RGBA,GL_FLOAT,0L)
                    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR)
                    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR)
                    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE)
                    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE)
                    glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,color,0)
                    glBindRenderbuffer(GL_RENDERBUFFER,depth)
                    glRenderbufferStorage(GL_RENDERBUFFER,GL_DEPTH_COMPONENT24,renderWidth,renderHeight)
                    glFramebufferRenderbuffer(GL_FRAMEBUFFER,GL_DEPTH_ATTACHMENT,GL_RENDERBUFFER,depth)
                    check(glCheckFramebufferStatus(GL_FRAMEBUFFER)==GL_FRAMEBUFFER_COMPLETE)
                    width=renderWidth
                    height=renderHeight
                } finally {
                    glBindTexture(GL_TEXTURE_2D,oldTex)
                    glBindRenderbuffer(GL_RENDERBUFFER,oldDepth)
                }
            }
            exposure = 1.04f + .24f*(1f-daylight.coerceIn(0f,1f)) + .08f*rain.coerceIn(0f,1f)
            outputWidth=w
            outputHeight=h
            glViewport(0,0,width,height)
            active=true
            Materials.hdr=true
        } catch (e: IllegalStateException) {
            restore()
            dispose()
            failed=true
            System.err.println("HDR disabled: ${e.message}")
        }
    }

    private fun restore() {
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,draw)
        glBindFramebuffer(GL_READ_FRAMEBUFFER,read)
        if (active) glViewport(0,0,outputWidth,outputHeight)
        Materials.hdr=false
        active=false
    }

    fun finish() {
        if (!active) return
        restore()
        val previous=glGetInteger(GL_CURRENT_PROGRAM)
        glPushAttrib(GL_ALL_ATTRIB_BITS)
        try {
            glViewport(0,0,outputWidth,outputHeight)
            glDisable(GL_BLEND)
            glDisable(GL_DEPTH_TEST)
            glDisable(GL_CULL_FACE)
            glDisable(GL_ALPHA_TEST)
            glDisable(GL_SCISSOR_TEST)
            glDisable(GL_FRAMEBUFFER_SRGB)
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D,color)
            glUseProgram(program)
            glUniform1i(glGetUniformLocation(program,"scene"),0)
            glUniform2f(glGetUniformLocation(program,"pixel"),1f/width,1f/height)
            glUniform2f(glGetUniformLocation(program,"outputPixel"),1f/outputWidth,1f/outputHeight)
            glUniform1i(glGetUniformLocation(program,"fxaa"),if(RenderQuality.current.fxaa) 1 else 0)
            glUniform1f(glGetUniformLocation(program,"exposure"),exposure)
            glBegin(GL_TRIANGLES)
            glVertex2f(-1f,-1f)
            glVertex2f(3f,-1f)
            glVertex2f(-1f,3f)
            glEnd()
        } finally {
            glUseProgram(previous)
            glPopAttrib()
        }
    }

    fun dispose() {
        if (active) restore()
        if (target!=0) glDeleteFramebuffers(target)
        if (color!=0) glDeleteTextures(color)
        if (depth!=0) glDeleteRenderbuffers(depth)
        if (program!=0) glDeleteProgram(program)
        target=0
        color=0
        depth=0
        program=0
        width=0
        height=0
    }
}
