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
    vec3 c = tex(vec2(float(i), float(j)) * dir * 1.6);
    m += c;
    sq += lum(c) * lum(c);
  }
  m /= 16.0;
  float v = max(sq / 16.0 - lum(m) * lum(m), 0.0);
  float w = pow(1.0 / (1.0 + v * 300.0), 4.0) + 0.0001;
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

  // Soya chegaralaridagi mayda egri-bugri joylarni tekislash (yirik shakllarni saqlagan holda)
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

  // Piksel darajasiga mos +30% qalinlashtirilgan 2 darajali kontur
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

  // Qat'iy 3 pog'onali keskin Cel-shading (tekislangan soya chegarasi bilan)
  float l = mix(lum(col), wide, 0.72);
  float band = 0.22 + 0.33 * floor(clamp(l, 0.0, 0.999) * 3.0);
  float y = lum(col);
  vec3 chroma = (col - vec3(y)) * clamp(band / max(y, 0.08), 0.6, 1.7) * 1.25;
  chroma = floor(chroma * 12.0 + 0.5) / 12.0;
  col = vec3(band) + chroma;

  // Chiroyli yorug'lik qo'shish (Bloom)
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
}
