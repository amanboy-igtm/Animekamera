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

private const val HEADER = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uTex;
varying vec2 vUv;
float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
"""

// Ajratiladigan bilateral filtr: avval gorizontal, keyin vertikal
private const val SMOOTH = HEADER + """
uniform vec2 uDir;
void main() {
  vec3 c = texture2D(uTex, vUv).rgb;
  vec3 sum = c;
  float total = 1.0;
  for (int i = -5; i <= 5; i++) {
    if (i == 0) continue;
    vec3 s = texture2D(uTex, vUv + uDir * float(i)).rgb;
    vec3 d = s - c;
    float w = exp(-float(i * i) / 18.0 - dot(d, d) / 0.06);
    sum += s * w;
    total += w;
  }
  gl_FragColor = vec4(sum / total, 1.0);
}
"""

// Silliqlangan tasvirda chiziqlar va ranglar
private const val DRAW = HEADER + """
uniform vec2 uPx;
vec3 tex(vec2 o) { return texture2D(uTex, vUv + o * uPx).rgb; }
float l(vec2 o) { return lum(tex(o)); }
vec2 sobel(vec2 o) {
  float a = l(o + vec2(-1.,-1.)), b = l(o + vec2(0.,-1.)), c = l(o + vec2(1.,-1.));
  float d = l(o + vec2(-1.,0.)), e = l(o + vec2(1.,0.));
  float f = l(o + vec2(-1.,1.)), g = l(o + vec2(0.,1.)), h = l(o + vec2(1.,1.));
  return vec2(c + 2.0*e + h - a - 2.0*d - f, f + 2.0*g + h - a - 2.0*b - c);
}

void main() {
  vec3 col = tex(vec2(0.0));
  vec2 grad = sobel(vec2(0.0));
  float edge = length(grad);
  vec2 n = grad / max(edge, 0.001);
  // Ingichka chiziq uchun faqat chegaraning eng baland nuqtasi
  float peak = step(max(length(sobel(n)), length(sobel(-n))) * 0.98, edge);

  // Atrofda detal ko'p bo'lsa (gilam, ko'rpa), chiziqlar bostiriladi
  float busy = 0.0;
  vec3 glow = vec3(0.0);
  for (int i = 0; i < 8; i++) {
    float a = float(i) * 0.7854;
    vec2 p = vec2(cos(a), sin(a)) * 11.0;
    vec3 s = tex(p);
    float diff = abs(lum(s) - l(p + vec2(4.0, 0.0))) + abs(lum(s) - l(p + vec2(0.0, 4.0)));
    busy += smoothstep(0.06, 0.12, diff);
    glow += s * smoothstep(0.72, 0.96, lum(s));
  }
  float clutter = smoothstep(3.0, 6.0, busy);

  // Katta shakllar: ~2 px to'q chiziq. O'rta: 1 px, 35% shaffof
  float strong = smoothstep(0.55 + 0.35 * clutter, 0.80 + 0.35 * clutter, edge);
  float medium = smoothstep(0.28, 0.42, edge) * peak * (1.0 - clutter);
  float line = max(strong * 0.92, medium * 0.35);

  // Yumshoq cel-shading
  float y = lum(col);
  float band = 0.28;
  band = mix(band, 0.48, smoothstep(0.20, 0.30, y));
  band = mix(band, 0.68, smoothstep(0.42, 0.52, y));
  band = mix(band, 0.86, smoothstep(0.66, 0.76, y));
  col *= clamp(mix(y, band, 0.7) / max(y, 0.08), 0.8, 1.3);
  col = mix(vec3(lum(col)), col, 1.08);

  // Me'yorida salqin soya, iliq yorug'lik
  float shade = 1.0 - smoothstep(0.25, 0.60, y);
  col = mix(col, col * vec3(0.92, 0.91, 1.08) + vec3(0.008, 0.004, 0.030), shade);
  col *= mix(vec3(1.0), vec3(1.04, 1.01, 0.97), smoothstep(0.55, 0.85, y));
  col = 1.0 - (1.0 - clamp(col, 0.0, 1.0)) * (1.0 - glow / 8.0 * 0.22);

  gl_FragColor = vec4(mix(col, vec3(0.09, 0.06, 0.12), line), 1.0);
}
"""

class AnimeEffect : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean) = object : BaseGlShaderProgram(useHdr, 1) {
        private val smooth = program(SMOOTH)
        private val draw = program(DRAW)
        private val tex = IntArray(2)
        private val fbo = IntArray(2)
        private var width = 0
        private var height = 0
        private var step = 1f

        private fun program(fragment: String) = GlProgram(VERTEX, fragment).apply {
            setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            try {
                deleteBuffers()
                width = inputWidth
                height = inputHeight
                step = maxOf(1f, minOf(width, height) / 720f)
                for (i in 0..1) {
                    tex[i] = GlUtil.createTexture(width, height, false)
                    fbo[i] = GlUtil.createFboForTexture(tex[i])
                }
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e)
            }
            return Size(inputWidth, inputHeight)
        }

        private fun render(p: GlProgram, input: Int, name: String, x: Float, y: Float, target: Int) {
            GlUtil.focusFramebufferUsingCurrentContext(target, width, height)
            p.use()
            p.setSamplerTexIdUniform("uTex", input, 0)
            p.setFloatsUniform(name, floatArrayOf(x, y))
            p.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            try {
                val output = IntArray(1)
                GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, output, 0)
                val dx = step * 1.3f / width
                val dy = step * 1.3f / height
                // Ikki marta silliqlash: naqshlar bir tekis rangga birlashadi
                var input = inputTexId
                repeat(2) {
                    render(smooth, input, "uDir", dx, 0f, fbo[0])
                    render(smooth, tex[0], "uDir", 0f, dy, fbo[1])
                    input = tex[1]
                }
                render(draw, input, "uPx", step / width, step / height, output[0])
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e)
            }
        }

        private fun deleteBuffers() {
            for (i in 0..1) {
                if (fbo[i] != 0) GlUtil.deleteFbo(fbo[i])
                if (tex[i] != 0) GlUtil.deleteTexture(tex[i])
                fbo[i] = 0
                tex[i] = 0
            }
        }

        override fun release() {
            super.release()
            deleteBuffers()
            smooth.delete()
            draw.delete()
        }
    }
}
