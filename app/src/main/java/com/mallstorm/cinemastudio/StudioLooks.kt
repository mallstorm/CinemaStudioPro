package com.mallstorm.cinemastudio

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram

/** Stylised looks. [code] is stored per clip and read by the shader, so existing values never change meaning. */
internal enum class StudioLook(val code: Int, val labelRes: Int) {
    NONE(0, R.string.look_none),
    BLOCKBUSTER(1, R.string.look_blockbuster),
    NOIR(2, R.string.look_noir),
    RETRO(3, R.string.look_retro),
    THRILLER(4, R.string.look_thriller),
    BLEACH(5, R.string.look_bleach),
    COMIC(6, R.string.look_comic),
    ANAGLYPH(7, R.string.look_anaglyph);

    val label: String get() = uiText(labelRes)

    companion object {
        fun from(value: Float) = entries.firstOrNull { it.code == value.toInt() } ?: NONE
    }
}

private const val VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vUv;
void main() {
  gl_Position = aFramePosition;
  vUv = aFramePosition.xy * 0.5 + 0.5;
}
"""

// uTexel is one reference pixel (of a 720-line frame), so outlines and grain keep the same
// relative size in the small preview and in the full export.
private const val FRAGMENT = """
precision highp float;
varying vec2 vUv;
uniform sampler2D uTexSampler;
uniform vec2 uTexel;
uniform float uLook;
uniform float uStrength;
uniform float uTime;

float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
vec3 pick(vec2 offset) { return texture2D(uTexSampler, vUv + offset * uTexel).rgb; }
vec3 curve(vec3 c, float k) { return clamp((c - 0.5) * k + 0.5, 0.0, 1.0); }
float noise(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
float vignette(float amount) {
  float d = distance(vUv, vec2(0.5));
  return 1.0 - amount * smoothstep(0.28, 0.75, d);
}

void main() {
  vec4 source = texture2D(uTexSampler, vUv);
  vec3 c = source.rgb;
  vec3 o = c;
  float y = luma(c);
  if (uLook < 1.5) {
    o = c + mix(vec3(-0.07, 0.03, 0.09), vec3(0.10, 0.02, -0.09), smoothstep(0.2, 0.75, y));
    o = curve(o, 1.12);
  } else if (uLook < 2.5) {
    o = curve(vec3(dot(c, vec3(0.40, 0.50, 0.10))), 1.45) * vignette(0.55);
  } else if (uLook < 3.5) {
    o = mix(vec3(y), c, 0.72) * vec3(1.08, 0.98, 0.80) * 0.9 + vec3(0.08, 0.06, 0.04);
    float grain = noise(floor(vUv / uTexel) + fract(uTime * 7.31)) - 0.5;
    o = (o + grain * 0.09) * vignette(0.42);
  } else if (uLook < 4.5) {
    o = mix(vec3(y), c, 0.55) * vec3(0.86, 1.00, 1.14);
    o = curve(o, 1.18) * vignette(0.30);
  } else if (uLook < 5.5) {
    vec3 grey = vec3(y);
    vec3 hard = mix(2.0 * c * grey, 1.0 - 2.0 * (1.0 - c) * (1.0 - grey), step(0.5, y));
    o = mix(mix(hard, grey, 0.45), c, 0.15);
  } else if (uLook < 6.5) {
    float tl = luma(pick(vec2(-1.5, 1.5))), t = luma(pick(vec2(0.0, 1.5))), tr = luma(pick(vec2(1.5, 1.5)));
    float l = luma(pick(vec2(-1.5, 0.0))), r = luma(pick(vec2(1.5, 0.0)));
    float bl = luma(pick(vec2(-1.5, -1.5))), b = luma(pick(vec2(0.0, -1.5))), br = luma(pick(vec2(1.5, -1.5)));
    float gx = -tl - 2.0 * l - bl + tr + 2.0 * r + br;
    float gy = tl + 2.0 * t + tr - bl - 2.0 * b - br;
    float ink = smoothstep(0.30, 0.62, length(vec2(gx, gy)));
    vec3 vivid = clamp(mix(vec3(y), c, 1.45), 0.0, 1.0);
    float level = max(luma(vivid), 0.001);
    float banded = (floor(level * 5.0) + 0.65) / 5.0;
    o = clamp(vivid * (banded / level), 0.0, 1.0);
    // Diagonal hatching in the shadows.
    vec2 px = vUv / uTexel;
    float hatch = step(0.68, fract((px.x + px.y) / 7.0));
    o *= 1.0 - 0.38 * hatch * (1.0 - smoothstep(0.18, 0.40, y));
    o = mix(o, vec3(0.03, 0.02, 0.03), ink);
  } else {
    vec3 left = pick(vec2(-5.0, 0.0));
    vec3 right = pick(vec2(5.0, 0.0));
    o = vec3(left.r, right.g, right.b);
  }
  gl_FragColor = vec4(mix(c, clamp(o, 0.0, 1.0), uStrength), source.a);
}
"""

@androidx.annotation.OptIn(UnstableApi::class)
internal class LookEffect(private val look: StudioLook, private val strength: Float) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        LookShaderProgram(look, strength.coerceIn(0f, 1f), useHdr)
}

@androidx.annotation.OptIn(UnstableApi::class)
private class LookShaderProgram(
    private val look: StudioLook,
    private val strength: Float,
    useHdr: Boolean,
) : BaseGlShaderProgram(useHdr, 1) {
    private val program = try {
        GlProgram(VERTEX, FRAGMENT).apply {
            setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        }
    } catch (error: GlUtil.GlException) {
        throw VideoFrameProcessingException(error)
    }
    private var texel = floatArrayOf(0f, 0f)

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        val reference = maxOf(1f, minOf(inputWidth, inputHeight) / 720f)
        texel = floatArrayOf(reference / inputWidth, reference / inputHeight)
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatsUniform("uTexel", texel)
            program.setFloatUniform("uLook", look.code.toFloat())
            program.setFloatUniform("uStrength", strength)
            program.setFloatUniform("uTime", (presentationTimeUs % 10_000_000L) / 1_000_000f)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (error: GlUtil.GlException) {
            throw VideoFrameProcessingException(error, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            program.delete()
        } catch (error: GlUtil.GlException) {
            throw VideoFrameProcessingException(error)
        }
    }
}
