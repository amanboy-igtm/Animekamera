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
  // 1. Silliqlash (Kuwahara)
  vec3 total = vec3(0.0);
  float weight = 0.0;
  quadrant(vec2(-1.0, -1.0), total, weight);
  quadrant(vec2( 1.0, -1.0), total, weight);
  quadrant(vec2(-1.0,  1.0), total, weight);
  quadrant(vec2( 1.0,  1.0), total, weight);
  vec3 col = total / weight;

  // 2. Kontur: 5x5 nuqtada yorug'lik, ichki 3x3 da Sobel, maksimumi = dilation
  float g[25];
  for (int y = 0; y < 5; y++) for (int x = 0; x < 5; x++)
    g[y * 5 + x] = lum(tex(vec2(float(x - 2), float(y - 2)) * 1.5 + 0.5));
  float edge = 0.0;
  for (int y = 1; y < 4; y++) for (int x = 1; x < 4; x++) {
    int i = y * 5 + x;
    float gx = g[i-4] + 2.0*g[i+1] + g[i+6] - g[i-6] - 2.0*g[i-1] - g[i+4];
    float gy = g[i+4] + 2.0*g[i+5] + g[i+6] - g[i-6] - 2.0*g[i-5] - g[i-4];
    edge = max(edge, length(vec2(gx, gy)));
  }

  // Atrofdagi detal zichligi va bloom
  float busy = 0.0;
  vec3 glow = vec3(0.0);
  for (int i = 0; i < 8; i++) {
    float a = float(i) * 0.7854;
    vec2 p = vec2(cos(a), sin(a)) * 12.0;
    vec3 c = tex(p);
    float l0 = lum(c);
    float diff = abs(l0 - lum(tex(p + vec2(3.0, 0.0))))
               + abs(l0 - lum(tex(p + vec2(0.0, 3.0))));
    busy += smoothstep(0.07, 0.14, diff);
    glow += c * smoothstep(0.66, 0.95, l0);
  }

  // Kadr chekkasi va tekis yuzalar = "orqa fon"
  float periph = smoothstep(0.32, 0.68, distance(vUv, vec2(0.5)));
  float flatArea = (1.0 - smoothstep(0.5, 2.5, busy)) * (1.0 - smoothstep(0.25, 0.55, edge));

  // Faqat kuchli chegaralar; chekkada va zich teksturada talab yuqoriroq
  float thr = 0.46 + 0.22 * periph + 0.25 * smoothstep(4.0, 7.0, busy);
  float line = smoothstep(thr, thr + 0.22, edge);

  // 3. Akvarelga o'xshash yumshoq xiralik (konturga tegmaydi)
  float soft = max(flatArea * 0.75, periph) * (1.0 - line);
  if (soft > 0.01) {
    vec3 blur = col;
    for (int i = 0; i < 16; i++) {
      float a = float(i) * 2.39996;
      float r = sqrt((float(i) + 0.5) / 16.0) * 9.0;
      blur += tex(vec2(cos(a), sin(a)) * r);
    }
    col = mix(col, blur / 17.0, soft);
  }

  // 4. Yumshoq cel-shading
  float l = lum(col);
  float band = 0.30;
  band = mix(band, 0.48, smoothstep(0.21, 0.27, l));
  band = mix(band, 0.68, smoothstep(0.43, 0.49, l));
  band = mix(band, 0.87, smoothstep(0.67, 0.73, l));
  bool skin = col.r > col.g && col.g > col.b && col.r - col.b > 0.08 && col.r - col.b < 0.45;
  col *= clamp(band / max(l, 0.08), 0.7, 1.6);
  col = mix(vec3(lum(col)), col, 1.3);

  // Salqin ko'k-binafsha soya, iliq yorug'lik
  float shade = 1.0 - smoothstep(0.30, 0.65, l);
  vec3 cool = col * vec3(0.84, 0.82, 1.16) + vec3(0.025, 0.015, 0.075);
  col = mix(col, cool, shade * (skin ? 0.45 : 0.9));
  float lit = smoothstep(0.48, 0.80, l);
  col = mix(col, col * vec3(1.08, 1.02, 0.93) + 0.025, lit);
  if (skin) col = mix(col, col * vec3(1.07, 1.0, 0.97) + 0.02, 0.7);

  // Yengil bloom
  vec3 bloom = clamp(glow / 8.0 * vec3(0.40, 0.37, 0.34), 0.0, 1.0);
  col = 1.0 - (1.0 - clamp(col, 0.0, 1.0)) * (1.0 - bloom);

  gl_FragColor = vec4(mix(col, vec3(0.07, 0.045, 0.10), line * 0.95), 1.0);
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
