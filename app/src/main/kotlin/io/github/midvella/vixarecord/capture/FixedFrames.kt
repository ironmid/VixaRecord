package io.github.midvella.vixarecord.capture

import android.graphics.SurfaceTexture
import android.opengl.*
import android.opengl.EGL14.*
import android.opengl.GLES20.*
import android.os.Handler
import android.os.Looper
import android.view.Surface
import io.github.midvella.vixarecord.domain.Cadence
import io.github.midvella.vixarecord.domain.Encoding
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Opt-in CFR. A virtual display only sends changed frames. Latch its newest GPU
 * texture and submit a complete frame to MediaCodec for every presentation slot.
 * All EGL operations, callbacks and codec drains run on the capture handler.
 */
class FixedFrames(private val plan: Encoding) : AutoCloseable {
    private val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
    private var context = EGL_NO_CONTEXT
    private var target = EGL_NO_SURFACE
    private var texture: SurfaceTexture? = null
    private val transform = FloatArray(16)
    private var matrix = 0
    private var fresh = false
    private var ready = false
    private val cadence = Cadence(plan.fps)
    lateinit var surface: Surface
        private set
    private val vertices = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder())
        .asFloatBuffer().apply { put(floatArrayOf(-1f,-1f, 1f,-1f, -1f,1f, 1f,1f)); rewind() }

    fun connect(output: Surface) {
        check(display != EGL_NO_DISPLAY && eglInitialize(display, null, 0, null, 0))
        val configs = arrayOfNulls<EGLConfig>(1)
        val attributes = intArrayOf(EGL_SURFACE_TYPE, EGL_WINDOW_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
            EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, 0x3142 /* EGL_RECORDABLE_ANDROID */, 1, EGL_NONE)
        val count = IntArray(1)
        check(eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) && count[0] > 0)
        context = eglCreateContext(display, configs[0], EGL_NO_CONTEXT,
            intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE), 0)
        check(context != EGL_NO_CONTEXT)
        target = eglCreateWindowSurface(display, configs[0], output, intArrayOf(EGL_NONE), 0)
        check(target != EGL_NO_SURFACE && eglMakeCurrent(display, target, target, context))

        val program = glCreateProgram()
        val status = IntArray(1)
        fun attach(type: Int, code: String) {
            val id = glCreateShader(type)
            glShaderSource(id, code)
            glCompileShader(id)
            glGetShaderiv(id, GL_COMPILE_STATUS, status, 0)
            check(status[0] != 0) { glGetShaderInfoLog(id) }
            glAttachShader(program, id)
            glDeleteShader(id)
        }
        attach(GL_VERTEX_SHADER, """
            attribute vec2 position;
            uniform mat4 transform;
            varying vec2 uv;
            void main() {
                gl_Position = vec4(position,0.0,1.0);
                uv = (transform * vec4(position * 0.5 + 0.5,0.0,1.0)).xy;
            }
        """)
        attach(GL_FRAGMENT_SHADER, """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES image;
            varying vec2 uv;
            void main() { gl_FragColor = texture2D(image, uv); }
        """)
        glLinkProgram(program)
        glGetProgramiv(program, GL_LINK_STATUS, status, 0)
        check(status[0] != 0) { glGetProgramInfoLog(program) }
        glUseProgram(program)
        matrix = glGetUniformLocation(program, "transform")
        val position = glGetAttribLocation(program, "position")
        glEnableVertexAttribArray(position)
        glVertexAttribPointer(position, 2, GL_FLOAT, false, 0, vertices)
        glViewport(0, 0, plan.size.width, plan.size.height)
        val name = IntArray(1)
        glGenTextures(1, name, 0)
        val external = GLES11Ext.GL_TEXTURE_EXTERNAL_OES
        glBindTexture(external, name[0])
        glTexParameteri(external, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(external, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(external, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(external, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        check(glGetError() == GL_NO_ERROR)
        val source = SurfaceTexture(name[0])
        texture = source
        source.setDefaultBufferSize(plan.size.width, plan.size.height)
        source.setOnFrameAvailableListener({ fresh = true }, Handler(checkNotNull(Looper.myLooper())))
        surface = Surface(source)
    }

    fun render(elapsedUs: Long) {
        if (elapsedUs < cadence.nextUs) return
        if (fresh) {
            texture!!.updateTexImage()
            texture!!.getTransformMatrix(transform)
            glUniformMatrix4fv(matrix, 1, false, transform, 0)
            fresh = false
            ready = true
        }
        if (!ready) return
        // Bound catch-up work so the same worker can continue draining audio and video.
        if (elapsedUs - cadence.nextUs > 3_000_000L) throw CaptureFailure(Problem.ENCODER)
        repeat(2) {
            if (cadence.nextUs > elapsedUs) return
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
            check(EGLExt.eglPresentationTimeANDROID(display, target, cadence.frame() * 1000))
            check(eglSwapBuffers(display, target))
        }
    }

    override fun close() {
        if (::surface.isInitialized) surface.release()
        texture?.setOnFrameAvailableListener(null)
        texture?.release()
        if (display == EGL_NO_DISPLAY) return
        eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
        if (target != EGL_NO_SURFACE) eglDestroySurface(display, target)
        if (context != EGL_NO_CONTEXT) eglDestroyContext(display, context)
        eglReleaseThread()
        eglTerminate(display)
    }
}
