package com.mallstorm.cinemastudio

import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max

/**
 * CPU version of the look shader for picker thumbnails. The pixel radii are reduced for the small
 * size and animated grain is left out; the clip monitor shows the exact result.
 */
internal fun lookPreview(source: IntArray, width: Int, height: Int, look: StudioLook): IntArray {
    if (look == StudioLook.NONE) return source.copyOf()
    class Rgb(var r: Float, var g: Float, var b: Float)
    fun at(x: Int, y: Int): Rgb {
        val c = source[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)]
        return Rgb((c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f)
    }
    fun luma(c: Rgb) = c.r * .299f + c.g * .587f + c.b * .114f
    fun clamp(v: Float) = v.coerceIn(0f, 1f)
    fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
    fun smooth(from: Float, to: Float, v: Float): Float {
        val t = clamp((v - from) / (to - from))
        return t * t * (3 - 2 * t)
    }
    fun curve(v: Float, k: Float) = clamp((v - .5f) * k + .5f)
    fun edge(x: Int, y: Int): Float {
        fun l(dx: Int, dy: Int) = luma(at(x + dx, y + dy))
        val gx = -l(-1, -1) - 2 * l(-1, 0) - l(-1, 1) + l(1, -1) + 2 * l(1, 0) + l(1, 1)
        val gy = l(-1, -1) + 2 * l(0, -1) + l(1, -1) - l(-1, 1) - 2 * l(0, 1) - l(1, 1)
        return hypot(gx, gy)
    }
    fun soft(x: Int, y: Int, radius: Int): Rgb {
        val sum = Rgb(0f, 0f, 0f)
        for (dy in -1..1) for (dx in -1..1) {
            val c = at(x + dx * radius, y + dy * radius)
            sum.r += c.r / 9; sum.g += c.g / 9; sum.b += c.b / 9
        }
        return sum
    }
    return IntArray(width * height) { index ->
        val x = index % width
        val row = index / width
        val u = (x + .5f) / width
        val v = 1 - (row + .5f) / height
        val c = at(x, row)
        val y = luma(c)
        fun vignette(amount: Float) = 1 - amount * smooth(.28f, .75f, hypot(u - .5f, v - .5f))
        fun grey(value: Float) = Rgb(value, value, value)
        val o: Rgb = when (look) {
            StudioLook.NONE -> c
            StudioLook.BLOCKBUSTER -> {
                val t = smooth(.2f, .75f, y)
                Rgb(curve(c.r + mix(-.07f, .10f, t), 1.12f), curve(c.g + mix(.03f, .02f, t), 1.12f),
                    curve(c.b + mix(.09f, -.09f, t), 1.12f))
            }
            StudioLook.NOIR -> grey(curve(c.r * .4f + c.g * .5f + c.b * .1f, 1.45f) * vignette(.55f))
            StudioLook.RETRO -> Rgb((mix(y, c.r, .72f) * 1.08f * .9f + .08f) * vignette(.42f),
                (mix(y, c.g, .72f) * .98f * .9f + .06f) * vignette(.42f),
                (mix(y, c.b, .72f) * .80f * .9f + .04f) * vignette(.42f))
            StudioLook.THRILLER -> Rgb(curve(mix(y, c.r, .55f) * .86f, 1.18f) * vignette(.3f),
                curve(mix(y, c.g, .55f), 1.18f) * vignette(.3f),
                curve(mix(y, c.b, .55f) * 1.14f, 1.18f) * vignette(.3f))
            StudioLook.BLEACH -> {
                fun channel(s: Float): Float {
                    val hard = if (y < .5f) 2 * s * y else 1 - 2 * (1 - s) * (1 - y)
                    return mix(mix(hard, y, .45f), s, .15f)
                }
                Rgb(channel(c.r), channel(c.g), channel(c.b))
            }
            StudioLook.COMIC -> {
                val vivid = Rgb(clamp(mix(y, c.r, 1.45f)), clamp(mix(y, c.g, 1.45f)), clamp(mix(y, c.b, 1.45f)))
                val level = max(luma(vivid), .001f)
                val banded = (minOf(floor(level * 5), 4f) + .55f) / 5
                var gain = banded / level
                if ((x + row) % 3 == 0) gain *= 1 - .38f * (1 - smooth(.18f, .40f, y))
                val keep = 1 - smooth(.45f, .9f, edge(x, row))
                Rgb(vivid.r * gain * keep, vivid.g * gain * keep, vivid.b * gain * keep)
            }
            StudioLook.ANAGLYPH -> {
                val right = at(x + 2, row)
                Rgb(at(x - 2, row).r, right.g, right.b)
            }
            StudioLook.FILM -> {
                val leak = 1 - smooth(0f, .65f, hypot(u, v - .8f))
                Rgb((curve(c.r, 1.08f) * 1.05f + leak * .45f) * vignette(.35f),
                    (curve(c.g, 1.08f) + leak * .20f) * vignette(.35f),
                    (curve(c.b, 1.08f) * .90f + leak * .07f) * vignette(.35f))
            }
            StudioLook.VHS -> {
                val line = if (row % 2 == 0) 1f else .82f
                val r = at(x - 2, row).r
                val b = at(x + 2, row).b
                Rgb((mix(y, r, 1.2f) * .92f + .05f) * line, (mix(y, c.g, 1.2f) * .92f + .05f) * line,
                    (mix(y, b, 1.2f) * .92f + .07f) * line)
            }
            StudioLook.NEON -> {
                val glow = smooth(.15f, .7f, edge(x, row))
                Rgb(c.r * .16f + mix(.05f, 1f, u) * glow, c.g * .12f + mix(.95f, .15f, u) * glow,
                    c.b * .24f + glow)
            }
            StudioLook.WATERCOLOR -> {
                val s = soft(x, row, 1)
                val wash = max(luma(s), .001f)
                val banded = (minOf(floor(wash * 6), 5f) + .65f) / 6
                val gain = banded / wash
                val ink = 1 - .35f * smooth(.35f, .9f, edge(x, row))
                Rgb(mix(clamp(s.r * gain), .97f, .16f) * ink, mix(clamp(s.g * gain), .95f, .16f) * ink,
                    mix(clamp(s.b * gain), .90f, .16f) * ink)
            }
            StudioLook.SKETCH -> {
                var paper = .96f - .85f * smooth(.12f, .65f, edge(x, row))
                if ((x + row) % 3 == 0) paper -= .35f * (1 - smooth(.15f, .55f, y))
                paper -= .18f * (1 - y)
                Rgb(paper, paper * .99f, paper * .95f)
            }
            StudioLook.MINIATURE -> {
                val blur = smooth(.12f, .36f, kotlin.math.abs(v - .5f))
                val s = soft(x, row, 2)
                val r = mix(c.r, s.r, blur)
                val g = mix(c.g, s.g, blur)
                val b = mix(c.b, s.b, blur)
                val l = r * .299f + g * .587f + b * .114f
                Rgb(curve(mix(l, r, 1.4f), 1.1f), curve(mix(l, g, 1.4f), 1.1f), curve(mix(l, b, 1.4f), 1.1f))
            }
        }
        0xFF000000.toInt() or ((clamp(o.r) * 255 + .5f).toInt() shl 16) or
            ((clamp(o.g) * 255 + .5f).toInt() shl 8) or (clamp(o.b) * 255 + .5f).toInt()
    }
}
