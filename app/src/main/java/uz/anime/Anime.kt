package uz.anime

import android.content.Context
import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.opengl.GLUtils
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vUv;
void main() { gl_Position = aFramePosition; vUv = aFramePosition.xy * 0.5 + 0.5; }
"""

private const val FRAGMENT = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uTex;
uniform vec2 uPx;
varying vec2 vUv;

vec3 tex(vec2 o) { return texture2D(uTex, vUv + o * uPx).rgb; }
float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }

void quadrant(vec2 dir, inout vec3 total, inout float weight) {
  vec3 m = vec3(0.0);
  float sq = 0.0;
  for (int i = 0; i < 4; i++) for (int j = 0; j < 4; j++) {
    vec3 c = tex(vec2(float(i), float(j)) * dir * 2.6);
    m += c;
    sq += lum(c) * lum(c);
  }
  m /= 16.0;
  float v = max(sq / 16.0 - lum(m) * lum(m), 0.0);
  float w = pow(1.0 / (1.0 + v * 500.0), 4.0) + 0.0001;
  total += m * w;
  weight += w;
}

float soft(vec2 o) { return 0.5 * (lum(tex(o + vec2(0.45))) + lum(tex(o - vec2(0.45)))); }

vec2 sobel(vec2 o, float s) {
  float a = soft(o + vec2(-s,-s)), b = soft(o + vec2(0.0,-s)), c = soft(o + vec2(s,-s));
  float d = soft(o + vec2(-s,0.0)), e = soft(o + vec2(s,0.0));
  float f = soft(o + vec2(-s,s)), g = soft(o + vec2(0.0,s)), h = soft(o + vec2(s,s));
  return vec2(c + 2.0*e + h - a - 2.0*d - f, f + 2.0*g + h - a - 2.0*b - c);
}

void main() {
  vec3 total = vec3(0.0);
  float weight = 0.0;
  quadrant(vec2(-1.0, -1.0), total, weight);
  quadrant(vec2( 1.0, -1.0), total, weight);
  quadrant(vec2(-1.0,  1.0), total, weight);
  quadrant(vec2( 1.0,  1.0), total, weight);
  vec3 col = total / weight;

  float wide = lum(col) * 2.0;
  float wSum = 2.0;
  for (int i = 0; i < 12; i++) {
    float a = float(i) * 0.5236;
    vec2 dir = vec2(cos(a), sin(a));
    wide += lum(tex(dir * 4.5)) * 1.2;
    wide += lum(tex(dir * 9.0)) * 0.8;
    wSum += 2.0;
  }
  wide /= wSum;

  float busy = 0.0;
  vec3 glow = vec3(0.0);
  for (int i = 0; i < 8; i++) {
    float a = float(i) * 0.7854;
    vec2 p = vec2(cos(a), sin(a)) * 11.0;
    vec3 c = tex(p);
    float l0 = lum(c);
    float diff = abs(l0 - lum(tex(p + vec2(3.0, 0.0))))
               + abs(l0 - lum(tex(p + vec2(0.0, 3.0))));
    busy += smoothstep(0.08, 0.14, diff);
    glow += c * smoothstep(0.68, 0.95, l0);
  }

  vec2 grad = sobel(vec2(0.0), 1.3);
  float edge = length(grad);
  vec2 n = grad / max(edge, 0.001);
  float peak = step(max(length(sobel(n, 1.3)), length(sobel(-n, 1.3))) * 0.88, edge);
  float coarse = length(sobel(vec2(0.0), 3.4));
  float clutter = smoothstep(4.0, 6.0, busy);

  float strong = smoothstep(0.42 + 0.28 * clutter, 0.62 + 0.28 * clutter, edge)
               * smoothstep(0.25, 0.45, coarse);
  float medium = smoothstep(0.25, 0.37, edge) * smoothstep(0.18, 0.32, coarse)
               * peak * (1.0 - clutter);
  float line = clamp(max(strong, medium * 0.92) * 1.15, 0.0, 1.0);

  float l = mix(lum(col), wide, 0.72);
  float band = 0.22 + 0.33 * floor(clamp(l, 0.0, 0.999) * 3.0);
  float y = max(lum(col), 0.05);
  vec3 baseHue = col / y;
  col = baseHue * band;
  float newY = lum(col);
  col = mix(vec3(newY), col, 1.12);

  vec3 bloom = clamp(glow / 8.0 * 0.35, 0.0, 1.0);
  col = 1.0 - (1.0 - clamp(col, 0.0, 1.0)) * (1.0 - bloom);

  gl_FragColor = vec4(mix(col, vec3(0.12, 0.06, 0.05), line), 1.0);
}
"""

class AnimeEffect : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean) = object : BaseGlShaderProgram(useHdr, 1) {
        private val program = GlProgram(VERTEX, FRAGMENT).apply {
            setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        }
        private var px = floatArrayOf(0f, 0f)

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            val step = maxOf(1f, minOf(inputWidth, inputHeight) / 720f)
            px = floatArrayOf(step / inputWidth, step / inputHeight)
            return Size(inputWidth, inputHeight)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            try {
                program.use()
                program.setSamplerTexIdUniform("uTex", inputTexId, 0)
                program.setFloatsUniform("uPx", px)
                program.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e)
            }
        }

        override fun release() {
            super.release()
            program.delete()
        }
    }

    companion object {
        fun processImage(bitmap: Bitmap): Bitmap {
            val w = bitmap.width
            val h = bitmap.height

            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            EGL14.eglInitialize(display, IntArray(1), 0, IntArray(1), 0)

            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, IntArray(1), 0)

            val context = EGL14.eglCreateContext(
                display, configs[0], EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
            )
            val surface = EGL14.eglCreatePbufferSurface(
                display, configs[0],
                intArrayOf(EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, h, EGL14.EGL_NONE), 0
            )
            EGL14.eglMakeCurrent(display, surface, surface, context)

            val program = GlProgram(VERTEX, FRAGMENT)
            program.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )

            val texIds = IntArray(1)
            GLES20.glGenTextures(1, texIds, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texIds[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)

            val step = maxOf(1f, minOf(w, h) / 720f)
            GLES20.glViewport(0, 0, w, h)
            program.use()
            program.setSamplerTexIdUniform("uTex", texIds[0], 0)
            program.setFloatsUniform("uPx", floatArrayOf(step / w, step / h))
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            val buffer = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer)
            buffer.rewind()

            val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            result.copyPixelsFromBuffer(buffer)

            GLES20.glDeleteTextures(1, texIds, 0)
            program.delete()
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)

            return result
        }
    }
}
