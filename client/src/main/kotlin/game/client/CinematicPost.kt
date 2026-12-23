package game.client

import org.joml.Matrix4f
import org.lwjgl.opengl.ARBFramebufferObject.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE
import org.lwjgl.opengl.GL14.GL_DEPTH_COMPONENT24
import org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE
import org.lwjgl.opengl.GL13.GL_TEXTURE0
import org.lwjgl.opengl.GL13.GL_TEXTURE1
import org.lwjgl.opengl.GL13.GL_TEXTURE2
import org.lwjgl.opengl.GL13.GL_TEXTURE3
import org.lwjgl.opengl.GL13.glActiveTexture
import org.lwjgl.opengl.GL20.*
import org.lwjgl.system.MemoryStack
import java.nio.ByteBuffer

/**
 * Off-screen finishing pass: the 3D scene is drawn into a slightly supersampled ARB FBO, then
 * composited to the window with a soft bloom built from warm glass and lamps, a blue dusk grade
 * and a restrained vignette. The HUD is drawn after this pass, so ink and text stay crisp and
 * readable regardless of how dark the street is.
 *
 * OpenGL 2.1 + GL_ARB_framebuffer_object is required; without the extension the callers simply
 * keep drawing to the default framebuffer (the game remains playable).
 */
internal object CinematicPost {
    private var checked = false
    private var available = false
    private var programs = IntArray(0)
    private var quadList = 0

    private var sceneFbo = 0
    private var sceneTex = 0
    private var depthTex = 0
    private var msFbo = 0
    private var msColorRb = 0
    private var msDepthRb = 0
    private var msSamples = 0
    private var brightFbo = 0
    private var brightTex = 0
    private var blurFboA = 0
    private var blurTexA = 0
    private var blurFboB = 0
    private var blurTexB = 0
    private var allocW = 0
    private var allocH = 0
    private var bloomW = 0
    private var bloomH = 0
    private var restoreFbo = 0
    private var active = false
    private var lastScale = 1f

    /** Supersampling is bounded so integrated GPUs still get interactive frame times. */
    private fun scaleFor(width: Int): Float = when {
        width <= 1100 -> 1.25f
        width <= 1500 -> 1.125f
        else -> 1f
    }

    fun begin(targetWidth: Int, targetHeight: Int): Boolean {
        if (targetWidth <= 0 || targetHeight <= 0) return false
        if (!checked) {
            checked = true
            val caps = GL.getCapabilities()
            available = caps.GL_ARB_framebuffer_object && caps.OpenGL13
            msSamples = if (caps.GL_EXT_framebuffer_multisample && caps.GL_EXT_framebuffer_blit) 4 else 0
            if (available) {
                try {
                    createPrograms()
                } catch (failure: Throwable) {
                    System.err.println("Cinematic post disabled: ${failure.message}")
                    available = false
                }
            }
        }
        if (!available) return false
        active = false
        lastScale = scaleFor(targetWidth)
        val sw = (targetWidth * lastScale + 0.5f).toInt().coerceAtLeast(1)
        val sh = (targetHeight * lastScale + 0.5f).toInt().coerceAtLeast(1)
        try {
            ensureTargets(sw, sh)
        } catch (failure: Throwable) {
            System.err.println("Cinematic post could not allocate targets: ${failure.message}")
            available = false
            destroyTargets()
            return false
        }
        restoreFbo = 0
        MemoryStack.stackPush().use { stack ->
            restoreFbo = glGetInteger(GL_FRAMEBUFFER_BINDING)
            glBindFramebuffer(GL_FRAMEBUFFER, if (msFbo != 0) msFbo else sceneFbo)
        }
        glViewport(0, 0, sw, sh)
        glDrawBuffer(GL_COLOR_ATTACHMENT0)
        active = true
        return true
    }

