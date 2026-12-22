// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 Lewewe (HyperImmersive, https://github.com/Lewewe/HyperImmersive)
package com.os4.immersive

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.util.Log
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** HMC-E's CoverGlow/WallpaperGlow regions and motion, rendered by Skia instead of borrowing OEM GL state. */
internal class GradientBackdrop {
    companion object Live {
        /** The one StandBy's backdrop draws, for XIL's glass to reflect (LyricsFlow.material). */
        var shown: GradientBackdrop? = null
    }

    private val shader = runCatching { RuntimeShader(Src.SHADER) }
        .onFailure { Log.w("HyperImmersive", "Gradient shader unavailable; keeping the artwork backdrop", it) }.getOrNull()
    val colourShader get() = shader?.takeIf { level > 0f }
    private val paint = Paint().apply { shader = this@GradientBackdrop.shader }
    private var source: Bitmap? = null
    private val have = FloatArray(21)
    private val target = FloatArray(21)
    private val grid = FloatArray(48)
    private val targetGrid = FloatArray(48)
    private val phases = FloatArray(4)
    private val size = FloatArray(2)
    private val centres = FloatArray(6)
    private val axes = FloatArray(12)
    private val radii = FloatArray(3)
    private val colours = FloatArray(12)
    private var ready = false
    private var lastFrame = 0L
    private var phase = 0.0
    private var level = 0f
    private var mesh = 0f
    var transitioning = false
        private set

    fun pause() { lastFrame = 0L }

    private fun palette(art: Bitmap) {
        val sample = Bitmap.createScaledBitmap(art, 32, 32, true)
        val readable = if (sample.config == Bitmap.Config.HARDWARE) sample.copy(Bitmap.Config.ARGB_8888, false) else sample
        try {
            val pixels = IntArray(1024)
            readable.getPixels(pixels, 0, 32, 0, 0, 32, 32)
            val palette = CoverBackdropPalette.colors(pixels)
            val regions = CoverBackdropPalette.regions(palette)
            val hsv = FloatArray(3)
            for (i in 0..2) {
                Color.colorToHSV(palette[i % palette.size], hsv)
                hsv[1] = min(1f, hsv[1] * 2f + .15f)
                hsv[2] = if (i % 2 == 0) .42f else .75f
                val color = Color.HSVToColor(hsv)
                val s = i * 7
                target[s] = regions[i][0]; target[s + 1] = regions[i][1]
                target[s + 2] = regions[i][2] * .65f
                target[s + 3] = min(.75f, regions[i][3] * 2f)
                target[s + 4] = Color.red(color) / 255f
                target[s + 5] = Color.green(color) / 255f
                target[s + 6] = Color.blue(color) / 255f
            }
            for ((i, value) in CoverBackdropPalette.meshSamples(pixels).withIndex()) {
                Color.colorToHSV(value, hsv)
                if (hsv[1] > .1f) hsv[1] = min(1f, hsv[1] * 1.4f + .1f)
                hsv[2] = hsv[2].coerceIn(.28f, .68f)
                val color = Color.HSVToColor(hsv)
                targetGrid[i * 3] = Color.red(color) / 255f
                targetGrid[i * 3 + 1] = Color.green(color) / 255f
                targetGrid[i * 3 + 2] = Color.blue(color) / 255f
            }
            if (!ready) { target.copyInto(have); targetGrid.copyInto(grid) }
            ready = true
        } finally {
            if (readable !== sample) readable.recycle()
            if (sample !== art) sample.recycle()
        }
    }

