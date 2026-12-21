package uz.anime

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect

private const val VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vUv;
void main() { gl_Position = aFramePosition; vUv = aFramePosition.xy * 0.5 + 0.5; }
"""

private const val FRAGMENT = """
precision mediump float;
uniform sampler2D uTex;
uniform vec2 uPx;
varying vec2 vUv;
float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
float at(float x, float y) { return lum(texture2D(uTex, vUv + vec2(x, y) * uPx).rgb); }
void main() {
  // 1. Mayda detallarni silliqlash (ranglari yaqin piksellar o'rtachasi)
  vec3 c = texture2D(uTex, vUv).rgb;
  vec3 sum = c; float w = 1.0;
  for (int x = -2; x <= 2; x++) for (int y = -2; y <= 2; y++) {
    vec3 s = texture2D(uTex, vUv + vec2(float(x), float(y)) * uPx * 2.0).rgb;
    float k = max(0.0, 1.0 - distance(s, c) * 4.0);
    sum += s * k; w += k;
  }
  vec3 col = sum / w;
  // 2. Keskin anime soyalari: 3 pog'onali yorug'lik
  float l = lum(col);
  float t = mix(0.28, 0.58, smoothstep(0.24, 0.28, l));
  t = mix(t, 0.86, smoothstep(0.52, 0.56, l));
  col = col * (t / max(l, 0.05));
  col = mix(vec3(lum(col)), col, 1.35);
  col = floor(col * 10.0 + 0.5) / 10.0;
  // 3. Rang o'zgargan joylarga chiziq (Sobel)
  float a = at(-1.,-1.), b = at(0.,-1.), d = at(1.,-1.), e = at(-1.,0.);
  float f = at(1.,0.), g = at(-1.,1.), h = at(0.,1.), i = at(1.,1.);
  float gx = d + 2.0*f + i - a - 2.0*e - g;
  float gy = g + 2.0*h + i - a - 2.0*b - d;
  float edge = smoothstep(0.22, 0.48, length(vec2(gx, gy)));
  gl_FragColor = vec4(mix(clamp(col, 0.0, 1.0), vec3(0.08, 0.05, 0.1), edge), 1.0);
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
            // Chiziq qalinligi video o'lchamiga moslashadi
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

        override fun release() { super.release(); program.delete() }
    }
}