    /** Must be called while the model-view/projection matrices are still the scene's. */
    fun finish(targetWidth: Int, targetHeight: Int, daylight: Float, time: Float,
               viewProjection: Matrix4f? = null) {
        if (!active) return
        active = false
        if (msFbo != 0) {
            // Resolve the multisampled scene into sceneTex + depthTex. Both the finishing
            // pass and the dynamic-shadow world reconstruction read the resolved copies.
            glBindFramebuffer(GL_READ_FRAMEBUFFER, msFbo)
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, sceneFbo)
            glBlitFramebuffer(0, 0, allocW, allocH, 0, 0, allocW, allocH,
                GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT, GL_NEAREST)
        }
        glBindFramebuffer(GL_FRAMEBUFFER, restoreFbo)
        glViewport(0, 0, targetWidth, targetHeight)
        glPushAttrib(GL_ENABLE_BIT or GL_TEXTURE_BIT or GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT or
            GL_CURRENT_BIT or GL_LIGHTING_BIT or GL_FOG_BIT or GL_STENCIL_BUFFER_BIT)
        glPushMatrix()
        glMatrixMode(GL_PROJECTION); glPushMatrix(); glLoadIdentity()
        glMatrixMode(GL_MODELVIEW); glPushMatrix(); glLoadIdentity()
        try {
            glDisable(GL_DEPTH_TEST)
            glDisable(GL_LIGHTING)
            glDisable(GL_FOG)
            glDisable(GL_BLEND)
            glDisable(GL_ALPHA_TEST)
            glDisable(GL_CULL_FACE)
            glDepthMask(false)
            glColorMask(true, true, true, true)
            glActiveTexture(GL_TEXTURE0)
            glEnable(GL_TEXTURE_2D)
            glUseProgram(programs[0])

            // ---- bright-pass into half resolution
            glBindFramebuffer(GL_FRAMEBUFFER, brightFbo)
            glViewport(0, 0, bloomW, bloomH)
            glBindTexture(GL_TEXTURE_2D, sceneTex)
            glUniform1i(location(0, "scene"), 0)
            glUniform2f(location(0, "texel"), 1f / allocW, 1f / allocH)
            drawQuad()

            // ---- separable Gaussian blur, repeated with a wider step for a soft halation
            glUseProgram(programs[1])
            glUniform1i(location(1, "image"), 0)
            val horizontal = floatArrayOf(1f / bloomW, 0f)
            val vertical = floatArrayOf(0f, 1f / bloomH)
            var source = brightTex
            var targetFbo = blurFboA
            for (pass in 0 until 4) {
                glBindFramebuffer(GL_FRAMEBUFFER, targetFbo)
                glViewport(0, 0, bloomW, bloomH)
                glBindTexture(GL_TEXTURE_2D, source)
                val axis = if (pass % 2 == 0) horizontal else vertical
                val spread = if (pass < 2) 1.0f else 2.15f
                glUniform2f(location(1, "stepSize"), axis[0] * spread, axis[1] * spread)
                drawQuad()
                if (pass == 0) { source = blurTexA; targetFbo = blurFboB }
                else if (pass == 1) { source = blurTexB; targetFbo = blurFboA }
                else if (pass == 2) { source = blurTexA; targetFbo = blurFboB }
            }

            // ---- final grade to the window / default framebuffer
            glBindFramebuffer(GL_FRAMEBUFFER, restoreFbo)
            glViewport(0, 0, targetWidth, targetHeight)
            glUseProgram(programs[2])
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, sceneTex)
            glUniform1i(location(2, "scene"), 0)
            glActiveTexture(GL_TEXTURE1)
            glBindTexture(GL_TEXTURE_2D, blurTexB)
            glUniform1i(location(2, "bloom"), 1)
            glUniform2f(location(2, "texel"), 1f / targetWidth, 1f / targetHeight)
            glUniform1f(location(2, "daylight"), daylight.coerceIn(0f, 1f))
            glUniform1f(location(2, "time"), time)
            val shadowsOn = viewProjection != null && DynamicShadows.hasShadow && depthTex != 0
            glUniform1f(location(2, "shadowOn"), if (shadowsOn) 1f else 0f)
            if (shadowsOn) {
                glActiveTexture(GL_TEXTURE2)
                glBindTexture(GL_TEXTURE_2D, DynamicShadows.depthTexture)
                glUniform1i(location(2, "shadowMap"), 2)
                glUniformMatrix4fv(location(2, "shadowMatrix"), false,
                    DynamicShadows.shadowMatrix.get(FloatArray(16)))
                glUniformMatrix4fv(location(2, "invViewProjection"), false,
                    Matrix4f(viewProjection).invert().get(FloatArray(16)))
                glUniform1f(location(2, "shadowStrength"), DynamicShadows.strength)
                glActiveTexture(GL_TEXTURE3)
                glBindTexture(GL_TEXTURE_2D, depthTex)
                glUniform1i(location(2, "sceneDepth"), 3)
            }
            glActiveTexture(GL_TEXTURE0)
            drawQuad()
        } finally {
            glUseProgram(0)
            glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_2D, 0)
            glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, 0)
            glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, 0)
            glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, 0)
            glDisable(GL_TEXTURE_2D)
            glDepthMask(true)
            glPopMatrix()
            glMatrixMode(GL_PROJECTION); glPopMatrix()
            glMatrixMode(GL_MODELVIEW); glPopMatrix()
            glPopAttrib()
        }
    }

    private fun drawQuad() {
        if (quadList == 0) {
            quadList = glGenLists(1)
            glNewList(quadList, GL_COMPILE)
            glBegin(GL_QUADS)
            glTexCoord2f(0f, 0f); glVertex2f(-1f, -1f)
            glTexCoord2f(1f, 0f); glVertex2f(1f, -1f)
            glTexCoord2f(1f, 1f); glVertex2f(1f, 1f)
            glTexCoord2f(0f, 1f); glVertex2f(-1f, 1f)
            glEnd()
            glEndList()
        }
        glCallList(quadList)
    }

    private fun createPrograms() {
        val vert = resource("post.vert")
        fun compile(type: Int, src: String, label: String): Int {
            val s = glCreateShader(type)
            glShaderSource(s, "#version 120\n$src")
            glCompileShader(s)
            if (glGetShaderi(s, GL_COMPILE_STATUS) == 0) {
                val log = glGetShaderInfoLog(s)
                glDeleteShader(s)
                throw IllegalStateException("post $label: $log")
            }
            return s
        }
        fun link(fragment: String): Int {
            val p = glCreateProgram()
            val v = compile(GL_VERTEX_SHADER, vert, "vertex")
            val f = compile(GL_FRAGMENT_SHADER, resource(fragment), fragment)
            glAttachShader(p, v); glAttachShader(p, f)
            glLinkProgram(p)
            glDeleteShader(v); glDeleteShader(f)
            if (glGetProgrami(p, GL_LINK_STATUS) == 0) {
                val log = glGetProgramInfoLog(p)
                glDeleteProgram(p)
                throw IllegalStateException("post link: $log")
            }
            return p
        }
        programs = intArrayOf(link("post_bright.frag"), link("post_blur.frag"), link("post_composite.frag"))
    }

    private fun location(program: Int, name: String) = glGetUniformLocation(programs[program], name)

    private fun makeTexture(w: Int, h: Int): Int {
        val tex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, tex)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, null as ByteBuffer?)
        return tex
    }

    private fun makeFramebuffer(): Int = glGenFramebuffers()

    private fun checkComplete(label: String) {
        val status = glCheckFramebufferStatus(GL_FRAMEBUFFER)
        check(status == GL_FRAMEBUFFER_COMPLETE) { "$label framebuffer incomplete: $status" }
    }

    private fun ensureTargets(sceneW: Int, sceneH: Int) {
        val bw = (sceneW / 2).coerceAtLeast(1)
        val bh = (sceneH / 2).coerceAtLeast(1)
        if (sceneW == allocW && sceneH == allocH && sceneFbo != 0) return
        destroyTargets()
        sceneTex = makeTexture(sceneW, sceneH)
        sceneFbo = makeFramebuffer()
        glBindFramebuffer(GL_FRAMEBUFFER, sceneFbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, sceneTex, 0)
        depthTex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, depthTex)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH_COMPONENT24, sceneW, sceneH, 0,
            GL_DEPTH_COMPONENT, GL_UNSIGNED_INT, null as ByteBuffer?)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depthTex, 0)
        checkComplete("scene")

        if (msSamples > 0) {
            msFbo = makeFramebuffer()
            glBindFramebuffer(GL_FRAMEBUFFER, msFbo)
            msColorRb = glGenRenderbuffers()
            glBindRenderbuffer(GL_RENDERBUFFER, msColorRb)
            glRenderbufferStorageMultisample(GL_RENDERBUFFER, msSamples, GL_RGBA8, sceneW, sceneH)
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, msColorRb)
            msDepthRb = glGenRenderbuffers()
            glBindRenderbuffer(GL_RENDERBUFFER, msDepthRb)
            glRenderbufferStorageMultisample(GL_RENDERBUFFER, msSamples, GL_DEPTH_COMPONENT24, sceneW, sceneH)
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, msDepthRb)
            checkComplete("sceneMS")
        }

        brightTex = makeTexture(bw, bh)
        brightFbo = makeFramebuffer()
        glBindFramebuffer(GL_FRAMEBUFFER, brightFbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, brightTex, 0)
        checkComplete("bright")

        blurTexA = makeTexture(bw, bh)
        blurFboA = makeFramebuffer()
        glBindFramebuffer(GL_FRAMEBUFFER, blurFboA)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, blurTexA, 0)
        checkComplete("blurA")

        blurTexB = makeTexture(bw, bh)
        blurFboB = makeFramebuffer()
        glBindFramebuffer(GL_FRAMEBUFFER, blurFboB)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, blurTexB, 0)
        checkComplete("blurB")

        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glBindTexture(GL_TEXTURE_2D, 0)
        glBindRenderbuffer(GL_RENDERBUFFER, 0)
        allocW = sceneW; allocH = sceneH; bloomW = bw; bloomH = bh
    }

    private fun destroyTargets() {
        val fbos = intArrayOf(sceneFbo, brightFbo, blurFboA, blurFboB)
        for (id in fbos) if (id != 0) glDeleteFramebuffers(id)
        val tex = intArrayOf(sceneTex, brightTex, blurTexA, blurTexB)
        for (id in tex) if (id != 0) glDeleteTextures(id)
        if (depthTex != 0) glDeleteTextures(depthTex)
        if (msFbo != 0) glDeleteFramebuffers(msFbo)
        if (msColorRb != 0) glDeleteRenderbuffers(msColorRb)
        if (msDepthRb != 0) glDeleteRenderbuffers(msDepthRb)
        sceneFbo = 0; brightFbo = 0; blurFboA = 0; blurFboB = 0
        sceneTex = 0; brightTex = 0; blurTexA = 0; blurTexB = 0; depthTex = 0
        msFbo = 0; msColorRb = 0; msDepthRb = 0
        allocW = 0; allocH = 0; bloomW = 0; bloomH = 0
    }

    fun dispose() {
        if (!checked) return
        destroyTargets()
        programs.forEach { glDeleteProgram(it) }
        programs = IntArray(0)
        if (quadList != 0) glDeleteLists(quadList, 1)
        quadList = 0
        checked = false
    }

    private fun resource(name: String): String =
        checkNotNull(CinematicPost::class.java.getResourceAsStream("/landscape/$name")) { "Missing post shader: $name" }
            .bufferedReader().use { it.readText() }
}