    /** True while a visible gradient needs another frame. Resting freezes its motion, not the palette. */
    fun draw(c: Canvas, w: Float, h: Float, art: Bitmap?, enabled: Boolean, now: Long, animate: Boolean, style: Int): Boolean {
        val shader = shader ?: return false
        if (!c.isHardwareAccelerated || w <= 0 || h <= 0) return false
        val usable = art != null && !art.isRecycled
        if (enabled && usable && source !== art) {
            source = art
            runCatching { palette(art!!) }
                .onFailure { Log.w("HyperImmersive", "Cannot sample gradient artwork", it) }
        }
        val dt = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1000f).coerceAtLeast(0f)
        lastFrame = now
        if (animate) phase += min(dt, .1f)
        val k = (1.0 - exp(-dt / .2)).toFloat()
        val want = if (enabled && usable && ready) 1f else 0f
        val wantMesh = if (style == 1) 1f else 0f
        mesh = if (level == 0f) wantMesh else mesh + (wantMesh - mesh) * k
        if (abs(wantMesh - mesh) < .004f) mesh = wantMesh
        level += (want - level) * k
        if (abs(want - level) < .004f) level = want
        transitioning = level != want || mesh != wantMesh
        for (i in have.indices) {
            have[i] += (target[i] - have[i]) * k
            if (abs(target[i] - have[i]) < .002f) have[i] = target[i]
            transitioning = transitioning || have[i] != target[i]
        }
        for (i in grid.indices) {
            grid[i] += (targetGrid[i] - grid[i]) * k
            if (abs(targetGrid[i] - grid[i]) < .002f) grid[i] = targetGrid[i]
            transitioning = transitioning || grid[i] != targetGrid[i]
        }
        if (level <= 0f) return transitioning
        for (i in 0..2) {
            val ax = .9 + i * 2.1; val ay = 2.3 + i * 1.3
            centres[i * 2] = w * (.5f + .45f * (.6f * wave(41.0 + i * 11, ax) + .4f * wave(23.0 + i * 5, ay)))
            centres[i * 2 + 1] = h * (.5f + .45f * (.6f * wave(47.0 + i * 7, ay) + .4f * wave(29.0 + i * 9, ax)))
            val angle = 2 * PI * ((phase / (53.0 + i * 17)) % 1) + i * 1.05
            axes[i * 4] = (cos(angle) / 1.5).toFloat(); axes[i * 4 + 1] = (sin(angle) / 1.5).toFloat()
            axes[i * 4 + 2] = (-sin(angle) / .75).toFloat(); axes[i * 4 + 3] = (cos(angle) / .75).toFloat()
            radii[i] = max(1f, have[i * 7 + 2] * max(w, h))
            for (j in 0..2) colours[i * 4 + j] = have[i * 7 + 4 + j]
            colours[i * 4 + 3] = have[i * 7 + 3]
        }
        shader.setFloatUniform("uCentre", centres)
        shader.setFloatUniform("uAxes", axes)
        shader.setFloatUniform("uRadius", radii)
        shader.setFloatUniform("uColour", colours)
        shader.setFloatUniform("uLevel", level)
        size[0] = w; size[1] = h
        shader.setFloatUniform("uSize", size)
        shader.setFloatUniform("uMesh", mesh)
        phases[0] = (2 * PI * ((phase / 37.0) % 1)).toFloat()
        phases[1] = (2 * PI * ((phase / 53.0) % 1)).toFloat()
        phases[2] = (2 * PI * ((phase / 43.0) % 1)).toFloat()
        phases[3] = (2 * PI * ((phase / 29.0) % 1)).toFloat()
        shader.setFloatUniform("uPhase", phases)
        shader.setFloatUniform("uGrid", grid)
        c.drawRect(0f, 0f, w, h, paint)
        return true
    }

    private fun wave(period: Double, offset: Double) = sin(2 * PI * ((phase / period) % 1) + offset).toFloat()

    private object Src {
        // WallpaperGlow's eased, premultiplied region compositing and sub-level dithering.
        const val SHADER = """
            uniform float uLevel;
            uniform float uMesh;
            uniform float2 uSize;
            uniform float4 uPhase;
            uniform float3 uGrid[16];
            uniform float2 uCentre[3];
            uniform float4 uAxes[3];
            uniform float uRadius[3];
            uniform float4 uColour[3];
            float4 bern(float t) {
                float s = 1.0 - t;
                return float4(s*s*s, 3.0*s*s*t, 3.0*s*t*t, t*t*t);
            }
            half4 main(float2 p) {
                float4 gradient = float4(0.0);
                if (uMesh < 1.0) {
                float3 c = float3(0.0);
                float a = 0.0;
                for (int i = 0; i < 3; i++) {
                    float2 d = p - uCentre[i];
                    d = float2(dot(d, uAxes[i].xy), dot(d, uAxes[i].zw));
                    float q = 1.0 - clamp(length(d) / uRadius[i], 0.0, 1.0);
                    q = q * q * (3.0 - 2.0 * q);
                    float s = uColour[i].a * q;
                    c = c * (1.0 - s) + uColour[i].rgb * s;
                    a = a + s - a * s;
                }
                float n = fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715))));
                gradient = float4(c + (n - 0.5) * a / 255.0, a);
                }
                float4 mesh = float4(0.0);
                if (uMesh > 0.0) {
                    float2 uv = p / uSize;
                    float2 q = uv + 0.14 * float2(sin(uv.y*3.1 + uPhase.x) + 0.5*sin(uv.x*4.3 + uPhase.y),
                                                 sin(uv.x*2.7 + uPhase.z) + 0.5*sin(uv.y*3.7 + uPhase.w));
                    q = clamp(q, 0.0, 1.0);
                    float4 u = bern(q.x), v = bern(q.y);
                    float3 c = float3(0.0);
                    for (int j = 0; j < 4; j++) {
                        float3 row = float3(0.0);
                        for (int i = 0; i < 4; i++) row += u[i] * uGrid[j*4+i];
                        c += v[j] * row;
                    }
                    float n = fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715))));
                    mesh = float4(c + (n - 0.5) / 255.0, 1.0);
                }
                return half4(mix(gradient, mesh, uMesh) * uLevel);
            }
        """
    }
}
