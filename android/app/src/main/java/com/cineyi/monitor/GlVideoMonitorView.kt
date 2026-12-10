package com.cineyi.monitor

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.AttributeSet
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

enum class MonitorLook(val modeInt: Int, val label: String) {
    REC709(1, "LUT\n709"),
    LOG(0, "LUT\nLOG");

    fun next(): MonitorLook = entries[(ordinal + 1) % entries.size]
}

/**
 * OpenGL ES 2.0 video monitor view that receives libVLC frames via SurfaceTexture
 * and applies real-time Apple Log -> Rec.709 Low-Contrast LUT or Apple Log False Color.
 */
class GlVideoMonitorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    var onSurfaceReady: ((Surface) -> Unit)? = null
    var onSurfaceSizeChanged: ((Int, Int) -> Unit)? = null
    var onLog: ((String) -> Unit)? = null

    @Volatile var monitorLook: MonitorLook = MonitorLook.REC709
        set(value) {
            field = value
            requestRender()
        }

    /** Independent False Color toggle (overrides LUT display without losing LUT selection). */
    @Volatile var falseColorEnabled: Boolean = false
        set(value) {
            field = value
            requestRender()
        }

    @Volatile var videoAspectRatio: Float = 4f / 3f
        set(value) {
            if (value > 0.1f) {
                field = value
                requestRender()
            }
        }

    @Volatile var desqueeze133: Boolean = false
        set(value) {
            field = value
            requestRender()
        }

    /** Target framing aspect ratio to zoom into (0f = no zoom). */
    @Volatile var zoomTargetAspect: Float = 16f / 9f
        set(value) {
            field = value
            requestRender()
        }

    private val renderer: VideoRenderer

    init {
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = true
        renderer = VideoRenderer()
        setRenderer(renderer)
        // Continuous render drains SurfaceTexture BufferQueue every vsync so libVLC
        // software avcodec never stalls waiting for a free buffer on Adreno/MIUI.
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun setBufferSize(width: Int, height: Int) {
        renderer.setBufferSize(width, height)
    }

    fun getVideoSurface(): Surface? = renderer.surface

    fun releaseSurface() {
        renderer.release()
    }

    private inner class VideoRenderer : Renderer, SurfaceTexture.OnFrameAvailableListener {
        private var program = 0
        private var texId = 0
        private var surfaceTexture: SurfaceTexture? = null
        @Volatile var surface: Surface? = null
        private val frameLock = Any()
        private var frameAvailable = false
        @Volatile private var loggedFirstFrame = false

        private var viewWidth = 1
        private var viewHeight = 1
        @Volatile private var texWidth = 640f
        @Volatile private var texHeight = 480f
        private val stMatrix = FloatArray(16)
        private val mvpMatrix = FloatArray(16)

        private var aPosLoc = 0
        private var aTexLoc = 0
        private var uMvpLoc = 0
        private var uStLoc = 0
        private var uModeLoc = 0
        private var uTexelSizeLoc = 0

        private val quadVerts: FloatBuffer = ByteBuffer.allocateDirect(4 * 4 * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer().apply {
                // X, Y, U, V (triangle strip)
                put(floatArrayOf(
                    -1f, -1f, 0f, 0f,
                     1f, -1f, 1f, 0f,
                    -1f,  1f, 0f, 1f,
                     1f,  1f, 1f, 1f
                ))
                position(0)
            }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            aPosLoc = GLES20.glGetAttribLocation(program, "aPos")
            aTexLoc = GLES20.glGetAttribLocation(program, "aTex")
            uMvpLoc = GLES20.glGetUniformLocation(program, "uMvpMatrix")
            uStLoc = GLES20.glGetUniformLocation(program, "uStMatrix")
            uModeLoc = GLES20.glGetUniformLocation(program, "uMode")
            uTexelSizeLoc = GLES20.glGetUniformLocation(program, "uTexelSize")

            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            texId = ids[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            Matrix.setIdentityM(stMatrix, 0)
            val st = SurfaceTexture(texId)
            st.setDefaultBufferSize(640, 480)
            st.setOnFrameAvailableListener(this)
            surfaceTexture = st
            val s = Surface(st)
            surface = s
            post {
                onLog?.invoke("GL surface ready (prog=$program, tex=$texId)")
                onSurfaceReady?.invoke(s)
            }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            viewWidth = width.coerceAtLeast(1)
            viewHeight = height.coerceAtLeast(1)
            GLES20.glViewport(0, 0, viewWidth, viewHeight)
            post { onSurfaceSizeChanged?.invoke(viewWidth, viewHeight) }
        }

        override fun onFrameAvailable(st: SurfaceTexture?) {
            synchronized(frameLock) {
                frameAvailable = true
            }
            if (!loggedFirstFrame) {
                loggedFirstFrame = true
                post { onLog?.invoke("GL first video frame received!") }
            }
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            val st = surfaceTexture ?: return
            var doUpdate = false
            synchronized(frameLock) {
                if (frameAvailable) {
                    frameAvailable = false
                    doUpdate = true
                }
            }
            if (doUpdate) {
                try {
                    st.updateTexImage()
                    st.getTransformMatrix(stMatrix)
                } catch (_: Exception) {}
            }

            // Aspect-fit + optional 1.33x anamorphic desqueeze + optional zoom-to-crop
            val viewAspect = viewWidth.toFloat() / viewHeight.toFloat()
            val effAspect = videoAspectRatio * (if (desqueeze133) 1.333333f else 1f)
            var sx = 1f
            var sy = 1f
            if (effAspect > viewAspect) {
                sy = viewAspect / effAspect
            } else {
                sx = effAspect / viewAspect
            }
            // Zoom up so wider crop masks (e.g. 16:9 / C4K / 3:2 on 4:3 open-gate) fill the screen!
            val targetAr = zoomTargetAspect
            if (targetAr > effAspect + 0.01f) {
                val maxZoomH = targetAr / effAspect
                val maxZoomW = (viewAspect / effAspect).coerceAtLeast(1f)
                val zoom = minOf(maxZoomH, maxZoomW).coerceAtLeast(1f)
                sx *= zoom
                sy *= zoom
            }
            Matrix.setIdentityM(mvpMatrix, 0)
            Matrix.scaleM(mvpMatrix, 0, sx, sy, 1f)

            GLES20.glUseProgram(program)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)

            GLES20.glUniformMatrix4fv(uMvpLoc, 1, false, mvpMatrix, 0)
            GLES20.glUniformMatrix4fv(uStLoc, 1, false, stMatrix, 0)
            val activeMode = if (falseColorEnabled) 2 else monitorLook.modeInt
            GLES20.glUniform1i(uModeLoc, activeMode)
            GLES20.glUniform2f(uTexelSizeLoc, 1f / texWidth, 1f / texHeight)

            quadVerts.position(0)
            GLES20.glEnableVertexAttribArray(aPosLoc)
            GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 16, quadVerts)

            quadVerts.position(2)
            GLES20.glEnableVertexAttribArray(aTexLoc)
            GLES20.glVertexAttribPointer(aTexLoc, 2, GLES20.GL_FLOAT, false, 16, quadVerts)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            GLES20.glDisableVertexAttribArray(aPosLoc)
            GLES20.glDisableVertexAttribArray(aTexLoc)
        }

        fun setBufferSize(width: Int, height: Int) {
            if (width > 0 && height > 0) {
                texWidth = width.toFloat()
                texHeight = height.toFloat()
                try {
                    surfaceTexture?.setDefaultBufferSize(width, height)
                } catch (_: Exception) {}
            }
        }

        fun release() {
            try { surface?.release() } catch (_: Exception) {}
            try { surfaceTexture?.release() } catch (_: Exception) {}
            surface = null
            surfaceTexture = null
        }

        private fun buildProgram(vs: String, fs: String): Int {
            val v = compileShader(GLES20.GL_VERTEX_SHADER, vs)
            val f = compileShader(GLES20.GL_FRAGMENT_SHADER, fs)
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, v)
            GLES20.glAttachShader(p, f)
            GLES20.glLinkProgram(p)
            val linkStatus = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, linkStatus, 0)
            if (linkStatus[0] == 0) {
                val info = GLES20.glGetProgramInfoLog(p)
                post { onLog?.invoke("GL link err: $info") }
            }
            return p
        }

        private fun compileShader(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            val status = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                val info = GLES20.glGetShaderInfoLog(s)
                post { onLog?.invoke("GL shader err ($type): $info") }
            }
            return s
        }
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aPos;
            attribute vec4 aTex;
            uniform mat4 uMvpMatrix;
            uniform mat4 uStMatrix;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = uMvpMatrix * aPos;
                vTexCoord = (uStMatrix * aTex).xy;
            }
        """

        // Exact Apple Log -> Linear Rec.2020 -> Rec.709 Low-Contrast LUT + Apple Log False Color
        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            uniform samplerExternalOES sTexture;
            uniform int uMode;
            uniform vec2 uTexelSize;

            float appleLogInv(float p) {
                const float R0 = -0.05641088;
                const float Rt = 0.01;
                const float c = 47.28711236;
                const float beta = 0.00964052;
                const float gamma = 0.08550479;
                const float delta = 0.69336945;
                const float Pt = 0.208568; // c * (Rt - R0)^2
                if (p <= 0.0) return 0.0;
                if (p < Pt) return max(0.0, sqrt(p / c) + R0);
                return max(0.0, pow(2.0, (p - delta) / gamma) - beta);
            }

            vec3 rec709LowContrast(vec3 logRgb) {
                vec3 lin2020 = vec3(
                    appleLogInv(logRgb.r),
                    appleLogInv(logRgb.g),
                    appleLogInv(logRgb.b)
                );
                // Linear Rec.2020 -> Linear Rec.709
                vec3 lin709 = vec3(
                     1.6604910 * lin2020.r - 0.5876411 * lin2020.g - 0.0728499 * lin2020.b,
                    -0.1245505 * lin2020.r + 1.1328999 * lin2020.g - 0.0083494 * lin2020.b,
                    -0.0181508 * lin2020.r - 0.1005789 * lin2020.g + 1.1187297 * lin2020.b
                );
                lin709 = max(lin709, vec3(0.0));
                // Filmic ACES-inspired Rec.709 tone mapping (real black floor, natural contrast, smooth shoulder)
                vec3 x = lin709 * 1.15;
                vec3 mapped = (x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14);
                vec3 gammaOut = pow(clamp(mapped, 0.0, 1.0), vec3(1.0 / 2.2));
                // Subtle saturation boost (1.18x) to match Rec.2020 -> Rec.709 CST in Resolve
                float luma = dot(gammaOut, vec3(0.2126, 0.7152, 0.0722));
                return clamp(mix(vec3(luma), gammaOut, 1.18), 0.0, 1.0);
            }

            vec3 appleLogFalseColor(vec3 logRgb) {
                // Luma in Apple Log IRE (0.0..1.0):
                // 0.150 = black floor, 0.488 = 18% middle grey, 0.57 = skin +1EV, 0.695 = sensor clip
                float y = dot(logRgb, vec3(0.2627, 0.6780, 0.0593));
                if (y < 0.17)      return vec3(0.45, 0.05, 0.65); // Purple: crushed blacks
                if (y < 0.25)      return vec3(0.08, 0.25, 0.90); // Blue: deep shadows
                if (y < 0.36)      return vec3(0.05, 0.72, 0.85); // Cyan: shadows
                if (y >= 0.45 && y <= 0.52) return vec3(0.15, 0.82, 0.25); // Green: 18% middle grey (48.8%)
                if (y > 0.52 && y <= 0.60)  return vec3(0.96, 0.56, 0.72); // Pink: skin tones (+1 EV)
                if (y > 0.60 && y < 0.66)   return vec3(0.96, 0.86, 0.15); // Yellow: bright highlights
                if (y >= 0.66)              return vec3(0.95, 0.12, 0.12); // Red: clipping (69.5% max)
                return vec3(y); // Monochrome luma for mid-zones
            }

            // Light Contrast-Adaptive Sharpening (CAS-style) in display space for crisp focus judgment
            vec3 sampleSharpened(vec2 uv) {
                vec3 c = texture2D(sTexture, uv).rgb;
                vec3 n = texture2D(sTexture, uv + vec2(0.0, -uTexelSize.y)).rgb;
                vec3 s = texture2D(sTexture, uv + vec2(0.0,  uTexelSize.y)).rgb;
                vec3 e = texture2D(sTexture, uv + vec2( uTexelSize.x, 0.0)).rgb;
                vec3 w = texture2D(sTexture, uv + vec2(-uTexelSize.x, 0.0)).rgb;
                vec3 mn = min(c, min(min(n, s), min(e, w)));
                vec3 mx = max(c, max(max(n, s), max(e, w)));
                vec3 amp = clamp(min(mn, 1.0 - mx) / max(mx, vec3(0.001)), 0.0, 1.0);
                vec3 wgt = -0.14 * sqrt(amp);
                return clamp((c + (n + s + e + w) * wgt) / (1.0 + 4.0 * wgt), 0.0, 1.0);
            }

            void main() {
                if (uMode == 1) {
                    vec3 rgb = sampleSharpened(vTexCoord);
                    gl_FragColor = vec4(rec709LowContrast(rgb), 1.0);
                } else if (uMode == 2) {
                    vec3 rgb = texture2D(sTexture, vTexCoord).rgb;
                    gl_FragColor = vec4(appleLogFalseColor(rgb), 1.0);
                } else {
                    vec3 rgb = sampleSharpened(vTexCoord);
                    gl_FragColor = vec4(rgb, 1.0);
                }
            }
        """
    }
}
