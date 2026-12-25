package com.mecres.smsorganizer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.mecres.core.common.ErrorReport
import com.mecres.core.common.reporting
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Films with the front camera and draws the middle square of each frame into [encoder] (and the preview, once there is
 * one). A camera cannot be asked for a square picture, so OpenGL does the cropping.
 *
 * All camera and GL state belongs to one thread of its own. Public calls only post to it; [close] waits for it, at most
 * a second, so a stuck driver cannot hang the app. [onFailed] is called on that thread and must not block.
 */
class VideoNoteCamera(
    private val context: Context,
    private val encoder: Surface,
    private val displayDegrees: Int,
    private val onFailed: () -> Unit,
) {
    private val thread = HandlerThread("video-note").apply { start() }
    private val handler = Handler(thread.looper)

    private var closed = false
    private var display = EGL14.EGL_NO_DISPLAY
    private var eglContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null
    private var toEncoder: EGLSurface = EGL14.EGL_NO_SURFACE
    private var toPreview: EGLSurface = EGL14.EGL_NO_SURFACE
    private var previewSize = 0
    private var frames: SurfaceTexture? = null
    private var input: Surface? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var program = 0
    private var texture = 0
    private var cropX = 1f
    private var cropY = 1f
    private var encodedAt = 0L

    fun start() {
        handler.post { guard("VideoNoteCamera.start") { setUpGl(); openCamera() } }
    }

    /** The square on screen appeared ([surface]) or went away (null). */
    fun preview(surface: Surface?, side: Int) {
        handler.post {
            if (closed || display == EGL14.EGL_NO_DISPLAY) return@post
            reporting("VideoNoteCamera.preview") {
                dropPreview()
                if (surface != null && surface.isValid) {
                    toPreview = window(surface)
                    previewSize = side
                }
            }
        }
    }

    /** After this returns nothing more is drawn into the encoder. */
    fun close() {
        val done = CountDownLatch(1)
        handler.post {
            release()
            done.countDown()
        }
        val finished = reporting("VideoNoteCamera.close") { done.await(1, TimeUnit.SECONDS) }.getOrDefault(false)
        if (!finished) ErrorReport.report("VideoNoteCamera.stuck", IllegalStateException("camera thread did not answer"))
        thread.quitSafely()
    }

    private fun guard(where: String, block: () -> Unit) {
        if (closed) return
        reporting(where) { block() }.onFailure { fail() }
    }

    private fun fail() {
        release()
        onFailed()
    }

    private fun setUpGl() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1))
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val wanted = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, RECORDABLE, 1, EGL14.EGL_NONE,
        )
        check(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0) && count[0] > 0)
        config = configs[0]
        eglContext = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        toEncoder = window(encoder)
        check(EGL14.eglMakeCurrent(display, toEncoder, toEncoder, eglContext))
        program = GLES20.glCreateProgram()
        for ((type, source) in listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to FRAGMENT)) {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            GLES20.glAttachShader(program, shader)
        }
        GLES20.glLinkProgram(program)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
        check(linked[0] == GLES20.GL_TRUE) { "shader" }
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        texture = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
    }

    private fun window(surface: Surface): EGLSurface =
        EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
            .also { check(it != null && it != EGL14.EGL_NO_SURFACE) { "no window" } }

    @SuppressLint("MissingPermission") // the caller checks CAMERA before recording
    private fun openCamera() {
        val manager = context.getSystemService(CameraManager::class.java)
        val id = manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        } ?: manager.cameraIdList.first()
        val traits = manager.getCameraCharacteristics(id)
        val sizes = traits.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!.getOutputSizes(SurfaceTexture::class.java)
        // The smallest picture that still covers the square.
        val size = sizes.filter { minOf(it.width, it.height) >= SIDE }.minByOrNull { it.width * it.height } ?: sizes.first()
        // The frame arrives upright for the device's natural orientation, so a sideways sensor swaps the sides.
        val sideways = (traits.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90) % 180 != 0
        var width = if (sideways) size.height else size.width
        var height = if (sideways) size.width else size.height
        if (displayDegrees % 180 != 0) width = height.also { height = width }
        val square = minOf(width, height).toFloat()
        cropX = square / width
        cropY = square / height
        val received = SurfaceTexture(texture)
        received.setDefaultBufferSize(size.width, size.height)
        received.setOnFrameAvailableListener({ guard("VideoNoteCamera.frame") { draw(it) } }, handler)
        frames = received
        val target = Surface(received)
        input = target
        manager.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                if (closed) return camera.close()
                device = camera
                guard("VideoNoteCamera.session") { capture(camera, target) }
            }

            override fun onDisconnected(camera: CameraDevice) {
                camera.close()
                if (!closed) fail()
            }

            override fun onError(camera: CameraDevice, error: Int) {
                camera.close()
                if (closed) return
                ErrorReport.report("VideoNoteCamera.device", IllegalStateException("camera error $error"))
                fail()
            }
        }, handler)
    }

    @Suppress("DEPRECATION") // the replacement needs API 28
    private fun capture(camera: CameraDevice, target: Surface) {
        camera.createCaptureSession(listOf(target), object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(made: CameraCaptureSession) {
                if (closed) return
                session = made
                guard("VideoNoteCamera.repeat") {
                    val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply { addTarget(target) }
                    made.setRepeatingRequest(request.build(), null, handler)
                }
            }

            override fun onConfigureFailed(made: CameraCaptureSession) {
                if (closed) return
                ErrorReport.report("VideoNoteCamera.configure", IllegalStateException("camera session refused"))
                fail()
            }
        }, handler)
    }

    private fun draw(received: SurfaceTexture) {
        received.updateTexImage()
        val transform = FloatArray(16)
        received.getTransformMatrix(transform)
        // Cut the middle square (and undo a turned screen) before the camera's own transform.
        val crop = FloatArray(16)
        Matrix.setIdentityM(crop, 0)
        Matrix.translateM(crop, 0, 0.5f, 0.5f, 0f)
        Matrix.scaleM(crop, 0, cropX, cropY, 1f)
        Matrix.rotateM(crop, 0, -displayDegrees.toFloat(), 0f, 0f, 1f)
        Matrix.translateM(crop, 0, -0.5f, -0.5f, 0f)
        val both = FloatArray(16)
        Matrix.multiplyMM(both, 0, transform, 0, crop, 0)
        val now = System.nanoTime()
        if (now - encodedAt >= FRAME_NANOS) {
            encodedAt = now
            paint(toEncoder, SIDE, both)
            EGLExt.eglPresentationTimeANDROID(display, toEncoder, now)
            check(EGL14.eglSwapBuffers(display, toEncoder)) { "encoder gone" }
        }
        // The screen going away is not a failed recording.
        if (toPreview != EGL14.EGL_NO_SURFACE) {
            reporting("VideoNoteCamera.show") {
                paint(toPreview, previewSize, both)
                check(EGL14.eglSwapBuffers(display, toPreview))
            }.onFailure { dropPreview() }
        }
    }

    private fun paint(target: EGLSurface, side: Int, transform: FloatArray) {
        check(EGL14.eglMakeCurrent(display, target, target, eglContext))
        GLES20.glViewport(0, 0, side, side)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        val position = GLES20.glGetAttribLocation(program, "position")
        val coordinate = GLES20.glGetAttribLocation(program, "coordinate")
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, CORNERS)
        GLES20.glEnableVertexAttribArray(coordinate)
        GLES20.glVertexAttribPointer(coordinate, 2, GLES20.GL_FLOAT, false, 0, COORDINATES)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "transform"), 1, false, transform, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun dropPreview() {
        if (toPreview == EGL14.EGL_NO_SURFACE) return
        EGL14.eglMakeCurrent(display, toEncoder, toEncoder, eglContext)
        EGL14.eglDestroySurface(display, toPreview)
        toPreview = EGL14.EGL_NO_SURFACE
    }

    private fun release() {
        if (closed) return
        closed = true
        reporting("VideoNoteCamera.releaseCamera") {
            session?.close()
            device?.close()
            frames?.setOnFrameAvailableListener(null)
            input?.release()
            frames?.release()
        }
        reporting("VideoNoteCamera.releaseGl") {
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (toPreview != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, toPreview)
                if (toEncoder != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, toEncoder)
                if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, eglContext)
            }
        }
    }

    companion object {
        /** Width and height of the recorded picture. */
        const val SIDE = 240
        const val FRAMES_PER_SECOND = 15

        // A little under the frame time, so a camera running at 30 gives every second frame.
        private const val FRAME_NANOS = 900_000_000L / FRAMES_PER_SECOND
        private const val RECORDABLE = 0x3142 // EGL_RECORDABLE_ANDROID

        private fun floats(vararg values: Float): FloatBuffer =
            ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(values); position(0) }

        private val CORNERS by lazy { floats(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f) }
        private val COORDINATES by lazy { floats(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f) }

        private const val VERTEX = "attribute vec4 position; attribute vec4 coordinate; uniform mat4 transform; varying vec2 at;" +
            "void main() { gl_Position = position; at = (transform * coordinate).xy; }"
        private const val FRAGMENT = "#extension GL_OES_EGL_image_external : require\n" +
            "precision mediump float; varying vec2 at; uniform samplerExternalOES frame;" +
            "void main() { gl_FragColor = texture2D(frame, at); }"
    }
}
