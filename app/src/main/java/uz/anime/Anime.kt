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

// Kuwahara: bir xilroq sohaning o'rtacha rangi ko'proq og'irlik oladi
void quadrant(vec2 dir, inout vec3 total, inout float weight) {
  vec3 m = vec3(0.0);
  float sq = 0.0;
  for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) {
    vec3 c = tex(vec2(float(i), float(j)) * dir * 2.0);
    m += c;
    sq += lum(c) * lum(c);
  }
  m /= 9.0;
  float v = max(sq / 9.0 - lum(m) * lum(m), 0.0);
  float w = pow(1.0 / (1.0 + v * 250.0), 4.0) + 0.0001;
  total += m * w;
  weight += w;
}

void main() {
  // 1. Silliqlash
  vec3 total = vec3(0.0);
  float weight = 0.0;
  quadrant(vec2(-1.0, -1.0), total, weight);
  quadrant(vec2( 1.0, -1.0), total, weight);
  quadrant(vec2(-1.0,  1.0), total, weight);
  quadrant(vec2( 1.0,  1.0), total, weight);
  vec3 col = total / weight;

  // 2. DoG: tor va keng Gauss xiralashtirish farqi
  float small = 0.0;
  for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++) {
    float k = (x == 0 ? 2.0 : 1.0) * (y == 0 ? 2.0 : 1.0);
    small += lum(tex(vec2(float(x), float(y)) * 1.2)) * k;
  }
  small /= 16.0;
  float wide = 0.0;
  for (int i = 0; i < 12; i++) {
    float a = float(i) * 0.5236;
    wide += lum(tex(vec2(cos(a), sin(a)) * 3.5));
  }
  wide /= 12.0;

  // Atrofdagi mayda detallar zichligi va bloom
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

  float diffG = wide - small;
  float line = smoothstep(0.035, 0.075, diffG);
  // 4 tagacha detal chiziladi, zich teksturada faqat juda kuchli chegara qoladi
  float clutter = smoothstep(4.0, 6.0, busy);
  line *= mix(1.0, smoothstep(0.10, 0.18, diffG), clutter);

  // 3. 4 pog'onali cel-shading
  float l = mix(lum(col), wide, 0.3);
  float band = 0.22;
  band = mix(band, 0.42, smoothstep(0.20, 0.25, l));
  band = mix(band, 0.63, smoothstep(0.43, 0.48, l));
  band = mix(band, 0.84, smoothstep(0.68, 0.73, l));
  col *= clamp(band / max(lum(col), 0.08), 0.6, 1.7);
  col = mix(vec3(lum(col)), col, 1.25);

  // Yengil bloom (screen aralashtirish)
  vec3 bloom = clamp(glow / 8.0 * 0.35, 0.0, 1.0);
  col = 1.0 - (1.0 - clamp(col, 0.0, 1.0)) * (1.0 - bloom);

  gl_FragColor = vec4(mix(col, vec3(0.12, 0.08, 0.12), line * 0.85), 1.0);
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
